package br.com.orcamentorapido.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.max

/**
 * Ferramentas para deixar as buscas e as regras mais precisas com o tempo
 * (igual a orcamento_ia/manutencao.py):
 * catálogo a partir do relatório de vendas, conferência das regras, sugestão de
 * sinônimos, correções viram regras e testes, precisão da busca e termos com IA.
 */

// --------------------------------------------------------------------------- //
// Catálogo a partir do relatório de vendas
// --------------------------------------------------------------------------- //
class Tabela(val colunas: List<String>, val linhas: List<List<String>>) {
    fun valor(linha: List<String>, coluna: String?): String? {
        if (coluna == null) return null
        val i = colunas.indexOf(coluna)
        return if (i >= 0) linha.getOrNull(i) else null
    }
}

/** Lê o relatório (xlsx ou csv). O cabeçalho é a primeira linha com pelo menos 2 colunas preenchidas. */
fun lerRelatorio(bytes: ByteArray, nome: String): Tabela {
    val linhas = if (nome.lowercase().endsWith(".xlsx") || nome.lowercase().endsWith(".xlsm")) Xlsx.ler(bytes) else Csv.ler(bytes)
    val inicio = linhas.indexOfFirst { l -> l.count { it.isNotBlank() } >= 2 }
    if (inicio < 0) return Tabela(emptyList(), emptyList())
    val colunas = linhas[inicio].mapIndexed { i, c -> c.ifBlank { "Coluna ${i + 1}" } }
    return Tabela(colunas, linhas.drop(inicio + 1))
}

enum class CampoRelatorio(val rotulo: String, val apelidos: List<String>) {
    CODIGO("Código", listOf("codigo", "cod", "cod produto", "codigo produto", "produto", "item", "sku", "referencia")),
    DESCRICAO("Descrição", listOf("descricao", "descricao produto", "desc", "nome", "produto descricao", "nome produto")),
    QUANTIDADE("Quantidade", listOf("quantidade", "qtd", "qtde", "quant", "qtd vendida", "quantidade vendida", "vendido")),
    VALOR_TOTAL("Valor total", listOf("valor total", "total", "vlr total", "valor", "faturamento", "venda total", "total venda")),
    PRECO("Preço unitário", listOf("preco", "preco medio", "preco unitario", "vlr unit", "valor unitario", "unitario", "pr medio")),
}

private fun chaveColuna(nome: String) =
    Regex("\\s+").replace(Regex("[^a-z ]").replace(Texto.semAcento(nome).lowercase(), " "), " ").trim()

/** Adivinha qual coluna do relatório é código, descrição, quantidade etc. */
fun detectarColunas(colunas: List<String>): Map<CampoRelatorio, String?> {
    val resultado = LinkedHashMap<CampoRelatorio, String?>()
    val usadas = HashSet<String>()
    for (campo in CampoRelatorio.entries) {
        var escolhida: String? = null
        for (apelido in campo.apelidos) {        // nome exato primeiro
            escolhida = colunas.firstOrNull { it !in usadas && chaveColuna(it) == apelido }
            if (escolhida != null) break
        }
        if (escolhida == null) for (apelido in campo.apelidos) {   // depois, nome que contém o apelido
            escolhida = colunas.firstOrNull { it !in usadas && apelido in chaveColuna(it) }
            if (escolhida != null) break
        }
        resultado[campo] = escolhida
        escolhida?.let { usadas.add(it) }
    }
    return resultado
}

