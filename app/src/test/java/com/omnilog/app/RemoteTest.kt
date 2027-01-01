package com.omnilog.app

import com.omnilog.app.data.remote.AnalysisError
import com.omnilog.app.data.remote.AnalysisException
import com.omnilog.app.data.remote.MealEstimate
import com.omnilog.app.data.remote.ClaudeApi
import com.omnilog.app.data.remote.MealAnalyzer
import com.omnilog.app.data.remote.OpenFoodFactsApi
import com.omnilog.app.data.remote.UsdaApi
import com.omnilog.app.data.repo.NewEntry
import com.omnilog.app.data.repo.toEstimatedFood
import com.omnilog.app.data.settings.ClaudeModel
import com.omnilog.app.domain.EntrySource
import com.omnilog.app.domain.Macros
import com.omnilog.app.ui.ai.AiUi
import com.omnilog.app.ui.ai.toItems
import com.omnilog.app.ui.components.toNumber
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.Locale

class FoodApiTest {
    private var requested = ""
    private fun client(body: String, status: HttpStatusCode = HttpStatusCode.OK) = HttpClient(MockEngine { request ->
        requested = request.url.toString()
        respond(body, status, headersOf("Content-Type", "application/json"))
    }) {
        expectSuccess = true
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; coerceInputValues = true }) }
    }

    @Test fun `search reads hits and skips products without calories`() = runTest {
        val foods = OpenFoodFactsApi(client(
            """{"hits":[
              {"code":"1","product_name":"Skyr","brands":["xx:western-family"],"serving_quantity":"150",
               "nutriments":{"energy-kcal_100g":62.5,"proteins_100g":"11","carbohydrates_100g":4,"fat_100g":0.2,"nova":"x"}},
              {"code":"2","product_name":"No facts","nutriments":{}},
              {"code":"3","product_name":"Only kJ","nutriments":{"energy-kj_100g":418.4}},
              {"code":"4","product_name":null,"nutriments":{"energy-kcal_100g":1}}]}""",
        )).search("skyr")
        assertEquals(listOf("Skyr", "Only kJ"), foods.map { it.name })
        assertEquals("Western Family", foods[0].brand)
        assertEquals(150.0, foods[0].servingG!!, 0.0)
        assertEquals(11.0, foods[0].per100g.protein, 0.0)
        assertEquals(100.0, foods[1].per100g.kcal, 0.01)
    }

    @Test fun `barcode lookup handles found and unknown products`() = runTest {
        val api = OpenFoodFactsApi(client("""{"product":{"code":"301","product_name":"Nutella","brands":"Ferrero, Nutella","nutriments":{"energy-kcal_100g":539}}}"""))
        assertEquals("Ferrero", api.byBarcode("301")!!.brand)
        assertTrue(requested, requested.startsWith("https://world.openfoodfacts.org/api/v2/product/301?fields="))
        assertNull(OpenFoodFactsApi(client("""{"status":0}""", HttpStatusCode.NotFound)).byBarcode("000"))
    }

    @Test fun `product names use the phone language and fall back to German`() = runTest {
        val goldbears = """{"product":{"code":"1","product_name":"Orsetti D'Oro","product_name_de":"Goldbären","nutriments":{"energy-kcal_100g":343}}}"""
        val onlyGerman = """{"product":{"code":"2","product_name":null,"product_name_en":"","product_name_de":"Ketchup","nutriments":{"energy-kcal_100g":77.7}}}"""
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("Goldbären", OpenFoodFactsApi(client(goldbears)).byBarcode("1")!!.name)
            Locale.setDefault(Locale.US)
            assertEquals("Orsetti D'Oro", OpenFoodFactsApi(client(goldbears)).byBarcode("1")!!.name)
            assertEquals("Ketchup", OpenFoodFactsApi(client(onlyGerman)).byBarcode("2")!!.name)
            OpenFoodFactsApi(client("""{"hits":[]}""")).search("käse")
            assertTrue(requested, requested.contains("langs=en%2Cde") && requested.contains("product_name_de"))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test fun `usda falls back to other energy values`() = runTest {
        val foods = UsdaApi(client(
            """{"foods":[{"fdcId":7,"description":"Bananas, raw","foodNutrients":[
              {"nutrientId":2047,"value":98},{"nutrientId":1003,"value":0.74},{"nutrientId":1005,"value":23.0},{"nutrientId":1004,"value":0.29}]},
              {"fdcId":8,"description":"No energy","foodNutrients":[]}]}""",
        )).search("banana", null)
        assertEquals(1, foods.size)
        assertEquals(98.0, foods[0].per100g.kcal, 0.0)
        assertEquals(23.0, foods[0].per100g.carbs, 0.0)
    }

    @Test fun `an exhausted request limit is an error, not an empty result`() = runTest {
        try {
            UsdaApi(client("""{"error":{"code":"OVER_RATE_LIMIT"}}""", HttpStatusCode.TooManyRequests)).search("x", null)
            fail("expected an exception")
        } catch (e: ClientRequestException) {
            assertEquals(429, e.response.status.value)
        }
    }
}

