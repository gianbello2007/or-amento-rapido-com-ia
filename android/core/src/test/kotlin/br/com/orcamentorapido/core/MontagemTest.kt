package br.com.orcamentorapido.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Imita o Claude: devolve as respostas da fila, em ordem, e guarda o que recebeu. */
class IaFalsa(vararg respostas: String, private val erro: String? = null) : ClienteIa {
    private val fila = respostas.toMutableList()
    val sistemas = mutableListOf<String>()
    val conteudos = mutableListOf<List<Parte>>()
    override fun pedirJson(sistema: String, conteudo: List<Parte>, esquema: JsonObject, esforco: String?): JsonObject {
        sistemas.add(sistema); conteudos.add(conteudo)
        if (erro != null) throw ErroIa(erro)
        return Json.parseToJsonElement(fila.removeAt(0)).jsonObject
    }
}

class MontagemTest {
    private val base = Dados.base
    private val indice = Dados.indice

    @Test fun semIa() {
        val orc = montarOrcamento("10 disjuntor 2p 20A\n3 prensa cabo PG21\n2 botão emergência 2NF", base = base, indice = indice)
        assertEquals(listOf("2277" to 10.0, "1508" to 3.0, "990" to 2.0, "4330" to 2.0), orc.itens.map { it.codigo to it.quantidade })
        assertEquals(Confianca.ALTA, orc.itens[1].confianca)
        assertEquals("2277;10\n1508;3\n990;2\n4330;2", orc.paraDigitar())
        assertFalse(orc.usouIa)
    }

    @Test fun comIaValidaCodigos() {
        val ia = IaFalsa(
            """{"itens":[
              {"pedido":"disjuntor 2P 20A","quantidade":10,"unidade":"pç","buscas":["disjuntor bipolar 20A"],"observacao":""},
              {"pedido":"cabo 2,5 azul","quantidade":100,"unidade":"m","buscas":["cabo flexivel 2,5mm azul"],"observacao":""},
              {"pedido":"parafuso dourado","quantidade":4,"unidade":"","buscas":["parafuso dourado"],"observacao":""}],
              "observacoes_gerais":""}""",
            """{"itens":[
              {"indice":1,"codigo":"2277","quantidade":10,"unidade":"pç","confianca":"Alta","conferir":""},
              {"indice":2,"codigo":"4504","quantidade":100,"unidade":"m","confianca":"Alta","conferir":""},
              {"indice":3,"codigo":"999999","quantidade":4,"unidade":"","confianca":"Alta","conferir":""}],
              "perguntas":["Qual o tamanho do parafuso?"],"sugestoes":[]}""",
        )
        val orc = montarOrcamento("pedido", listOf(Parte.Imagem("foto.jpg", "image/jpeg", byteArrayOf(1, 2))),
            base = base, indice = indice, ia = ia)
        assertTrue(orc.usouIa)
        assertEquals(listOf("2277", "4504", ""), orc.itens.map { it.codigo })
        assertEquals(Confianca.NAO_ACHEI, orc.itens[2].confianca)
        assertTrue("não existe no catálogo" in orc.itens[2].conferir)
        assertEquals(listOf("Qual o tamanho do parafuso?"), orc.perguntas)
        val pedidoEscolha = (ia.conteudos[1][0] as Parte.Texto).texto
        assertTrue("2277 | MINI DISJUNTOR BIPOLAR 20A" in pedidoEscolha)
        assertTrue("REGRAS DA LOJA" in ia.sistemas[1])
        assertTrue(ia.conteudos[0][0] is Parte.Imagem)
    }

    @Test fun itemEsquecidoPelaIa() {
        val ia = IaFalsa("""{"itens":[],"perguntas":[],"sugestoes":[]}""")
        val escolha = escolherIa(listOf(ItemPedido("prensa cabo PG21", 3.0)), base, indice, ia)
        assertEquals("1508", escolha.itens[0].codigo)
        assertEquals(Confianca.CONFERIR, escolha.itens[0].confianca)
    }

    @Test fun erroDaIaCaiParaBuscaLocal() {
        val orc = montarOrcamento("3 prensa cabo PG21", base = base, indice = indice, ia = IaFalsa(erro = "A IA se recusou a responder este pedido."))
        assertFalse(orc.usouIa)
        assertEquals("1508", orc.itens[0].codigo)
        assertTrue(orc.avisos.any { "recusou" in it })
    }

    @Test fun orcamentoSerializa() {
        val orc = montarOrcamento("10 disjuntor 2p 20A", base = base, indice = indice)
        val json = Json.encodeToString(Orcamento.serializer(), orc)
        assertEquals(orc, Json.decodeFromString(Orcamento.serializer(), json))
    }
}
