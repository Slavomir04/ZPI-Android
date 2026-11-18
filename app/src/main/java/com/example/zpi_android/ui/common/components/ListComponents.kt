package com.example.zpi_android.ui.common.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

@Composable
fun AppSearchField(query: String, onQueryChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = { Text(placeholder, color = Slate500) },
        leadingIcon = { Icon(AppIcons.Search, contentDescription = null, tint = Slate400) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(AppIcons.Close, contentDescription = "Wyczyść wyszukiwanie", tint = Slate400)
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Cyan400,
            unfocusedBorderColor = Slate800,
            focusedTextColor = Slate200,
            unfocusedTextColor = Slate200,
            cursorColor = Cyan400,
            focusedContainerColor = Slate900,
            unfocusedContainerColor = Slate900,
        ),
    )
}

@Composable
fun ErrorBanner(message: String, onDismiss: () -> Unit) {
    AppPanel(borderColor = Red400, contentSpacing = 4.dp) {
        Text(message, color = Red400, fontSize = 13.sp)
        TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("OK", color = Slate300) }
    }
}
