package com.sf12.amp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PriceDataTest {
    @Test
    fun csvImporterParsesBothRetailersAndQuotedNames() {
        val csv = """retailer,product_key,barcode,name,brand,unit,price,was_price,observed_at,promo,store_code,source
coles,123,9300000000001,"Milk, Full Cream 2L",Brand,2L,3.50,4.00,2026-12-23,true,SYD01,licensed-feed
woolworths,456,9300000000002,Oats,Brand,1kg,5.25,,2026-12-23,false,SYD02,licensed-feed"""
        val (rows, invalid) = AmpCsvImporter.parse(csv)
        assertEquals(0, invalid)
        assertEquals(2, rows.size)
        assertEquals("Milk, Full Cream 2L", rows[0].name)
        assertEquals(350, rows[0].priceCents)
        assertEquals(400, rows[0].wasPriceCents)
        assertEquals(Retailer.WOOLWORTHS, rows[1].retailer)
    }

    @Test
    fun forecastUsesRecentObservationsAndReturnsRange() {
        val history = (0 until 8).map { index ->
            PriceObservation(1_800_000_000_000L - index * 604_800_000L, 500, null, false, "S1", "test")
        }
        val forecast = AmpForecaster.forecast(history)
        assertNotNull(forecast)
        assertEquals(500, forecast!!.expectedCents)
        assertEquals(8, forecast.sampleCount)
        assertEquals("High", forecast.confidence)
        assertEquals(8, forecast.sampleCount)
    }

    @Test
    fun noHistoryProducesNoForecast() {
        assertNull(AmpForecaster.forecast(emptyList()))
    }
}
