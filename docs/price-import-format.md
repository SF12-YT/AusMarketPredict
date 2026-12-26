# AMP price import format

AMP accepts UTF-8 CSV files. In the app, select Coles or Woolworths before importing; the selected retailer's rows are imported into that retailer's independent history.

## Required columns

| Column | Meaning |
|---|---|
| retailer | coles or woolworths |
| product_key | Stable product identifier within that retailer |
| name | Product name |
| price | Observed price in Australian dollars, e.g. 4.50 |
| observed_at | ISO-8601 timestamp, e.g. 2026-12-23T00:00:00Z, or YYYY-MM-DD |

## Optional columns

- barcode: GTIN/EAN when known.
- brand: product brand.
- unit: pack size or unit-price basis.
- was_price: previous/regular price in dollars when the source supplies it.
- promo: true, false, 1 or 0.
- store_code: store identifier. Keep different store prices as separate observations.
- source: provenance label such as a licensed feed name or a user-provided export. Defaults to user_csv_import.

## Header template

    retailer,product_key,barcode,name,brand,unit,price,was_price,observed_at,promo,store_code,source

Each row is one product-price observation at one point in time. To build a weekly history, append a new row for each weekly observation; do not replace old rows. Duplicate observations for the same product, timestamp and store are ignored.

Use a stable product_key for the same item across imports. Do not use the product name as the key if the retailer provides a stable product identifier.

## Data quality
- Prices are stored internally as integer cents.
- The source and observation date are retained.
- A store-specific price must include its store code where available.
- Do not mix a member-only price with a standard shelf price without clearly distinguishing the price type in the source workflow.
- Only import data you are entitled to collect and use. The CSV importer does not grant permission to copy retailer catalogue content.

## Forecast behaviour
AMP uses up to the eight most recent observations for the selected retailer/product. It calculates a median baseline, a capped recent trend and a dispersion interval based on median absolute deviation. The current estimate is a statistical baseline, not a guarantee or a live retailer quote. Fewer observations produce a low-confidence label; no observations produce no forecast.