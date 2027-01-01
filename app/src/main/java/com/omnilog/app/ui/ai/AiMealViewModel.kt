package com.omnilog.app.ui.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import androidx.camera.core.ImageProxy
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnilog.app.data.remote.AnalysisError
import com.omnilog.app.data.remote.AnalysisException
import com.omnilog.app.data.remote.MealAnalyzer
import com.omnilog.app.data.remote.MealEstimate
import com.omnilog.app.data.repo.FoodRepository
import com.omnilog.app.data.repo.NewEntry
import com.omnilog.app.data.settings.SettingsRepository
import com.omnilog.app.domain.EntrySource
import com.omnilog.app.domain.Macros
import com.omnilog.app.domain.Meal
import com.omnilog.app.ui.components.forInput
import com.omnilog.app.ui.components.toNumber
import com.omnilog.app.ui.day.NutritionForm
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.roundToInt

data class AiItem(val base: NutritionForm, val form: NutritionForm = base)

/**
 * The estimate as editable items. With [eatenGrams] everything is scaled to that total weight, which turns the 100 g
 * values of a label into what was eaten. A label without it starts with an empty amount for the person to fill in.
 */
fun MealEstimate.toItems(eatenGrams: Double?): List<AiItem> {
    val total = items.sumOf { it.grams }
    return items.map { item ->
        val base = NutritionForm(
            item.name, item.grams.forInput(0), item.kcal.forInput(0), item.protein.forInput(), item.carbs.forInput(),
            item.fat.forInput(),
        )
        val form = when {
            eatenGrams != null && total > 0 -> base.withAmount((item.grams * eatenGrams / total).forInput(), base)
            kind == MealEstimate.Kind.LABEL -> base.copy(amount = "")
            else -> base
        }
        AiItem(base, form)
    }
}

data class AiUi(
    val photo: Bitmap? = null, val eaten: String = "", val details: String = "", val analyzing: Boolean = false, val error: AnalysisError? = null,
    val noFood: Boolean = false, val photoFailed: Boolean = false, val saving: Boolean = false,
    val items: List<AiItem>? = null, val isLabel: Boolean = false, val confidence: MealEstimate.Confidence? = null, val note: String = "",
) {
    val canAnalyze get() = !analyzing && (photo != null || details.isNotBlank())
    val total get() = items.orEmpty().fold(Macros()) { sum, i -> sum + i.form.macros() }

    /** A label only says what 100 g contain, so its amount has to come from the person. */
    val amountMissing get() = isLabel && items.orEmpty().any { (it.form.amount.toNumber() ?: 0.0) <= 0 }
    val canSave get() = !saving && !items.isNullOrEmpty() && items.all { it.form.valid } && !amountMissing
}

private fun NutritionForm.macros() =
    Macros(kcal.toNumber() ?: 0.0, protein.toNumber() ?: 0.0, carbs.toNumber() ?: 0.0, fat.toNumber() ?: 0.0)

@HiltViewModel
class AiMealViewModel @Inject constructor(
    private val analyzer: MealAnalyzer, private val settings: SettingsRepository, private val foods: FoodRepository,
    @param:ApplicationContext private val context: Context,
) : ViewModel() {
    private val _ui = MutableStateFlow(AiUi())
    val ui = _ui.asStateFlow()
    val hasKey = settings.hasClaudeKey.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private var job: Job? = null

    fun captured(image: ImageProxy) = load {
        image.use { proxy ->
            val bitmap = proxy.toBitmap()
            val rotation = Matrix().apply { postRotate(proxy.imageInfo.rotationDegrees.toFloat()) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, rotation, true).scaledDown()
        }
    }

    fun chosen(uri: Uri) = load {
        // ImageDecoder applies the EXIF rotation.
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val scale = MAX_EDGE.toFloat() / max(info.size.width, info.size.height)
            if (scale < 1) decoder.setTargetSize((info.size.width * scale).roundToInt(), (info.size.height * scale).roundToInt())
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    fun captureFailed() = _ui.update { it.copy(photoFailed = true) }

    private fun load(decode: () -> Bitmap) {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.Default) { runCatching(decode).getOrNull() }
            _ui.update { if (bitmap == null) it.copy(photoFailed = true) else it.copy(photo = bitmap, photoFailed = false) }
        }
    }

    fun setEaten(text: String) = _ui.update { it.copy(eaten = text) }

    fun setDetails(text: String) = _ui.update { it.copy(details = text) }

    /** Uses the photo if there is one, otherwise only the text. */
    fun analyze() {
        val state = _ui.value
        if (!state.canAnalyze) return
        job = viewModelScope.launch {
            _ui.update { it.copy(analyzing = true, error = null, noFood = false) }
            try {
                val key = settings.claudeKey() ?: throw AnalysisException(AnalysisError.INVALID_KEY)
                val jpeg = state.photo?.let { photo ->
                    withContext(Dispatchers.Default) {
                        ByteArrayOutputStream().also { photo.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
                    }
                }
                val eaten = state.eaten.toNumber()?.takeIf { it > 0 }
                val estimate = analyzer.analyze(key, settings.model.first(), jpeg, state.details, eaten)
                val found = estimate.kind != MealEstimate.Kind.NONE && estimate.items.isNotEmpty()
                _ui.update {
                    it.copy(
                        noFood = !found, confidence = estimate.confidence, note = estimate.note,
                        isLabel = estimate.kind == MealEstimate.Kind.LABEL,
                        items = if (found) estimate.toItems(eaten) else null,
                    )
                }
            } catch (e: AnalysisException) {
                _ui.update { it.copy(error = e.error) }
            } finally {
                _ui.update { it.copy(analyzing = false) }
            }
        }
    }

    /** One step back. Returns false when there is nothing left to go back to. */
    fun back(): Boolean {
        val state = _ui.value
        when {
            state.analyzing -> job?.cancel()
            state.items != null -> _ui.update { it.copy(items = null) }
            state.photo != null -> _ui.value = AiUi()
            else -> return false
        }
        return true
    }

    fun change(index: Int, form: NutritionForm) = _ui.update { state ->
        state.copy(items = state.items?.mapIndexed { i, item -> if (i == index) item.copy(form = form) else item })
    }

    fun remove(index: Int) = _ui.update { state -> state.copy(items = state.items?.filterIndexed { i, _ -> i != index }) }

    fun save(day: LocalDate, meal: Meal, onSaved: () -> Unit) {
        val items = _ui.value.takeIf { it.canSave }?.items ?: return
        _ui.update { it.copy(saving = true) }
        viewModelScope.launch {
            foods.addEstimate(
                day, meal,
                items.map { NewEntry(it.form.name.trim(), it.form.amount.toNumber()?.takeIf { g -> g > 0 }, it.form.macros(), EntrySource.AI) },
            )
            onSaved()
        }
    }

    private fun Bitmap.scaledDown(): Bitmap {
        val scale = MAX_EDGE.toFloat() / max(width, height)
        return if (scale >= 1) this
        else Bitmap.createScaledBitmap(this, (width * scale).roundToInt(), (height * scale).roundToInt(), true)
    }

    private companion object {
        /** Detailed enough to judge a plate, small enough for a quick upload on mobile data. */
        const val MAX_EDGE = 1568
    }
}
