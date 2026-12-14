package br.com.orcamentorapido.core

import java.nio.charset.Charset

/**
 * CSV no padrão que o Excel brasileiro abre direto: separador ";", UTF-8 com BOM
 * e quebra de linha CRLF. É o mesmo formato dos arquivos da pasta dados/ do PC,
 * então dá para trocar arquivos entre o celular e o computador.
 */
object Csv {
    fun decodificar(bytes: ByteArray): String {
        var dados = bytes
        if (dados.size >= 3 && dados[0] == 0xEF.toByte() && dados[1] == 0xBB.toByte() && dados[2] == 0xBF.toByte()) {
            dados = dados.copyOfRange(3, dados.size)
        }
        val decoder = Charsets.UTF_8.newDecoder()
        return try {
            decoder.decode(java.nio.ByteBuffer.wrap(dados)).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            String(dados, Charset.forName("windows-1252"))
        }
    }

    /** Lê um CSV com ";" (ou "," / tab, detectado). Linhas vazias são ignoradas. */
    fun ler(texto: String): List<List<String>> {
        val limpo = texto.removePrefix("﻿")
        val primeira = limpo.substringBefore('\n')
        val separador = listOf(';', '\t', ',').maxBy { s -> primeira.count { it == s } }
        val linhas = mutableListOf<List<String>>()
        var campo = StringBuilder()
        var linha = mutableListOf<String>()
        var aspas = false
        var i = 0
        while (i < limpo.length) {
            val c = limpo[i]
            when {
                aspas && c == '"' && i + 1 < limpo.length && limpo[i + 1] == '"' -> { campo.append('"'); i++ }
                c == '"' && (aspas || campo.isEmpty()) -> aspas = !aspas
                !aspas && c == separador -> { linha.add(campo.toString().trim()); campo = StringBuilder() }
                !aspas && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && i + 1 < limpo.length && limpo[i + 1] == '\n') i++
                    linha.add(campo.toString().trim()); campo = StringBuilder()
                    if (linha.any { it.isNotEmpty() }) linhas.add(linha)
                    linha = mutableListOf()
                }
                else -> campo.append(c)
            }
            i++
        }
        linha.add(campo.toString().trim())
        if (linha.any { it.isNotEmpty() }) linhas.add(linha)
        return linhas
    }

    fun ler(bytes: ByteArray): List<List<String>> = ler(decodificar(bytes))

    fun escrever(cabecalho: List<String>, linhas: List<List<Any?>>): ByteArray {
        val sb = StringBuilder("﻿")
        (listOf(cabecalho) + linhas).forEach { linha ->
            sb.append(linha.joinToString(";") { escapar(formatar(it)) }).append("\r\n")
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    private fun escapar(valor: String): String =
        if (valor.any { it == ';' || it == '"' || it == '\n' || it == '\r' }) "\"" + valor.replace("\"", "\"\"") + "\"" else valor

    private fun formatar(valor: Any?): String = when (valor) {
        null -> ""
        is Double -> if (valor == Math.floor(valor) && !valor.isInfinite()) valor.toLong().toString()
        else String.format(java.util.Locale.US, "%.4f", valor).trimEnd('0').trimEnd('.').replace('.', ',')
        else -> valor.toString()
    }

    /** "1.234,56" -> 1234.56; "12,5" -> 12.5; "" -> null. */
    fun paraNumero(valor: Any?): Double? {
        if (valor == null) return null
        if (valor is Number) return valor.toDouble()
        var t = valor.toString().trim().replace("R$", "").replace(" ", "")
        if (t.isEmpty()) return null
        if (',' in t) t = t.replace(".", "").replace(",", ".")
        return t.toDoubleOrNull()
    }

    // ------------------------------------------------------------------ //
    // Arquivos do projeto
    // ------------------------------------------------------------------ //
    val CABECALHO_CATALOGO = listOf("codigo", "descricao")
    val CABECALHO_CATALOGO_COMPLETO = listOf("codigo", "descricao", "qtd_vendida", "preco_medio")
    val CABECALHO_REGRAS = listOf("Quando o cliente pede", "Lançar", "Regra / observação", "Vem de")
    val CABECALHO_SINONIMOS = listOf("termo", "significa", "observacao")
    val CABECALHO_TERMOS = listOf("codigo", "termos_de_busca")
    val CABECALHO_TESTES = listOf("pedido", "codigo_esperado", "origem")

    private fun List<String>.col(i: Int) = getOrNull(i)?.trim() ?: ""

    private fun semCabecalho(linhas: List<List<String>>, primeira: String) =
        if (linhas.firstOrNull()?.firstOrNull()?.trim()?.equals(primeira, ignoreCase = true) == true) linhas.drop(1) else linhas

    fun lerCatalogo(texto: String): List<Produto> {
        var linhas = ler(texto)
        if (linhas.isNotEmpty() && !linhas[0][0].trim().all { it.isDigit() }) linhas = linhas.drop(1)
        val vistos = HashSet<String>()
        val produtos = mutableListOf<Produto>()
        for (l in linhas) {
            val codigo = l.col(0)
            if (l.size < 2 || codigo.isEmpty() || !vistos.add(codigo)) continue
            produtos.add(Produto(codigo, l.col(1), produtos.size + 1, paraNumero(l.getOrNull(2)), paraNumero(l.getOrNull(3))))
        }
        return produtos
    }

    fun escreverCatalogo(produtos: List<Produto>, completo: Boolean): ByteArray =
        if (completo) escrever(CABECALHO_CATALOGO_COMPLETO, produtos.map { listOf(it.codigo, it.descricao, it.qtdVendida, it.precoMedio) })
        else escrever(CABECALHO_CATALOGO, produtos.map { listOf(it.codigo, it.descricao) })

    fun lerRegras(texto: String) = semCabecalho(ler(texto), CABECALHO_REGRAS[0])
        .filter { it.col(0).isNotEmpty() }.map { Regra(it.col(0), it.col(1), it.col(2), it.col(3)) }

    fun escreverRegras(regras: List<Regra>) =
        escrever(CABECALHO_REGRAS, regras.map { listOf(it.quando, it.lancar, it.observacao, it.origem) })

    fun lerSinonimos(texto: String) = semCabecalho(ler(texto), CABECALHO_SINONIMOS[0])
        .filter { it.col(0).isNotEmpty() && it.col(1).isNotEmpty() }.map { Sinonimo(it.col(0), it.col(1), it.col(2)) }

    fun escreverSinonimos(lista: List<Sinonimo>) =
        escrever(CABECALHO_SINONIMOS, lista.map { listOf(it.termo, it.significa, it.observacao) })

    fun lerTermos(texto: String): Map<String, String> = semCabecalho(ler(texto), CABECALHO_TERMOS[0])
        .filter { it.col(0).isNotEmpty() && it.col(1).isNotEmpty() }.associate { it.col(0) to it.col(1) }

    fun escreverTermos(termos: Map<String, String>) =
        escrever(CABECALHO_TERMOS, termos.filterValues { it.isNotBlank() }.map { listOf(it.key, it.value) })

    fun lerTestes(texto: String) = semCabecalho(ler(texto), CABECALHO_TESTES[0])
        .filter { it.col(0).isNotEmpty() && it.col(1).isNotEmpty() }.map { TesteBusca(it.col(0), it.col(1), it.col(2)) }

    fun escreverTestes(testes: List<TesteBusca>) =
        escrever(CABECALHO_TESTES, testes.map { listOf(it.pedido, it.codigoEsperado, it.origem) })
}
