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
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import javax.inject.Inject

/** Open Food Facts: packaged products, free, no key. Data is community maintained, so every field may be missing. */
class OpenFoodFactsApi @Inject constructor(private val http: HttpClient) {

    suspend fun search(query: String): List<FoodItem> =
        http.get("https://search.openfoodfacts.org/search") {
            parameter("q", query)
            parameter("page_size", 30)
            parameter("fields", FIELDS)
        }.body<SearchResponse>().hits.mapNotNull { it.toFood() }

    /** Null if the product is unknown or has no nutrition facts. */
    suspend fun byBarcode(barcode: String): FoodItem? {
        val response = try {
            http.get {
                url("https://world.openfoodfacts.org/api/v2/product/")
                url { appendPathSegments(barcode) }
                parameter("fields", FIELDS)
            }
        } catch (e: ClientRequestException) {
            if (e.response.status == HttpStatusCode.NotFound) return null
            throw e
        }
        return response.body<ProductResponse>().product?.toFood()
    }

    @Serializable private data class SearchResponse(val hits: List<Product> = emptyList())
    @Serializable private data class ProductResponse(val product: Product? = null)

    @Serializable
    private data class Product(
        val code: String? = null,
        @SerialName("product_name") val name: String? = null,
        val brands: JsonElement? = null, // An array in the search API, a string in the product API.
        val nutriments: Map<String, JsonElement> = emptyMap(),
        @SerialName("serving_quantity") val servingQuantity: JsonElement? = null, // Number or string.
        @SerialName("image_front_small_url") val image: String? = null,
    ) {
        fun toFood(): FoodItem? {
            val code = code?.takeIf { it.isNotBlank() } ?: return null
            val name = name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val kcal = number("energy-kcal_100g") ?: number("energy-kj_100g")?.div(4.184) ?: return null
            return FoodItem(
                source = FoodSource.OFF, externalId = code, name = name, brand = brand(),
                per100g = Macros(
                    kcal, number("proteins_100g") ?: 0.0, number("carbohydrates_100g") ?: 0.0, number("fat_100g") ?: 0.0,
                ),
                servingG = servingQuantity.asNumber()?.takeIf { it > 0 },
                imageUrl = image,
            )
        }

        private fun number(key: String) = nutriments[key].asNumber()?.takeIf { it >= 0 }

        private fun brand(): String? {
            val raw = when (brands) {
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
        const val FIELDS = "code,product_name,brands,nutriments,serving_quantity,image_front_small_url"
        fun JsonElement?.asNumber(): Double? =
            (this as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
    }
}