/** Agrupa por código, soma as quantidades e ordena do mais vendido. */
fun catalogoDoRelatorio(tabela: Tabela, colunas: Map<CampoRelatorio, String?>): List<Produto> {
    val colCod = colunas[CampoRelatorio.CODIGO]
    val colDesc = colunas[CampoRelatorio.DESCRICAO]
    require(colCod != null && colDesc != null) { "Escolha as colunas de código e de descrição." }
    val colQtd = colunas[CampoRelatorio.QUANTIDADE]
    val colTotal = colunas[CampoRelatorio.VALOR_TOTAL]
    val colPreco = colunas[CampoRelatorio.PRECO]

    class Grupo(val descricao: String) { var qtd = 0.0; var total = 0.0; val precos = mutableListOf<Double>() }
    val grupos = LinkedHashMap<String, Grupo>()
    for (linha in tabela.linhas) {
        val codigo = tabela.valor(linha, colCod)?.trim()?.removeSuffix(".0") ?: ""
        val descricao = tabela.valor(linha, colDesc)?.trim() ?: ""
        if (codigo.isEmpty() || descricao.isEmpty() || codigo.lowercase() == "nan") continue
        val g = grupos.getOrPut(codigo) { Grupo(descricao) }
        val qtd = Csv.paraNumero(tabela.valor(linha, colQtd))
        g.qtd += qtd ?: if (colQtd != null) 0.0 else 1.0
        Csv.paraNumero(tabela.valor(linha, colTotal))?.let { g.total += it }
        Csv.paraNumero(tabela.valor(linha, colPreco))?.let { g.precos.add(it) }
    }
    val produtos = grupos.map { (codigo, g) ->
        val preco = when {
            g.total != 0.0 && g.qtd != 0.0 -> g.total / g.qtd
            g.precos.isNotEmpty() -> g.precos.average()
            else -> null
        }
        Produto(codigo, g.descricao, 0, Math.round(g.qtd * 1000) / 1000.0, preco?.let { Math.round(it * 100) / 100.0 })
    }.sortedWith(compareBy({ -(it.qtdVendida ?: 0.0) }, { it.descricao }))
    produtos.forEachIndexed { i, p -> p.posicao = i + 1 }
    return produtos
}

data class DiferencaCatalogo(
    val novos: List<Produto>,
    val removidos: List<Produto>,
    val descricaoMudou: List<Pair<Produto, Produto>>,
    val regrasSemProduto: List<Pair<Regra, String>>,
)

fun compararCatalogos(antigo: List<Produto>, novo: List<Produto>, regras: List<Regra> = emptyList()): DiferencaCatalogo {
    val a = antigo.associateBy { it.codigo }
    val n = novo.associateBy { it.codigo }
    val semProduto = regras.flatMap { r -> codigosDaRegra(r, a.keys).filter { it !in n && it != "0" }.map { r to it } }
    return DiferencaCatalogo(
        novos = novo.filter { it.codigo !in a },
        removidos = antigo.filter { it.codigo !in n },
        descricaoMudou = novo.filter { it.codigo in a && a[it.codigo]!!.descricao != it.descricao }.map { a[it.codigo]!! to it },
        regrasSemProduto = semProduto,
    )
}

/** Junta o catálogo novo com os produtos que não venderam no período (no fim). */
fun juntarCatalogo(novo: List<Produto>, antigo: List<Produto>, manterAntigos: Boolean): List<Produto> {
    if (!manterAntigos) return novo
    val codigos = novo.map { it.codigo }.toSet()
    val resto = antigo.filter { it.codigo !in codigos }.map { it.copy(qtdVendida = 0.0) }
    return (novo + resto).mapIndexed { i, p -> p.copy(posicao = i + 1) }
}

// --------------------------------------------------------------------------- //
// Regras
// --------------------------------------------------------------------------- //
data class RegraValidada(val regra: Regra, val codigos: List<String>, val produtos: List<String>, val situacao: String) {
    val ok: Boolean get() = situacao.startsWith("OK")
}

private val RE_CITADO = Regex("(?<![\\w.,\\-/])(\\d{2,6})(?![\\w,\\-/+]|\\.\\d)")

fun validarRegras(base: Base): List<RegraValidada> {
    val todos = base.porCodigo.keys
    return base.regras.map { regra ->
        val codigos = codigosDaRegra(regra, todos)
        val inexistentes = RE_CITADO.findAll(regra.lancar).map { it.groupValues[1] }.filter { it !in todos }.toList()
        val situacao = when {
            regra.pendente -> "Pendente: decidir"
            inexistentes.isNotEmpty() -> "Código não existe: " + inexistentes.joinToString(", ")
            codigos.isNotEmpty() -> "OK"
            else -> "OK (regra geral, sem código)"
        }
        RegraValidada(regra, codigos, codigos.mapNotNull { base.porCodigo[it]?.descricao }, situacao)
    }
}

private fun hojeCurto() = LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM"))

fun regraDeCorrecao(c: Correcao, base: Base? = null): Regra {
    val descricao = base?.produto(c.codigoFinal)?.descricao ?: c.descricaoFinal
    val data = c.data.take(10)
    val dia = if (data.length >= 10) "${data.substring(8, 10)}/${data.substring(5, 7)}" else hojeCurto()
    var obs = descricao
    if (c.codigoProposto.isNotEmpty()) obs += ". A IA tinha sugerido ${c.codigoProposto}."
    return Regra(c.pedido, c.codigoFinal, obs, "Correção ($dia)")
}

