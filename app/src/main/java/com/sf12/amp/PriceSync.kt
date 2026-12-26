package com.sf12.amp

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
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
import java.security.KeyStore
import java.time.DayOfWeek
import java.time.Duration
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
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

/** User-controlled retailer switches and Coles store selection. */
class AmpSyncSettings(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun colesEnabled(): Boolean = prefs.getBoolean("coles_enabled", false)
    fun woolworthsEnabled(): Boolean = prefs.getBoolean("woolworths_enabled", false)
    fun colesPostcode(): String = prefs.getString("coles_postcode", "2000").orEmpty().ifBlank { "2000" }

    fun save(
        colesEnabled: Boolean,
        woolworthsEnabled: Boolean,
        colesPostcode: String
    ) {
        prefs.edit()
            .putBoolean("coles_enabled", colesEnabled)
            .putBoolean("woolworths_enabled", woolworthsEnabled)
            .putString("coles_postcode", colesPostcode.filter(Char::isDigit).take(4).ifBlank { "2000" })
            .apply()
    }

    fun anyRetailerEnabled(): Boolean = colesEnabled() || woolworthsEnabled()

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

internal object ColesBuildIdExtractor {
    private val patterns = listOf(
        Regex("\"buildId\"\\s*:\\s*\"([^\"]+)\""),
        Regex("'buildId'\\s*:\\s*'([^']+)'"),
        Regex("/_next/static/([A-Za-z0-9._-]+)/_buildManifest\\.js", RegexOption.IGNORE_CASE),
        Regex("/_next/static/([A-Za-z0-9._-]+)/_ssgManifest\\.js", RegexOption.IGNORE_CASE),
        Regex("/_next/data/([A-Za-z0-9._-]+)/", RegexOption.IGNORE_CASE)
    )
    private val validId = Regex("[A-Za-z0-9._-]{1,160}")

    fun extract(html: String): String? {
        if (html.isBlank()) return null
        for (pattern in patterns) {
            val candidate = pattern.find(html)?.groupValues?.getOrNull(1) ?: continue
            if (validId.matches(candidate)) return candidate
        }
        return null
    }

    fun failureMessage(html: String): String {
        val body = html.lowercase()
        return when {
            html.isBlank() ->
                "Coles returned an empty homepage response; retry when the website is reachable."
            listOf("incapsula", "imperva", "_incapsula_resource", "px-captcha",
                "request unsuccessful", "access denied", "verify you are human")
                .any { body.contains(it) } ->
                "Coles returned a traffic-security challenge instead of its storefront page."
            listOf("waiting room", "virtual queue", "queue-it").any { body.contains(it) } ->
                "Coles returned its online waiting-room page instead of storefront data; retry later."
            else ->
                "Coles homepage response (\${html.length} characters) did not contain a recognised Next.js build ID."
        }
    }
}

private data class RetailerPage(val rows: List<ImportedPrice>, val hasMore: Boolean)
private class RetailerHttpException(val status: Int, message: String) : IOException(message)

/** Direct read-only adapters for the retailers' own product-search interfaces. */
private class RetailerClient(private val context: Context) {
    private val cookieManager = java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL)
    private var woolworthsSessionPrimed = false
    fun search(retailer: Retailer, query: String, page: Int, colesPostcode: String): RetailerPage =
        if (retailer == Retailer.WOOLWORTHS) searchWoolworths(query, page)
        else searchColes(query, page, colesPostcode)

    private fun searchWoolworths(query: String, page: Int): RetailerPage {
        if (!woolworthsSessionPrimed) {
            request("https://www.woolworths.com.au/", "GET")
            woolworthsSessionPrimed = true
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
        val rows = parseRows(raw, Retailer.WOOLWORTHS, "ONLINE")
        return RetailerPage(rows, rows.size >= 36)
    }

    private fun searchColes(query: String, page: Int, postcode: String): RetailerPage {
        val home = request("https://www.coles.com.au/", "GET")
        val buildId = ColesBuildIdExtractor.extract(home)
            ?: throw IOException(ColesBuildIdExtractor.failureMessage(home))
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val url = "https://www.coles.com.au/_next/data/" + buildId +
            "/en/search/products.json?q=" + encoded + "&page=" + page + "&postcode=" + postcode
        val raw = request(url, "GET", null, "https://www.coles.com.au/search/products?q=" + encoded)
        val rows = parseRows(raw, Retailer.COLES, "ONLINE")
        return RetailerPage(rows, rows.size >= 48)
    }

    private fun request(url: String, method: String, body: String? = null, referer: String? = null): String {
        return AmpRequestPacer.execute(context) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                val uri = java.net.URI(url)
                cookieManager.get(uri, emptyMap()).forEach { (header, values) ->
                    if (values.isNotEmpty()) c.setRequestProperty(header, values.joinToString("; "))
                }
                c.requestMethod = method
            c.connectTimeout = 12000
            c.readTimeout = 20000
            val isColes = uri.host.equals("coles.com.au", ignoreCase = true) ||
                uri.host.equals("www.coles.com.au", ignoreCase = true) ||
                uri.host.endsWith(".coles.com.au", ignoreCase = true)
            val isColesHomepage = isColes && uri.path == "/"
            c.setRequestProperty(
                "Accept",
                if (isColesHomepage)
                    "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
                else
                    "application/json, text/plain, */*"
            )
            c.setRequestProperty(
                "User-Agent",
                if (isColes) runCatching { android.webkit.WebSettings.getDefaultUserAgent(context) }
                    .getOrElse { "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36" }
                else "AMP-Android/0.3"
            )
            c.setRequestProperty("Accept-Language", "en-AU,en;q=0.9")
            if (isColesHomepage) {
                c.setRequestProperty("Sec-Fetch-Dest", "document")
                c.setRequestProperty("Sec-Fetch-Mode", "navigate")
                c.setRequestProperty("Sec-Fetch-Site", "none")
                c.setRequestProperty("Upgrade-Insecure-Requests", "1")
                c.setRequestProperty("Cache-Control", "no-cache")
            }
            if (referer != null) c.setRequestProperty("Referer", referer)
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Origin", "https://www.woolworths.com.au")
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = c.responseCode
            cookieManager.put(uri, c.headerFields)
            val stream = if (status in 200..299) c.inputStream else c.errorStream
            val result = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val retailer = if (url.contains("woolworths.com.au")) "Woolworths" else "Coles"
                val message = when (status) {
                    401, 403 -> retailer + " refused the request (HTTP " + status + ")."
                    429 -> retailer + " rate-limited AMP (HTTP 429); this run has stopped."
                    else -> retailer + " returned HTTP " + status + "."
                }
                throw RetailerHttpException(status, message)
            }
            result
            } finally { c.disconnect() }
        }
    }

    private fun parseRows(raw: String, retailer: Retailer, store: String): List<ImportedPrice> {
        val result = mutableListOf<ImportedPrice>()
        val seen = HashSet<String>()
        val observedAt = System.currentTimeMillis()
        fun walk(v: Any?) {
            when (v) {
                is JSONObject -> {
                    val idKeys = if (retailer == Retailer.WOOLWORTHS)
                        listOf("Stockcode", "stockcode", "ProductId", "product_id", "id")
                    else listOf("productId", "ProductId", "productID", "id", "sku")
                    val nameKeys = listOf("Name", "name", "DisplayName", "displayName", "title", "Title")
                    val id = first(v, idKeys)
                    val name = first(v, nameKeys)
                    val price = money(v, listOf("Price", "price", "CurrentPrice", "currentPrice"))
                    if (!id.isNullOrBlank() && !name.isNullOrBlank() && price != null && seen.add(id)) {
                        val was = money(v, listOf("WasPrice", "wasPrice", "was_price", "OriginalPrice", "originalPrice"))
                        val barcode = first(v, listOf("Barcode", "barcode", "GTIN", "gtin"))
                        val brand = first(v, listOf("Brand", "brand", "BrandName", "brandName"))
                        val unit = first(v, listOf("PackageSize", "packageSize", "Size", "size", "CupString", "cupString"))
                        val promo = (was != null && was > price) ||
                            listOf("IsOnSpecial", "isOnSpecial", "onSpecial", "isSpecial", "IsSpecial").any { v.optBoolean(it, false) }
                        result.add(ImportedPrice(retailer, id, barcode, name, brand, unit, observedAt,
                            price, was, promo, if (retailer == Retailer.COLES) store else "ONLINE",
                            if (retailer == Retailer.COLES) "Coles website search" else "Woolworths website search"))
                    }
                    val keys = v.keys()
                    while (keys.hasNext()) walk(v.opt(keys.next()))
                }
                is JSONArray -> for (i in 0 until v.length()) walk(v.opt(i))
            }
        }
        walk(JSONObject(raw))
        return result
    }

    private fun first(o: JSONObject, keys: List<String>): String? {
        for (k in keys) {
            val v = o.opt(k) ?: continue
            if (v != JSONObject.NULL && v !is JSONObject && v !is JSONArray) {
                val s = v.toString().trim()
                if (s.isNotEmpty() && s != "null") return s
            }
        }
        return null
    }

    private fun money(o: JSONObject, keys: List<String>): Int? {
        for (k in keys) {
            val v = o.opt(k) ?: continue
            val n = when (v) {
                is JSONObject -> money(v, listOf("amount", "value", "price", "Price"))?.let { BigDecimal(it).divide(BigDecimal(100)) }
                is Number -> v.toString().toBigDecimalOrNull()
                is String -> v.replace("$", "").replace(",", "").trim().toBigDecimalOrNull()
                else -> null
            } ?: continue
            return try { n.multiply(BigDecimal(100)).setScale(0, RoundingMode.HALF_UP).intValueExact().takeIf { it >= 0 } }
            catch (_: Exception) { null }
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
        val retailers = buildList {
            if (settings.colesEnabled()) add(Retailer.COLES)
            if (settings.woolworthsEnabled()) add(Retailer.WOOLWORTHS)
        }
        if (retailers.isEmpty()) {
            state.update("Enable Coles or Woolworths in Settings before syncing.")
            return Result.failure()
        }
        state.update("Connecting directly to retailer product feeds…")
        val client = RetailerClient(applicationContext)
        val db = AmpDatabase(applicationContext)
        val pending = mutableListOf<ImportedPrice>()
        val summaries = mutableListOf<String>()
        try {
            for (retailer in retailers) {
                if (isStopped) return Result.failure()
                state.update("Collecting " + retailer.display + " prices…")
                val rows = collectRetailer(client, retailer, settings.colesPostcode())
                pending.addAll(rows)
                summaries.add(retailer.display + ": " + rows.size + " distinct products")
            }
            if (isStopped) return Result.failure()
            val imported = db.importRows(pending)
            state.update("Sync complete · " + summaries.joinToString(" · ") + " · " +
                imported.inserted + " new observations saved", System.currentTimeMillis(), imported.inserted)
            return Result.success()
        } catch (e: RetailerHttpException) {
            state.update(e.message ?: "Retailer request failed.")
            return Result.failure()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            state.update("Sync interrupted; no incomplete batch was saved.")
            return Result.retry()
        } catch (e: IOException) {
            state.update("Retailer connection failed: " + (e.message ?: "network unavailable"))
            return if (runAttemptCount < 2) Result.retry() else Result.failure()
        } catch (e: Exception) {
            state.update("Sync failed: " + (e.message ?: e.javaClass.simpleName))
            return Result.failure()
        } finally { db.close() }
    }

    private fun collectRetailer(client: RetailerClient, retailer: Retailer, postcode: String): List<ImportedPrice> {
        val queries = listOf("milk", "bread", "eggs", "fruit", "vegetables", "pasta", "cleaning", "toilet paper")
        val products = linkedMapOf<String, ImportedPrice>()
        val more = mutableListOf<String>()
        var count = 0
        for (q in queries) {
            if (products.size >= CollectionPolicy.LOGICAL_BATCH_PRODUCTS || count >= 8 || isStopped) break
            val page = client.search(retailer, q, 1, postcode)
            count++
            page.rows.forEach { products.putIfAbsent(it.productKey, it) }
            if (page.hasMore) more.add(q)
        }
        for (q in more) {
            if (products.size >= CollectionPolicy.LOGICAL_BATCH_PRODUCTS || count >= 10 || isStopped) break
            val page = client.search(retailer, q, 2, postcode)
            count++
            page.rows.forEach { products.putIfAbsent(it.productKey, it) }
        }
        return products.values.take(CollectionPolicy.LOGICAL_BATCH_PRODUCTS)
    }
}
