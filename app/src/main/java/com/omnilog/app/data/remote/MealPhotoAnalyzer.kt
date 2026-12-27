package com.omnilog.app.data.remote

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaBase64ImageSource
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaImageBlockParam
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaTextBlockParam
import com.anthropic.models.beta.messages.MessageCreateParams
import com.omnilog.app.data.settings.ClaudeModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.time.Duration
import java.util.Base64

@Serializable
data class MealEstimate(
    val kind: Kind,
    val items: List<Item>,
    val confidence: Confidence,
    val note: String,
) {
    @Serializable
    enum class Kind {
        /** Food on a plate: the items hold the whole portion. */
        @SerialName("meal") MEAL,
        /** A printed or on-screen nutrition table: one item, for 100 g. */
        @SerialName("label") LABEL,
        @SerialName("none") NONE,
    }

    @Serializable
    data class Item(
        val name: String,
        val grams: Double,
        val kcal: Double,
        @SerialName("protein_g") val protein: Double,
        @SerialName("carbs_g") val carbs: Double,
        @SerialName("fat_g") val fat: Double,
    )

    @Serializable
    enum class Confidence {
        @SerialName("low") LOW, @SerialName("medium") MEDIUM, @SerialName("high") HIGH
    }
}

enum class AnalysisError { INVALID_KEY, RATE_LIMITED, OFFLINE, DECLINED, FAILED }

class AnalysisException(val error: AnalysisError, cause: Throwable? = null) : Exception(error.name, cause)

/** Sends a photo of a meal or a nutrition label to the Claude API and returns calories and macros as structured JSON. */
class MealPhotoAnalyzer(private val baseUrl: String? = null) {

    suspend fun analyze(
        apiKey: String, model: ClaudeModel, jpeg: ByteArray, details: String, eatenGrams: Double? = null,
    ): MealEstimate =
        runInterruptible(Dispatchers.IO) {
            val client = AnthropicOkHttpClient.builder().apiKey(apiKey).timeout(Duration.ofMinutes(2))
                .apply { baseUrl?.let { baseUrl(it) } }.build()
            try {
                val params = request(model, jpeg, details, eatenGrams)
                // The API can give up on matching the schema. Sending the request again usually works.
                send(client, params) ?: send(client, params) ?: throw AnalysisException(AnalysisError.FAILED)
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
    private fun send(client: AnthropicClient, params: MessageCreateParams): MealEstimate? {
        val message = client.beta().messages().create(params)
        return when (message.stopReason().orElse(null)) {
            BetaStopReason.END_TURN -> {
                val text = message.content().lastOrNull { it.isText() }?.asText()?.text() ?: return null
                json.decodeFromString<MealEstimate>(text)
            }
            BetaStopReason.SCHEMA_ENFORCEMENT_FAILED -> null
            BetaStopReason.REFUSAL -> throw AnalysisException(AnalysisError.DECLINED)
            else -> throw AnalysisException(AnalysisError.FAILED)
        }
    }

    private fun request(model: ClaudeModel, jpeg: ByteArray, details: String, eatenGrams: Double?): MessageCreateParams {
        val image = BetaImageBlockParam.builder().source(
            BetaBase64ImageSource.builder()
                .mediaType(BetaBase64ImageSource.MediaType.IMAGE_JPEG)
                .data(Base64.getEncoder().encodeToString(jpeg))
                .build(),
        ).build()
        val text = buildString {
            append("Work out the nutrition from this photo.")
            eatenGrams?.let { append("\nThe person ate $it g in total.") }
            if (details.isNotBlank()) append("\nDetails from the person who ate it:\n${details.trim()}")
        }

        return MessageCreateParams.builder()
            .model(model.id)
            .maxTokens(16_000)
            .system(SYSTEM_PROMPT)
            .outputConfig(
                BetaOutputConfig.builder()
                    .effort(BetaOutputConfig.Effort.MEDIUM)
                    .format(BetaJsonOutputFormat.builder().schema(SCHEMA).build())
                    .build(),
            )
            .addUserMessageOfContentBlockParams(
                listOf(
                    BetaContentBlockParam.ofImage(image),
                    BetaContentBlockParam.ofText(BetaTextBlockParam.builder().text(text).build()),
                ),
            )
            .apply {
                if (model.supportsFallbacks) {
                    addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                    fallbacksDefault()
                }
            }
            .build()
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }

        val SYSTEM_PROMPT = """
            You work out nutrition from a photo or screenshot for a calorie tracking app. Set kind to what it shows.

            meal: food or drink. List each distinct food or drink as its own item with its edible weight in grams, and the calories and
            macros for that whole portion, not per 100 g. Judge portion size from plates, cutlery and packaging, and
            include cooking fat, dressings and sauces that are visible or typical for the dish.
            If the person gives the total amount eaten, the weights must add up to it. If a label is visible next to the
            food, use its values for that food.

            label: a nutrition table on a package, website or app, without the food itself. Read the printed numbers, do
            not estimate them. Return exactly one item with the values for 100 g and grams set to 100, whatever amount the
            person ate, because the app scales it. Treat 100 ml as 100 g. If only values per serving are printed, convert
            them with the serving weight. If that weight is missing too, assume a typical one, set confidence to low and
            say so in note. Use kcal, not kJ, and convert if only kJ is printed. Name the item after the product if its
            name is visible, otherwise after the kind of food.

            none: neither of these. Return no items.

            What the person says about ingredients or amounts takes priority over what the photo suggests.
            Use short everyday item names, in the language of the person's details, or English without any.
            Put the assumption that affects the result most into note, in one short sentence, or leave it empty if there is none.
        """.trimIndent()

        val SCHEMA: BetaJsonOutputFormat.Schema = run {
            fun type(name: String, description: String? = null) =
                listOfNotNull("type" to name, description?.let { "description" to it }).toMap()

            val item = mapOf(
                "name" to type("string"),
                "grams" to type("number", "Edible weight of the portion in grams"),
                "kcal" to type("number", "Kilocalories of the whole portion"),
                "protein_g" to type("number"),
                "carbs_g" to type("number"),
                "fat_g" to type("number"),
            )
            val properties = mapOf(
                "kind" to mapOf("type" to "string", "enum" to listOf("meal", "label", "none")),
                "items" to mapOf(
                    "type" to "array",
                    "items" to mapOf(
                        "type" to "object", "properties" to item, "required" to item.keys.toList(),
                        "additionalProperties" to false,
                    ),
                ),
                "confidence" to mapOf("type" to "string", "enum" to listOf("low", "medium", "high")),
                "note" to type("string"),
            )
            BetaJsonOutputFormat.Schema.builder()
                .putAdditionalProperty("type", JsonValue.from("object"))
                .putAdditionalProperty("properties", JsonValue.from(properties))
                .putAdditionalProperty("required", JsonValue.from(properties.keys.toList()))
                .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                .build()
        }
    }
}
