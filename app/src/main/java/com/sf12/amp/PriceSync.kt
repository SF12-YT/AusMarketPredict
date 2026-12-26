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

/**
 * Stores the Scavio credential encrypted with an AES-GCM key held by Android Keystore.
 * The key is never written to the repository or Android preferences in plaintext.
 */
class ApiKeyStore(context: Context) {
    private val prefs = context.getSharedPreferences("amp_secure_settings", Context.MODE_PRIVATE)

    fun isConfigured(): Boolean = !read().isNullOrBlank()

    fun save(apiKey: String) {
        val value = apiKey.trim()
        require(value.isNotBlank()) { "API key cannot be empty." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val payload = cipher.iv + encrypted
        prefs.edit().putString(KEY_NAME, Base64.encodeToString(payload, Base64.NO_WRAP)).apply()
    }

    fun read(): String? {
        val stored = prefs.getString(KEY_NAME, null) ?: return null
        return try {
            val payload = Base64.decode(stored, Base64.NO_WRAP)
            if (payload.size <= IV_LENGTH) return null
            val iv = payload.copyOfRange(0, IV_LENGTH)
            val encrypted = payload.copyOfRange(IV_LENGTH, payload.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun clear() {
        prefs.edit().remove(KEY_NAME).apply()
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEY_ALIAS = "amp_scavio_api_key_v1"
        const val KEY_NAME = "scavio_api_key"
        const val IV_LENGTH = 12
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/** User-controlled retailer switches and Coles store selection. */
class AmpSyncSettings(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun colesEnabled(): Boolean = prefs.getBoolean("coles_enabled", false)
    fun woolworthsEnabled(): Boolean = prefs.getBoolean("woolworths_enabled", false)
    fun colesStoreId(): String = prefs.getString("coles_store_id", "7674").orEmpty().ifBlank { "7674" }

    fun save(
        colesEnabled: Boolean,
        woolworthsEnabled: Boolean,
        colesStoreId: String
    ) {
        prefs.edit()
            .putBoolean("coles_enabled", colesEnabled)
            .putBoolean("woolworths_enabled", woolworthsEnabled)
            .putString("coles_store_id", colesStoreId.trim().ifBlank { "7674" })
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
        val ready = ApiKeyStore(context).isConfigured() && AmpSyncSettings(context).anyRetailerEnabled()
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

private data class ProviderPage(
    val rows: List<ImportedPrice>,
    val maxPage: Int,
    val hasMore: Boolean
)

private class ScavioHttpException(val status: Int, message: String) : IOException(message)

/** Scavio's documented JSON endpoints; no retailer website scraping is performed in this app. */
private class ScavioClient(private val apiKey: String) {
    fun search(retailer: Retailer, query: String, page: Int, colesStoreId: String): ProviderPage {
        val retailerPath = if (retailer == Retailer.COLES) "coles" else "woolworths"
        val body = JSONObject().put("query", query).put("page", page)
        if (retailer == Retailer.COLES) body.put("store_id", colesStoreId)
        val response = post("/api/v1/" + retailerPath + "/search", body)
        val data = response.optJSONObject("data")
            ?: throw IOException("The data provider returned an unrecognised response.")
        val items = data.optJSONArray("items") ?: JSONArray()
        val observedAt = System.currentTimeMillis()
        val storeCode = if (retailer == Retailer.COLES) {
            data.optString("store_used", colesStoreId).ifBlank { colesStoreId }
        } else {
            "ONLINE"
        }
        val rows = ArrayList<ImportedPrice>(items.length())
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val productKey = when (retailer) {
                Retailer.COLES -> item.optString("product_id").ifBlank { item.optString("id") }
                Retailer.WOOLWORTHS -> item.optString("stockcode").ifBlank { item.optString("product_id") }
            }.trim()
            val name = item.optString("name").trim()
            val priceCents = cents(item, "price")
            if (productKey.isBlank() || productKey == "null" || name.isBlank() || name == "null" || priceCents == null) continue
            val wasPriceCents = cents(item, "was_price")
            val promoTags = item.optJSONArray("promo_tags")
                ?: item.optJSONArray("promotion_tags")
            val promo = item.optBoolean("on_special", false) ||
                item.optBoolean("half_price", false) ||
                item.optBoolean("everyday_rewards_offer", false) ||
                (promoTags?.length() ?: 0) > 0 ||
                (wasPriceCents != null && wasPriceCents > priceCents)
            val unit = item.optString("size").takeIf { it.isNotBlank() && it != "null" }
                ?: item.optString("unit_price_text").takeIf { it.isNotBlank() && it != "null" }
            rows += ImportedPrice(
                retailer = retailer,
                productKey = productKey,
                barcode = item.optString("barcode").takeIf { it.isNotBlank() && it != "null" },
                name = name,
                brand = item.optString("brand").takeIf { it.isNotBlank() && it != "null" },
                unit = unit,
                observedAt = observedAt,
                priceCents = priceCents,
                wasPriceCents = wasPriceCents,
                promo = promo,
                storeCode = storeCode,
                source = "Scavio API · " + retailer.display
            )
        }
        return ProviderPage(
            rows = rows,
            maxPage = data.optInt("max_page", page).coerceAtLeast(page),
            hasMore = data.optBoolean("has_more", false)
        )
    }

    private fun post(path: String, body: JSONObject): JSONObject {
        val connection = (URL("https://api.scavio.dev" + path).openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 25_000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer " + apiKey)
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "application/json")
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val message = when (status) {
                    401 -> "The Scavio API key was rejected. Check it in Settings."
                    402 -> "The Scavio credit balance is exhausted. CSV import remains available."
                    403 -> "The data provider denied this request. Check the provider account and retailer permissions."
                    429 -> "The data provider rate-limited this run. AMP stopped without retrying."
                    else -> "The data provider returned HTTP " + status + "."
                }
                throw ScavioHttpException(status, message)
            }
            return JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    private fun cents(item: JSONObject, key: String): Int? {
        if (!item.has(key) || item.isNull(key)) return null
        return try {
            BigDecimal(item.get(key).toString())
                .multiply(BigDecimal(100))
                .setScale(0, RoundingMode.HALF_UP)
                .intValueExact()
                .takeIf { it >= 0 }
        } catch (_: Exception) {
            null
        }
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

class PriceSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {

    override fun doWork(): Result {
        val state = SyncStatusStore(applicationContext)
        val settings = AmpSyncSettings(applicationContext)
        val apiKey = ApiKeyStore(applicationContext).read()
        if (apiKey.isNullOrBlank()) {
            state.update("Add a Scavio API key in Settings before syncing.")
            return Result.failure()
        }
        val retailers = buildList {
            if (settings.colesEnabled()) add(Retailer.COLES)
            if (settings.woolworthsEnabled()) add(Retailer.WOOLWORTHS)
        }
        if (retailers.isEmpty()) {
            state.update("Enable at least one retailer in Settings.")
            return Result.failure()
        }

        state.update("Connecting to the configured price provider…")
        val client = ScavioClient(apiKey)
        val database = AmpDatabase(applicationContext)
        var importedTotal = 0
        val detail = mutableListOf<String>()
        val pendingRows = mutableListOf<ImportedPrice>()

        try {
            for (retailer in retailers) {
                if (isStopped) return Result.failure()
                state.update("Collecting " + retailer.display + " prices…")
                val rows = collectRetailer(
                    client = client,
                    retailer = retailer,
                    colesStoreId = settings.colesStoreId()
                )
                pendingRows += rows
                detail += retailer.display + ": " + rows.size + " distinct products retrieved"
            }
            if (isStopped) return Result.failure()
            val imported = database.importRows(pendingRows)
            importedTotal = imported.inserted
            val completed = System.currentTimeMillis()
            val summary = detail.joinToString(" · ") + " · " + importedTotal + " new observations saved"
            state.update("Sync complete · " + summary, completed, importedTotal)
            return Result.success()
        } catch (e: ScavioHttpException) {
            state.update(e.message ?: "The provider rejected the request.")
            return Result.failure()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            state.update("Sync paused. It will resume when Android runs the next scheduled attempt.")
            return if (runAttemptCount < 2) Result.retry() else Result.failure()
        } catch (e: IOException) {
            state.update("Network/provider connection failed: " + (e.message ?: "connection unavailable"))
            return if (runAttemptCount < 2) Result.retry() else Result.failure()
        } catch (e: Exception) {
            state.update("Sync failed: " + (e.message ?: e.javaClass.simpleName))
            return Result.failure()
        } finally {
            database.close()
        }
    }

    private fun collectRetailer(
        client: ScavioClient,
        retailer: Retailer,
        colesStoreId: String
    ): List<ImportedPrice> {
        val queries = listOf(
            "milk", "bread", "eggs", "fruit", "vegetables",
            "pasta", "cleaning", "toilet paper"
        )
        val products = linkedMapOf<String, ImportedPrice>()
        val extraPages = mutableListOf<String>()
        var requestCount = 0
        val maxRequests = 10

        // First pass samples different aisles rather than taking all 250 records
        // from one broad search such as milk.
        for (query in queries) {
            if (products.size >= CollectionPolicy.LOGICAL_BATCH_PRODUCTS || requestCount >= 8 || isStopped) break
            val page = AmpRequestPacer.execute(applicationContext) {
                client.search(retailer, query, 1, colesStoreId)
            }
            requestCount++
            page.rows.forEach { products.putIfAbsent(it.productKey, it) }
            if (page.hasMore && page.maxPage > 1) extraPages += query
        }

        // If overlapping results leave the catalogue short, use at most two extra pages.
        for (query in extraPages) {
            if (products.size >= CollectionPolicy.LOGICAL_BATCH_PRODUCTS || requestCount >= maxRequests || isStopped) break
            val next = AmpRequestPacer.execute(applicationContext) {
                client.search(retailer, query, 2, colesStoreId)
            }
            requestCount++
            next.rows.forEach { products.putIfAbsent(it.productKey, it) }
        }
        return products.values.take(CollectionPolicy.LOGICAL_BATCH_PRODUCTS)
    }

}
