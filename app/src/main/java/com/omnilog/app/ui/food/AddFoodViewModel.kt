package com.omnilog.app.ui.food

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnilog.app.data.repo.FoodRepository
import com.omnilog.app.data.repo.NewEntry
import com.omnilog.app.data.repo.SearchResult
import com.omnilog.app.domain.EntrySource
import com.omnilog.app.domain.FoodItem
import com.omnilog.app.domain.FoodSource
import com.omnilog.app.domain.Macros
import com.omnilog.app.domain.Meal
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

sealed interface SearchState {
    data object Idle : SearchState
    data object Loading : SearchState
    data class Done(val result: SearchResult) : SearchState
}

enum class ScanProblem { NOT_FOUND, FAILED }

@HiltViewModel
class AddFoodViewModel @Inject constructor(private val foods: FoodRepository) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query = _query.asStateFlow()
    private val _search = MutableStateFlow<SearchState>(SearchState.Idle)
    val search = _search.asStateFlow()
    private val _picked = MutableStateFlow<FoodItem?>(null)
    val picked = _picked.asStateFlow()
    private val _scanProblem = MutableStateFlow<ScanProblem?>(null)
    val scanProblem = _scanProblem.asStateFlow()
    private var job: Job? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    val recent = _query.flatMapLatest(foods::recent).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    @OptIn(ExperimentalCoroutinesApi::class)
    val favorites = _query.flatMapLatest(foods::favorites).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val basics = _query.mapLatest { if (it.trim().length < 2) emptyList() else foods.basicFoods(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Typing filters the foods on the phone only. The food databases ask apps not to search on every key press. */
    fun setQuery(text: String) {
        _query.value = text
        job?.cancel()
        _search.value = SearchState.Idle
    }

    fun searchOnline() {
        val text = _query.value.trim()
        if (text.length < 2) return
        job?.cancel()
        job = viewModelScope.launch {
            _search.value = SearchState.Loading
            _search.value = SearchState.Done(foods.search(text))
        }
    }

    fun pick(food: FoodItem?) { _picked.value = food }

    fun scanned(barcode: String) {
        _scanProblem.value = null
        job?.cancel()
        job = viewModelScope.launch {
            _search.value = SearchState.Loading
            try {
                val food = foods.byBarcode(barcode)
                if (food == null) _scanProblem.value = ScanProblem.NOT_FOUND else _picked.value = food
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _scanProblem.value = ScanProblem.FAILED
            } finally {
                if (_search.value == SearchState.Loading) _search.value = SearchState.Idle
            }
        }
    }

    fun clearScanProblem() { _scanProblem.value = null }

    fun toggleFavorite(food: FoodItem) {
        val changed = food.copy(favorite = !food.favorite)
        if (_picked.value?.key == food.key) _picked.value = changed
        viewModelScope.launch { foods.setFavorite(food, changed.favorite) }
    }

    fun add(day: LocalDate, meal: Meal, food: FoodItem, grams: Double, onAdded: () -> Unit) {
        viewModelScope.launch {
            foods.addFood(day, meal, food, grams)
            onAdded()
        }
    }

    /** With [remember] and an amount, the values are also kept as a food per 100 g for the next time. */
    fun addManual(
        day: LocalDate, meal: Meal, name: String, grams: Double?, macros: Macros, remember: Boolean, onAdded: () -> Unit,
    ) {
        viewModelScope.launch {
            if (remember && grams != null) {
                val food = FoodItem(
                    source = FoodSource.CUSTOM, externalId = UUID.randomUUID().toString(), name = name,
                    per100g = macros * (100 / grams), servingG = grams,
                )
                foods.addFood(day, meal, food, grams)
            } else {
                foods.addEntries(day, meal, listOf(NewEntry(name, grams, macros, EntrySource.MANUAL)))
            }
            onAdded()
        }
    }
}
