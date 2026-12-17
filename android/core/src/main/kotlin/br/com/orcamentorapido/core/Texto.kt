package br.com.orcamentorapido.core

import java.text.Normalizer
import java.util.Locale

/**
 * Normalização de texto e medidas, igual à versão em Python (orcamento_ia/texto.py).
 *
 * Pedido e catálogo passam pela mesma normalização para "falarem a mesma língua":
 * sem acento, minúsculo, números com ponto ("2,50" vira "2.5") e medidas com a
 * unidade grudada ("20 A" vira "20a").
 */
object Texto {
    // As mais longas primeiro ("mm2" antes de "mm", "vca" antes de "v").
    private val UNIDADES = listOf(
        "mm2", "mm²", "mm", "cm", "mts", "mt", "m", "kva", "kw", "ka", "a", "vca", "vcc",
        "vac", "vdc", "v", "w", "uf", "cv", "hp", "awg", "p", "na", "nf", "pol",
    )
    private val UNIDADE_CANON = mapOf("mm²" to "mm2", "mts" to "m", "mt" to "m", "vac" to "vca", "vdc" to "vcc")
    val UNIDADES_CANONICAS: Set<String> = UNIDADES.map { UNIDADE_CANON[it] ?: it }.toSet()

    private val RE_NUM_UNIDADE = Regex(
        "(?<![\\w./])(\\d+(?:[.,]\\d+)?)\\s*(" + UNIDADES.joinToString("|") { Regex.escape(it) } + ")(?![a-z0-9+])"
    )
    private val RE_FRACAO = Regex("(\\d+)\\s*/\\s*(\\d+)")
    private val RE_FRACAO_INTEIRA = Regex("\\d+/\\d+")
    private val RE_MEDIDA = Regex("(\\d+(?:\\.\\d+)?)([a-z][a-z0-9]*)")
    private val RE_NUMERO = Regex("\\d+(?:\\.\\d+)?")
    private val RE_PARTE_DIMENSAO = Regex("\\d+(?:\\.\\d+)?[a-z]*")
    private val RE_TOMADA = Regex("\\d+p\\+t")
    private val RE_COMBINANTES = Regex("\\p{M}+")

    val CORES = setOf(
        "preto", "branco", "azul", "verde", "vermelho", "amarelo", "cinza", "marrom",
        "laranja", "bege", "rosa", "violeta", "roxo", "transparente", "incolor", "prata",
        "dourado", "grafite",
    )

    val PALAVRAS_VAZIAS = setOf(
        "de", "da", "do", "das", "dos", "e", "com", "para", "p", "c", "a", "o", "em", "no",
        "na", "um", "uma", "x", "ou", "tipo", "cod", "codigo", "ref", "s",
    )

    fun semAcento(texto: String): String =
        RE_COMBINANTES.replace(Normalizer.normalize(texto, Normalizer.Form.NFKD), "")

    /** "2,50" -> "2.5"; "06" -> "6"; "10" -> "10". */
    fun numeroCanonico(valor: String): String {
        val n = valor.replace(",", ".").toDoubleOrNull() ?: return valor
        if (n == Math.floor(n) && !n.isInfinite() && n < 1e15) return n.toLong().toString()
        return String.format(Locale.US, "%.4f", n).trimEnd('0').trimEnd('.')
    }

    /** Texto minúsculo, sem acento, com números e medidas padronizados. */
    fun normalizar(texto: String?): String {
        if (texto.isNullOrEmpty()) return ""
        var t = semAcento(texto).lowercase(Locale.ROOT)
        t = t.replace("º", " ").replace("°", " ").replace("\"", " pol ")
        t = Regex("(\\d),(\\d)").replace(t, "$1.$2")
        t = Regex("(\\d)\\s*p\\s*\\+\\s*t(?![a-z])").replace(t, "$1p+t ")
        t = RE_FRACAO.replace(t) { "${it.groupValues[1]}/${it.groupValues[2]}" }
        t = RE_NUM_UNIDADE.replace(t) {
            val unidade = UNIDADE_CANON[it.groupValues[2]] ?: it.groupValues[2]
            " ${numeroCanonico(it.groupValues[1])}$unidade "
        }
        t = Regex("(?<![\\w.])(\\d+\\.\\d+|\\d+)(?![\\w.])").replace(t) { numeroCanonico(it.groupValues[1]) }
        t = Regex("[^a-z0-9./+\\-]+").replace(t, " ")
        return Regex("\\s+").replace(t, " ").trim()
    }

