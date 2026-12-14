package br.com.orcamentorapido.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuscaTest {
    private val indice = Dados.indice

    @Test fun primeirosResultados() {
        val casos = mapOf(
            "cabo 2,5 comum" to "5767", "fio 2,5mm azul" to "4504", "disjuntor 2p 20A" to "2277",
            "disj bipolar 20a" to "2277", "disjunto tripolar 32" to "3422", "prensa cabo pg21" to "1508",
            "cabo pp 3x1,5" to "3891", "LAY5-EC31" to "4372", "enforca gato 200mm" to "8833",
            "contatora 220v 12a" to "10272",
        )
        for ((consulta, esperado) in casos) assertEquals(consulta, esperado, indice.buscar(consulta, 3)[0].codigo)
    }

    @Test fun medidaMaisProxima() {
        assertTrue("16A" in indice.buscar("disjuntor bipolar 15a", 3)[0].descricao)
    }

    @Test fun regras() {
        assertEquals(listOf("1508"), indice.buscarRegras("prensa cabo PG21")[0].codigos)
        assertEquals(listOf("990", "4330"), indice.buscarRegras("botão de emergência 2 NF")[0].codigos)
        val validos = setOf("990", "4330", "0", "2264", "16")
        assertEquals(listOf("990", "4330"), codigosDaRegra(Regra("x", "990 + 4330 (mesma qtd)"), validos))
        assertEquals(listOf("0"), codigosDaRegra(Regra("x", "Código 0"), validos))
        assertEquals(listOf("2264"), codigosDaRegra(Regra("x", "Bipolar 16A", "Ex.: 2P 6A → 2264."), validos))
    }

    @Test fun sinonimoETermosExtra() {
        val produtos = listOf(Produto("1", "ABRAC NYLON 100MM", 1), Produto("2", "CABO NYLON 100MM", 2))
        val com = Indice(Base(produtos, sinonimos = listOf(Sinonimo("abrac", "abracadeira"))))
        assertEquals("1", com.buscar("abraçadeira nylon")[0].codigo)
        val extra = Indice(Base(listOf(Produto("1", "HB4-BC31 VD 1NA", 1), Produto("2", "BOTAO PRETO", 2)),
            termosExtra = mapOf("1" to "botao cogumelo verde")))
        assertEquals("1", extra.buscar("botao cogumelo")[0].codigo)
    }

    @Test fun precisaoComOsCasosDeTeste() {
        val avaliacao = avaliarBusca(indice, Dados.testes)
        assertEquals(100.0, avaliacao.percentual(1), 0.0)
    }

    /** A versão Kotlin tem que achar o mesmo que a versão em Python. */
    @Test fun igualAoPython() {
        val ref = Json.parseToJsonElement(javaClass.getResource("/referencia_python.json")!!.readText()).jsonObject
        var diferentes = 0
        val detalhes = StringBuilder()
        for (caso in ref["buscas"]!!.jsonArray.map { it.jsonObject }) {
            val consulta = caso["consulta"]!!.jsonPrimitive.content
            val esperado = caso["resultados"]!!.jsonArray.map { (it as JsonArray)[0].jsonPrimitive.content to it[1].jsonPrimitive.double }
            val obtido = indice.buscar(consulta, 5).map { it.codigo to it.pontos }
            if (esperado.take(3).map { it.first } != obtido.take(3).map { it.first }) {
                diferentes++
                detalhes.append("\n$consulta\n  python: ${esperado.take(3)}\n  kotlin: ${obtido.take(3)}")
            } else {
                esperado.zip(obtido).take(3).forEach { (e, o) -> assertEquals(consulta, e.second, o.second, 0.11) }
            }
            val regrasEsperadas = caso["regras"]!!.jsonArray.map { (it as JsonArray)[0].jsonPrimitive.content }
            assertEquals(consulta, regrasEsperadas, indice.buscarRegras(consulta).map { it.regra.quando })
        }
        assertEquals("Buscas diferentes do Python:$detalhes", 0, diferentes)
    }

    @Test fun pedidoIgualAoPython() {
        val ref = Json.parseToJsonElement(javaClass.getResource("/referencia_python.json")!!.readText()).jsonObject
        val pedido = ref["pedido"]!!.jsonPrimitive.content
        val itens = LeitorTexto.extrair(pedido).map { listOf(it.pedido, it.quantidade, it.unidade, it.observacao) }
        val esperado = ref["itens"]!!.jsonArray.map { l -> (l as JsonArray).let {
            listOf(it[0].jsonPrimitive.content, it[1].jsonPrimitive.double, it[2].jsonPrimitive.content, it[3].jsonPrimitive.content) } }
        assertEquals(esperado, itens)
        val orc = montarOrcamento(pedido, base = Dados.base, indice = indice)
        val obtido = orc.itens.map { listOf(it.pedido, it.quantidade, it.unidade, it.codigo, it.confianca) }
        val esperadoOrc = ref["orcamento"]!!.jsonArray.map { l -> (l as JsonArray).let {
            listOf(it[0].jsonPrimitive.content, it[1].jsonPrimitive.double, it[2].jsonPrimitive.content,
                it[3].jsonPrimitive.content, it[4].jsonPrimitive.content) } }
        assertEquals(esperadoOrc, obtido)
    }

    @Suppress("unused") private fun JsonObject.lista(nome: String) = this[nome]!!.jsonArray
}