/** Junta regras novas, sem repetir as que já existem (mesmo pedido e mesmo lançar). */
fun adicionarRegras(existentes: List<Regra>, novas: List<Regra>): Pair<List<Regra>, Int> {
    val chaves = existentes.map { Texto.normalizar(it.quando) to Texto.normalizar(it.lancar) }.toMutableSet()
    val resultado = existentes.toMutableList()
    var adicionadas = 0
    for (r in novas) {
        if (r.quando.isNotBlank() && chaves.add(Texto.normalizar(r.quando) to Texto.normalizar(r.lancar))) {
            resultado.add(r); adicionadas++
        }
    }
    return resultado to adicionadas
}

// --------------------------------------------------------------------------- //
// Sinônimos
// --------------------------------------------------------------------------- //
data class SugestaoSinonimo(val termo: String, val significa: String, val vezes: Int, val exemplos: String)

/** Abreviações do catálogo (escritas com ponto, como "RESIST.") que ainda não têm sinônimo. */
fun sugerirSinonimos(base: Base, minimo: Int = 2): List<SugestaoSinonimo> {
    val conhecidos = base.sinonimos.map { Texto.normalizar(it.termo).trim('.') }.toSet()
    val contagem = HashMap<String, Int>()
    val comPonto = HashMap<String, Int>()
    val exemplos = HashMap<String, MutableList<String>>()
    val reAbreviado = Regex("(?<![a-z0-9])([a-z]{2,7})\\.")
    val rePalavra = Regex("[a-z]+")
    for (p in base.produtos) {
        val bruto = Texto.semAcento(p.descricao).lowercase()
        reAbreviado.findAll(bruto).map { it.groupValues[1] }.toSet().forEach { comPonto.merge(it, 1, Int::plus) }
        rePalavra.findAll(bruto).map { it.value }.toSet().forEach { t ->
            contagem.merge(t, 1, Int::plus)
            val ex = exemplos.getOrPut(t) { mutableListOf() }
            if (ex.size < 3) ex.add(p.descricao)
        }
    }
    return contagem.mapNotNull { (token, vezes) ->
        if (token in conhecidos || token.length !in 2..7) return@mapNotNull null
        if ((comPonto[token] ?: 0) < max(1.0, 0.25 * vezes) || vezes < minimo) return@mapNotNull null
        val completo = contagem.filter { (t, _) -> t.startsWith(token) && t.length >= token.length + 3 }
            .maxByOrNull { it.value }?.key ?: ""
        SugestaoSinonimo(token, completo, vezes, exemplos[token].orEmpty().joinToString(" | "))
    }.sortedByDescending { it.vezes }
}

// --------------------------------------------------------------------------- //
// Histórico, correções e testes da busca
// --------------------------------------------------------------------------- //
data class Correcao(
    val pedido: String,
    val codigoProposto: String,
    val codigoFinal: String,
    val descricaoFinal: String,
    val data: String,
    val orcamentoId: String = "",
)

/** Itens em que o vendedor lançou um código diferente do proposto. */
fun correcoes(orcamentos: List<Orcamento>): List<Correcao> = orcamentos.flatMap { o ->
    o.itens.filter { it.codigo.isNotEmpty() && it.corrigido }.map {
        Correcao(it.pedido.removeSuffix(" (complemento)"), it.codigoProposto, it.codigo, it.descricao, o.criadoEm, o.id)
    }
}

/** Itens confirmados (o vendedor salvou sem trocar o código). */
fun acertos(orcamentos: List<Orcamento>): List<ItemOrcamento> =
    orcamentos.flatMap { o -> o.itens.filter { it.codigo.isNotEmpty() && !it.corrigido } }

fun testesDoHistorico(correcoes: List<Correcao>, acertos: List<ItemOrcamento>, existentes: List<TesteBusca>): List<TesteBusca> {
    val vistos = existentes.map { Texto.normalizar(it.pedido) }.toMutableSet()
    val novos = mutableListOf<TesteBusca>()
    for (c in correcoes) if (vistos.add(Texto.normalizar(c.pedido))) novos.add(TesteBusca(c.pedido, c.codigoFinal, "Correção ${c.data.take(10)}"))
    for (a in acertos) {
        if (a.codigo != "0" && !a.pedido.endsWith("(complemento)") && vistos.add(Texto.normalizar(a.pedido))) {
            novos.add(TesteBusca(a.pedido, a.codigo, "Confirmado no orçamento"))
        }
    }
    return novos
}

data class ResultadoTeste(val teste: TesteBusca, val posicao: Int?, val primeiroCodigo: String, val primeiraDescricao: String)

