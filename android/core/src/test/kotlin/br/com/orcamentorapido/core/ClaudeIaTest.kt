package br.com.orcamentorapido.core

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

/** Confere o pedido que o SDK manda para a API e a leitura da resposta, com um servidor falso local. */
class ClaudeIaTest {
    private fun servidor(status: Int, resposta: String, aoReceber: (String, Map<String, List<String>>) -> Unit = { _, _ -> }): HttpServer {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { troca ->
            aoReceber(troca.requestBody.readBytes().decodeToString(), troca.requestHeaders.mapKeys { it.key.lowercase() })
            val bytes = resposta.toByteArray()
            troca.responseHeaders.add("content-type", "application/json")
            troca.sendResponseHeaders(status, bytes.size.toLong())
            troca.responseBody.use { it.write(bytes) }
        }
        s.start()
        return s
    }

    private fun mensagem(texto: String, stop: String = "end_turn") = """
        {"id":"msg_1","type":"message","role":"assistant","model":"claude-opus-5-5",
         "content":[{"type":"text","text":${Json.encodeToString(kotlinx.serialization.serializer<String>(), texto)}}],
         "stop_reason":"$stop","stop_sequence":null,
         "usage":{"input_tokens":10,"output_tokens":5}}""".trimIndent()

    @Test fun pedidoERespostaPeloSdk() {
        var corpo = ""
        var cabecalhos = emptyMap<String, List<String>>()
        val s = servidor(200, mensagem("""{"itens":[],"observacoes_gerais":"ok"}""")) { c, h -> corpo = c; cabecalhos = h }
        try {
            val ia = ClaudeIa("sk-ant-api03-teste", "claude-opus-5-5", "medium", "http://127.0.0.1:${s.address.port}")
            val resposta = ia.pedirJson("Sistema", listOf(Parte.Imagem("f.jpg", "image/jpeg", byteArrayOf(1, 2, 3)), Parte.Texto("oi")),
                Prompts.ESQUEMA_LEITURA, "low")
            assertEquals("ok", resposta["observacoes_gerais"]!!.jsonPrimitive.content)

            val json = Json.parseToJsonElement(corpo).jsonObject
            assertEquals("claude-opus-5-5", json["model"]!!.jsonPrimitive.content)
            assertEquals("adaptive", json["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals("low", json["output_config"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
            val formato = json["output_config"]!!.jsonObject["format"]!!.jsonObject
            assertEquals("json_schema", formato["type"]!!.jsonPrimitive.content)
            assertEquals("object", formato["schema"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals("default", json["fallbacks"]!!.jsonPrimitive.content)
            val blocos = json["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
            assertEquals("image", blocos[0].jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals("AQID", blocos[0].jsonObject["source"]!!.jsonObject["data"]!!.jsonPrimitive.content)
            assertEquals("ephemeral", json["system"]!!.jsonArray[0].jsonObject["cache_control"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            assertTrue(cabecalhos["anthropic-beta"].toString().contains("server-side-fallback-2026-07-01"))
            // o SDK manda a chave num destes dois cabeçalhos, conforme a versão
            assertTrue(cabecalhos.toString(), cabecalhos["x-api-key"] == listOf("sk-ant-api03-teste") ||
                cabecalhos["authorization"] == listOf("Bearer sk-ant-api03-teste"))
        } finally { s.stop(0) }
    }

    @Test fun recusaViraErroIa() {
        val s = servidor(200, mensagem("", "refusal"))
        try {
            val ia = ClaudeIa("sk-ant-teste", enderecoApi = "http://127.0.0.1:${s.address.port}")
            val erro = runCatching { ia.pedirJson("S", listOf(Parte.Texto("x")), Prompts.ESQUEMA_LEITURA, null) }.exceptionOrNull()
            assertTrue(erro is ErroIa && "recusou" in erro.message!!)
        } finally { s.stop(0) }
    }

    @Test fun chaveInvalidaViraErroIa() {
        val s = servidor(401, """{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}""")
        try {
            val ia = ClaudeIa("sk-ant-errada", enderecoApi = "http://127.0.0.1:${s.address.port}")
            val erro = runCatching { ia.pedirJson("S", listOf(Parte.Texto("x")), Prompts.ESQUEMA_LEITURA, null) }.exceptionOrNull()
            assertTrue("$erro", erro is ErroIa && "Chave da API inválida" in erro.message!!)
        } finally { s.stop(0) }
    }
}
