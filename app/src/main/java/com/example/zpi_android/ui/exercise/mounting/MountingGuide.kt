package com.example.zpi_android.ui.exercise.mounting

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.BackTopBar
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.common.components.ScreenHeader
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate500
import com.example.zpi_android.ui.theme.Slate800
import com.example.zpi_android.ui.theme.Slate950

// Montaż musi zgadzać się z tym, na jakim montażu uczono silnik analizy ruchu.
object MountingGuideTexts {

    val SINGLE_MODULE: List<String> = listOf(
        "Załóż moduł na środku gryfu – w połowie odległości między dłońmi.",
        "Ustaw go złączem USB w swoją stronę (do siebie).",
        "Zamocuj moduł sztywno, żeby nie obracał się ani nie przesuwał po gryfie.",
        "Nie zakładaj go na obrotowe końcówki gryfu ani na talerze.",
        "Przed każdą serią aplikacja poprosi o kilka sekund bezruchu – stań wtedy nieruchomo ze sztangą w pozycji początkowej.",
    )

    val TWO_MODULES: List<String> = listOf(
        "Zamocuj moduły po obu stronach gryfu, w tej samej odległości od środka, na częściach poruszających się razem z obciążeniem.",
        "Każdy moduł ustaw złączem USB w swoją stronę (do siebie) – tak samo jak pojedynczy moduł.",
        "Zamocuj je sztywno, żeby nie obracały się ani nie przesuwały po gryfie.",
        "Nie montuj ich na obrotowych końcówkach gryfu, łożyskach ani dodatkowych ruchomych przegubach.",
        "Zachowaj możliwie dużą odległość między modułami – różnice ruchu stron będą wtedy lepiej widoczne.",
    )
}

@Composable
fun MountingPhotoPlaceholder(caption: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Slate800.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                .border(1.dp, Slate800, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("Zdjęcie montażu\n(do uzupełnienia)", color = Slate500, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        Text(caption, color = Slate400, fontSize = 12.sp)
    }
}

@Composable
fun MountingSteps(steps: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        steps.forEachIndexed { index, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(color = Cyan400.copy(alpha = 0.12f), shape = RoundedCornerShape(8.dp)) {
                    Text(
                        "${index + 1}",
                        Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        color = Cyan400,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                }
                Text(step, color = Slate200, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun MountingGuideRoute(onBack: () -> Unit) {
    Scaffold(containerColor = Slate950, topBar = { BackTopBar(onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 12.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ScreenHeader("Jak założyć moduł", "Poprawny montaż jest potrzebny, żeby powtórzenia, pauzy i prędkość liczyły się dobrze.")
            AppPanel(contentSpacing = 12.dp) {
                PanelTitle("Jeden moduł", "Ćwiczenie bez pomiaru symetrii")
                MountingPhotoPlaceholder("Przykład montażu jednego modułu")
                MountingSteps(MountingGuideTexts.SINGLE_MODULE)
            }
            AppPanel(contentSpacing = 12.dp) {
                PanelTitle("Dwa moduły", "Ćwiczenie z pomiarem symetrii")
                MountingPhotoPlaceholder("Przykład montażu dwóch modułów")
                MountingSteps(MountingGuideTexts.TWO_MODULES)
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF020617, heightDp = 1400)
@Composable
private fun MountingGuidePreview() {
    MountingGuideRoute(onBack = {})
}
