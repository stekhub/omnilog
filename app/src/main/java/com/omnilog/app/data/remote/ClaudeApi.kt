package com.omnilog.app.data.remote

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.core.Timeout
import com.anthropic.errors.AnthropicException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaTextBlockParam
import com.anthropic.models.beta.messages.MessageCreateParams
import com.omnilog.app.data.settings.ClaudeModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.time.Duration

enum class AnalysisError { INVALID_KEY, RATE_LIMITED, OFFLINE, DECLINED, FAILED }

class AnalysisException(val error: AnalysisError, cause: Throwable? = null) : Exception(error.name, cause)

/** One question to the Claude API whose answer follows a JSON schema. */
class ClaudeApi(private val baseUrl: String? = null) {

    suspend fun <T> ask(
        apiKey: String, model: ClaudeModel, system: String, schema: BetaJsonOutputFormat.Schema,
        content: List<BetaContentBlockParam>, answer: DeserializationStrategy<T>,
    ): T = runInterruptible(Dispatchers.IO) {
        val client = AnthropicOkHttpClient.builder().apiKey(apiKey).timeout(TIMEOUT)
            .apply { baseUrl?.let { baseUrl(it) } }.build()
        try {
            val params = request(model, system, schema, content)
            // The API can give up on matching the schema. Sending the request again usually works.
            val text = send(client, params) ?: send(client, params) ?: throw AnalysisException(AnalysisError.FAILED)
            json.decodeFromString(answer, text)
        } catch (e: UnauthorizedException) {
            throw AnalysisException(AnalysisError.INVALID_KEY, e)
        } catch (e: PermissionDeniedException) {
            throw AnalysisException(AnalysisError.INVALID_KEY, e)
        } catch (e: RateLimitException) {
            throw AnalysisException(AnalysisError.RATE_LIMITED, e)
        } catch (e: AnthropicServiceException) {
            throw AnalysisException(AnalysisError.FAILED, e)
        } catch (e: AnthropicIoException) {
            throw AnalysisException(AnalysisError.OFFLINE, e)
        } catch (e: AnthropicException) {
            throw AnalysisException(AnalysisError.FAILED, e)
        } catch (e: SerializationException) {
            throw AnalysisException(AnalysisError.FAILED, e)
        } finally {
            client.close()
        }
    }

    /** Null if the response did not match the schema. */
    private fun send(client: AnthropicClient, params: MessageCreateParams): String? {
        val message = client.beta().messages().create(params)
        return when (message.stopReason().orElse(null)) {
            BetaStopReason.END_TURN -> message.content().lastOrNull { it.isText() }?.asText()?.text()
            BetaStopReason.SCHEMA_ENFORCEMENT_FAILED -> null
            BetaStopReason.REFUSAL -> throw AnalysisException(AnalysisError.DECLINED)
            else -> throw AnalysisException(AnalysisError.FAILED)
        }
    }

    private fun request(
        model: ClaudeModel, system: String, schema: BetaJsonOutputFormat.Schema, content: List<BetaContentBlockParam>,
    ): MessageCreateParams = MessageCreateParams.builder()
        .model(model.id)
        .maxTokens(16_000)
        .system(system)
        .outputConfig(
            BetaOutputConfig.builder()
                .effort(BetaOutputConfig.Effort.MEDIUM)
                .format(BetaJsonOutputFormat.builder().schema(schema).build())
                .build(),
        )
        .addUserMessageOfContentBlockParams(content)
        .apply {
            if (model.supportsFallbacks) {
                addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                fallbacksDefault()
            }
        }
        .build()

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** An answer may take a while, but without a usable connection the person should know soon. */
        private val TIMEOUT = Timeout.builder().connect(Duration.ofSeconds(10)).request(Duration.ofMinutes(2)).build()

        internal fun text(text: String): BetaContentBlockParam =
            BetaContentBlockParam.ofText(BetaTextBlockParam.builder().text(text).build())

        internal fun type(name: String, description: String? = null) =
            listOfNotNull("type" to name, description?.let { "description" to it }).toMap()

        /** An object in which every one of the [properties] is required. */
        internal fun schema(properties: Map<String, Any>): BetaJsonOutputFormat.Schema = BetaJsonOutputFormat.Schema.builder()
            .putAdditionalProperty("type", JsonValue.from("object"))
            .putAdditionalProperty("properties", JsonValue.from(properties))
            .putAdditionalProperty("required", JsonValue.from(properties.keys.toList()))
            .putAdditionalProperty("additionalProperties", JsonValue.from(false))
            .build()
    }
}
