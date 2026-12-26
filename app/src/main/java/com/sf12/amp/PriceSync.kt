package com.sf12.amp

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.WorkManager
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.HttpURLConnection
import java.net.URL
import java.time.DayOfWeek
import java.time.Duration
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/** Removes the obsolete encrypted provider credential from earlier AMP builds. */
object LegacyProviderCleanup {
    fun run(context: Context) {
        context.getSharedPreferences("amp_secure_settings", Context.MODE_PRIVATE).edit().clear().apply()
        try {
            val keyStore = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (keyStore.containsAlias("amp_scavio_api_key_v1")) keyStore.deleteEntry("amp_scavio_api_key_v1")
        } catch (_: Exception) { }
    }
}

/** User-controlled Woolworths feed switch. */
class AmpSyncSettings(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun woolworthsEnabled(): Boolean = prefs.getBoolean("woolworths_enabled", false)

    fun save(woolworthsEnabled: Boolean) {
        prefs.edit()
            .putBoolean("woolworths_enabled", woolworthsEnabled)
            .remove("coles_enabled")
            .remove("coles_postcode")
            .apply()
    }

    fun anyRetailerEnabled(): Boolean = woolworthsEnabled()

    companion object {
        const val PREFS_NAME = "amp_sync_settings"
    }
}

/** Lightweight status channel shared by the UI and WorkManager worker. */
class SyncStatusStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun message(): String = prefs.getString("message", "Price feed not configured").orEmpty()
    fun completedAt(): Long = prefs.getLong("completed_at", 0L)
    fun lastImported(): Int = prefs.getInt("last_imported", 0)

    fun update(message: String, completedAt: Long? = null, imported: Int? = null) {
        val edit = prefs.edit().putString("message", message)
        if (completedAt != null) edit.putLong("completed_at", completedAt)
        if (imported != null) edit.putInt("last_imported", imported)
        edit.apply()
    }

    companion object {
        const val PREFS_NAME = "amp_sync_status"
    }
}

/** Wednesday 08:00 local-time schedule plus a user-triggered one-off run. */
object SyncScheduler {
    private const val WEEKLY_NAME = "amp_weekly_price_sync"
    private const val MANUAL_NAME = "amp_manual_price_sync"

