package br.com.orcamentorapido.core

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.BadRequestException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaBase64ImageSource
import com.anthropic.models.beta.messages.BetaBase64PdfSource
import com.anthropic.models.beta.messages.BetaCacheControlEphemeral
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaImageBlockParam
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaRequestDocumentBlock
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaTextBlockParam
import com.anthropic.models.beta.messages.BetaThinkingConfigAdaptive
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.time.Duration
import java.util.Base64

/** Erro ao falar com a IA, com uma mensagem para o usuário. */
class ErroIa(mensagem: String, causa: Throwable? = null) : RuntimeException(mensagem, causa)

/** Um pedaço do que vai para a IA: texto, foto ou PDF. */
sealed class Parte {
    data class Texto(val texto: String) : Parte()
    class Imagem(val nome: String, val mediaType: String, val bytes: ByteArray) : Parte()
    class Pdf(val nome: String, val bytes: ByteArray) : Parte()
}

/** Quem responde às perguntas da IA. Nos testes, um falso; no app, o Claude. */
fun interface ClienteIa {
    /** Envia o pedido e devolve a resposta já no formato do [esquema]. */
    fun pedirJson(sistema: String, conteudo: List<Parte>, esquema: JsonObject, esforco: String?): JsonObject
}

object Modelos {
    const val PADRAO = "claude-opus-5-5"
    /** Modelos que o app oferece nas configurações (id para nome). */
    val OPCOES = linkedMapOf(
        "claude-opus-5-5" to "Claude Opus 5.5 (mais preciso)",
        "claude-sonnet-5-5" to "Claude Sonnet 5.5 (mais rápido e barato)",
        "claude-haiku-5-5" to "Claude Haiku 5.5 (o mais barato)",
    )
    val ESFORCOS = listOf("low", "medium", "high")
}

/** O Claude, pela API da Anthropic (SDK oficial em Java). */
class ClaudeIa(
    private val chaveApi: String,
    private val modelo: String = Modelos.PADRAO,
    private val esforcoPadrao: String = "medium",
    private val enderecoApi: String? = null,       // só para testes
) : ClienteIa {
    private val cliente: AnthropicClient by lazy {
        AnthropicOkHttpClient.builder()
            .apiKey(chaveApi)
            .timeout(Duration.ofMinutes(5))
            .apply { if (enderecoApi != null) baseUrl(enderecoApi) }
            .build()
    }

    override fun pedirJson(sistema: String, conteudo: List<Parte>, esquema: JsonObject, esforco: String?): JsonObject {
        if (chaveApi.isBlank()) throw ErroIa("Chave da API não configurada. Abra Configurações e cole a chave.")
        val blocos = conteudo.map { parte ->
            when (parte) {
                is Parte.Texto -> BetaContentBlockParam.ofText(parte.texto)
                is Parte.Imagem -> BetaContentBlockParam.ofImage(
                    BetaImageBlockParam.builder().source(
                        BetaBase64ImageSource.builder()
                            .mediaType(BetaBase64ImageSource.MediaType.of(parte.mediaType))
                            .data(Base64.getEncoder().encodeToString(parte.bytes))
                            .build()
                    ).build()
                )
                is Parte.Pdf -> BetaContentBlockParam.ofDocument(
                    BetaRequestDocumentBlock.builder().source(
                        BetaBase64PdfSource.builder().data(Base64.getEncoder().encodeToString(parte.bytes)).build()
                    ).build()
                )
            }
        }
        val schema = BetaJsonOutputFormat.Schema.builder().apply {
            esquema.forEach { (k, v) -> putAdditionalProperty(k, JsonValue.from(paraJava(v))) }
        }.build()
        val parametros = MessageCreateParams.builder()
            .model(modelo)
            .maxTokens(16000L)
            .systemOfBetaTextBlockParams(listOf(
                BetaTextBlockParam.builder().text(sistema)
                    .cacheControl(BetaCacheControlEphemeral.builder().build()).build()
            ))
            .addUserMessageOfContentBlockParams(blocos)
            .thinking(BetaThinkingConfigAdaptive.builder().build())
            .outputConfig(
                BetaOutputConfig.builder()
                    .effort(BetaOutputConfig.Effort.of(esforco ?: esforcoPadrao))
                    .format(BetaJsonOutputFormat.builder().schema(schema).build())
                    .build()
            )
            // Se o modelo recusar o pedido, a própria API tenta de novo com outro modelo.
            .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
            .fallbacksDefault()
            .build()

        val resposta = try {
            cliente.beta().messages().create(parametros)
        } catch (e: UnauthorizedException) {
            throw ErroIa("Chave da API inválida. Confira em Configurações.", e)
        } catch (e: PermissionDeniedException) {
            throw ErroIa("A chave não tem permissão para usar este modelo.", e)
        } catch (e: RateLimitException) {
            throw ErroIa("Limite de uso da API atingido. Espere um pouco e tente de novo.", e)
        } catch (e: BadRequestException) {
            throw ErroIa("A API recusou o pedido: ${e.apiMessage().orElse(e.message ?: "")}", e)
        } catch (e: AnthropicServiceException) {
            throw ErroIa("Erro na API da Anthropic (${e.statusCode()}). Tente de novo.", e)
        } catch (e: AnthropicIoException) {
            throw ErroIa("Sem conexão com a internet ou com a API. Tente de novo.", e)
        }

        when (resposta.stopReason().orElse(null)) {
            BetaStopReason.REFUSAL -> throw ErroIa("A IA se recusou a responder este pedido.")
            BetaStopReason.MAX_TOKENS -> throw ErroIa("O pedido é grande demais para uma resposta só. Divida em partes.")
            else -> {}
        }
        val texto = resposta.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
        return try {
            Json.parseToJsonElement(texto).jsonObject
        } catch (e: Exception) {
            throw ErroIa("A IA respondeu num formato inesperado. Tente de novo.", e)
        }
    }

    private fun paraJava(e: JsonElement): Any? = when (e) {
        is JsonNull -> null
        is JsonObject -> e.mapValues { paraJava(it.value) }
        is JsonArray -> e.map { paraJava(it) }
        is JsonPrimitive -> when {
            e.isString -> e.content
            e.booleanOrNull != null -> e.booleanOrNull
            e.longOrNull != null -> e.longOrNull
            else -> e.doubleOrNull
        }
    }
}
