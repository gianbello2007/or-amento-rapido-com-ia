package br.com.orcamentorapido.core

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Motor de busca no catálogo, igual à versão em Python (orcamento_ia/busca.py).
 *
 * 1. Pedido e catálogo passam pela mesma normalização e pelos sinônimos.
 * 2. Palavra rara vale mais ("cabo" vale pouco, "pg21" vale muito).
 * 3. Erros de digitação e abreviações são tolerados.
 * 4. Medida, cor ou número de polos diferente penaliza.
 * 5. Em caso de empate, ganha o mais vendido.
 */

/** Unidades em que uma medida diferente significa produto diferente. */
private val UNIDADES_QUE_DIFERENCIAM = setOf(
    "a", "mm", "mm2", "v", "w", "uf", "ka", "cv", "awg", "pol", "kva", "kw", "na", "nf", "p",
)

/** Palavras que se excluem: se o cliente pediu uma, as outras do grupo atrapalham. */
val GRUPOS_EXCLUSIVOS: List<Set<String>> = listOf(
    setOf("unipolar", "bipolar", "tripolar", "tetrapolar"),
    setOf("preto", "branco", "azul", "verde", "vermelho", "amarelo", "cinza", "marrom", "laranja",
        "bege", "violeta", "roxo"),
    setOf("macho", "femea"),
    setOf("sobrepor", "embutir"),
    setOf("frio", "quente"),
    setOf("127v", "220v", "bivolt"),
)

private fun tokensBase(texto: String): List<String> =
    Texto.separarTokens(Texto.normalizar(texto)).map { Texto.singular(it) }

private fun <T> semRepetir(itens: List<T>): List<T> = LinkedHashSet(itens).toList()

/** Aplica os sinônimos: acrescenta a forma padrão das palavras. */
class Dicionario(sinonimos: List<Sinonimo> = emptyList()) {
    private val simples = LinkedHashMap<String, MutableList<String>>()
    private val frases = mutableListOf<Pair<List<String>, List<String>>>()

    init {
        for (s in sinonimos) {
            val chave = Texto.normalizar(s.termo).split(' ').filter { it.isNotEmpty() }
            val significa = tokensBase(s.significa)
            if (chave.isEmpty() || significa.isEmpty()) continue
            if (chave.size == 1) {
                simples.getOrPut(Texto.singular(chave[0])) { mutableListOf() }.addAll(significa)
            } else {
                frases.add(chave.map { Texto.singular(it) } to significa)
            }
        }
    }

    /** Cada palavra vira um termo com alternativas: "disj" -> ["disj", "disjuntor"]. */
    fun termos(tokens: List<String>): List<List<String>> {
        val resultado = mutableListOf<List<String>>()
        var i = 0
        while (i < tokens.size) {
            val frase = frases.firstOrNull { (f, _) -> i + f.size <= tokens.size && tokens.subList(i, i + f.size) == f }
            if (frase != null) {
                frase.second.forEach { resultado.add(listOf(it)) }
                i += frase.first.size
            } else {
                val t = tokens[i]
                resultado.add(semRepetir(listOf(t) + (simples[t] ?: emptyList())))
                i++
            }
        }
        return resultado
    }

    /** Todas as palavras e seus sinônimos numa lista só (usado no catálogo). */
    fun expandir(tokens: List<String>): List<String> = semRepetir(tokens + termos(tokens).flatten())
}

/** Texto -> palavras padronizadas, já com sinônimos. */
fun preparar(texto: String, dicionario: Dicionario? = null): List<String> {
    var tokens = tokensBase(texto)
    if (dicionario != null) tokens = dicionario.expandir(tokens)
    return tokens.filter { it !in Texto.PALAVRAS_VAZIAS }
}

/** Texto do pedido -> termos, cada um com suas alternativas. */
fun prepararTermos(texto: String, dicionario: Dicionario? = null): List<List<String>> {
    val tokens = tokensBase(texto).filter { it !in Texto.PALAVRAS_VAZIAS }
    val termos = dicionario?.termos(tokens) ?: tokens.map { listOf(it) }
    val vistos = HashSet<String>()
    return termos.filter { vistos.add(it[0]) }
}

private fun medidasPorUnidade(tokens: Collection<String>): Map<String, Set<String>> {
    val resultado = LinkedHashMap<String, MutableSet<String>>()
    for (t in tokens) {
        val (valor, unidade) = Texto.partesMedida(t) ?: continue
        if (unidade in UNIDADES_QUE_DIFERENCIAM) resultado.getOrPut(unidade) { linkedSetOf() }.add(valor)
    }
    return resultado
}

