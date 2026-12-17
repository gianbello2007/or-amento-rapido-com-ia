package br.com.orcamentorapido.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Montagem do orçamento, igual à versão em Python (orcamento_ia/montagem.py):
 * 1. ler o pedido (IA, ou leitor simples linha a linha);
 * 2. buscar candidatos e regras parecidas;
 * 3. escolher (IA, ou o melhor da busca);
 * 4. conferir: código que não existe nunca chega ao orçamento.
 */
object Confianca {
    const val ALTA = "Alta"
    const val MEDIA = "Média"
    const val CONFERIR = "Conferir"
    const val NAO_ACHEI = "Não achei"
    val TODAS = listOf(ALTA, MEDIA, CONFERIR, NAO_ACHEI)
}

const val QTD_NAO_INFORMADA = "Quantidade não informada"
const val CANDIDATOS_POR_ITEM = 8

data class ItemPedido(
    val pedido: String,
    val quantidade: Double = 1.0,
    val unidade: String = "",
    val buscas: List<String> = listOf(pedido),
    val observacao: String = "",
)

@Serializable
data class ItemOrcamento(
    val pedido: String,
    val quantidade: Double,
    val unidade: String,
    val codigo: String,
    val descricao: String,
    val confianca: String,
    val conferir: String = "",
    val precoMedio: Double? = null,
    val candidatos: List<String> = emptyList(),   // códigos que a busca achou
    val codigoProposto: String = codigo,          // o que a IA/busca sugeriu (para aprender)
) {
    val total: Double? get() = precoMedio?.let { Math.round(it * quantidade * 100) / 100.0 }
    val corrigido: Boolean get() = codigo != codigoProposto
}

@Serializable
data class Orcamento(
    val id: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss")),
    val itens: List<ItemOrcamento>,
    val perguntas: List<String> = emptyList(),
    val sugestoes: List<String> = emptyList(),
    val avisos: List<String> = emptyList(),
    val usouIa: Boolean = false,
    val textoPedido: String = "",
    val anexos: List<String> = emptyList(),
    val cliente: String = "",
    val criadoEm: String = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME).take(19),
) {
    /** Lista "código;quantidade", um item por linha, para lançar no sistema. */
    fun paraDigitar(): String = itens.filter { it.codigo.isNotEmpty() }
        .joinToString("\n") { "${it.codigo};${formatarQuantidade(it.quantidade)}" }

    val total: Double? get() = itens.mapNotNull { it.total }.takeIf { it.isNotEmpty() }?.sum()?.let { Math.round(it * 100) / 100.0 }

    /** Resumo em texto, para compartilhar. */
    fun comoTexto(): String = buildString {
        appendLine("Pedido do cliente | Qtd | Un | Código | Descrição | Confiança | O que conferir")
        itens.forEach {
            appendLine(listOf(it.pedido, formatarQuantidade(it.quantidade), it.unidade, it.codigo, it.descricao,
                it.confianca, it.conferir).joinToString(" | "))
        }
        if (perguntas.isNotEmpty()) { appendLine(); appendLine("Perguntas ao cliente:"); perguntas.forEach { appendLine("- $it") } }
        if (sugestoes.isNotEmpty()) { appendLine(); appendLine("Sugestões (não lançadas):"); sugestoes.forEach { appendLine("- $it") } }
        appendLine(); appendLine("Para digitar (código;quantidade):"); append(paraDigitar())
    }
}

fun formatarQuantidade(qtd: Double): String =
    if (qtd == Math.floor(qtd) && !qtd.isInfinite()) qtd.toLong().toString()
    else String.format(Locale.US, "%.3f", qtd).trimEnd('0').trimEnd('.').replace('.', ',')

fun formatarReais(valor: Double): String {
    val s = String.format(Locale.US, "%,.2f", valor)
    return "R$ " + s.replace(",", "X").replace(".", ",").replace("X", ".")
}

