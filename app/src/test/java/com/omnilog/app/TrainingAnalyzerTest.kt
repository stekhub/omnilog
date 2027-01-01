package com.omnilog.app

import com.omnilog.app.data.db.SetRow
import com.omnilog.app.data.db.WorkoutEntity
import com.omnilog.app.data.remote.AnalysisError
import com.omnilog.app.data.remote.AnalysisException
import com.omnilog.app.data.remote.Body
import com.omnilog.app.data.remote.BurnEstimate
import com.omnilog.app.data.remote.ClaudeApi
import com.omnilog.app.data.remote.TrainingAnalyzer
import com.omnilog.app.data.repo.ExerciseLog
import com.omnilog.app.data.repo.ExerciseRef
import com.omnilog.app.data.repo.Workout
import com.omnilog.app.data.settings.ClaudeModel
import com.omnilog.app.domain.Sex
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class TrainingAnalyzerTest {
    private val server = MockWebServer()
    private val body = Body(Sex.MALE, 34, 182.0, 83.25)
    private val workout = Workout(
        WorkoutEntity(1, 20_000, 1, "Legs", 0),
        listOf(
            ExerciseLog(ExerciseRef(1, "Squat"), listOf(SetRow(1, 1, 1, "Squat", 0, 8, 112.5), SetRow(2, 1, 1, "Squat", 1, 6, 115.0))),
            ExerciseLog(ExerciseRef(2, "Lunges"), emptyList()),
        ),
    )

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private suspend fun estimate(answer: String, note: String = ""): BurnEstimate {
        server.enqueue(
            MockResponse.Builder().addHeader("Content-Type", "application/json").body(
                """{"id":"msg_1","type":"message","role":"assistant","model":"claude-opus-5-6","content":[{"type":"text","text":${Json.encodeToString(answer)},"citations":null}],"stop_reason":"end_turn","stop_sequence":null,"usage":{"input_tokens":1,"output_tokens":1}}""",
            ).build(),
        )
        return TrainingAnalyzer(ClaudeApi(server.url("/").toString().trimEnd('/')))
            .estimate("test-key", ClaudeModel.OPUS, workout, note, body)
    }

    @Test fun `sends sets, notes and body and reads the estimate`() = runTest {
        val result = estimate("""{"kcal":320,"note":"Assumed 60 minutes."}""", note = " then 20 min cycling\n")
        assertEquals(BurnEstimate(320, "Assumed 60 minutes."), result)

        val request = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        val content = request["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray.single().jsonObject
        assertEquals(
            """
                Person: male, 34 years, 182.0 cm, 83.25 kg
                Training: Legs
                - Squat: 8 x 112.5 kg, 6 x 115.0 kg
                - Lunges: planned, no sets logged
                Notes from the person:
                then 20 min cycling
            """.trimIndent(),
            content["text"]!!.jsonPrimitive.content,
        )
        assertTrue(request["system"].toString().contains("only the extra"))
        val schema = request["output_config"]!!.jsonObject["format"]!!.jsonObject["schema"]!!.jsonObject
        assertEquals(setOf("kcal", "note"), schema["properties"]!!.jsonObject.keys)
    }

    @Test fun `notes and weight are left out when missing`() {
        val text = TrainingAnalyzer.describe(workout, "  ", body.copy(weightKg = null))
        assertTrue(text, text.startsWith("Person: male, 34 years, 182.0 cm\n"))
        assertFalse(text, text.contains("Notes"))
    }

    @Test fun `impossible numbers are refused`() = runTest {
        for (kcal in listOf(-5, 50_000)) try {
            estimate("""{"kcal":$kcal,"note":""}""")
            fail("expected an exception for $kcal")
        } catch (e: AnalysisException) {
            assertEquals(AnalysisError.FAILED, e.error)
        }
    }
}