/** 0 a 1: quão perto a medida do produto está da pedida (15A x 16A ≈ 0.84). */
private fun proximidade(token: String, medidasProduto: Map<String, Set<String>>): Double {
    val (valor, unidade) = Texto.partesMedida(token) ?: return 0.0
    if (unidade !in UNIDADES_QUE_DIFERENCIAM) return 0.0
    val pedida = valor.toDouble()
    val valores = medidasProduto[unidade]?.map { it.toDouble() }?.filter { it > 0 } ?: return 0.0
    if (pedida <= 0 || valores.isEmpty()) return 0.0
    val distancia = valores.minOf { abs(ln(pedida / it)) }
    return max(0.0, 1 - distancia / ln(1.5))
}

/** 10 pontos se a medida é vizinha (15A x 16A), até 30 se é bem diferente. */
private fun penalidadeMedida(pedidas: Set<String>, doProduto: Set<String>): Double {
    val distancias = pedidas.flatMap { a -> doProduto.map { b -> a.toDouble() to b.toDouble() } }
        .filter { (a, b) -> a > 0 && b > 0 }.map { (a, b) -> abs(ln(a / b)) }
    if (distancias.isEmpty()) return 25.0
    return 10 + 20 * min(1.0, distancias.min() / ln(2.0))
}

/**
 * Semelhança de 0 a 100 entre duas palavras, como o fuzz.ratio do rapidfuzz
 * (2 × maior subsequência comum / soma dos tamanhos).
 */
fun semelhanca(a: String, b: String): Double {
    if (a.isEmpty() && b.isEmpty()) return 100.0
    val anterior = IntArray(b.length + 1)
    val atual = IntArray(b.length + 1)
    for (i in 1..a.length) {
        for (j in 1..b.length) {
            atual[j] = if (a[i - 1] == b[j - 1]) anterior[j - 1] + 1 else max(anterior[j], atual[j - 1])
        }
        atual.copyInto(anterior)
    }
    return 200.0 * anterior[b.length] / (a.length + b.length)
}

// --------------------------------------------------------------------------- //
// Códigos citados nas regras
// --------------------------------------------------------------------------- //
private fun reCodigo(digitos: String) = Regex("(?<![\\w.,\\-/])(\\d{$digitos})(?![\\w,\\-/+]|\\.\\d)")
private val RE_CODIGO_LANCAR = reCodigo("1,6")
private val RE_CODIGO_OBS = reCodigo("3,6")

/**
 * Códigos do catálogo citados na regra ("990 + 4330" -> [990, 4330]). Os da coluna
 * "Lançar" são os que a regra manda lançar; os da observação são só exemplos.
 */
fun codigosDaRegra(regra: Regra, validos: Set<String>, incluirObservacao: Boolean = true): List<String> {
    val achados = RE_CODIGO_LANCAR.findAll(regra.lancar).map { it.groupValues[1] }.toMutableList()
    val lancar = regra.lancar.lowercase()
    if ("código 0" in lancar || "codigo 0" in lancar) achados.add(0, "0")
    if (incluirObservacao) achados += RE_CODIGO_OBS.findAll(regra.observacao).map { it.groupValues[1] }
    return semRepetir(achados.filter { it in validos })
}

// --------------------------------------------------------------------------- //
// Índice
// --------------------------------------------------------------------------- //
data class Resultado(val produto: Produto, val pontos: Double, val motivos: List<String> = emptyList()) {
    val codigo get() = produto.codigo
    val descricao get() = produto.descricao
}

data class RegraEncontrada(
    val regra: Regra,
    val pontos: Double,
    val codigos: List<String>,              // o que a regra manda lançar
    val citados: List<String> = emptyList(), // exemplos da observação
)

private class RegraIndexada(val regra: Regra, val tokens: List<String>, val lancar: List<String>, val citados: List<String>)

/** Índice do catálogo e das regras. Crie um por base carregada (é rápido: ~0,1 s). */
class Indice(val base: Base) {
    val dicionario = Dicionario(base.sinonimos)
    private val produtos = base.produtos
    val docs: List<Set<String>>
    private val primeiras: List<Set<String>>
    private val medidas: List<Map<String, Set<String>>>
    private val invertido = LinkedHashMap<String, MutableList<Int>>()
    private val peso: Map<String, Double>
    private val vocabulario: List<String>
    private val logTotal: Double
    private val regras: List<RegraIndexada>

