package com.sf12.amp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private enum class Supermarket { COLES, WOOLWORTHS }

private data class Product(
    val name: String,
    val brand: String,
    val barcode: String,
    val colesPrice: String,
    val woolworthsPrice: String,
    val unit: String
)

private val demoProducts = listOf(
    Product("Full Cream Milk 2L", "Dairy Farmers", "9310012000012", "$3.50", "$3.50", "$1.75/L"),
    Product("Rolled Oats 1kg", "Uncle Tobys", "9300605140018", "$4.80", "$5.00", "$0.48/100g"),
    Product("Greek Yoghurt  со 1kg".replace(" со ", " "), "Farmers Union", "931 yoghurt 001", "$7.00", "$7.20", "$0.70/100g"),
    Product("Bananas", "Fresh produce", "PRODUCE-BANANA", "$3.50/kg", "$3.90/kg", "per kg")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AmpApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AmpApp() {
    var selectedMarket by remember { mutableStateOf(Supermarket.COLES) }
    var query by remember { mutableStateOf("") }
    var selectedProduct by remember { mutableStateOf<Product?>(null) }

    val filtered = remember(query) {
        demoProducts.filter {
            it.name.contains(query, true) || it.brand.contains(query, true) || it.barcode.contains(query, true)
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
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MarketChip("Coles", selectedMarket == Supermarket.COLES, Modifier.weight(1f)) {
                        selectedMarket = Supermarket.COLES
                        selectedProduct = null
                    }
                    MarketChip("Woolworths", selectedMarket == Supermarket.WOOLWORTHS, Modifier.weight(1f)) {
                        selectedMarket = Supermarket.WOOLWORTHS
                        selectedProduct = null
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Search products, brands or barcode") },
                    placeholder = { Text("e.g. milk, oats, 9300…") }
                )

                if (selectedProduct == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("PRODUCT CATALOGUE", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text("${filtered.size} demo items", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(filtered) { product ->
                            ProductCard(product, selectedMarket) { selectedProduct = product }
                        }
                    }
                } else {
                    val product = selectedProduct!!
                    TextButton(onClick = { selectedProduct = null }) { Text("← Back to products") }
                    Text(product.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(product.brand, color = Color.LightGray)
                    PricePanel(
                        market = if (selectedMarket == Supermarket.COLES) "Coles" else "Woolworths",
                        price = if (selectedMarket == Supermarket.COLES) product.colesPrice else product.woolworthsPrice,
                        unit = product.unit
                    )
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171E29))) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("PRICE HISTORY", fontWeight = FontWeight.Bold)
                            Text("Historical observations will appear after weekly collection begins.", color = Color.LightGray)
                            Text("NEXT-WEEK FORECAST", fontWeight = FontWeight.Bold)
                            Text("Insufficient historical data", color = Color(0xFFFFD18A))
                            Text("AMP will not invent a prediction before enough observations exist.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                    }
                    Text("Barcode: ${product.barcode}", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                }

                Text(
                    "Prototype catalogue · illustrative values only · not live supermarket prices",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray
                )
            }
        }
    }
}

@Composable
private fun MarketChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) Color(0xFF24466D) else Color(0xFF171E29),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) Color(0xFF83B7FF) else Color(0xFF303B4B))
    ) {
        Box(Modifier.padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
            Text(label, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ProductCard(product: Product, market: Supermarket, onClick: () -> Unit) {
    val price = if (market == Supermarket.COLES) product.colesPrice else product.woolworthsPrice
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF171E29))
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(product.name, fontWeight = FontWeight.SemiBold)
                Text(product.brand, style = MaterialTheme.typography.bodySmall, color = Color.LightGray)
                Text(product.unit, style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            }
            Text(price, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color(0xFF9BC5FF))
        }
    }
}

@Composable
private fun PricePanel(market: String, price: String, unit: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171E29))) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(market.uppercase(), style = MaterialTheme.typography.labelMedium, color = Color.LightGray)
            Text(price, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Text(unit, color = Color.LightGray)
        }
    }
}
