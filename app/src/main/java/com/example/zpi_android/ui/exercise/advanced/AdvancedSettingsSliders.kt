package com.example.zpi_android.ui.exercise.advanced

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.zpi_android.domain.exercise.AdvancedTrackingSettings
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate500
import com.example.zpi_android.ui.theme.Slate800
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Jeden suwak ustawień zaawansowanych.
 *
 * @property key stały identyfikator (np. do testów)
 * @property group nagłówek grupy
 * @property title nazwa parametru
 * @property description co zmienia – po ludzku
 * @property unit jednostka wyświetlana przy wartości
 * @property range dozwolony zakres (wspólny z [AdvancedTrackingSettings.coerced])
 * @property stepSize krok suwaka
 * @property decimals liczba miejsc po przecinku w etykiecie
 */
data class AdvancedSlider(
    val key: String,
    val group: String,
    val title: String,
    val description: String,
    val unit: String,
    val range: ClosedFloatingPointRange<Float>,
    val stepSize: Float,
    val decimals: Int,
    val get: (AdvancedTrackingSettings) -> Float,
    val set: (AdvancedTrackingSettings, Float) -> AdvancedTrackingSettings,
) {
    /** Liczba pozycji pośrednich dla [Slider] (Material: `steps` = pozycje między końcami). */
    val sliderSteps: Int get() = (((range.endInclusive - range.start) / stepSize).roundToInt() - 1).coerceAtLeast(0)

    /** Wartość jako tekst z jednostką. */
    fun format(value: Float): String = "%.${decimals}f %s".format(value, unit)
}

private const val GROUP_STILLNESS = "Bezruch i pauzy"
private const val GROUP_REPS = "Powtórzenia"
private const val GROUP_VELOCITY = "Prędkość"

/** Siedem suwaków ustawień zaawansowanych, w kolejności wyświetlania. */
val ADVANCED_SLIDERS: List<AdvancedSlider> = listOf(
    AdvancedSlider(
        key = "stillnessTolerance", group = GROUP_STILLNESS,
        title = "Tolerancja bezruchu",
        description = "Poniżej tego przyspieszenia sztanga „stoi”. Więcej = drżenie rąk w pauzie nadal jest bezruchem.",
        unit = "m/s²", range = AdvancedTrackingSettings.STILLNESS_TOLERANCE_RANGE, stepSize = 0.05f, decimals = 2,
        get = { it.stillnessToleranceMs2 }, set = { s, v -> s.copy(stillnessToleranceMs2 = v) },
    ),
    AdvancedSlider(
        key = "stillnessRotation", group = GROUP_STILLNESS,
        title = "Tolerancja obrotu w bezruchu",
        description = "Dopuszczalne kołysanie sztangi w pauzie. Więcej = łatwiej wyzerować prędkość.",
        unit = "°/s", range = AdvancedTrackingSettings.STILLNESS_ROTATION_RANGE, stepSize = 0.5f, decimals = 1,
        get = { it.stillnessRotationDps }, set = { s, v -> s.copy(stillnessRotationDps = v) },
    ),
    AdvancedSlider(
        key = "stillnessMin", group = GROUP_STILLNESS,
        title = "Minimalny czas bezruchu",
        description = "Jak krótkie zatrzymanie (np. na dole powtórzenia) zeruje prędkość.",
        unit = "s", range = AdvancedTrackingSettings.STILLNESS_MIN_SECONDS_RANGE, stepSize = 0.05f, decimals = 2,
        get = { it.stillnessMinSeconds }, set = { s, v -> s.copy(stillnessMinSeconds = v) },
    ),
    AdvancedSlider(
        key = "repStart", group = GROUP_REPS,
        title = "Próg startu ruchu",
        description = "Po przekroczeniu tego przyspieszenia zaczyna się powtórzenie. Mniej = łapie wolne ruchy, ale też drgania.",
        unit = "m/s²", range = AdvancedTrackingSettings.REP_START_RANGE, stepSize = 0.1f, decimals = 1,
        get = { it.repStartThresholdMs2 }, set = { s, v -> s.copy(repStartThresholdMs2 = v) },
    ),
    AdvancedSlider(
        key = "repMinDuration", group = GROUP_REPS,
        title = "Minimalny czas powtórzenia",
        description = "Krótsze zrywy (poprawienie chwytu, uderzenie) nie liczą się jako powtórzenie.",
        unit = "s", range = AdvancedTrackingSettings.REP_MIN_DURATION_RANGE, stepSize = 0.05f, decimals = 2,
        get = { it.repMinDurationSeconds }, set = { s, v -> s.copy(repMinDurationSeconds = v) },
    ),
    AdvancedSlider(
        key = "repEndRest", group = GROUP_REPS,
        title = "Spokój kończący powtórzenie",
        description = "Ile musi trwać spokój, żeby zakończyć powtórzenie. Więcej = szybkie serie mogą się zlać w jedno powtórzenie.",
        unit = "s", range = AdvancedTrackingSettings.REP_END_REST_RANGE, stepSize = 0.05f, decimals = 2,
        get = { it.repEndRestSeconds }, set = { s, v -> s.copy(repEndRestSeconds = v) },
    ),
    AdvancedSlider(
        key = "velocityLimit", group = GROUP_VELOCITY,
        title = "Limit ruchu bez zatrzymania",
        description = "Po jak dużej niepewności pomiar prędkości przechodzi w „niepewny” (1 m/s ≈ 3–4 s ruchu bez pauzy).",
        unit = "m/s", range = AdvancedTrackingSettings.VELOCITY_LIMIT_RANGE, stepSize = 0.1f, decimals = 1,
        get = { it.velocityUncertaintyLimitMs }, set = { s, v -> s.copy(velocityUncertaintyLimitMs = v) },
    ),
)

