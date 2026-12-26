# AMP — Australian Market Pricing

AMP is an Android-first supermarket price intelligence application for Australia.

## Initial scope
- Separate Coles and Woolworths product/price histories.
- Weekly Wednesday catalogue snapshots.
- Deterministic, explainable price forecasting (no AI/LLMs).
- Cross-supermarket learning only for statistically validated shared patterns.
- Search by product name, brand or barcode.

## Current status
The first commit establishes the native Android application shell. The current catalogue shown in the app is explicitly demo data; live catalogue ingestion, historical storage and forecasting are subsequent milestones.

## Android
- Kotlin
- Jetpack Compose
- Package: `com.sf12.amp`

## Security
Signing credentials are read only from GitHub Actions secrets:
- `AMP_ALIAS`
- `AMP_KEYPWD`
- `AMP_STOREPWD`
- `AMP_KEY` (Base64-encoded JKS keystore)

Never commit keystores, passwords, API keys, or decoded signing files.
