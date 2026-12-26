package com.sf12.amp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.unit.dp

@Composable
fun SyncSettingsDialog(onDismiss: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val settings = remember(context) { AmpSyncSettings(context) }
    var colesEnabled by remember { mutableStateOf(settings.colesEnabled()) }
    var woolworthsEnabled by remember { mutableStateOf(settings.woolworthsEnabled()) }
    var colesPostcode by remember { mutableStateOf(settings.colesPostcode()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Retailer price feeds", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Direct retailer connections", fontWeight = FontWeight.SemiBold)
                Text("AMP requests product data directly from Coles and Woolworths. No third-party provider account or subscription is required.")
                HorizontalDivider()
                Text("Coles", fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = colesEnabled, onCheckedChange = { colesEnabled = it })
                    Text("Collect Coles products")
                }
                OutlinedTextField(
                    value = colesPostcode,
                    onValueChange = { colesPostcode = it.filter(Char::isDigit).take(4) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Coles postcode") },
                    supportingText = { Text("Default: Sydney NSW 2000. AMP passes this postcode as the requested Coles price location; store confirmation is still pending.") }
                )
                HorizontalDivider()
                Text("Woolworths", fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = woolworthsEnabled, onCheckedChange = { woolworthsEnabled = it })
                    Text("Collect Woolworths products")
                }
                HorizontalDivider()
                Text("Collection rules", fontWeight = FontWeight.SemiBold)
                Text("Up to 250 distinct products per retailer per run; no more than ten search requests per retailer; at least five seconds between request starts.")
                Text("Automatic collection targets Wednesday at 8:00 AM local time. Android may defer the run until network and system conditions permit.")
                Text("Price observations are append-only. Existing forecasts are evaluated against later observations and the correction history is retained.")
            }
        },
        confirmButton = {
            Button(onClick = {
                settings.save(colesEnabled, woolworthsEnabled, colesPostcode)
                SyncScheduler.ensureWeeklyIfReady(context)
                onSaved()
            }) { Text("Save settings") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