/**
 * Zmienia jeden parametr (po kluczu suwaka) i przycina całość do dozwolonych zakresów.
 * Wartość jest zaokrąglana do miejsc po przecinku suwaka – suwak zwraca np. 0.6000001 zamiast 0.6,
 * a wtedy powrót na wartość domyślną wyglądałby jak zmiana.
 */
fun AdvancedTrackingSettings.withSlider(key: String, value: Float): AdvancedTrackingSettings {
    val slider = ADVANCED_SLIDERS.first { it.key == key }
    val scale = 10.0.pow(slider.decimals)
    val rounded = ((value * scale).roundToInt() / scale).toFloat()
    return slider.set(this, rounded).coerced()
}

/** Wszystkie suwaki pogrupowane, z wyróżnieniem zmienionych wartości i „Przywróć domyślne”. */
@Composable
fun AdvancedSettingsSliders(
    settings: AdvancedTrackingSettings,
    onChange: (key: String, value: Float) -> Unit,
    onReset: () -> Unit,
) {
    val defaults = AdvancedTrackingSettings()
    ADVANCED_SLIDERS.groupBy { it.group }.forEach { (group, sliders) ->
        AppPanel(contentSpacing = 10.dp) {
            PanelTitle(group, null)
            sliders.forEachIndexed { index, slider ->
                if (index > 0) HorizontalDivider(color = Slate800)
                SliderRow(slider, slider.get(settings), slider.get(defaults)) { onChange(slider.key, it) }
            }
        }
    }
    TextButton(onClick = onReset, enabled = !settings.isDefault, modifier = Modifier.fillMaxWidth()) {
        Text("Przywróć wartości domyślne", color = if (settings.isDefault) Slate500 else Cyan400)
    }
}

@Composable
private fun SliderRow(slider: AdvancedSlider, value: Float, defaultValue: Float, onChange: (Float) -> Unit) {
    val changed = value != defaultValue
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(slider.title, color = Slate200, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(slider.format(value), color = if (changed) Cyan400 else Slate200, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = slider.range,
            steps = slider.sliderSteps,
            colors = SliderDefaults.colors(thumbColor = Cyan400, activeTrackColor = Cyan400),
        )
        Text(slider.description, color = Slate400, fontSize = 12.sp, lineHeight = 16.sp)
        if (changed) Text("domyślnie ${slider.format(defaultValue)}", color = Slate500, fontSize = 11.sp)
    }
}