class MealAnalyzerTest {
    private val server = MockWebServer()
    private val photo = byteArrayOf(1, 2, 3)
    private val estimate = """{"kind":"meal","items":[{"name":"Rice","grams":200,"kcal":260,"protein_g":5.4,"carbs_g":57,"fat_g":0.6}],"confidence":"medium","note":"Assumed cooked weight."}"""

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun enqueue(stop: String, text: String?) {
        val content = if (text == null) "[]" else """[{"type":"text","text":${Json.encodeToString(text)},"citations":null}]"""
        reply(200, """{"id":"msg_1","type":"message","role":"assistant","model":"claude-opus-5-6","content":$content,"stop_reason":"$stop","stop_sequence":null,"usage":{"input_tokens":1,"output_tokens":1}}""")
    }
    private fun reply(code: Int, body: String) =
        server.enqueue(MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").addHeader("x-should-retry", "false").body(body).build())

    private suspend fun analyze(model: ClaudeModel = ClaudeModel.OPUS, details: String = "200 g rice", eaten: Double? = null, photo: ByteArray? = this.photo) =
        MealAnalyzer(ClaudeApi(server.url("/").toString().trimEnd('/'))).analyze("test-key", model, photo, details, eaten)

    private suspend fun assertFails(expected: AnalysisError) {
        try {
            analyze()
            fail("expected $expected")
        } catch (e: AnalysisException) {
            assertEquals(expected, e.error)
        }
    }

    @Test fun `sends photo, details and schema and reads the estimate`() = runTest {
        enqueue("end_turn", estimate)
        val result = analyze()
        assertEquals("Rice", result.items.single().name)
        assertEquals(MealEstimate.Confidence.MEDIUM, result.confidence)

        val request = server.takeRequest()
        assertTrue(request.target, request.target.startsWith("/v1/messages"))
        assertEquals("Bearer test-key", request.headers["Authorization"])
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("claude-opus-5-6", body["model"]!!.jsonPrimitive.content)
        assertEquals("default", body["fallbacks"]!!.jsonPrimitive.content)
        val content = body["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        val source = content[0].jsonObject["source"]!!.jsonObject
        assertEquals("AQID", source["data"]!!.jsonPrimitive.content)
        assertEquals("image/jpeg", source["media_type"]!!.jsonPrimitive.content)
        assertTrue(content[1].jsonObject["text"]!!.jsonPrimitive.content.contains("200 g rice"))
        val format = body["output_config"]!!.jsonObject["format"]!!.jsonObject
        assertEquals("json_schema", format["type"]!!.jsonPrimitive.content)
        assertFalse(format["schema"]!!.jsonObject["additionalProperties"]!!.jsonPrimitive.boolean)
    }

    @Test fun `sends the amount eaten and reads a label`() = runTest {
        enqueue("end_turn", """{"kind":"label","items":[{"name":"Granola","grams":100,"kcal":450,"protein_g":9.5,"carbs_g":60,"fat_g":18}],"confidence":"high","note":""}""")
        val result = analyze(details = "", eaten = 45.0)
        assertEquals(MealEstimate.Kind.LABEL, result.kind)
        val sent = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray[1]
        val text = sent.jsonObject["text"]!!.jsonPrimitive.content
        assertTrue(text, text.contains("45.0 g in total") && !text.contains("Details"))
    }

    @Test fun `without a photo only the description is sent`() = runTest {
        enqueue("end_turn", estimate)
        assertEquals("Rice", analyze(details = " 200 g rice and a cola\n", photo = null).items.single().name)
        val body = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        val content = body["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray.single().jsonObject
        assertEquals("200 g rice and a cola", content["text"]!!.jsonPrimitive.content)
        val prompt = body["system"].toString()
        assertTrue(prompt, prompt.contains("what a person writes") && !prompt.contains("photo"))
        val kinds = body["output_config"]!!.jsonObject["format"]!!.jsonObject["schema"]!!.jsonObject["properties"]!!.jsonObject["kind"]!!.jsonObject["enum"]!!
        assertEquals(listOf("meal", "none"), kinds.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test fun `haiku is asked without server-side fallbacks`() = runTest {
        enqueue("end_turn", estimate)
        analyze(ClaudeModel.HAIKU)
        assertFalse(server.takeRequest().body!!.utf8().contains("fallbacks"))
    }

    @Test fun `retries once when the schema could not be met`() = runTest {
        enqueue("schema_enforcement_failed", null)
        enqueue("end_turn", estimate)
        assertEquals(1, analyze().items.size)
        assertEquals(2, server.requestCount)
    }

    @Test fun `reports refusals, truncation and API errors`() = runTest {
        enqueue("refusal", null)
        assertFails(AnalysisError.DECLINED)
        enqueue("max_tokens", """{"kind":""")
        assertFails(AnalysisError.FAILED)
        reply(401, """{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}""")
        assertFails(AnalysisError.INVALID_KEY)
        reply(429, """{"type":"error","error":{"type":"rate_limit_error","message":"slow down"}}""")
        assertFails(AnalysisError.RATE_LIMITED)
    }
}

class EstimatedFoodTest {
    private val macros = Macros(300.0, 15.0, 30.0, 12.0)

    @Test fun `an estimate is kept per 100 g under its name`() {
        val food = NewEntry(" Ärger-Döner ", 300.0, macros, EntrySource.AI).toEstimatedFood()!!
        assertEquals("AI:ärger-döner", food.key)
        assertEquals("Ärger-Döner", food.name)
        assertEquals(Macros(100.0, 5.0, 10.0, 4.0), food.per100g)
    }

    @Test fun `an estimate without an amount is not kept`() {
        assertNull(NewEntry("Soup", null, macros, EntrySource.AI).toEstimatedFood())
        assertNull(NewEntry("Soup", 0.0, macros, EntrySource.AI).toEstimatedFood())
    }
}

class EstimateItemsTest {
    private fun estimate(kind: MealEstimate.Kind, vararg items: MealEstimate.Item) =
        MealEstimate(kind, items.toList(), MealEstimate.Confidence.HIGH, "")
    private val granola = MealEstimate.Item("Granola", 100.0, 450.0, 9.5, 60.0, 18.0)

    @Test fun `label values are scaled to the amount eaten`() {
        val form = estimate(MealEstimate.Kind.LABEL, granola).toItems(40.0).single().form
        assertEquals(
            listOf(40.0, 180.0, 3.8, 24.0, 7.2),
            listOf(form.amount, form.kcal, form.protein, form.carbs, form.fat).map { it.toNumber() },
        )
    }

    @Test fun `a label without an amount cannot be saved until one is entered`() {
        val item = estimate(MealEstimate.Kind.LABEL, granola).toItems(null).single()
        val ui = AiUi(items = listOf(item), isLabel = true)
        assertTrue(ui.amountMissing)
        assertFalse(ui.canSave)
        val filled = item.copy(form = item.form.withAmount("200", item.base))
        assertEquals(900.0, filled.form.kcal.toNumber()!!, 0.0)
        assertTrue(ui.copy(items = listOf(filled)).canSave)
    }

    @Test fun `an analysis needs a description when there is no photo`() {
        assertFalse(AiUi(details = "  ").canAnalyze)
        assertTrue(AiUi(details = "an apple").canAnalyze)
        assertFalse(AiUi(details = "an apple", analyzing = true).canAnalyze)
    }

    @Test fun `a plate keeps its estimated weights unless the total is known`() {
        val plate = estimate(
            MealEstimate.Kind.MEAL, MealEstimate.Item("Rice", 200.0, 260.0, 5.4, 57.0, 0.6),
            MealEstimate.Item("Chicken", 100.0, 200.0, 30.0, 0.0, 8.0),
        )
        assertEquals(listOf(200.0, 100.0), plate.toItems(null).map { it.form.amount.toNumber() })
        assertEquals(listOf(300.0, 150.0), plate.toItems(450.0).map { it.form.amount.toNumber() })
        assertEquals(690.0, AiUi(items = plate.toItems(450.0)).total.kcal, 0.0)
    }
}