    /** Quebra em palavras; mantém medidas ("2.5mm"), códigos ("lay5-ec31") e frações. */
    fun separarTokens(textoNormalizado: String): List<String> {
        val tokens = mutableListOf<String>()
        for (pedaco in textoNormalizado.split(' ')) {
            val bruto = pedaco.trim('.', '-', '/', '+')
            if (bruto.isEmpty()) continue
            // "7.2x300mm" também vira "7.2" e "300mm"; "2x2.50" vira "2x2.5", "2" e "2.5"
            var partes = bruto.split("x")
            if (partes.size >= 2 && partes.all { RE_PARTE_DIMENSAO.matches(it) }) {
                partes = partes.map { canonMedida(it) }
                tokens.add(partes.joinToString("x"))
                // a unidade do fim vale para todas as partes: "200x2.5mm" -> "200mm", "2.5mm"
                val unidade = partes.last().replace(Regex("[\\d.]"), "")
                if (unidade.isNotEmpty() && unidade in UNIDADES_CANONICAS) {
                    partes = partes.map { p -> if (p.any { it in 'a'..'z' }) p else p + unidade }
                }
                tokens.addAll(partes)
                continue
            }
            if (RE_TOMADA.matches(bruto)) {
                tokens.add(bruto)
                continue
            }
            tokens.add(bruto)
            if (bruto.any { it == '-' || it == '+' || it == '/' } && !RE_FRACAO_INTEIRA.matches(bruto)) {
                // "lay5-ec31" também vira "lay5" e "ec31"
                for (parte in bruto.split('-', '+', '/')) {
                    val p = parte.trim('.')
                    if (p.isNotEmpty() && p != bruto) tokens.add(p)
                }
            } else if (bruto.endsWith(".") && bruto.length > 2) {
                tokens.add(bruto.trimEnd('.'))
            }
        }
        return tokens
    }

    private fun canonMedida(token: String): String {
        val m = Regex("(\\d+(?:\\.\\d+)?)([a-z]*)").matchEntire(token) ?: return token
        return numeroCanonico(m.groupValues[1]) + m.groupValues[2]
    }

    /** Plural simples do português: "disjuntores" -> "disjuntor", "cabos" -> "cabo". */
    fun singular(palavra: String): String {
        if (palavra.length <= 4 || palavra.any { it.isDigit() }) return palavra
        for ((fim, troca) in listOf("oes" to "ao", "aes" to "ao", "ores" to "or", "is" to "l", "ns" to "m")) {
            if (palavra.endsWith(fim) && palavra.length > fim.length + 2) {
                return palavra.dropLast(fim.length) + troca
            }
        }
        if (palavra.endsWith("s") && !palavra.endsWith("ss")) return palavra.dropLast(1)
        return palavra
    }

    /** Medidas por unidade: {"a": {"20"}, "mm": {"2.5"}, "": {"750"}}. */
    fun medidas(textoNormalizado: String): Map<String, Set<String>> {
        val resultado = linkedMapOf<String, MutableSet<String>>()
        for (token in textoNormalizado.split(' ')) {
            val m = Regex("(\\d+(?:\\.\\d+)?)([a-z][a-z0-9]*)?").matchEntire(token) ?: continue
            val unidade = m.groupValues[2]
            if (unidade.isNotEmpty() && unidade !in UNIDADES_CANONICAS) continue
            resultado.getOrPut(unidade) { linkedSetOf() }.add(m.groupValues[1])
        }
        return resultado
    }

    fun ehNumero(token: String) = RE_NUMERO.matches(token)

    fun ehMedida(token: String): Boolean {
        val m = RE_MEDIDA.matchEntire(token) ?: return false
        return m.groupValues[2] in UNIDADES_CANONICAS
    }

    /** "2.5mm" -> ("2.5", "mm"); null se não for medida com unidade. */
    fun partesMedida(token: String): Pair<String, String>? {
        val m = RE_MEDIDA.matchEntire(token) ?: return null
        return m.groupValues[1] to m.groupValues[2]
    }
}
