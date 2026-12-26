package com.sf12.amp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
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
    var woolworthsEnabled by remember { mutableStateOf(settings.woolworthsEnabled()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Retailer price feed", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Woolworths", fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = woolworthsEnabled, onCheckedChange = { woolworthsEnabled = it })
                    Text("Collect Woolworths products")
                }
                HorizontalDivider()
                Text("Only Woolworths collection is available in this version.")
                Text("Collection rules", fontWeight = FontWeight.SemiBold)
                Text("Up to 250 distinct products per run, no more than ten search requests and at least five seconds between request starts.")
                Text("Automatic collection targets Wednesday at 8:00 AM local time. Android may defer the run until network and system conditions permit.")
                Text("Price observations are append-only. Existing forecasts are evaluated against later observations and correction history is retained.")
            }
        },
        confirmButton = {
            Button(onClick = {
                settings.save(woolworthsEnabled)
                SyncScheduler.ensureWeeklyIfReady(context)
                onSaved()
            }) { Text("Save settings") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
