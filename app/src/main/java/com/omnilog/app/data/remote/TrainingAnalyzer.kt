package com.omnilog.app.data.remote

import com.omnilog.app.data.repo.Workout
import com.omnilog.app.data.settings.ClaudeModel
import com.omnilog.app.domain.Sex
import kotlinx.serialization.Serializable

/** [kcal] is the energy on top of resting. 0 means the training contains no physical activity. */
@Serializable
data class BurnEstimate(val kcal: Int, val note: String)

/** What the estimate needs to know about the person. */
data class Body(val sex: Sex, val age: Int, val heightCm: Double, val weightKg: Double?)

/** Lets the Claude API estimate the energy a training took, from its sets and the person's notes. */
class TrainingAnalyzer(private val api: ClaudeApi) {

    suspend fun estimate(apiKey: String, model: ClaudeModel, workout: Workout, note: String, body: Body): BurnEstimate {
        val estimate = api.ask(
            apiKey, model, PROMPT, SCHEMA, listOf(ClaudeApi.text(describe(workout, note, body))), BurnEstimate.serializer(),
        )
        if (estimate.kcal !in 0..MAX_KCAL) throw AnalysisException(AnalysisError.FAILED)
        return estimate
    }

    internal companion object {
        /** More than an ultramarathon. Anything above is a mistake and must not end up in the goal. */
        const val MAX_KCAL = 10_000

        fun describe(workout: Workout, note: String, body: Body) = buildString {
            append("Person: ${body.sex.name.lowercase()}, ${body.age} years, ${body.heightCm} cm")
            body.weightKg?.let { append(", $it kg") }
            append("\nTraining: ${workout.entity.planName}")
            workout.exercises.forEach { log ->
                append("\n- ${log.exercise.name}: ")
                append(log.sets.joinToString { "${it.reps} x ${it.weightKg} kg" }.ifEmpty { "planned, no sets logged" })
            }
            if (note.isNotBlank()) append("\nNotes from the person:\n${note.trim()}")
        }

        val PROMPT = """
            You estimate how many kilocalories a person burned in one training, for a calorie tracking app. The app adds the
            number to a daily goal that already covers resting metabolism and everyday movement. So give only the extra
            energy of the training, without what the person would have burned at rest in the same time.

            Sets are given as repetitions x weight. 0 kg means bodyweight only. Use the duration from the notes if there is
            one. Otherwise work it out from the number of sets with ordinary breaks. Leave out exercises without logged sets,
            unless no exercise has any. Then assume the plan was done as usual.
            The notes can add activities such as running or cycling, or say how long or how hard it was. Count every
            activity once. If the person states calories burned, for example from a watch, use them for that activity.
            Be realistic: strength training burns less than most people think.

            Set kcal to 0 if neither the exercises nor the notes contain any physical activity.
            Put the assumption that affects the result most into note, in one short sentence, in the language of the notes,
            or English without any.
        """.trimIndent()

        val SCHEMA = ClaudeApi.schema(
            mapOf(
                "kcal" to ClaudeApi.type("integer", "Kilocalories burned on top of resting"),
                "note" to ClaudeApi.type("string"),
            ),
        )
    }
}
