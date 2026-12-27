package com.omnilog.app.data.remote

import com.omnilog.app.domain.FoodItem
import com.omnilog.app.domain.FoodSource
import com.omnilog.app.domain.Macros
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import kotlinx.serialization.Serializable
import javax.inject.Inject

/** USDA FoodData Central: generic, unbranded foods such as "banana, raw". */
class UsdaApi @Inject constructor(private val http: HttpClient) {

    /** Without a personal [apiKey] the shared demo key is used, which allows only a few requests per hour. */
    suspend fun search(query: String, apiKey: String?): List<FoodItem> =
        http.get("https://api.nal.usda.gov/fdc/v1/foods/search") {
            header("X-Api-Key", apiKey ?: "DEMO_KEY")
            parameter("query", query)
            parameter("dataType", "Foundation,SR Legacy")
            parameter("pageSize", 20)
        }.body<Response>().foods.mapNotNull { it.toFood() }

    @Serializable private data class Response(val foods: List<Food> = emptyList())
    @Serializable private data class Nutrient(val nutrientId: Int = 0, val value: Double? = null)

    @Serializable
    private data class Food(
        val fdcId: Long, val description: String, val foodNutrients: List<Nutrient> = emptyList(),
    ) {
        private fun nutrient(vararg ids: Int): Double? =
            ids.asList().firstNotNullOfOrNull { id -> foodNutrients.firstOrNull { it.nutrientId == id }?.value }

        fun toFood(): FoodItem? {
            // 1008 is energy in kcal. Foundation foods often only have the Atwater variants 2048 and 2047.
            val kcal = nutrient(1008, 2048, 2047) ?: return null
            return FoodItem(
                source = FoodSource.USDA, externalId = fdcId.toString(), name = description,
                per100g = Macros(kcal, nutrient(1003) ?: 0.0, nutrient(1005) ?: 0.0, nutrient(1004) ?: 0.0),
            )
        }
    }
}
