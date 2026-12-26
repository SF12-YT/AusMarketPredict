package com.sf12.amp

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun SyncSettingsDialog(
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val keyStore = remember(context) { ApiKeyStore(context) }
    val settings = remember(context) { AmpSyncSettings(context) }
    var apiKey by remember { mutableStateOf("") }
    var colesEnabled by remember { mutableStateOf(settings.colesEnabled()) }
    var woolworthsEnabled by remember { mutableStateOf(settings.woolworthsEnabled()) }
    var colesStoreId by remember { mutableStateOf(settings.colesStoreId()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Price feed setup", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Text("Provider: Scavio", fontWeight = FontWeight.SemiBold)
                Text(
                    if (keyStore.isConfigured()) {
                        "An API key is already saved encrypted on this device. Enter a new key only to replace it."
                    } else {
                        "Add your Scavio API key. AMP encrypts it with Android Keystore and does not store it in the repository."
                    }
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Scavio API key") },
                    visualTransformation = PasswordVisualTransformation()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://dashboard.scavio.dev")))
                    }) { Text("Scavio dashboard") }
                    TextButton(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://scavio.dev/docs/coles-search")))
                    }) { Text("API docs") }
                }

                HorizontalDivider()
                Text("Coles feed", fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = colesEnabled, onCheckedChange = { colesEnabled = it })
                    Text("Enable Coles for personal use consistent with Coles' website terms.")
                }
                OutlinedTextField(
                    value = colesStoreId,
                    onValueChange = { colesStoreId = it.filter(Char::isDigit).take(8) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Coles store ID") },
                    supportingText = { Text("Default 7674 is the visitor store. Prices can vary by store.") }
                )
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.coles.com.au/important-information/terms/website-terms-conditions")))
                }) { Text("Read Coles website terms") }

                HorizontalDivider()
                Text("Woolworths feed", fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = woolworthsEnabled, onCheckedChange = { woolworthsEnabled = it })
                    Column(Modifier.weight(1f)) {
                        Text("I have written permission for automated retrieval and retention.")
                        Text(
                            "Keep this off unless you have that permission. Woolworths' published terms prohibit robots, spiders and other automated retrieval mechanisms.",
                        )
                    }
                }
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.woolworths.com.au/shop/services/terms-and-conditions")))
                }) { Text("Read Woolworths terms") }

                HorizontalDivider()
                Text(
                    "Scavio is a third-party provider, not an official retailer API. Its terms leave source-platform conditions with the user. The free allowance is 50 credits once, not weekly. AMP uses up to 10 one-credit searches per retailer per run (up to 20 credits for both), at least five seconds apart, to collect up to 250 distinct products per retailer.",
                )
                if (keyStore.isConfigured()) {
                    TextButton(onClick = {
                        keyStore.clear()
                        apiKey = ""
                        SyncScheduler.ensureWeeklyIfReady(context)
                        onSaved()
                    }) { Text("Remove saved API key") }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (apiKey.isNotBlank()) keyStore.save(apiKey)
                settings.save(colesEnabled, woolworthsEnabled, colesStoreId)
                SyncScheduler.ensureWeeklyIfReady(context)
                onSaved()
            }) { Text("Save settings") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
