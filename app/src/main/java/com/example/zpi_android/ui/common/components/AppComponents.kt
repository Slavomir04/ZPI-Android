package com.example.zpi_android.ui.common.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Red400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate300
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate500
import com.example.zpi_android.ui.theme.Slate800
import com.example.zpi_android.ui.theme.Slate900
import com.example.zpi_android.ui.theme.Slate950

/*
 * Wspólne klocki UI w stylistyce projektu (ciemne karty Slate900, ramka Slate800, akcent Cyan400).
 * Te same wzorce występują dziś jako prywatne kopie w MainScreen / DeviceConnection / ExerciseTemplates –
 * docelowo warto, żeby wszystkie ekrany korzystały z tego pliku.
 */

/** Górny pasek z przyciskiem menu (☰) – dla ekranów dostępnych z szuflady. */
@Composable
fun MenuTopBar(onOpenMenu: () -> Unit) = GlyphTopBar(glyph = "☰", onClick = onOpenMenu)

/** Górny pasek z przyciskiem powrotu (←) – dla ekranów „w głąb” (edytor, trening). */
@Composable
fun BackTopBar(onBack: () -> Unit) = GlyphTopBar(glyph = "←", onClick = onBack)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun GlyphTopBar(glyph: String, onClick: () -> Unit) {
    TopAppBar(
        title = {},
        navigationIcon = {
            IconButton(onClick = onClick) {
                Text(glyph, color = Cyan400, style = MaterialTheme.typography.headlineSmall)
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Slate950),
    )
}

/** Duży nagłówek ekranu z podtytułem. */
@Composable
fun ScreenHeader(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = Slate200, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
        Text(subtitle, color = Slate400, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

/** Karta-panel – podstawowy kontener treści. */
@Composable
fun AppPanel(
    modifier: Modifier = Modifier,
    borderColor: Color = Slate800,
    contentSpacing: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Slate900),
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(contentSpacing),
            content = content,
        )
    }
}

/** Tytuł sekcji wewnątrz panelu. */
@Composable
fun PanelTitle(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, color = Slate200, fontWeight = FontWeight.Bold)
        if (subtitle != null) Text(subtitle, color = Slate500, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

/** Komunikat „pustego stanu”, np. brak szablonów. */
@Composable
fun EmptyState(title: String, subtitle: String) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, color = Slate200, fontWeight = FontWeight.SemiBold)
        Text(subtitle, color = Slate400, fontSize = 12.sp, lineHeight = 18.sp)
    }
}

/**
 * Pole tekstowe z etykietą nad polem (styl jak w AppTextField z ekranu logowania)
 * plus obsługa błędu, podpowiedzi, typu klawiatury i jednostki (np. „kg”).
 */
@Composable
fun FormTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    errorText: String? = null,
    isError: Boolean = errorText != null,
    helperText: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    suffix: String? = null,
) {
    val supporting = errorText ?: helperText
    Column(modifier) {
        Text(
            label.uppercase(),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
            color = Slate400,
            maxLines = 1,
        )
        Spacer(Modifier.height(7.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(placeholder, color = Slate500) },
            singleLine = singleLine,
            minLines = if (singleLine) 1 else 2,
            isError = isError,
            suffix = if (suffix != null) {
                { Text(suffix, color = Slate400) }
            } else {
                null
            },
            supportingText = if (supporting != null) {
                { Text(supporting) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Next),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Cyan400,
                unfocusedBorderColor = Slate800,
                errorBorderColor = Red400,
                focusedTextColor = Slate200,
                unfocusedTextColor = Slate200,
                errorTextColor = Slate200,
                focusedContainerColor = Slate900,
                unfocusedContainerColor = Slate900,
                errorContainerColor = Slate900,
                cursorColor = Cyan400,
                focusedSupportingTextColor = Slate500,
                unfocusedSupportingTextColor = Slate500,
                errorSupportingTextColor = Red400,
            ),
        )
    }
}

/** Wiersz z opisem i przełącznikiem – klikalny w całości (wygodniejsze i dostępne dla TalkBacka). */
@Composable
fun SwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Slate200, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) Text(subtitle, color = Slate500, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null, // obsługę kliknięcia przejmuje cały wiersz (toggleable)
            colors = SwitchDefaults.colors(
                checkedThumbColor = Slate950,
                checkedTrackColor = Cyan400,
                uncheckedThumbColor = Slate400,
                uncheckedTrackColor = Slate800,
                uncheckedBorderColor = Slate500,
            ),
        )
    }
}

/** Mała etykieta-„pigułka”, np. „Dynamika”, „3 serie”. */
@Composable
fun InfoChip(text: String, accent: Boolean = false) {
    Surface(
        color = if (accent) Cyan400.copy(alpha = 0.12f) else Slate800,
        shape = RoundedCornerShape(8.dp),
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            color = if (accent) Cyan400 else Slate300,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Dialog potwierdzenia w kolorystyce aplikacji. */
@Composable
fun AppConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String = "Anuluj",
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Slate900,
        titleContentColor = Slate200,
        textContentColor = Slate400,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, color = if (destructive) Red400 else Cyan400, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(dismissLabel, color = Slate300) }
        },
    )
}
