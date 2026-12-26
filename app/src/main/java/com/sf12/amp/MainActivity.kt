package com.sf12.amp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val database = AmpDatabase(applicationContext)
        SyncScheduler.ensureWeeklyIfReady(applicationContext)
        setContent { AmpApp(database) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AmpApp(database: AmpDatabase) {
    val context = LocalContext.current
    var showSettings by remember { mutableStateOf(false) }
    var apiConfigured by remember { mutableStateOf(ApiKeyStore(context).isConfigured()) }
    var feedsEnabled by remember { mutableStateOf(AmpSyncSettings(context).anyRetailerEnabled()) }
    var syncMessage by remember { mutableStateOf(SyncStatusStore(context).message()) }
    var lastSyncAt by remember { mutableLongStateOf(SyncStatusStore(context).completedAt()) }
    var lastImported by remember { mutableIntStateOf(SyncStatusStore(context).lastImported()) }
    LaunchedEffect(Unit) {
        while (true) {
            val status = SyncStatusStore(context)
            syncMessage = status.message()
            lastSyncAt = status.completedAt()
            lastImported = status.lastImported()
            delay(1200)
        }
    }
    var retailer by remember { mutableStateOf(Retailer.COLES) }
    var query by remember { mutableStateOf("") }
    var products by remember { mutableStateOf(database.search(retailer, "")) }
    var selected by remember { mutableStateOf<AmpProduct?>(null) }
    var history by remember { mutableStateOf<List<PriceObservation>>(emptyList()) }
    var notice by remember { mutableStateOf("Connect a provider in Settings or import a sourced CSV.") }
    var invalidRows by remember { mutableIntStateOf(0) }

    LaunchedEffect(syncMessage) {
        if (syncMessage.startsWith("Sync complete")) {
            products = database.search(retailer, query)
            selected?.let { history = database.history(it.id) }
        }
    }

    fun refresh() {
        products = database.search(retailer, query)
        selected?.let { history = database.history(it.id) }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val csv = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Unable to open selected file")
                val (rows, invalid) = AmpCsvImporter.parse(csv)
                val matchingRetailerRows = rows.filter { it.retailer == retailer }
                val result = database.importRows(matchingRetailerRows)
                invalidRows = invalid + (rows.size - matchingRetailerRows.size)
                notice = "Imported ${result.inserted} new ${retailer.display} observations; ${result.skippedDuplicatesOrInvalid + invalidRows} skipped."
                refresh()
            } catch (e: Exception) {
                notice = "Import failed: ${e.message ?: "Could not read CSV"}"
            }
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF83B7FF),
            secondary = Color(0xFF83D6B5),
            background = Color(0xFF0D1118),
            surface = Color(0xFF171E29)
        )
    ) {
        Scaffold(
            containerColor = Color(0xFF0D1118),
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("AMP", fontWeight = FontWeight.Black)
                            Text("AUSTRALIAN MARKET PRICING", style = MaterialTheme.typography.labelSmall, color = Color.LightGray)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF111925))
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF172536)),
                    border = BorderStroke(1.dp, Color(0xFF2C425D))
                ) {
                    Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("PRICE DATA", color = Color(0xFF9BC5FF), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Text("Live feed and weekly history", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(syncMessage, color = Color(0xFFD0DCEC), style = MaterialTheme.typography.bodySmall)
                        if (lastSyncAt > 0L) {
                            Text("Last completed ${formatDateTime(lastSyncAt)} · $lastImported new observations", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                        }
                        Text("Up to 250 distinct products per enabled retailer · Wednesday 8:00 AM target (Android may defer)", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    if (!apiConfigured || !feedsEnabled) showSettings = true
                                    else {
                                        SyncScheduler.enqueueNow(context)
                                        syncMessage = "Manual sync queued; waiting for an internet connection."
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text(if (apiConfigured && feedsEnabled) "Sync now" else "Connect feed") }
                            OutlinedButton(onClick = { showSettings = true }) { Text("Settings") }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    RetailerChip("Coles", retailer == Retailer.COLES, Modifier.weight(1f)) {
                        retailer = Retailer.COLES; selected = null; query = ""; products = database.search(Retailer.COLES, "")
                    }
                    RetailerChip("Woolworths", retailer == Retailer.WOOLWORTHS, Modifier.weight(1f)) {
                        retailer = Retailer.WOOLWORTHS; selected = null; query = ""; products = database.search(Retailer.WOOLWORTHS, "")
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it; products = database.search(retailer, it) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Search products, brands or barcode") }
                )

                Button(
                    onClick = { importLauncher.launch(arrayOf("text/*", "application/vnd.ms-excel", "text/csv")) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Import price observations (CSV)") }

                Text(notice, style = MaterialTheme.typography.bodySmall, color = Color(0xFFB8C7D9))

                if (selected == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${retailer.display.uppercase()} PRICE RECORDS", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text("${products.size} products", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                    }
                    if (products.isEmpty()) {
                        EmptyState()
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            items(products, key = { it.id }) { product ->
                                ProductCard(product, database.latestObservation(product.id)) {
                                    selected = product
                                    history = database.history(product.id)
                                }
                            }
                        }
                    }
                } else {
                    val product = selected!!
                    TextButton(onClick = { selected = null }) { Text("← Back to catalogue") }
                    Text(product.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(listOfNotNull(product.brand, product.unit, product.barcode?.let { "Barcode $it" }).joinToString(" · "), color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                    val latest = history.firstOrNull()
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171E29))) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("LATEST OBSERVED PRICE", style = MaterialTheme.typography.labelMedium, color = Color.LightGray)
                            Text(latest?.let { money(it.priceCents) } ?: "No observations", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                            if (latest != null) Text("Observed ${formatDate(latest.observedAt)} · ${latest.source}", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    val forecast = AmpForecaster.forecast(history)
                    val savedForecast = database.latestForecast(product.id)
                    val accuracy = database.forecastAccuracy(product.id)
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171E29))) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("SAVED NEXT-WEEK PREDICTION", fontWeight = FontWeight.Bold)
                            if (savedForecast != null) {
                                Text(money(savedForecast.predictedCents), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                                Text("Expected ${formatDate(savedForecast.targetAt)} · range ${money(savedForecast.lowerCents)}–${money(savedForecast.upperCents)}", color = Color.LightGray)
                                if (savedForecast.status == "evaluated" && savedForecast.actualCents != null) {
                                    Text("Checked: actual ${money(savedForecast.actualCents)} · error ${money(kotlin.math.abs(savedForecast.errorCents ?: 0))} ${if ((savedForecast.errorCents ?: 0) >= 0) "underpredicted" else "overpredicted"}",
                                        color = Color(0xFF83D6B5))
                                } else if (savedForecast.status == "expired") {
                                    Text("Expired: no observation arrived within the 14-day evaluation window.", color = Color(0xFFFFD18A))
                                } else Text("Awaiting next observation · model ${savedForecast.modelVersion}", color = Color(0xFF9BC5FF))
                            } else if (forecast == null) {
                                Text("Insufficient history", color = Color(0xFFFFD18A))
                                Text("Import dated observations before AMP calculates a forecast.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                            } else {
                                Text(money(forecast.expectedCents), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                                Text("Indicative range: ${money(forecast.lowerCents)}–${money(forecast.upperCents)}", color = Color.LightGray)
                                Text("Not yet saved as a weekly prediction. Import a current observation to establish the forecast cycle.", color = Color(0xFFFFD18A), style = MaterialTheme.typography.bodySmall)
                            }
                            if (accuracy.evaluatedCount > 0) {
                                Text("Feedback: ${accuracy.evaluatedCount} checks · MAE ${money(accuracy.maeCents!!.toInt())} · RMSE ${money(accuracy.rmseCents!!.toInt())}",
                                    color = Color(0xFF83D6B5), style = MaterialTheme.typography.bodySmall)
                                Text("Mean error ${money(accuracy.meanErrorCents!!.toInt())} (positive = AMP underpredicted)", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                            } else Text("No completed forecast checks yet; corrections begin after the next weekly observation.", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text("OBSERVATION HISTORY", fontWeight = FontWeight.Bold)
                    if (history.isEmpty()) Text("No historical prices recorded yet.", color = Color.Gray)
                    else LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(history) { item ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(formatDate(item.observedAt), style = MaterialTheme.typography.bodyMedium)
                                    Text(item.source + if (item.promo) " · promotion" else "", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                                }
                                Text(money(item.priceCents), fontWeight = FontWeight.SemiBold)
                            }
                            HorizontalDivider(color = Color(0xFF303B4B))
                        }
                    }
                }
            }
        }
    }

    if (showSettings) {
        SyncSettingsDialog(
            onDismiss = { showSettings = false },
            onSaved = {
                apiConfigured = ApiKeyStore(context).isConfigured()
                feedsEnabled = AmpSyncSettings(context).anyRetailerEnabled()
                syncMessage = SyncStatusStore(context).message()
                showSettings = false
            }
        )
    }
}

@Composable
private fun EmptyState() {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171E29))) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("No observed prices yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("AMP no longer displays invented sample prices. Import a CSV containing real observations for this supermarket. Each dated observation is retained for historical analysis.", color = Color.LightGray)
            Text("Required CSV columns: retailer, product_key, name, price, observed_at", color = Color(0xFF9BC5FF), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun RetailerChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) Color(0xFF24466D) else Color(0xFF171E29),
        border = BorderStroke(1.dp, if (selected) Color(0xFF83B7FF) else Color(0xFF303B4B))
    ) {
        Box(Modifier.padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
            Text(label, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ProductCard(product: AmpProduct, latest: PriceObservation?, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(15.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF171E29))
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(product.name, fontWeight = FontWeight.SemiBold)
                Text(product.brand ?: "Brand not supplied", style = MaterialTheme.typography.bodySmall, color = Color.LightGray)
                Text(product.unit ?: "Unit not supplied", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(latest?.let { money(it.priceCents) } ?: "—", color = Color(0xFF83D6B5), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(latest?.let { formatDate(it.observedAt) } ?: "No price yet", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                Text("Details →", color = Color(0xFF9BC5FF), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private fun money(cents: Int): String = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("en-AU")).format(cents / 100.0)
private fun formatDate(timestamp: Long): String = SimpleDateFormat("dd MMM yyyy", Locale.forLanguageTag("en-AU")).format(Date(timestamp))


private fun formatDateTime(timestamp: Long): String = SimpleDateFormat("dd MMM yyyy, h:mm a", Locale.forLanguageTag("en-AU")).format(Date(timestamp))
