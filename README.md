# AMP — Australian Market Pricing

AMP is an Android-first supermarket price-intelligence application for Australia.

## Product principles
- Coles and Woolworths have independent product identities, observations, histories and forecasts.
- Every price is a dated observation with source attribution and optional store identity.
- Historical observations are retained; new collections append rather than overwrite.
- Forecasts are deterministic and explainable. No AI, LLMs or AI APIs.
- AMP does not fabricate prices or forecasts when there is insufficient history.
- Cross-supermarket learning is not enabled by default.

## Current implementation
- Native Kotlin / Jetpack Compose Android application (`com.sf12.amp`).
- Local SQLite storage for products and append-only price observations.
- CSV import for permitted, sourced price data.
- Search by product name, brand or barcode.
- Deterministic next-week estimate using a recent median baseline, capped trend and median-absolute-deviation interval.
- Forecast confidence is labelled according to sample count and observed dispersion.
- Immutable weekly predictions are saved and checked against the next imported observation.
- Completed prediction errors feed a bounded, shrunken per-product correction; the UI reports MAE, RMSE and signed bias.

The app intentionally starts with an empty catalogue. There are no demonstration prices.

## Data collection status
There is not yet an authorised live Coles or Woolworths feed connected. The app accepts data from sources that the operator is entitled to collect and use. Do not automate bulk retrieval from retailer websites unless the applicable terms and permissions allow it.

Coles website terms: https://www.coles.com.au/important-information/terms/website-terms-conditions
Woolworths online terms: https://www.woolworths.com.au/shop/services/terms-and-conditions

See [docs/forecast-feedback.md](docs/forecast-feedback.md) for the prediction/check/correction lifecycle. See docs/price-import-format.md for the CSV schema. Weekly Wednesday collection and live source adapters remain to be connected. The initial pacing policy targets logical batches of 250 products with a minimum five-second gap between every retailer HTTP request; endpoint page limits can require multiple requests per logical batch. See [docs/collection-policy.md](docs/collection-policy.md).

## Android build
- Kotlin 2.0.21
- Android Gradle Plugin 8.7.3
- Jetpack Compose Material 3
- Min SDK 26 / target SDK 35

## Signing
Signing credentials are read only from GitHub Actions secrets:
- `AMP_ALIAS`
- `AMP_KEYPWD`
- `AMP_STOREPWD`
- `AMP_KEY` (Base64-encoded JKS)

Never commit keystores, passwords, API keys or decoded signing files.