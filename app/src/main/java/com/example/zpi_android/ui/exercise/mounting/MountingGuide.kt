package com.example.zpi_android.ui.exercise.mounting

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.zpi_android.R
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.BackTopBar
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.common.components.ScreenHeader
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate800
import com.example.zpi_android.ui.theme.Slate950

// Montaż musi zgadzać się z tym, na jakim montażu uczono silnik analizy ruchu.
object MountingGuideTexts {

    val SINGLE_MODULE: List<String> = listOf(
        "Załóż moduł na środku gryfu – w połowie odległości między dłońmi.",
        "Ustaw go złączem USB w swoją stronę (do siebie) – od tego zależy, który koniec sztangi symetria pokaże jako wyższy.",
        "Zamocuj moduł sztywno, żeby nie obracał się ani nie przesuwał po gryfie.",
        "Nie zakładaj go na obrotowe końcówki gryfu ani na talerze.",
        "Przed każdą serią aplikacja poprosi o kilka sekund bezruchu – stań wtedy nieruchomo ze sztangą w pozycji początkowej.",
    )

    val TWO_MODULES: List<String> = listOf(
        "Zamocuj moduły po obu stronach gryfu, w tej samej odległości od środka, na częściach poruszających się razem z obciążeniem.",
        "Każdy moduł ustaw złączem USB w swoją stronę (do siebie) – tak samo jak pojedynczy moduł.",
        "Zamocuj je sztywno, żeby nie obracały się ani nie przesuwały po gryfie.",
        "Nie montuj ich na obrotowych końcówkach gryfu, łożyskach ani dodatkowych ruchomych przegubach.",
        "Serię liczy jeden moduł – ten, który wysyła więcej danych. Drugi jest zapasowy: przejmuje pomiar, gdy pierwszy przestanie wysyłać dane.",
    )
}

@Composable
fun MountingPhoto(@DrawableRes photo: Int, caption: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Image(
            painterResource(photo),
            contentDescription = caption,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, Slate800, RoundedCornerShape(16.dp)),
        )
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
            ScreenHeader("Jak założyć moduł", "Poprawny montaż jest potrzebny, żeby powtórzenia, pauzy, prędkość i symetria liczyły się dobrze.")
            AppPanel(contentSpacing = 12.dp) {
                PanelTitle("Jeden moduł", "Wszystkie pomiary, także symetria")
                MountingPhoto(R.drawable.mounting_single_module, "Przykład montażu jednego modułu")
                MountingSteps(MountingGuideTexts.SINGLE_MODULE)
            }
            AppPanel(contentSpacing = 12.dp) {
                PanelTitle("Dwa moduły", "Drugi moduł jako zapasowy")
                MountingPhoto(R.drawable.mounting_two_modules, "Przykład montażu dwóch modułów")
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