class Avaliacao(val resultados: List<ResultadoTeste>) {
    val total get() = resultados.size
    fun acertosAte(n: Int) = resultados.count { it.posicao != null && it.posicao <= n }
    fun percentual(n: Int): Double = if (total == 0) 0.0 else arredondar(100.0 * acertosAte(n) / total)
    val falhas get() = resultados.filter { it.posicao != 1 }
}

fun avaliarBusca(indice: Indice, testes: List<TesteBusca>): Avaliacao = Avaliacao(testes.map { teste ->
    val regras = indice.buscarRegras(teste.pedido)
    if (regras.isNotEmpty() && regras[0].pontos >= 75 && teste.codigoEsperado in regras[0].codigos) {
        ResultadoTeste(teste, 1, teste.codigoEsperado, "(pela regra) " + (indice.base.produto(teste.codigoEsperado)?.descricao ?: ""))
    } else {
        val achados = indice.buscar(teste.pedido, 10)
        val posicao = achados.indexOfFirst { it.codigo == teste.codigoEsperado }.takeIf { it >= 0 }?.plus(1)
        ResultadoTeste(teste, posicao, achados.firstOrNull()?.codigo ?: "", achados.firstOrNull()?.descricao ?: "")
    }
})

// --------------------------------------------------------------------------- //
// IA: termos de busca e regras a partir das correções
// --------------------------------------------------------------------------- //
private val SISTEMA_TERMOS = """
    Você conhece bem materiais elétricos no Brasil e o jeito que eletricistas e clientes pedem os produtos no balcão e no WhatsApp.

    Para cada produto do catálogo de uma loja, escreva os termos de busca: outras formas que um cliente usaria para pedir aquele produto (nomes populares, apelidos, abreviações, a medida escrita de outro jeito, o tipo do produto por extenso quando a descrição só tem o modelo).

    Regras:
    - Só termos que identificam ESTE produto. Não repita palavras que já estão na descrição.
    - No máximo 8 termos curtos por produto, separados por vírgula, em minúsculas.
    - Se não souber o que é o produto, devolva termos vazios. Nunca invente especificação.
""".trimIndent()

private val ESQUEMA_TERMOS = Esquema.obj("produtos" to Esquema.lista(Esquema.obj("codigo" to Esquema.str(), "termos" to Esquema.str())))

/** Pede à IA termos de busca para os produtos, em lotes. [progresso] recebe (feitos, total). */
fun gerarTermosIa(produtos: List<Produto>, ia: ClienteIa, lote: Int = 80, progresso: (Int, Int) -> Unit = { _, _ -> }): Map<String, String> {
    val termos = LinkedHashMap<String, String>()
    val validos = produtos.map { it.codigo }.toSet()
    for (inicio in produtos.indices step lote) {
        progresso(inicio, produtos.size)
        val parte = produtos.subList(inicio, minOf(inicio + lote, produtos.size))
        val lista = parte.joinToString("\n") { "${it.codigo} | ${it.descricao}" }
        val dados = ia.pedirJson(SISTEMA_TERMOS, listOf(Parte.Texto("Produtos (código | descrição):\n$lista")), ESQUEMA_TERMOS, "low")
        for (item in dados.objetos("produtos")) {
            val codigo = item.texto("codigo")
            val texto = Regex("\\s+").replace(item.texto("termos"), " ").trim(' ', ',')
            if (codigo in validos && texto.isNotEmpty()) termos[codigo] = texto.lowercase()
        }
    }
    progresso(produtos.size, produtos.size)
    return termos
}

private val SISTEMA_APRENDER = """
    Você ajuda a manter as regras de uma loja de materiais elétricos que monta orçamentos com IA. Recebe as correções que o vendedor fez nos orçamentos (o que o cliente pediu, o código que a IA sugeriu e o código que o vendedor lançou) e as regras atuais.

    Proponha:
    - regras novas no formato da planilha (Quando o cliente pede | Lançar | Regra / observação). Generalize quando várias correções mostram o mesmo padrão (ex.: "disjuntor sem polos -> bipolar"). Em "lancar" use o código do catálogo ou a instrução curta.
    - sinônimos novos (termo -> palavra padrão do catálogo) quando o erro veio de uma palavra que o cliente usa e o catálogo escreve diferente.

    Não repita regras que já existem. Não invente códigos: use só os que aparecem nas correções.
""".trimIndent()

private val ESQUEMA_APRENDER = Esquema.obj(
    "regras" to Esquema.lista(Esquema.obj("quando" to Esquema.str(), "lancar" to Esquema.str(), "observacao" to Esquema.str())),
    "sinonimos" to Esquema.lista(Esquema.obj("termo" to Esquema.str(), "significa" to Esquema.str(), "observacao" to Esquema.str())),
)

