package com.omnilog.app.data.repo

import android.content.Context
import com.omnilog.app.domain.FoodItem
import com.omnilog.app.domain.FoodSource
import com.omnilog.app.domain.Macros
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Unbranded foods and dishes from the German nutrient database (BLS), part of the app and searchable offline. */
@Singleton
class BasicFoods @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val table by lazy { context.assets.open(FILE).bufferedReader().useLines { BlsTable(it) } }

    suspend fun search(query: String): List<FoodItem> = withContext(Dispatchers.Default) {
        table.search(query, germanFirst = Locale.getDefault().language == "de")
    }

    companion object {
        const val FILE = "foods/bls_4_0.tsv"
    }
}

/** Tab-separated lines of code, German name, English name, kcal, protein, carbs and fat. Lines with # are comments. */
class BlsTable(lines: Sequence<String>) {
    private class Food(val code: String, val german: Name, val english: Name, val per100g: Macros)

    private val foods = lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
        val (code, german, english) = line.split('\t')
        val (kcal, protein, carbs, fat) = line.split('\t').drop(3).map { it.toDouble() }
        Food(code, Name(german), Name(english), Macros(kcal, protein, carbs, fat))
    }.toList()

    val size get() = foods.size

    /** Best matches first. The other language only counts for foods without a match in the phone's language. */
    fun search(query: String, germanFirst: Boolean, limit: Int = 40): List<FoodItem> {
        val typed = words(query.replace('-', ' '))
        if (typed.isEmpty()) return emptyList()
        val variants = listOf(typed, typed.flatMap { SYNONYMS[it] ?: listOf(it) }).distinct().map { it.map(::Term) }
        fun score(name: Name) = variants.mapNotNull(name::score).minOrNull()
        return foods.mapNotNull { food ->
            val (first, second) = if (germanFirst) food.german to food.english else food.english to food.german
            score(first)?.let { Match(food, first, it) } ?: score(second)?.let { Match(food, second, it + 1) }
        }.sortedWith(compareBy({ it.score }, { !it.name.plain }, { it.name.text.length }, { it.name.text })).take(limit).map {
            FoodItem(source = FoodSource.BLS, externalId = it.food.code, name = it.name.text, per100g = it.food.per100g)
        }
    }

    private class Match(val food: Food, val name: Name, val score: Int)

    private class Term(val text: String) {
        /** Singular forms of a plural such as Bananen or Kartoffeln. They only count as whole words. */
        val stems = ENDINGS.filter { text.length - it.length >= 4 && text.endsWith(it) }.map { text.removeSuffix(it) }
    }

    private class Name(val text: String) {
        private val words = words(text)
        private val joined = words.joinToString("").replace("-", "")
        /** From here on the name lists ingredients or side dishes: "Vollkornbrot mit Quark". */
        private val extras = words.indexOfFirst { it in LINKS }.let { if (it < 0) words.size else it }
        /** Simply raw or cooked, which is what people usually mean. */
        val plain = words.any { it in PLAIN }

        /** Sum over all terms, lower is better. Null if one of them is missing. */
        fun score(terms: List<Term>): Int? {
            // "Haferflocken" also finds "Hafer Flocken".
            if (joined == terms.joinToString("") { it.text }) return 0
            return terms.sumOf { score(it) ?: return null }
        }

        private fun score(term: Term): Int? = words.withIndex().mapNotNull { (i, word) ->
            val later = if (i == 0) 0 else if (i < extras) 1 else 4
            when {
                word == term.text || word in term.stems -> 1 + later
                // The last part of a German compound says what it is: Vollmilch is milk, Milchreis is not.
                word.endsWith(term.text) -> 2 + later
                word.startsWith(term.text) -> 3 + later
                term.text in word -> 4 + later
                else -> null
            }
        }.minOrNull() ?: if (joined.startsWith(term.text)) 2 else if (term.text in joined) 8 else null
    }

    private companion object {
        val LINKS = setOf("mit", "aus", "in", "im", "und", "auf", "with", "and", "of", "from")
        val PLAIN = setOf("roh", "gekocht", "raw", "boiled")
        /** Everyday words the BLS spells or names differently, in the form [words] returns. */
        val SYNONYMS = mapOf(
            "nudel" to listOf("teigwaren"), "nudeln" to listOf("teigwaren"), "spaghetti" to listOf("teigwaren"),
            "brokkoli" to listOf("broccoli"), "huttenkase" to listOf("korniger", "frischkase"),
            "rinderhack" to listOf("rind", "hackfleisch"), "hack" to listOf("hackfleisch"),
            "putenbrust" to listOf("pute", "brust"), "huhnchen" to listOf("hahnchen"), "lachsfilet" to listOf("lachs"),
        )
        val ENDINGS = listOf("en", "er", "n", "e", "s")
        val ACCENTS = Regex("\\p{M}+")
        /** Not the hyphen: a "Käse-Schinken-Hörnchen" is one thing and not cheese. */
        val SEPARATORS = Regex("[^\\p{L}\\p{N}-]+")

        /** Lower case without accents, so "Hahnchen" and "Äpfel" find Hähnchen and Apfel. */
        fun words(text: String): List<String> =
            Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(ACCENTS, "").replace("ß", "ss")
                .split(SEPARATORS).filter { it.isNotEmpty() }
    }
}