    init {
        val docsTmp = ArrayList<Set<String>>(produtos.size)
        val primeirasTmp = ArrayList<Set<String>>(produtos.size)
        val medidasTmp = ArrayList<Map<String, Set<String>>>(produtos.size)
        produtos.forEachIndexed { i, produto ->
            var tokens = preparar(produto.descricao, dicionario)
            val extra = base.termosExtra[produto.codigo].orEmpty()
            if (extra.isNotBlank()) tokens = semRepetir(tokens + preparar(extra, dicionario))
            val doc = LinkedHashSet(tokens)
            // medida "2.5mm" também responde por "2.5"
            for (t in tokens) {
                if (Texto.ehMedida(t)) Texto.partesMedida(t)?.let { doc.add(it.first) }
            }
            docsTmp.add(doc)
            primeirasTmp.add(tokens.take(2).toSet())
            medidasTmp.add(medidasPorUnidade(doc))
            for (t in doc) invertido.getOrPut(t) { mutableListOf() }.add(i)
        }
        docs = docsTmp
        primeiras = primeirasTmp
        medidas = medidasTmp
        val total = max(produtos.size, 1)
        peso = invertido.mapValues { (_, ids) -> ln(1.0 + total.toDouble() / (1 + ids.size)) }
        vocabulario = invertido.keys.filter { it.length >= 3 && !it[0].isDigit() }
        logTotal = ln(total + 1.0)

        val validos = base.porCodigo.keys
        regras = base.regras.map { regra ->
            val lancar = codigosDaRegra(regra, validos, incluirObservacao = false)
            val todos = codigosDaRegra(regra, validos)
            RegraIndexada(regra, preparar(regra.quando, dicionario), lancar, todos.filter { it !in lancar })
        }
    }

    /** Todos os códigos citados pelas regras (para validar escolhas da IA). */
    val codigosDasRegras: Set<String> get() = regras.flatMap { it.lancar + it.citados }.toSet()

    private fun pesoDe(token: String) = peso[token] ?: 1.0

    /** Formas aceitas para uma palavra do pedido, com o quanto valem (0-1). */
    private fun alternativas(token: String): List<Pair<String, Double>> {
        val alts = mutableListOf(token to 1.0)
        if (Texto.ehMedida(token)) Texto.partesMedida(token)?.let { alts.add(it.first to 0.95) } // "2.5mm" acha "2,50"
        if (token in invertido || Texto.ehNumero(token) || token.length < 3) return alts
        if (!token[0].isDigit()) {
            if (token.length >= 4) {
                // até 3 palavras parecidas (erro de digitação), nota mínima 82
                vocabulario.asSequence()
                    .filter { abs(it.length - token.length) <= token.length / 2 + 1 }
                    .map { it to semelhanca(token, it) }
                    .filter { it.second >= 82 && it.first != token }
                    .sortedByDescending { it.second }.take(3)
                    .forEach { (p, nota) -> alts.add(p to nota / 100 * 0.9) }
            }
            // abreviação: "flex" -> "flexivel"
            val prefixos = vocabulario.filter { it.startsWith(token) && it.length > token.length }
            if (prefixos.size in 1..6) prefixos.forEach { alts.add(it to 0.75) }
        }
        return alts
    }