fun aprenderComIa(correcoes: List<Correcao>, base: Base, ia: ClienteIa): Pair<List<Regra>, List<Sinonimo>> {
    val linhas = correcoes.joinToString("\n") { c ->
        "- Pedido: ${c.pedido} | IA: ${c.codigoProposto} ${base.produto(c.codigoProposto)?.descricao ?: ""} | " +
            "Vendedor: ${c.codigoFinal} ${base.produto(c.codigoFinal)?.descricao ?: c.descricaoFinal}"
    }
    val regras = base.regras.joinToString("\n") { "${it.quando} | ${it.lancar} | ${it.observacao}" }
    val dados = ia.pedirJson(SISTEMA_APRENDER, listOf(Parte.Texto("REGRAS ATUAIS\n$regras\n\nCORREÇÕES\n$linhas")), ESQUEMA_APRENDER, null)
    val origem = "IA + correções (${hojeCurto()})"
    val novas = dados.objetos("regras").filter { it.texto("quando").isNotEmpty() }
        .map { Regra(it.texto("quando"), it.texto("lancar"), it.texto("observacao"), origem) }
    val sinonimos = dados.objetos("sinonimos").filter { it.texto("termo").isNotEmpty() && it.texto("significa").isNotEmpty() }
        .map { Sinonimo(it.texto("termo"), it.texto("significa"), it.texto("observacao")) }
    return novas to sinonimos
}

// --------------------------------------------------------------------------- //
// Excel do orçamento
// --------------------------------------------------------------------------- //
fun excelOrcamento(orcamento: Orcamento): ByteArray {
    val comPreco = orcamento.itens.any { it.precoMedio != null }
    val cores = mapOf(Confianca.ALTA to Xlsx.Estilo.VERDE, Confianca.MEDIA to Xlsx.Estilo.AMARELO,
        Confianca.CONFERIR to Xlsx.Estilo.LARANJA, Confianca.NAO_ACHEI to Xlsx.Estilo.VERMELHO)
    val cab = listOf("Pedido do cliente", "Qtd", "Un", "Código", "Descrição no sistema", "Confiança", "O que conferir") +
        (if (comPreco) listOf("Preço médio", "Total estimado") else emptyList())
    val linhas = orcamento.itens.map { i ->
        listOf(
            Xlsx.Celula(i.pedido), Xlsx.Celula(i.quantidade), Xlsx.Celula(i.unidade),
            Xlsx.Celula(i.codigo.toLongOrNull() ?: i.codigo), Xlsx.Celula(i.descricao),
            Xlsx.Celula(i.confianca, cores[i.confianca] ?: Xlsx.Estilo.NORMAL), Xlsx.Celula(i.conferir, Xlsx.Estilo.QUEBRA),
        ) + (if (comPreco) listOf(Xlsx.Celula(i.precoMedio, Xlsx.Estilo.REAIS), Xlsx.Celula(i.total, Xlsx.Estilo.REAIS)) else emptyList())
    } + (orcamento.total?.takeIf { comPreco }?.let {
        listOf(List(7) { Xlsx.Celula(null) } + listOf(Xlsx.Celula("Total", Xlsx.Estilo.NEGRITO), Xlsx.Celula(it, Xlsx.Estilo.REAIS)))
    } ?: emptyList())
    val digitar = orcamento.itens.filter { it.codigo.isNotEmpty() }
        .map { listOf(Xlsx.Celula(it.codigo.toLongOrNull() ?: it.codigo), Xlsx.Celula(it.quantidade)) }
    val extra = orcamento.perguntas.map { listOf(Xlsx.Celula("Pergunta ao cliente"), Xlsx.Celula(it)) } +
        orcamento.sugestoes.map { listOf(Xlsx.Celula("Sugestão"), Xlsx.Celula(it)) } +
        orcamento.avisos.map { listOf(Xlsx.Celula("Aviso"), Xlsx.Celula(it)) }
    return Xlsx.escrever(listOf(
        Xlsx.Aba("Orçamento", cab, listOf(38, 8, 6, 9, 48, 11, 60) + if (comPreco) listOf(13, 15) else emptyList(), linhas),
        Xlsx.Aba("Para digitar", listOf("Código", "Quantidade"), listOf(10, 12), digitar),
        Xlsx.Aba("Perguntas e sugestões", listOf("Tipo", "Texto"), listOf(18, 100), extra),
    ))
}
