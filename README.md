# AMP — Australian Market Pricing

AMP is an Android-first supermarket price-history and forecasting application for Australia.

## Features

- Separate Coles and Woolworths product identities, observations and forecasts.
- Local SQLite storage; dated observations are append-only.
- Product search by name, brand or barcode.
- Catalogue cards show the latest recorded price and observation date.
- Deterministic next-week forecasts using a recent median baseline, capped trend and median-absolute-deviation interval.
- Immutable weekly predictions are checked against the next eligible observation.
- Completed forecast errors feed a bounded, shrunken per-product correction. AMP reports MAE, RMSE and signed bias.
- CSV import for real, sourced price data.
- Optional Scavio provider integration for live search results, manual sync and best-effort weekly background sync.

AMP does not create demonstration products, sample prices or invented observations. A new installation starts with an empty catalogue.

## Live data setup

The live adapter uses Scavio's documented Coles and Woolworths search endpoints. Scavio is a third-party data provider, not an official retailer API. A user-supplied API key is required and is encrypted on-device using Android Keystore. It is never included in the repository or APK.

Open **Settings** in AMP to enter the key and select which retailer feeds to enable. No retailer feed is enabled by default. Coles prices are store-specific (default store ID 7674; configurable). Woolworths search results are its visitor online prices, not store-specific prices or Everyday Rewards member prices.

**Important:** Scavio's terms make users responsible for complying with the original platforms' terms. Coles' website terms restrict use to personal purposes unless it gives express written consent. Woolworths' terms prohibit automated retrieval mechanisms. Keep Woolworths disabled unless you have written permission for the proposed automated retrieval and retention. Review each retailer's current terms before enabling a feed.

The collector:
- searches across grocery departments and deduplicates by retailer product ID;
- retrieves up to 250 distinct products per enabled retailer, subject to actual search results and a ten-request cap per retailer;
- spaces API request starts by at least five seconds across manual and scheduled sync jobs;
- stores observations locally with source, timestamp and store context;
- stops on authentication, permission, credit or rate-limit errors. It does not evade blocks or challenges.

Weekly collection is scheduled for Wednesday at 8:00 AM in the device's local time, subject to Android's WorkManager scheduling and network availability. Use **Sync now** for a manual run. A provider API key and at least one permitted retailer selection are required before any live request can run.

See:
- [Provider setup](docs/provider-setup.md)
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

Signing credentials are read only from GitHub Actions secrets:
- `AMP_ALIAS`
- `AMP_KEYPWD`
- `AMP_STOREPWD`
- `AMP_KEY` (Base64-encoded JKS)

Never commit keystores, passwords, API keys or decoded signing files.