    fun buscar(consulta: String, limite: Int = 10, minimo: Double = 15.0): List<Resultado> {
        val termosPedido = prepararTermos(consulta, dicionario)
        if (termosPedido.isEmpty()) return emptyList()
        val termos = termosPedido.map { termo ->
            val melhores = LinkedHashMap<String, Double>()
            termo.forEachIndexed { k, palavra ->
                // sinônimos valem igual à palavra; parecidas valem um pouco menos
                val alts = if (k == 0) alternativas(palavra) else listOf(palavra to 1.0)
                for ((a, f) in alts) melhores[a] = max(f, melhores[a] ?: 0.0)
            }
            termo[0] to melhores.toList()
        }
        val pesos = termos.mapIndexed { k, (_, alts) ->
            val conhecidas = alts.filter { (a, f) -> a in peso && f >= 1.0 }.map { pesoDe(it.first) }
            val p = conhecidas.minOrNull() ?: 1.0
            if (k == 0) p * 1.6 else p   // a primeira palavra costuma ser o tipo do produto
        }
        val total = pesos.sum().takeIf { it > 0 } ?: 1.0
        val todas = termos.flatMap { (_, alts) -> alts.filter { it.second >= 1.0 }.map { it.first } }.toSet()
        val medidasPedido = medidasPorUnidade(todas.sorted())
        val exclusivas = GRUPOS_EXCLUSIVOS.mapNotNull { g -> (g intersect todas).takeIf { it.isNotEmpty() }?.let { it to g } }
        val primeiroTermo = termos[0]

        val candidatos = HashSet<Int>()
        for ((_, alts) in termos) for ((a, _) in alts) invertido[a]?.let { candidatos.addAll(it) }

        val resultados = ArrayList<Resultado>()
        for (i in candidatos) {
            val doc = docs[i]
            var pontos = 0.0
            val motivos = mutableListOf<String>()
            termos.forEachIndexed { k, (t, alts) ->
                val melhor = alts.filter { it.first in doc }.maxOfOrNull { it.second } ?: 0.0
                if (melhor > 0) {
                    pontos += pesos[k] * melhor
                    if (melhor < 1) {
                        val achou = alts.first { it.first in doc && it.second == melhor }.first
                        motivos.add("'$t'≈'$achou'")
                    }
                } else {
                    pontos += pesos[k] * 0.5 * proximidade(t, medidas[i])
                }
            }
            var nota = 100 * pontos / total
            // medida diferente: penaliza (menos quando é a medida mais próxima)
            for ((unidade, valores) in medidasPedido) {
                val doProduto = medidas[i][unidade]
                if (!doProduto.isNullOrEmpty() && (valores intersect doProduto).isEmpty()) {
                    nota -= penalidadeMedida(valores, doProduto)
                    motivos.add("medida diferente (${doProduto.sorted().joinToString("/")}$unidade)")
                }
            }
            // pediu bipolar e o produto é unipolar, pediu azul e é preto...
            for ((pedidas, grupo) in exclusivas) {
                val outras = (doc intersect grupo) - pedidas
                if (outras.isNotEmpty() && (doc intersect pedidas).isEmpty()) {
                    nota -= 15
                    motivos.add("é ${outras.sorted().joinToString("/")}")
                }
            }
            if (primeiroTermo.first in primeiras[i] || primeiroTermo.second.any { (a, f) -> f >= 1.0 && a in primeiras[i] }) {
                nota += 4
            }
            // mais vendido ganha um pouco (no máximo 3 pontos)
            val posicao = produtos[i].posicao.takeIf { it > 0 } ?: produtos.size
            nota += 3 * (1 - ln(posicao.toDouble()) / logTotal)
            if (nota >= minimo) resultados.add(Resultado(produtos[i], arredondar(min(nota, 100.0)), motivos))
        }
        return resultados.sortedWith(compareBy({ -it.pontos }, { it.produto.posicao })).take(limite)
    }

    /** Regras cujo "Quando o cliente pede" se parece com o pedido. */
    fun buscarRegras(consulta: String, limite: Int = 3, minimo: Double = 55.0): List<RegraEncontrada> {
        val tokens = preparar(consulta, dicionario).toSet()
        if (tokens.isEmpty()) return emptyList()
        val medidasPedido = medidasPorUnidade(tokens)
        val achadas = mutableListOf<RegraEncontrada>()
        for (r in regras) {
            if (r.tokens.isEmpty()) continue
            val conjRegra = r.tokens.toSet()
            val comuns = tokens intersect conjRegra
            if (comuns.isEmpty()) continue
            val pComum = comuns.sumOf { pesoDe(it) }
            val cobrePedido = pComum / tokens.sumOf { pesoDe(it) }
            val cobreRegra = pComum / conjRegra.sumOf { pesoDe(it) }
            var nota = 100 * 2 * cobrePedido * cobreRegra / (cobrePedido + cobreRegra)
            val medidasRegra = medidasPorUnidade(r.tokens)
            for ((unidade, valores) in medidasPedido) {
                val daRegra = medidasRegra[unidade]
                if (!daRegra.isNullOrEmpty() && (valores intersect daRegra).isEmpty()) nota -= 40
            }
            if (nota >= minimo) achadas.add(RegraEncontrada(r.regra, arredondar(nota), r.lancar, r.citados))
        }
        return achadas.sortedByDescending { it.pontos }.take(limite)
    }
}

internal fun arredondar(valor: Double): Double = (valor * 10).roundToInt() / 10.0