    fun ensureWeeklyIfReady(context: Context) {
        val ready = AmpSyncSettings(context).anyRetailerEnabled()
        if (!ready) {
            WorkManager.getInstance(context).cancelUniqueWork(WEEKLY_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<PriceSyncWorker>(7, TimeUnit.DAYS)
            .setInitialDelay(nextWednesdayDelayMillis(), TimeUnit.MILLISECONDS)
            .setConstraints(networkConstraints())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WEEKLY_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun enqueueNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<PriceSyncWorker>()
            .setConstraints(networkConstraints())
            .addTag("amp-price-sync")
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            MANUAL_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun nextWednesdayDelayMillis(now: ZonedDateTime = ZonedDateTime.now()): Long {
        val candidate = now.with(TemporalAdjusters.nextOrSame(DayOfWeek.WEDNESDAY))
            .withHour(8).withMinute(0).withSecond(0).withNano(0)
        val target = if (candidate.isAfter(now)) candidate else candidate.plusWeeks(1)
        return Duration.between(now, target).toMillis().coerceAtLeast(0L)
    }

    private fun networkConstraints(): Constraints =
        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
}

private data class RetailerPage(val rows: List<ImportedPrice>, val hasMore: Boolean)
private class RetailerHttpException(val status: Int, message: String) : IOException(message)

/** Direct read-only adapters for the retailers' own product-search interfaces. */
/** Read-only adapter for Woolworths' own product-search interface. */
private class RetailerClient(private val context: Context) {
    private val cookieManager = java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL)
    private var sessionPrimed = false

    fun search(query: String, page: Int): RetailerPage = searchWoolworths(query, page)

    private fun searchWoolworths(query: String, page: Int): RetailerPage {
        if (!sessionPrimed) {
            request("https://www.woolworths.com.au/", "GET")
            sessionPrimed = true
        }
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val body = JSONObject().put("Filters", JSONArray()).put("IsSpecial", false)
            .put("Location", "/shop/search/products?searchTerm=" + encoded)
            .put("PageNumber", page).put("PageSize", 36).put("SearchTerm", query)
            .put("SortType", "TraderRelevance").put("IsHideEverydayMarketProducts", false)
            .put("IsRegisteredRewardCardPromotion", JSONObject.NULL)
            .put("ExcludeSearchTypes", JSONArray().put("UntraceableVendors"))
            .put("GpBoost", 0).put("GroupEdmVariants", false).put("EnableAdReRanking", false)
        val raw = request("https://www.woolworths.com.au/apis/ui/Search/products", "POST",
            body.toString(), "https://www.woolworths.com.au/shop/search/products?searchTerm=" + encoded)
        val rows = parseRows(raw)
        return RetailerPage(rows, rows.size >= 36)
    }

    private fun request(url: String, method: String, body: String? = null, referer: String? = null): String {
        return AmpRequestPacer.execute(context) {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                val uri = java.net.URI(url)
                cookieManager.get(uri, emptyMap()).forEach { (header, values) ->
                    if (values.isNotEmpty()) connection.setRequestProperty(header, values.joinToString("; "))
                }
                connection.requestMethod = method
                connection.connectTimeout = 12000
                connection.readTimeout = 20000
                connection.setRequestProperty("Accept", "application/json, text/plain, */*")
                connection.setRequestProperty("User-Agent", "AMP-Android/0.3.2")
                connection.setRequestProperty("Accept-Language", "en-AU,en;q=0.9")
                if (referer != null) connection.setRequestProperty("Referer", referer)
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Origin", "https://www.woolworths.com.au")
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val status = connection.responseCode
                cookieManager.put(uri, connection.headerFields)
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val result = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    val message = when (status) {
                        401, 403 -> "Woolworths refused the request (HTTP $status)."
                        429 -> "Woolworths rate-limited AMP (HTTP 429); this run has stopped."
                        else -> "Woolworths returned HTTP $status."
                    }
                    throw RetailerHttpException(status, message)
                }
                result
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun parseRows(raw: String): List<ImportedPrice> {
        val result = mutableListOf<ImportedPrice>()
        val seen = HashSet<String>()
        val observedAt = System.currentTimeMillis()

        fun walk(value: Any?) {
            when (value) {
                is JSONObject -> {
                    val id = first(value, listOf("Stockcode", "stockcode", "ProductId", "product_id", "id"))
                    val name = first(value, listOf("Name", "name", "DisplayName", "displayName", "title", "Title"))
                    val price = money(value, listOf("Price", "price", "CurrentPrice", "currentPrice"))
                    if (!id.isNullOrBlank() && !name.isNullOrBlank() && price != null && seen.add(id)) {
                        val was = money(value, listOf("WasPrice", "wasPrice", "was_price", "OriginalPrice", "originalPrice"))
                        val barcode = first(value, listOf("Barcode", "barcode", "GTIN", "gtin"))
                        val brand = first(value, listOf("Brand", "brand", "BrandName", "brandName"))
                        val unit = first(value, listOf("PackageSize", "packageSize", "Size", "size", "CupString", "cupString"))
                        val promo = (was != null && was > price) ||
                            listOf("IsOnSpecial", "isOnSpecial", "onSpecial", "isSpecial", "IsSpecial")
                                .any { value.optBoolean(it, false) }
                        result.add(ImportedPrice(
                            Retailer.WOOLWORTHS, id, barcode, name, brand, unit, observedAt,
                            price, was, promo, "ONLINE", "Woolworths website search"
                        ))
                    }
                    val keys = value.keys()
                    while (keys.hasNext()) walk(value.opt(keys.next()))
                }
                is JSONArray -> for (i in 0 until value.length()) walk(value.opt(i))
            }
        }

        walk(JSONObject(raw))
        return result
    }

    private fun first(value: JSONObject, keys: List<String>): String? {
        for (key in keys) {
            val item = value.opt(key) ?: continue
            if (item != JSONObject.NULL && item !is JSONObject && item !is JSONArray) {
                val string = item.toString().trim()
                if (string.isNotEmpty() && string != "null") return string
            }
        }
        return null
    }

    private fun money(value: JSONObject, keys: List<String>): Int? {
        for (key in keys) {
            val item = value.opt(key) ?: continue
            val amount = when (item) {
                is JSONObject -> money(item, listOf("amount", "value", "price", "Price"))
                    ?.let { BigDecimal(it).divide(BigDecimal(100)) }
                is Number -> item.toString().toBigDecimalOrNull()
                is String -> item.replace("$", "").replace(",", "").trim().toBigDecimalOrNull()
                else -> null
            } ?: continue
            return try {
                amount.multiply(BigDecimal(100)).setScale(0, RoundingMode.HALF_UP)
                    .intValueExact().takeIf { it >= 0 }
            } catch (_: Exception) {
                null
            }
        }
        return null
    }
}

/**
 * Serialises API calls across manual and scheduled workers.
 * Persisting the last start time preserves the five-second gap after restarts.
 */
private object AmpRequestPacer {
    @Synchronized
    fun <T> execute(context: Context, action: () -> T): T {
        val prefs = context.getSharedPreferences("amp_sync_status", Context.MODE_PRIVATE)
        val previousStart = prefs.getLong("last_request_started_at", 0L)
        val remaining = CollectionPolicy.nextRequestTimeMillis(previousStart) - System.currentTimeMillis()
        if (previousStart > 0L && remaining > 0L) Thread.sleep(remaining)
        prefs.edit().putLong("last_request_started_at", System.currentTimeMillis()).commit()
        return action()
    }
}

class PriceSyncWorker(appContext: Context, params: WorkerParameters) : Worker(appContext, params) {
    override fun doWork(): Result {
        val state = SyncStatusStore(applicationContext)
        val settings = AmpSyncSettings(applicationContext)
        if (!settings.woolworthsEnabled()) {
            state.update("Enable Woolworths in Settings before syncing.")
            return Result.failure()
        }

        state.update("Connecting to the Woolworths product feed…")
        val client = RetailerClient(applicationContext)
        val db = AmpDatabase(applicationContext)
        try {
            state.update("Collecting Woolworths prices…")
            val rows = collectWoolworths(client)
            if (isStopped) return Result.failure()
            val imported = db.importRows(rows)
            state.update(
                "Sync complete · Woolworths: ${rows.size} distinct products · " +
                    "${imported.inserted} new observations saved",
                System.currentTimeMillis(),
                imported.inserted
            )
            return Result.success()
        } catch (e: RetailerHttpException) {
            state.update(e.message ?: "Woolworths request failed.")
            return Result.failure()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            state.update("Sync interrupted; no incomplete batch was saved.")
            return Result.retry()
        } catch (e: IOException) {
            state.update("Woolworths connection failed: " + (e.message ?: "network unavailable"))
            return if (runAttemptCount < 2) Result.retry() else Result.failure()
        } catch (e: Exception) {
            state.update("Sync failed: " + (e.message ?: e.javaClass.simpleName))
            return Result.failure()
        } finally {
            db.close()
        }
    }

    private fun collectWoolworths(client: RetailerClient): List<ImportedPrice> {
        val queries = listOf("milk", "bread", "eggs", "fruit", "vegetables", "pasta", "cleaning", "toilet paper")
        val products = linkedMapOf<String, ImportedPrice>()
        val more = mutableListOf<String>()
        var count = 0
        for (query in queries) {
            if (products.size >= CollectionPolicy.LOGICAL_BATCH_PRODUCTS || count >= 8 || isStopped) break
            val page = client.search(query, 1)
            count++
            page.rows.forEach { products.putIfAbsent(it.productKey, it) }
            if (page.hasMore) more.add(query)
        }
        for (query in more) {
            if (products.size >= CollectionPolicy.LOGICAL_BATCH_PRODUCTS || count >= 10 || isStopped) break
            val page = client.search(query, 2)
            count++
            page.rows.forEach { products.putIfAbsent(it.productKey, it) }
        }
        return products.values.take(CollectionPolicy.LOGICAL_BATCH_PRODUCTS)
    }
}
