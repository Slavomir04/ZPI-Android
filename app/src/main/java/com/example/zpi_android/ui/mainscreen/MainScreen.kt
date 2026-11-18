package com.example.zpi_android.ui.mainscreen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.zpi_android.ui.common.components.AppIcons
import com.example.zpi_android.ui.common.components.ScreenHeader
import com.example.zpi_android.ui.theme.Red400
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate800
import com.example.zpi_android.ui.theme.Slate900
import com.example.zpi_android.ui.theme.Slate950
import com.example.zpi_android.ui.theme.ZpiandroidTheme

data class AccountInfo(val email: String?, val isSigningOut: Boolean)

data class MainScreenActions(
    val onLogout: () -> Unit,
)

@Composable
fun MainScreen(userName: String, account: AccountInfo, actions: MainScreenActions) {
    Scaffold(containerColor = Slate950) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Box(Modifier.weight(1f)) {
                    ScreenHeader(
                        title = "Dzień dobry, ${userName.ifBlank { "Użytkowniku" }.substringBefore(' ').substringBefore('_')}",
                        subtitle = "GIMU – analiza ruchu sztangi.",
                    )
                }
                AccountMenuButton(account, onLogout = actions.onLogout)
            }
        }
    }
}

@Composable
private fun AccountMenuButton(account: AccountInfo, onLogout: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(AppIcons.AccountCircle, contentDescription = "Konto", tint = Slate400, modifier = Modifier.size(30.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, containerColor = Slate900) {
            Text(
                account.email ?: "Konto użytkownika",
                color = Slate400,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            HorizontalDivider(color = Slate800)
            DropdownMenuItem(
                text = { Text(if (account.isSigningOut) "Wylogowywanie…" else "Wyloguj się", color = Red400, fontWeight = FontWeight.SemiBold) },
                leadingIcon = { Icon(AppIcons.Logout, contentDescription = null, tint = Red400) },
                enabled = !account.isSigningOut,
                onClick = {
                    expanded = false
                    onLogout()
                },
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF020617, heightDp = 600)
@Composable
private fun MainScreenPreview() {
    ZpiandroidTheme {
        MainScreen(
            userName = "anna",
            account = AccountInfo(email = "anna@example.com", isSigningOut = false),
            actions = MainScreenActions(onLogout = {}),
        )
    }
}
