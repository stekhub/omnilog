package com.omnilog.app.data.remote

import com.omnilog.app.domain.FoodItem
import com.omnilog.app.domain.FoodSource
import com.omnilog.app.domain.Macros
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.url
import io.ktor.http.HttpStatusCode
import io.ktor.http.appendPathSegments
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.util.Locale
import javax.inject.Inject

/** Open Food Facts: packaged products, free, no key. Data is community maintained, so every field may be missing. */
class OpenFoodFactsApi @Inject constructor(private val http: HttpClient) {

    suspend fun search(query: String): List<FoodItem> =
        http.get("https://search.openfoodfacts.org/search") {
            parameter("q", query)
            parameter("langs", languages().joinToString(","))
            parameter("page_size", 30)
            parameter("fields", fields())
        }.body<SearchResponse>().hits.mapNotNull { Product(it).toFood() }

    /** Null if the product is unknown or has no nutrition facts. */
    suspend fun byBarcode(barcode: String): FoodItem? {
        val response = try {
            http.get {
                url("https://world.openfoodfacts.org/api/v2/product/")
                url { appendPathSegments(barcode) }
                parameter("fields", fields())
            }
        } catch (e: ClientRequestException) {
            if (e.response.status == HttpStatusCode.NotFound) return null
            throw e
        }
        return response.body<ProductResponse>().product?.let { Product(it).toFood() }
    }

    @Serializable private data class SearchResponse(val hits: List<JsonObject> = emptyList())
    @Serializable private data class ProductResponse(val product: JsonObject? = null)

    private class Product(private val json: JsonObject) {
        private val nutriments = json["nutriments"] as? JsonObject

        fun toFood(): FoodItem? {
            val code = text("code") ?: return null
            val name = name() ?: return null
            val kcal = number("energy-kcal_100g") ?: number("energy-kj_100g")?.div(4.184) ?: return null
            return FoodItem(
                source = FoodSource.OFF, externalId = code, name = name, brand = brand(),
                per100g = Macros(
                    kcal, number("proteins_100g") ?: 0.0, number("carbohydrates_100g") ?: 0.0, number("fat_100g") ?: 0.0,
                ),
                servingG = json["serving_quantity"].asNumber()?.takeIf { it > 0 },
                imageUrl = text("image_front_small_url"),
            )
        }

        /** In the phone's language if there is one. Some products only have a name in one language. */
        private fun name(): String? = text("product_name_${phoneLanguage()}") ?: text("product_name")
            ?: languages().firstNotNullOfOrNull { text("product_name_$it") }

        private fun text(key: String) = (json[key] as? JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null }
        private fun number(key: String) = nutriments?.get(key).asNumber()?.takeIf { it >= 0 }

        private fun brand(): String? {
            // An array in the search API, a string in the product API.
            val raw = when (val brands = json["brands"]) {
                is JsonArray -> (brands.firstOrNull() as? JsonPrimitive)?.contentOrNull
                is JsonPrimitive -> brands.contentOrNull?.substringBefore(',')
                else -> null
            } ?: return null
            // The search API returns normalised tags such as "xx:western-family".
            val tag = raw.substringAfter(':', missingDelimiterValue = "")
            val clean = if (tag.isEmpty()) raw else tag.split('-', ' ').filter { it.isNotEmpty() }
                .joinToString(" ") { word -> word.lowercase().replaceFirstChar(Char::uppercase) }
            return clean.trim().ifEmpty { null }
        }
    }

    private companion object {
        fun phoneLanguage(): String = Locale.getDefault().language
        /** German is always included, so German products are found with the phone set to another language too. */
        fun languages() = listOf(phoneLanguage(), "de", "en").distinct()
        fun fields() = "code,product_name,${languages().joinToString(",") { "product_name_$it" }},brands,nutriments," +
            "serving_quantity,image_front_small_url"
        fun JsonElement?.asNumber(): Double? =
            (this as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
    }
}