// --------------------------------------------------------------------------- //
// 1. Ler o pedido sem IA (texto)
// --------------------------------------------------------------------------- //
object LeitorTexto {
    private val UNIDADES = linkedMapOf(
        "m" to "m", "mt" to "m", "mts" to "m", "metro" to "m", "metros" to "m",
        "pc" to "pç", "pç" to "pç", "pcs" to "pç", "pçs" to "pç", "peca" to "pç", "pecas" to "pç",
        "peça" to "pç", "peças" to "pç", "un" to "un", "und" to "un", "unid" to "un", "unidade" to "un",
        "unidades" to "un", "rolo" to "rolo", "rolos" to "rolo", "rl" to "rolo", "pct" to "pct",
        "pacote" to "pct", "pacotes" to "pct", "cx" to "cx", "caixa" to "cx", "caixas" to "cx",
        "kit" to "kit", "jg" to "jogo", "jogo" to "jogo", "par" to "par", "pares" to "par",
    )
    private val SO_COM_DE = setOf("cx", "caixa", "caixas", "kit", "jogo", "jg", "par", "pares")
    val UNIDADES_DUVIDOSAS = setOf("cx", "rolo", "pct", "kit", "jogo", "par")
    private val RE_UN = UNIDADES.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    private const val NUM = "\\d+(?:[.,]\\d+)?"
    private val OPC = setOf(RegexOption.IGNORE_CASE)

    private val RE_INICIO = Regex(
        "^($NUM)\\s*(?:($RE_UN)(?![a-zà-ú0-9])\\.?|[x×](?=\\s)|(?=\\s))\\s*((?:de|do|da|dos|das)\\s+)?(.+)$", OPC)
    private val RE_FIM = Regex(
        "^(.+?)\\s*(?:[-–:=;,]\\s*(?:qtd\\.?|quant\\.?|quantidade)?\\s*|\\s+(?:qtd\\.?|quant\\.?|quantidade)\\s*:?\\s*|\\s+[x×]\\s*|\\s+(?=\\d+\\s*(?:$RE_UN)\\.?\\s*$))" +
            "($NUM)\\s*($RE_UN)?\\.?\\s*$", OPC)
    private val RE_FIM_X = Regex("^(.+?)\\s+($NUM)\\s*[x×]$", OPC)
    private val RE_PARENTESES = Regex("^(.+?)\\s*\\(\\s*($NUM)\\s*($RE_UN)?\\s*\\)\\s*$", OPC)
    private val RE_IGNORAR = Regex(
        "^(bom dia|boa tarde|boa noite|ola|oi|obrigad\\w*|att|atenciosamente|segue|favor|por favor|" +
            "orcamento|pedido|lista|cliente|aguardo|grat[oa]|abraco|valeu)\\b", OPC)
    private val RE_LETRA = Regex("[A-Za-zÀ-ú]")

    private fun numero(t: String) = t.replace(",", ".").toDouble()

    /** Um item por linha (ou separado por ";"). */
    fun extrair(texto: String): List<ItemPedido> {
        val itens = mutableListOf<ItemPedido>()
        for (bruta in texto.split(Regex("[\\r\\n;]+"))) {
            val linha = Regex("^\\s*(?:[-*•·>]+|\\d+\\s*[)]|\\d+\\s*\\.\\s+(?=\\D))\\s*").replace(bruta, "")
                .trim().trim(' ', '.')
            if (linha.isEmpty() || !RE_LETRA.containsMatchIn(linha)) continue
            if (RE_IGNORAR.containsMatchIn(Texto.semAcento(linha)) && !linha.any { it.isDigit() }) continue
            itens.add(lerLinha(linha))
        }
        return itens
    }

    private fun lerLinha(linha: String): ItemPedido {
        var m = RE_INICIO.find(linha)
        if (m != null) {
            val unidade = m.groups[2]
            if (unidade != null && unidade.value.lowercase() in SO_COM_DE && m.groups[3] == null) {
                // "2 caixa 4x2": "caixa" é o produto, não a unidade
                val descricao = linha.substring(unidade.range.first).trim()
                return ItemPedido(descricao, numero(m.groupValues[1]), "", listOf(descricao))
            }
            if (Regex("^(mm|a|v|w)\\b", OPC).containsMatchIn(m.groupValues[4])) m = null
        }
        var descricao: String? = null
        var qtd: String? = null
        var un = ""
        if (m != null) {
            descricao = m.groupValues[4]; qtd = m.groupValues[1]; un = m.groupValues[2]
        } else {
            for (padrao in listOf(RE_PARENTESES, RE_FIM_X, RE_FIM)) {
                val f = padrao.find(linha) ?: continue
                descricao = f.groupValues[1]; qtd = f.groupValues[2]; un = if (f.groups.size > 3) f.groups[3]?.value ?: "" else ""
                break
            }
        }
        if (descricao != null && qtd != null) {
            val d = descricao.trim(' ', '-', '–', ':', ',', '.')
            if (d.isNotEmpty() && RE_LETRA.containsMatchIn(d)) {
                return ItemPedido(d, numero(qtd), UNIDADES[un.lowercase()] ?: "", listOf(d))
            }
        }
        return ItemPedido(linha, 1.0, "", listOf(linha), QTD_NAO_INFORMADA)
    }
}

