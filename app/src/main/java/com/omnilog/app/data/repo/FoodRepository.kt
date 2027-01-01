package com.omnilog.app.data.repo

import android.util.Log
import com.omnilog.app.data.db.FoodDao
import com.omnilog.app.data.db.FoodEntity
import com.omnilog.app.data.db.FoodEntryEntity
import com.omnilog.app.data.remote.OpenFoodFactsApi
import com.omnilog.app.data.remote.UsdaApi
import com.omnilog.app.data.settings.SettingsRepository
import com.omnilog.app.domain.EntrySource
import com.omnilog.app.domain.FoodItem
import com.omnilog.app.domain.FoodSource
import com.omnilog.app.domain.Macros
import com.omnilog.app.domain.Meal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** [failed] lists sources that could not be reached, so partial results are still shown. */
data class SearchResult(val foods: List<FoodItem>, val failed: Set<FoodSource>)

data class NewEntry(val name: String, val amountG: Double?, val macros: Macros, val source: EntrySource)

@Singleton
class FoodRepository @Inject constructor(
    private val dao: FoodDao,
    private val off: OpenFoodFactsApi,
    private val usda: UsdaApi,
    private val basics: BasicFoods,
    private val settings: SettingsRepository,
) {
    fun entries(day: LocalDate): Flow<List<FoodEntryEntity>> = dao.entries(day.toEpochDay())
    fun macrosPerDay(from: LocalDate, to: LocalDate) = dao.macrosPerDay(from.toEpochDay(), to.toEpochDay())
    fun recent(query: String) = dao.recent(query.trim()).map { list -> list.map { it.toItem() } }
    fun favorites(query: String) = dao.favorites(query.trim()).map { list -> list.map { it.toItem() } }

    /** Foods that come with the app, without going online. */
    suspend fun basicFoods(query: String): List<FoodItem> = basics.search(query)

    suspend fun search(query: String): SearchResult = coroutineScope {
        val generic = async { attempt { usda.search(query, settings.usdaKey()) } }
        val packaged = async { attempt { off.search(query) } }
        val a = generic.await()
        val b = packaged.await()
        SearchResult(
            foods = interleave(basicFoods(query), a.getOrDefault(emptyList()), b.getOrDefault(emptyList())).distinctBy { it.key },
            failed = buildSet {
                if (a.isFailure) add(FoodSource.USDA)
                if (b.isFailure) add(FoodSource.OFF)
            },
        )
    }

    suspend fun byBarcode(barcode: String): FoodItem? =
        dao.find(FoodSource.OFF, barcode)?.toItem() ?: off.byBarcode(barcode)

    suspend fun addFood(day: LocalDate, meal: Meal, food: FoodItem, grams: Double) {
        val now = System.currentTimeMillis()
        val id = upsert(food) { it.copy(lastAmountG = grams, lastUsedAt = now) }
        val m = food.macrosFor(grams)
        dao.insertEntries(listOf(entry(day, meal, NewEntry(food.name, grams, m, EntrySource.FOOD), id, now)))
    }

    suspend fun addEntries(day: LocalDate, meal: Meal, entries: List<NewEntry>) {
        val now = System.currentTimeMillis()
        dao.insertEntries(entries.map { entry(day, meal, it, null, now) })
    }

    /** Also keeps each item that has an amount in the history. The same name again replaces the earlier estimate. */
    suspend fun addEstimate(day: LocalDate, meal: Meal, entries: List<NewEntry>) {
        val now = System.currentTimeMillis()
        dao.insertEntries(
            entries.map { e ->
                val food = e.toEstimatedFood()
                val id = food?.let {
                    upsert(it) { old ->
                        it.toEntity().copy(id = old.id, favorite = old.favorite, lastAmountG = e.amountG, lastUsedAt = now)
                    }
                }
                entry(day, meal, e, id, now)
            },
        )
    }

    suspend fun setFavorite(food: FoodItem, favorite: Boolean) {
        upsert(food) { it.copy(favorite = favorite) }
    }

    suspend fun update(entry: FoodEntryEntity) = dao.updateEntry(entry)
    suspend fun delete(entry: FoodEntryEntity) = dao.deleteEntry(entry.id)
    suspend fun restore(entry: FoodEntryEntity) = dao.insertEntries(listOf(entry))

    private suspend fun upsert(food: FoodItem, change: (FoodEntity) -> FoodEntity): Long {
        val existing = dao.find(food.source, food.externalId)
        if (existing != null) {
            dao.update(change(existing))
            return existing.id
        }
        return dao.insert(change(food.toEntity()))
    }

    private fun entry(day: LocalDate, meal: Meal, e: NewEntry, foodId: Long?, now: Long) = FoodEntryEntity(
        day = day.toEpochDay(), meal = meal, foodId = foodId, source = e.source, name = e.name, amountG = e.amountG,
        kcal = e.macros.kcal, protein = e.macros.protein, carbs = e.macros.carbs, fat = e.macros.fat, createdAt = now,
    )

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("FoodRepository", "Food search failed: $e")
        Result.failure(e)
    }

    private fun <T> interleave(vararg lists: List<T>): List<T> = buildList {
        for (i in 0 until lists.maxOf { it.size }) lists.forEach { list -> list.getOrNull(i)?.let(::add) }
    }
}

/** Null without an amount, because the history needs values per 100 g. V3__ai_food_history.sql builds the same key. */
internal fun NewEntry.toEstimatedFood(): FoodItem? {
    val grams = amountG?.takeIf { it > 0 } ?: return null
    return FoodItem(
        source = FoodSource.AI, externalId = name.trim().lowercase(Locale.ROOT), name = name.trim(),
        per100g = macros * (100 / grams),
    )
}

private fun FoodEntity.toItem() = FoodItem(
    id, source, externalId, name, brand, Macros(kcal, protein, carbs, fat), servingG, imageUrl, favorite, lastAmountG,
)

private fun FoodItem.toEntity() = FoodEntity(
    source = source, externalId = externalId, name = name, brand = brand, kcal = per100g.kcal,
    protein = per100g.protein, carbs = per100g.carbs, fat = per100g.fat, servingG = servingG, imageUrl = imageUrl,
    favorite = favorite, lastAmountG = lastAmountG, lastUsedAt = null,
)
