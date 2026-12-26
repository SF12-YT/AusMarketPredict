# AMP — Australian Market Pricing

AMP is an Android supermarket price-history and forecasting application.

## Features

- Woolworths product-search integration; no Scavio or paid third-party data provider.
- Separate retailer product identities, observations and forecasts in the local database.
- Local SQLite storage with append-only price observations.
- Product search by name, brand or barcode.
- Catalogue cards show the latest recorded price and observation date.
- Explainable next-week forecasts using a recent median baseline, capped trend and median-absolute-deviation interval.
- Immutable weekly predictions are checked against subsequent observations.
- Completed forecast errors feed a bounded per-product correction. AMP reports MAE, RMSE and signed bias.
- CSV import for sourced price observations.
- Manual sync and best-effort Wednesday 8:00 AM local weekly collection.

AMP does not create demonstration products, sample prices or invented observations. A new installation starts with an empty catalogue.

## Woolworths collection

Open **Settings** and enable the Woolworths feed. Coles collection is paused for now and is not requested by the app. Existing Coles rows in an upgraded local database are retained; the forecasting and observation history is not deleted.

The collector searches several grocery terms, deduplicates by retailer product ID, and saves up to 250 distinct Woolworths products per run. It makes at most ten search requests per run and enforces at least five seconds between request starts. The weekly job is subject to Android WorkManager and network availability.

The retailer website interface may change and is not a guaranteed stable public developer API. AMP stops when Woolworths denies or rate-limits a request; it does not evade blocks. Price context depends on the response and can vary by location, store and eligibility.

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
