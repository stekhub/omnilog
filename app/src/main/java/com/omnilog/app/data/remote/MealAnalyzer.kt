package com.omnilog.app.data.remote

import com.anthropic.models.beta.messages.BetaBase64ImageSource
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaImageBlockParam
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.omnilog.app.data.settings.ClaudeModel
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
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

/**
 * Sends a photo of a meal or a nutrition label, or just a description in words, to the Claude API and returns calories
 * and macros as structured JSON.
 */
class MealAnalyzer(private val api: ClaudeApi) {

    /** Without [jpeg] the estimate rests on [details] alone. */
    suspend fun analyze(
        apiKey: String, model: ClaudeModel, jpeg: ByteArray?, details: String, eatenGrams: Double? = null,
    ): MealEstimate {
        val text = if (jpeg == null) details.trim() else buildString {
            append("Work out the nutrition from this photo.")
            eatenGrams?.let { append("\nThe person ate $it g in total.") }
            if (details.isNotBlank()) append("\nDetails from the person who ate it:\n${details.trim()}")
        }
        val content = listOfNotNull(
            jpeg?.let { BetaContentBlockParam.ofImage(image(it)) },
            ClaudeApi.text(text),
        )
        return api.ask(
            apiKey, model, if (jpeg == null) TEXT_PROMPT else PHOTO_PROMPT, if (jpeg == null) TEXT_SCHEMA else PHOTO_SCHEMA,
            content, MealEstimate.serializer(),
        )
    }

    private fun image(jpeg: ByteArray) = BetaImageBlockParam.builder().source(
        BetaBase64ImageSource.builder()
            .mediaType(BetaBase64ImageSource.MediaType.IMAGE_JPEG)
            .data(Base64.getEncoder().encodeToString(jpeg))
            .build(),
    ).build()

    private companion object {
        val PHOTO_PROMPT = """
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

        val TEXT_PROMPT = """
            You work out nutrition for a calorie tracking app from what a person writes about one or more things they ate
            or drank. Set kind to meal, or to none with no items if the text names nothing to eat or drink.

            List each food or drink as its own item with its edible weight in grams, and the calories and macros for that
            whole portion, not per 100 g. Keep a dish together as one item unless the person lists its parts. Count 1 ml of
            a drink as 1 g.

            Use every amount the person gives, and turn pieces, slices, cups and spoons into grams. Without an amount,
            assume one ordinary serving. Take weights as the weight eaten, so cooked for rice, pasta and meat, unless the
            person says raw or dry. If they state calories or macros, use those. For brands and restaurants, use that
            product's usual values. Include the fat, dressing or sauce that normally belongs to a dish, but do not add any
            to food that is eaten plain.

            Set confidence to high if foods and amounts are clear, to medium if you had to assume some amounts, and to low
            if most of it is a guess.
            Use short everyday item names in the language the person wrote in.
            Put the assumption that affects the result most into note, in one short sentence in that language, or leave it
            empty if there is none.
        """.trimIndent()

        val PHOTO_SCHEMA = schema("meal", "label", "none")
        val TEXT_SCHEMA = schema("meal", "none")

        fun schema(vararg kinds: String): BetaJsonOutputFormat.Schema {
            val item = mapOf(
                "name" to ClaudeApi.type("string"),
                "grams" to ClaudeApi.type("number", "Edible weight of the portion in grams"),
                "kcal" to ClaudeApi.type("number", "Kilocalories of the whole portion"),
                "protein_g" to ClaudeApi.type("number"),
                "carbs_g" to ClaudeApi.type("number"),
                "fat_g" to ClaudeApi.type("number"),
            )
            val properties = mapOf(
                "kind" to mapOf("type" to "string", "enum" to kinds.toList()),
                "items" to mapOf(
                    "type" to "array",
                    "items" to mapOf(
                        "type" to "object", "properties" to item, "required" to item.keys.toList(),
                        "additionalProperties" to false,
                    ),
                ),
                "confidence" to mapOf("type" to "string", "enum" to listOf("low", "medium", "high")),
                "note" to ClaudeApi.type("string"),
            )
            return ClaudeApi.schema(properties)
        }
    }
}