// --------------------------------------------------------------------------- //
// Esquemas JSON (structured outputs)
// --------------------------------------------------------------------------- //
internal object Esquema {
    fun str() = JsonObject(mapOf("type" to JsonPrimitive("string")))
    fun num() = JsonObject(mapOf("type" to JsonPrimitive("number")))
    fun int() = JsonObject(mapOf("type" to JsonPrimitive("integer")))
    fun enum(valores: List<String>) = JsonObject(mapOf("type" to JsonPrimitive("string"),
        "enum" to JsonArray(valores.map { JsonPrimitive(it) })))
    fun lista(itens: JsonObject) = JsonObject(mapOf("type" to JsonPrimitive("array"), "items" to itens))
    fun obj(vararg campos: Pair<String, JsonObject>) = JsonObject(mapOf(
        "type" to JsonPrimitive("object"),
        "properties" to JsonObject(campos.toMap()),
        "required" to JsonArray(campos.map { JsonPrimitive(it.first) }),
        "additionalProperties" to JsonPrimitive(false),
    ))
}

internal fun JsonObject.texto(campo: String): String = (this[campo] as? JsonPrimitive)?.contentOrNull?.trim() ?: ""
internal fun JsonObject.numero(campo: String): Double? = (this[campo] as? JsonPrimitive)?.doubleOrNull
internal fun JsonObject.objetos(campo: String): List<JsonObject> =
    (this[campo] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
internal fun JsonObject.textos(campo: String): List<String> =
    (this[campo] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

// --------------------------------------------------------------------------- //
// 1. Ler o pedido com IA
// --------------------------------------------------------------------------- //
object Prompts {
    val SISTEMA_LEITURA = """
        Você trabalha numa loja de materiais elétricos e lê pedidos de orçamento de clientes: texto colado do WhatsApp ou e-mail, foto de lista escrita à mão, print, PDF ou planilha.

        Sua tarefa é só LER o pedido e separar os itens. Não escolha códigos.

        Para cada item:
        - pedido: o item como o cliente escreveu (corrija só a ortografia óbvia).
        - quantidade: número. Se o cliente não disse, use 1 e explique em "observacao".
        - unidade: m, pç, un, rolo, pct, cx... ou "" se não disse.
        - buscas: de 1 a 3 frases curtas para procurar no catálogo da loja, com o tipo do produto primeiro e as especificações depois (ex.: "disjuntor bipolar 20A", "cabo flexivel 2,5mm azul"). Use os nomes que o catálogo usa (cabo, disjuntor, tomada, interruptor, terminal, borne...). Se o cliente informou modelo ou código do fabricante (ex.: LAY5-EC31), use numa das buscas.
        - observacao: dúvidas de leitura (letra ilegível, medida que não ficou clara) ou "".

        Regras:
        - Um item por linha. "Cabo 2,5 preto e azul, 100 m de cada" são dois itens.
        - Não invente itens nem quantidades. Se não der para ler, escreva o que conseguiu e explique em observacao.
        - Ignore saudações, nome do cliente, endereço e preços.
    """.trimIndent()

    val SISTEMA_ESCOLHA = """
        Você monta orçamentos de uma loja de materiais elétricos. Recebe os itens do pedido do cliente e, para cada item, os produtos candidatos achados no catálogo da loja (do mais parecido para o menos parecido; "posição" 1 = produto mais vendido da loja) e as regras da loja. Escolha o código de cada item.

        CONFIANÇA
        - Alta: o item e a especificação batem com o catálogo ou com uma regra.
        - Média: escolhi por uma regra padrão ou pelo item mais vendido.
        - Conferir: falta informação, a medida não existe ou a unidade (peça ou pacote) não está clara.
        - Não achei: não existe nada parecido entre os candidatos.

        REGRAS GERAIS
        1. Nunca invente código. Use só códigos que aparecem nos candidatos ou nas regras. Se nenhum servir, devolva codigo "" e confiança "Não achei".
        2. As regras da loja valem mais que o catálogo.
        3. Entre itens parecidos, prefira o mais vendido (menor posição) e diga qual foi a alternativa em "conferir".
        4. Itens pequenos vendidos por pacote (como terminal ilhós): siga as regras; se a descrição falar em PCT ou o preço médio for alto para uma peça, converta as peças do cliente em pacotes (arredondando para cima) e marque "Conferir".
        5. Quando a medida pedida não existir (ex.: disjuntor 15A), escolha a mais próxima e marque "Conferir".
        6. Itens sem código vão com código "0" e a descrição escrita (veja as regras).
        7. Um item do pedido pode virar mais de uma linha quando a regra manda (ex.: botão + bloco de contato). Use o mesmo "indice" do item nas duas linhas.
        8. Não acrescente itens que o cliente não pediu. Se achar que falta algo, coloque em "sugestoes".
        9. Em "perguntas", liste o que precisa ser perguntado ao cliente.
        10. "conferir" deve ser curto e prático (o que o vendedor precisa olhar), ou "" se não há nada.
    """.trimIndent()

    val ESQUEMA_LEITURA = Esquema.obj(
        "itens" to Esquema.lista(Esquema.obj(
            "pedido" to Esquema.str(), "quantidade" to Esquema.num(), "unidade" to Esquema.str(),
            "buscas" to Esquema.lista(Esquema.str()), "observacao" to Esquema.str(),
        )),
        "observacoes_gerais" to Esquema.str(),
    )

    val ESQUEMA_ESCOLHA = Esquema.obj(
        "itens" to Esquema.lista(Esquema.obj(
            "indice" to Esquema.int(), "codigo" to Esquema.str(), "quantidade" to Esquema.num(),
            "unidade" to Esquema.str(), "confianca" to Esquema.enum(Confianca.TODAS), "conferir" to Esquema.str(),
        )),
        "perguntas" to Esquema.lista(Esquema.str()),
        "sugestoes" to Esquema.lista(Esquema.str()),
    )
}

fun extrairItensIa(texto: String, anexos: List<Parte>, ia: ClienteIa): Pair<List<ItemPedido>, String> {
    val conteudo = anexos.toMutableList()
    if (texto.isNotBlank()) conteudo.add(Parte.Texto("Pedido do cliente:\n${texto.trim()}"))
    conteudo.add(Parte.Texto("Separe os itens deste pedido."))
    val dados = ia.pedirJson(Prompts.SISTEMA_LEITURA, conteudo, Prompts.ESQUEMA_LEITURA, "low")
    val itens = dados.objetos("itens").mapNotNull { bruto ->
        val pedido = bruto.texto("pedido")
        if (pedido.isEmpty()) return@mapNotNull null
        val buscas = bruto.textos("buscas").ifEmpty { listOf(pedido) }.take(3)
        ItemPedido(pedido, bruto.numero("quantidade")?.takeIf { it > 0 } ?: 1.0, bruto.texto("unidade"),
            buscas, bruto.texto("observacao"))
    }
    return itens to dados.texto("observacoes_gerais")
}

// --------------------------------------------------------------------------- //
// 2. Buscar candidatos
// --------------------------------------------------------------------------- //
/** Junta os resultados de todas as buscas do item (o pedido original também conta). */
fun candidatosDoItem(item: ItemPedido, indice: Indice, limite: Int = CANDIDATOS_POR_ITEM): List<Resultado> {
    val melhores = LinkedHashMap<String, Resultado>()
    for (consulta in item.buscas + item.pedido) {
        for (r in indice.buscar(consulta, limite)) {
            val atual = melhores[r.codigo]
            if (atual == null || r.pontos > atual.pontos) melhores[r.codigo] = r
        }
    }
    return melhores.values.sortedWith(compareBy({ -it.pontos }, { it.produto.posicao })).take(limite)
}

fun regrasDoItem(item: ItemPedido, indice: Indice): List<RegraEncontrada> {
    val achadas = LinkedHashMap<String, RegraEncontrada>()
    for (consulta in listOf(item.pedido) + item.buscas) {
        for (r in indice.buscarRegras(consulta)) {
            val atual = achadas[r.regra.quando]
            if (atual == null || r.pontos > atual.pontos) achadas[r.regra.quando] = r
        }
    }
    return achadas.values.sortedByDescending { it.pontos }
}

// --------------------------------------------------------------------------- //
// 3a. Escolher sem IA
// --------------------------------------------------------------------------- //
private val RE_PACOTE = Regex("\\b(pct|pacote|c/\\s*\\d+|\\d+\\s*(pc|pcs|pçs|un|unidades))\\b", RegexOption.IGNORE_CASE)

fun escolherLocal(itens: List<ItemPedido>, base: Base, indice: Indice): List<ItemOrcamento> {
    val saida = mutableListOf<ItemOrcamento>()
    for (item in itens) {
        val candidatos = candidatosDoItem(item, indice)
        val codigosCandidatos = candidatos.map { it.codigo }
        val regras = regrasDoItem(item, indice)
        val notas = mutableListOf<String>()
        if (item.observacao.isNotEmpty()) notas.add(item.observacao)
        val regra = regras.firstOrNull()?.takeIf { it.pontos >= 75 }

        if (regra != null && regra.codigos.isNotEmpty()) {
            val codigos = if ("+" in regra.regra.lancar) regra.codigos else regra.codigos.take(1)
            codigos.forEachIndexed { k, codigo ->
                saida.add(ItemOrcamento(
                    pedido = if (k == 0) item.pedido else "${item.pedido} (complemento)",
                    quantidade = item.quantidade, unidade = item.unidade, codigo = codigo,
                    descricao = base.produto(codigo)?.descricao ?: "",
                    confianca = if (regra.regra.pendente || item.observacao.isNotEmpty()) Confianca.CONFERIR else Confianca.ALTA,
                    conferir = (notas + "Regra: ${regra.regra.quando} → ${regra.regra.lancar}").joinToString("; "),
                    candidatos = codigosCandidatos))
            }
            continue
        }
        val parecida = regra ?: regras.firstOrNull()
        if (parecida != null) {
            notas.add("Regra: ${parecida.regra.quando} → ${parecida.regra.lancar}. ${parecida.regra.observacao}".trim())
        }
        if (candidatos.isEmpty()) {
            saida.add(ItemOrcamento(item.pedido, item.quantidade, item.unidade, "", "", Confianca.NAO_ACHEI,
                (notas + "Nada parecido no catálogo").joinToString("; ")))
            continue
        }
        val melhor = candidatos[0]
        val diferenca = melhor.pontos - (candidatos.getOrNull(1)?.pontos ?: 0.0)
        var confianca = when {
            melhor.pontos >= 95 && diferenca >= 10 && regra == null -> Confianca.ALTA
            melhor.pontos >= 80 -> Confianca.MEDIA
            else -> Confianca.CONFERIR
        }
        if (item.observacao.isNotEmpty()) confianca = Confianca.CONFERIR
        if (melhor.motivos.isNotEmpty()) notas.add("Busca: " + melhor.motivos.joinToString(", "))
        if (confianca != Confianca.ALTA && candidatos.size > 1) {
            notas.add("Alternativas: " + candidatos.subList(1, minOf(3, candidatos.size)).joinToString(", ") { "${it.codigo} ${it.descricao}" })
        }
        if (parecida != null && "pacote" in parecida.regra.lancar.lowercase()) {
            confianca = Confianca.CONFERIR
            notas.add("A regra manda converter peças em pacote: confira a quantidade.")
        } else if (RE_PACOTE.containsMatchIn(melhor.descricao) && item.unidade in setOf("", "pç", "un")) {
            confianca = Confianca.CONFERIR
            notas.add("Produto vendido por pacote? Confira a conversão de peças.")
        }
        if (item.unidade in LeitorTexto.UNIDADES_DUVIDOSAS) {
            confianca = Confianca.CONFERIR
            notas.add("Cliente pediu em ${item.unidade}: confira quanto vem em cada.")
        }
        saida.add(ItemOrcamento(item.pedido, item.quantidade, item.unidade, melhor.codigo, melhor.descricao,
            confianca, notas.filter { it.isNotEmpty() }.joinToString("; "), candidatos = codigosCandidatos))
    }
    return saida
}

// --------------------------------------------------------------------------- //
// 3b. Escolher com IA
// --------------------------------------------------------------------------- //
private fun textoProduto(base: Base, codigo: String): String {
    val p = base.produto(codigo) ?: return ""
    val preco = p.precoMedio?.let { " | preço médio ${formatarReais(it)}" } ?: ""
    return "${p.codigo} | ${p.descricao} | posição ${p.posicao}$preco"
}

data class Escolha(val itens: List<ItemOrcamento>, val perguntas: List<String>, val sugestoes: List<String>)

fun escolherIa(itens: List<ItemPedido>, base: Base, indice: Indice, ia: ClienteIa, esforco: String? = null): Escolha {
    val blocos = mutableListOf<String>()
    val permitidos = LinkedHashMap<Int, List<String>>()
    itens.forEachIndexed { k, item ->
        val n = k + 1
        val regras = regrasDoItem(item, indice)
        val codigos = candidatosDoItem(item, indice).map { it.codigo }.toMutableList()
        for (r in regras) (r.codigos + r.citados).forEach { if (it !in codigos) codigos.add(it) }
        permitidos[n] = codigos
        val linhas = mutableListOf("ITEM $n: ${item.pedido}", "Quantidade: ${formatarQuantidade(item.quantidade)} ${item.unidade}".trimEnd())
        if (item.observacao.isNotEmpty()) linhas.add("Observação da leitura: ${item.observacao}")
        if (regras.isNotEmpty()) linhas.add("Regras parecidas: " + regras.joinToString(" || ") {
            "${it.regra.quando} → ${it.regra.lancar} (${it.regra.observacao})" })
        linhas.add("Candidatos (código | descrição | posição):")
        if (codigos.isEmpty()) linhas.add("- (nenhum)") else codigos.forEach { linhas.add("- ${textoProduto(base, it)}") }
        blocos.add(linhas.joinToString("\n"))
    }
    val regrasTexto = (listOf("Quando o cliente pede | Lançar | Regra / observação") +
        base.regras.map { "${it.quando} | ${it.lancar} | ${it.observacao}" }).joinToString("\n")
    val sistema = Prompts.SISTEMA_ESCOLHA + "\n\nREGRAS DA LOJA\n" + regrasTexto
    val conteudo = blocos.joinToString("\n\n") + "\n\nEscolha o código de cada item."
    val dados = ia.pedirJson(sistema, listOf(Parte.Texto(conteudo)), Prompts.ESQUEMA_ESCOLHA, esforco)

    val codigosRegras = indice.codigosDasRegras
    val saida = mutableListOf<ItemOrcamento>()
    val respondidos = HashSet<Int>()
    for (bruto in dados.objetos("itens")) {
        val n = (bruto["indice"] as? JsonPrimitive)?.intOrNull ?: continue
        val permitidosItem = permitidos[n] ?: continue
        respondidos.add(n)
        val item = itens[n - 1]
        var codigo = bruto.texto("codigo")
        var confianca = bruto.texto("confianca").takeIf { it in Confianca.TODAS } ?: Confianca.CONFERIR
        var conferir = bruto.texto("conferir")
        if (codigo.isNotEmpty() && base.produto(codigo) == null) {
            conferir = "A IA indicou o código $codigo, que não existe no catálogo. $conferir".trim()
            codigo = ""; confianca = Confianca.NAO_ACHEI
        } else if (codigo.isNotEmpty() && codigo !in permitidosItem && codigo !in codigosRegras && codigo != "0") {
            conferir = "Código fora dos candidatos da busca. $conferir".trim()
            confianca = Confianca.CONFERIR
        }
        saida.add(ItemOrcamento(
            pedido = item.pedido, quantidade = bruto.numero("quantidade")?.takeIf { it > 0 } ?: item.quantidade,
            unidade = if (bruto.containsKey("unidade")) bruto.texto("unidade") else item.unidade,
            codigo = codigo, descricao = base.produto(codigo)?.descricao ?: "", confianca = confianca,
            conferir = conferir, candidatos = permitidosItem))
    }
    // item que a IA esqueceu: entra pela busca local, marcado para conferir
    val faltando = permitidos.keys.filter { it !in respondidos }.map { itens[it - 1] }
    for (item in escolherLocal(faltando, base, indice)) {
        saida.add(item.copy(confianca = Confianca.CONFERIR,
            conferir = "A IA não respondeu este item; escolhido pela busca. ${item.conferir}".trim()))
    }
    val ordem = itens.withIndex().associate { (k, it) -> it.pedido to k }
    val ordenada = saida.sortedBy { ordem[it.pedido.removeSuffix(" (complemento)")] ?: ordem.size }
    return Escolha(ordenada, dados.textos("perguntas"), dados.textos("sugestoes"))
}

// --------------------------------------------------------------------------- //
// Tudo junto
// --------------------------------------------------------------------------- //
fun completarPrecos(itens: List<ItemOrcamento>, base: Base): List<ItemOrcamento> = itens.map { item ->
    val produto = base.produto(item.codigo.takeIf { it.isNotEmpty() })
    item.copy(precoMedio = produto?.precoMedio, descricao = item.descricao.ifEmpty { produto?.descricao ?: "" })
}

/**
 * Monta o orçamento a partir do texto e/ou das fotos/PDF do pedido.
 * Sem [ia] (ou se ela falhar), usa só a busca local e avisa.
 */
fun montarOrcamento(
    texto: String,
    anexos: List<Parte> = emptyList(),
    base: Base,
    indice: Indice,
    ia: ClienteIa? = null,
    esforco: String? = null,
    progresso: (String) -> Unit = {},
): Orcamento {
    val avisos = mutableListOf<String>()
    val nomesAnexos = anexos.map {
        when (it) { is Parte.Imagem -> it.nome; is Parte.Pdf -> it.nome; is Parte.Texto -> "texto" }
    }
    if (ia != null) {
        try {
            progresso("Lendo o pedido com a IA...")
            val (itensPedido, observacoes) = extrairItensIa(texto, anexos, ia)
            if (observacoes.isNotBlank()) avisos.add("Leitura: $observacoes")
            if (itensPedido.isEmpty()) {
                avisos.add("A IA não encontrou itens no pedido.")
            } else {
                progresso("${itensPedido.size} itens. Escolhendo os códigos...")
            }
            val escolha = if (itensPedido.isEmpty()) Escolha(emptyList(), emptyList(), emptyList())
            else escolherIa(itensPedido, base, indice, ia, esforco)
            return Orcamento(itens = completarPrecos(escolha.itens, base), perguntas = escolha.perguntas,
                sugestoes = escolha.sugestoes, avisos = avisos, usouIa = true, textoPedido = texto, anexos = nomesAnexos)
        } catch (e: ErroIa) {
            avisos.add("${e.message} Montei só com a busca local.")
        }
    }
    val semTexto = anexos.filter { it !is Parte.Texto }
    if (semTexto.isNotEmpty()) {
        avisos.add("Sem IA não dá para ler fotos/PDF. Digite os itens no campo de texto.")
    }
    progresso("Buscando os itens no catálogo...")
    val textoTotal = (listOf(texto) + anexos.filterIsInstance<Parte.Texto>().map { it.texto }).joinToString("\n")
    val itens = escolherLocal(LeitorTexto.extrair(textoTotal), base, indice)
    val pendentes = itens.filter { it.confianca == Confianca.CONFERIR || it.confianca == Confianca.NAO_ACHEI }.map { it.pedido }
    val perguntas = if (pendentes.isNotEmpty()) listOf("Confirmar com o cliente: " + pendentes.joinToString("; ")) else emptyList()
    return Orcamento(itens = completarPrecos(itens, base), perguntas = perguntas, avisos = avisos,
        usouIa = false, textoPedido = texto, anexos = nomesAnexos)
}
