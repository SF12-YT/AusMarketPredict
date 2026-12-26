package com.sf12.amp

/**
 * Conservative collection pacing and batching policy.
 *
 * A logical batch groups up to 250 products for progress/checkpoint reporting.
 * Retailer HTTP requests remain smaller where their interfaces impose page limits.
 * The five-second delay applies between every outbound retailer request, not merely
 * between logical batches.
 */
object CollectionPolicy {
    const val LOGICAL_BATCH_PRODUCTS = 250
    const val REQUEST_INTERVAL_MS = 5_000L

    // Observed limits from current public interface research; keep configurable
    // because retailer implementations can change without notice.
    const val COLES_PRODUCTS_PER_PAGE = 48
    const val WOOLWORTHS_CATEGORY_PRODUCTS_PER_PAGE = 36
    const val WOOLWORTHS_STOCK_LOOKUP_PRODUCTS_PER_REQUEST = 20

    fun logicalBatchSizes(totalProducts: Int): List<Int> =
        chunkSizes(totalProducts, LOGICAL_BATCH_PRODUCTS)

    fun requestSizes(productsInBatch: Int, retailerRequestLimit: Int): List<Int> {
        require(retailerRequestLimit > 0) { "Retailer request limit must be positive" }
        return chunkSizes(productsInBatch, retailerRequestLimit)
    }

    fun nextRequestTimeMillis(lastRequestStartedAt: Long): Long =
        lastRequestStartedAt + REQUEST_INTERVAL_MS

    private fun chunkSizes(total: Int, size: Int): List<Int> {
        require(total >= 0) { "Product count cannot be negative" }
        require(size > 0) { "Chunk size must be positive" }
        if (total == 0) return emptyList()
        val result = mutableListOf<Int>()
        var remaining = total
        while (remaining > 0) {
            val current = minOf(remaining, size)
            result += current
            remaining -= current
        }
        return result
    }
}
