# AMP — Australian Market Pricing

AMP is an Android supermarket price-history and forecasting application.

## Features

- Direct Coles and Woolworths product-search integrations; no Scavio or paid third-party data provider.
- Separate retailer product identities, observations and forecasts.
- Local SQLite storage with append-only price observations.
- Product search by name, brand or barcode.
- Catalogue cards show the latest recorded price and observation date.
- Explainable next-week forecasts using a recent median baseline, capped trend and median-absolute-deviation interval.
- Immutable weekly predictions are checked against subsequent observations.
- Completed forecast errors feed a bounded per-product correction. AMP reports MAE, RMSE and signed bias.
- CSV import for sourced price observations.
- Manual sync and best-effort Wednesday 8:00 AM local weekly collection.

AMP does not create demonstration products, sample prices or invented observations. A new installation starts with an empty catalogue.

## Direct retailer collection

Open **Settings** and enable Coles and/or Woolworths. No Scavio key or third-party account is required.

The collector searches several grocery terms, deduplicates by retailer product ID, and saves up to 250 distinct products per enabled retailer per run. It makes at most ten requests per retailer per run and enforces at least five seconds between request starts. The weekly job is subject to Android WorkManager and network availability.

Retailer website interfaces may change and are not guaranteed stable public developer APIs. AMP stops when a retailer denies or rate-limits a request; it does not evade blocks. Price context depends on the response and can vary by location, store and eligibility.

See:
- [Direct feed setup](docs/provider-setup.md)
- [Collection policy](docs/collection-policy.md)
- [Forecast feedback lifecycle](docs/forecast-feedback.md)
- [CSV import format](docs/price-import-format.md)

## Android build

- Kotlin 2.0.21
- Android Gradle Plugin 8.7.3
- Jetpack Compose Material 3
- WorkManager 2.12.0
- Min SDK 26 / target SDK 35

## Signing

Signing credentials are read only from GitHub Actions secrets: AMP_ALIAS, AMP_KEYPWD, AMP_STOREPWD, and Base64-encoded AMP_KEY. Never commit keystores or passwords.
