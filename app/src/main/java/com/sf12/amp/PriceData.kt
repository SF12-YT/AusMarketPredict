package com.sf12.amp

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class Retailer(val wire: String, val display: String) {
    COLES("coles", "Coles"),
    WOOLWORTHS("woolworths", "Woolworths");

    companion object {
        fun fromWire(value: String): Retailer? = entries.firstOrNull { it.wire == value.trim().lowercase() }
    }
}

data class AmpProduct(
    val id: Long,
    val retailer: Retailer,
    val productKey: String,
    val barcode: String?,
    val name: String,
    val brand: String?,
    val unit: String?
)

data class PriceObservation(
    val observedAt: Long,
    val priceCents: Int,
    val wasPriceCents: Int?,
    val promo: Boolean,
    val storeCode: String?,
    val source: String
)

data class PriceForecast(
    val expectedCents: Int,
    val lowerCents: Int,
    val upperCents: Int,
    val confidence: String,
    val sampleCount: Int,
    val method: String
)

/** Local, durable store. Observations are append-only and retailer-specific. */
class AmpDatabase(context: Context) : SQLiteOpenHelper(context, "amp_prices.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE products (
              _id INTEGER PRIMARY KEY AUTOINCREMENT,
              retailer TEXT NOT NULL,
              product_key TEXT NOT NULL,
              barcode TEXT,
              name TEXT NOT NULL,
              brand TEXT,
              unit TEXT,
              UNIQUE(retailer, product_key)
            )
        """.trimIndent())
        db.execSQL("""
            CREATE TABLE observations (
              _id INTEGER PRIMARY KEY AUTOINCREMENT,
              product_id INTEGER NOT NULL REFERENCES products(_id),
              observed_at INTEGER NOT NULL,
              price_cents INTEGER NOT NULL CHECK(price_cents >= 0),
              was_price_cents INTEGER,
              promo INTEGER NOT NULL DEFAULT 0,
              store_code TEXT NOT NULL DEFAULT '',
              source TEXT NOT NULL,
              UNIQUE(product_id, observed_at, store_code)
            )
        """.trimIndent())
        db.execSQL("CREATE INDEX observations_product_time ON observations(product_id, observed_at DESC)")
        db.execSQL("CREATE INDEX products_barcode ON products(barcode)")
        createForecastTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createForecastTable(db)
        // Historical products and observations are never discarded.
    }

    private fun createForecastTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS forecasts (
              _id INTEGER PRIMARY KEY AUTOINCREMENT,
              product_id INTEGER NOT NULL REFERENCES products(_id),
              created_at INTEGER NOT NULL, target_at INTEGER NOT NULL,
              predicted_cents INTEGER NOT NULL, lower_cents INTEGER NOT NULL,
              upper_cents INTEGER NOT NULL, model_version TEXT NOT NULL,
              status TEXT NOT NULL DEFAULT 'pending',
              actual_cents INTEGER, error_cents INTEGER, evaluated_at INTEGER,
              UNIQUE(product_id, target_at)
            )
        """.trimIndent())
        db.execSQL("CREATE INDEX IF NOT EXISTS forecasts_product_target ON forecasts(product_id, target_at DESC)")
    }

    @Synchronized
    fun importRows(rows: List<ImportedPrice>): ImportResult {
        val db = writableDatabase
        var accepted = 0
        var skipped = 0
        db.beginTransaction()
        try {
            rows.forEach { row ->
                val productValues = ContentValues().apply {
                    put("retailer", row.retailer.wire)
                    put("product_key", row.productKey)
                    put("barcode", row.barcode)
                    put("name", row.name)
                    put("brand", row.brand)
                    put("unit", row.unit)
                }
                db.insertWithOnConflict("products", null, productValues, SQLiteDatabase.CONFLICT_IGNORE)
                val productId = db.rawQuery(
                    "SELECT _id FROM products WHERE retailer=? AND product_key=?",
                    arrayOf(row.retailer.wire, row.productKey)
                ).use { if (it.moveToFirst()) it.getLong(0) else -1L }
                if (productId < 0) { skipped++; return@forEach }
                val values = ContentValues().apply {
                    put("product_id", productId)
                    put("observed_at", row.observedAt)
                    put("price_cents", row.priceCents)
                    put("was_price_cents", row.wasPriceCents)
                    put("promo", if (row.promo) 1 else 0)
                    put("store_code", row.storeCode.orEmpty())
                    put("source", row.source)
                }
                val result = db.insertWithOnConflict("observations", null, values, SQLiteDatabase.CONFLICT_IGNORE)
                if (result == -1L) skipped++ else {
                    accepted++
                    evaluateDueForecasts(db, productId, row.observedAt, row.priceCents)
                }
            }
            rows.map { it.retailer.wire to it.productKey }.distinct().forEach { (retailer, key) ->
                val id = db.rawQuery("SELECT _id FROM products WHERE retailer=? AND product_key=?",
                    arrayOf(retailer, key)).use { if (it.moveToFirst()) it.getLong(0) else -1L }
                if (id > 0) createNextForecast(db, id)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return ImportResult(accepted, skipped)
    }

    private fun evaluateDueForecasts(db: SQLiteDatabase, productId: Long, observedAt: Long, actualCents: Int) {
        val graceMs = 14L * 24 * 60 * 60 * 1000
        db.execSQL("UPDATE forecasts SET status='expired' WHERE product_id=? AND status='pending' AND target_at<?",
            arrayOf(productId, observedAt - graceMs))
        val due = db.rawQuery(
            "SELECT _id,predicted_cents FROM forecasts WHERE product_id=? AND status='pending' AND target_at<=? ORDER BY target_at DESC LIMIT 1",
            arrayOf(productId.toString(), observedAt.toString())).use { c ->
            if (c.moveToFirst()) c.getLong(0) to c.getInt(1) else null
        } ?: return
        val values = ContentValues().apply {
            put("status", "evaluated"); put("actual_cents", actualCents)
            put("error_cents", actualCents - due.second); put("evaluated_at", observedAt)
        }
        db.update("forecasts", values, "_id=?", arrayOf(due.first.toString()))
    }

    private fun createNextForecast(db: SQLiteDatabase, productId: Long) {
        val history = db.rawQuery(
            "SELECT observed_at,price_cents,was_price_cents,promo,store_code,source FROM observations WHERE product_id=? ORDER BY observed_at DESC LIMIT 52",
            arrayOf(productId.toString())).use { c ->
            val rows = mutableListOf<PriceObservation>()
            while (c.moveToNext()) rows += PriceObservation(c.getLong(0),c.getInt(1),
                if (c.isNull(2)) null else c.getInt(2),c.getInt(3)==1,
                if (c.isNull(4)) null else c.getString(4),c.getString(5))
            rows
        }
        if (history.isEmpty()) return
        val newestAt = history.first().observedAt
        val targetAt = newestAt + 7L * 24 * 60 * 60 * 1000
        val now = System.currentTimeMillis()
        // Do not backdate predictions from old CSV history or create already-due predictions.
        if (newestAt > now || now - newestAt > 10L * 24 * 60 * 60 * 1000 || targetAt <= now) return
        val exists = db.rawQuery("SELECT 1 FROM forecasts WHERE product_id=? AND target_at=?",
            arrayOf(productId.toString(),targetAt.toString())).use { it.moveToFirst() }
        if (exists) return
        val errors = mutableListOf<Int>()
        db.rawQuery("SELECT error_cents FROM forecasts WHERE product_id=? AND status='evaluated' ORDER BY evaluated_at DESC LIMIT 12",
            arrayOf(productId.toString())).use { c -> while(c.moveToNext()) if(!c.isNull(0)) errors += c.getInt(0) }
        val base = AmpForecaster.forecast(history) ?: return
        val correction = AmpForecastCorrection.correctionCents(errors, history.first().priceCents)
        val expected = (base.expectedCents + correction).coerceAtLeast(0)
        val values = ContentValues().apply {
            put("product_id",productId); put("created_at",now); put("target_at",targetAt)
            put("predicted_cents",expected); put("lower_cents",(base.lowerCents+correction).coerceAtLeast(0))
            put("upper_cents",(base.upperCents+correction).coerceAtLeast(expected))
            put("model_version","median-trend-bias-v1"); put("status","pending")
        }
        db.insertWithOnConflict("forecasts",null,values,SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun latestForecast(productId: Long): SavedPriceForecast? =
        readableDatabase.rawQuery("SELECT created_at,target_at,predicted_cents,lower_cents,upper_cents,model_version,status,actual_cents,error_cents FROM forecasts WHERE product_id=? ORDER BY target_at DESC LIMIT 1",
            arrayOf(productId.toString())).use { c ->
            if(!c.moveToFirst()) null else SavedPriceForecast(c.getLong(0),c.getLong(1),c.getInt(2),c.getInt(3),
                c.getInt(4),c.getString(5),c.getString(6),if(c.isNull(7)) null else c.getInt(7),
                if(c.isNull(8)) null else c.getInt(8))
        }

    fun forecastAccuracy(productId: Long): ForecastAccuracy =
        readableDatabase.rawQuery("SELECT error_cents FROM forecasts WHERE product_id=? AND status='evaluated' AND error_cents IS NOT NULL",
            arrayOf(productId.toString())).use { c ->
            val errors=mutableListOf<Int>()
            while(c.moveToNext()) errors += c.getInt(0)
            if(errors.isEmpty()) ForecastAccuracy(0,null,null,null) else ForecastAccuracy(
                errors.size, errors.map { abs(it).toDouble() }.average(),
                sqrt(errors.map { it.toDouble()*it }.average()), errors.average())
        }

    fun search(retailer: Retailer, query: String): List<AmpProduct> {
        val result = mutableListOf<AmpProduct>()
        val pattern = "%${query.trim()}%"
        readableDatabase.rawQuery(
            """SELECT _id, retailer, product_key, barcode, name, brand, unit FROM products
               WHERE retailer=? AND (?='' OR name LIKE ? OR brand LIKE ? OR barcode LIKE ?)
               ORDER BY name COLLATE NOCASE LIMIT 250""",
            arrayOf(retailer.wire, query.trim(), pattern, pattern, pattern)
        ).use { c ->
            while (c.moveToNext()) result += AmpProduct(
                c.getLong(0), retailer, c.getString(2), c.nullString(3), c.getString(4),
                c.nullString(5), c.nullString(6)
            )
        }
        return result
    }

    fun history(productId: Long, limit: Int = 52): List<PriceObservation> {
        val rows = mutableListOf<PriceObservation>()
        readableDatabase.rawQuery(
            """SELECT observed_at, price_cents, was_price_cents, promo, store_code, source
               FROM observations WHERE product_id=? ORDER BY observed_at DESC LIMIT ?""",
            arrayOf(productId.toString(), limit.toString())
        ).use { c ->
            while (c.moveToNext()) rows += PriceObservation(
                c.getLong(0), c.getInt(1), if (c.isNull(2)) null else c.getInt(2),
                c.getInt(3) == 1, c.nullString(4), c.getString(5)
            )
        }
        return rows
    }

    fun latestObservation(productId: Long): PriceObservation? =
        readableDatabase.rawQuery(
            """SELECT observed_at, price_cents, was_price_cents, promo, store_code, source
               FROM observations WHERE product_id=? ORDER BY observed_at DESC LIMIT 1""",
            arrayOf(productId.toString())
        ).use { c ->
            if (!c.moveToFirst()) null else PriceObservation(
                c.getLong(0), c.getInt(1), if (c.isNull(2)) null else c.getInt(2),
                c.getInt(3) == 1, c.nullString(4), c.getString(5)
            )
        }

    private fun android.database.Cursor.nullString(index: Int): String? =
        if (isNull(index)) null else getString(index)
}

private fun android.database.Cursor.nullString(index: Int): String? =
    if (isNull(index)) null else getString(index)

data class SavedPriceForecast(
    val createdAt: Long, val targetAt: Long, val predictedCents: Int, val lowerCents: Int,
    val upperCents: Int, val modelVersion: String, val status: String,
    val actualCents: Int?, val errorCents: Int?
)
data class ForecastAccuracy(val evaluatedCount: Int, val maeCents: Double?, val rmseCents: Double?, val meanErrorCents: Double?)

object AmpForecastCorrection {
    fun correctionCents(errorsNewestFirst: List<Int>, currentPriceCents: Int): Int {
        if(errorsNewestFirst.isEmpty() || currentPriceCents<=0) return 0
        val sorted=errorsNewestFirst.sorted()
        val mid=sorted.size/2
        val median=if(sorted.size%2==0) (sorted[mid-1]+sorted[mid])/2.0 else sorted[mid].toDouble()
        val shrunk=median * errorsNewestFirst.size.toDouble()/(errorsNewestFirst.size+4.0)
        val cap=(currentPriceCents*0.10).toInt()
        return shrunk.toInt().coerceIn(-cap,cap)
    }
}

data class ImportedPrice(
    val retailer: Retailer,
    val productKey: String,
    val barcode: String?,
    val name: String,
    val brand: String?,
    val unit: String?,
    val observedAt: Long,
    val priceCents: Int,
    val wasPriceCents: Int?,
    val promo: Boolean,
    val storeCode: String?,
    val source: String
)

data class ImportResult(val inserted: Int, val skippedDuplicatesOrInvalid: Int)

object AmpCsvImporter {
    // Required columns: retailer,product_key,name,price,observed_at.
    // Optional: barcode,brand,unit,was_price,promo,store_code,source.
    fun parse(csv: String): Pair<List<ImportedPrice>, Int> {
        val records = parseCsvRecords(csv)
        if (records.isEmpty()) return emptyList<ImportedPrice>() to 0
        val headers = records.first().map { it.trim().lowercase() }
        val required = listOf("retailer", "product_key", "name", "price", "observed_at")
        require(required.all { it in headers }) { "CSV needs columns: ${required.joinToString()}" }
        fun value(row: List<String>, key: String): String =
            headers.indexOf(key).takeIf { it >= 0 && it < row.size }?.let { row[it].trim() }.orEmpty()
        val imported = mutableListOf<ImportedPrice>()
        var invalid = 0
        records.drop(1).forEach { row ->
            try {
                val retailer = Retailer.fromWire(value(row, "retailer")) ?: error("Unknown retailer")
                val key = value(row, "product_key").ifBlank { error("Missing product key") }
                val name = value(row, "name").ifBlank { error("Missing product name") }
                val price = parseMoney(value(row, "price")) ?: error("Invalid price")
                val dateText = value(row, "observed_at")
                val timestamp = dateText.toLongOrNull() ?: runCatching {
                    Instant.parse(dateText).toEpochMilli()
                }.getOrElse {
                    LocalDate.parse(dateText).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
                }
                val was = value(row, "was_price").takeIf { it.isNotBlank() }?.let {
                    parseMoney(it) ?: error("Invalid was_price")
                }
                imported += ImportedPrice(
                    retailer, key, value(row, "barcode").ifBlank { null }, name,
                    value(row, "brand").ifBlank { null }, value(row, "unit").ifBlank { null },
                    timestamp, price, was, value(row, "promo").lowercase() in listOf("1", "true", "yes"),
                    value(row, "store_code").ifBlank { null },
                    value(row, "source").ifBlank { "user_csv_import" }
                )
            } catch (_: Exception) { invalid++ }
        }
        return imported to invalid
    }

    private fun parseMoney(raw: String): Int? {
        val cleaned = raw.trim().replace("$", "").replace(",", "")
        val amount = cleaned.toBigDecimalOrNull() ?: return null
        if (amount < java.math.BigDecimal.ZERO || amount > java.math.BigDecimal("99999")) return null
        return amount.multiply(java.math.BigDecimal(100)).setScale(0, java.math.RoundingMode.HALF_UP).toInt()
    }

    private fun parseCsvRecords(text: String): List<List<String>> {
        val records = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                ch == '"' && quoted && i + 1 < text.length && text[i + 1] == '"' -> { field.append('"'); i++ }
                ch == '"' -> quoted = !quoted
                ch == ',' && !quoted -> { row.add(field.toString()); field.setLength(0) }
                (ch == '\n' || ch == '\r') && !quoted -> {
                    if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    row.add(field.toString()); field.setLength(0)
                    if (row.any { it.isNotBlank() }) records.add(row)
                    row = mutableListOf()
                }
                else -> field.append(ch)
            }
            i++
        }
        row.add(field.toString())
        if (row.any { it.isNotBlank() }) records.add(row)
        return records
    }
}

/** Explainable forecast: robust median baseline plus capped recent trend. */
object AmpForecaster {
    fun forecast(historyNewestFirst: List<PriceObservation>): PriceForecast? {
        val prices = historyNewestFirst.asReversed().map { it.priceCents }
        if (prices.isEmpty()) return null
        val recent = prices.takeLast(8)
        val baseline = median(recent).toDouble()
        val trend = if (recent.size >= 3) {
            val first = recent.first().toDouble()
            val last = recent.last().toDouble()
            ((last - first) / max(1, recent.size - 1)).coerceIn(-baseline * 0.02, baseline * 0.02)
        } else 0.0
        val projected = (baseline + trend).toInt().coerceAtLeast(0)
        val deviations = recent.map { abs(it - baseline).toInt() }
        val mad = median(deviations).toDouble()
        val spread = max(1.0, mad * 1.4826)
        val confidence = when {
            recent.size >= 8 && spread / max(1.0, baseline) < 0.04 -> "High"
            recent.size >= 4 -> "Moderate"
            else -> "Low"
        }
        return PriceForecast(
            projected,
            max(0, (projected - 1.96 * spread).toInt()),
            (projected + 1.96 * spread).toInt(),
            confidence, recent.size,
            if (recent.size >= 3) "8-observation median + capped trend; MAD interval" else "Median baseline; limited history"
        )
    }

    private fun median(values: List<Int>): Int {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2 else sorted[mid]
    }
}
