# AMP collection policy

## Schedule and controls

- Automatic target: Wednesday at 8:00 AM in the device's local time.
- WorkManager requires a connected network. Android may defer execution due to battery, standby or scheduling conditions; this is a best-effort schedule, not an exact alarm.
- A manual **Sync now** action is also available.
- No live collection runs until an API key is saved and at least one retailer is enabled in Settings.
- Retailer switches default to off.

## Provider and request policy

AMP uses Scavio's documented search endpoints. Scavio is a third-party provider, not a retailer-operated API. Its terms state that returned data originates from third-party platforms and that the API user remains responsible for those platforms' terms.

| Endpoint | Products per page | Credits per request | Price context |
|---|---:|---:|---|
| Coles search | 48 | 1 | Selected Coles store; default store ID 7674 |
| Woolworths Australia search | 36 | 1 | Visitor online price; not store-specific or an Everyday Rewards member price |

The collector searches a small set of grocery terms to diversify the catalogue, removes duplicates by retailer product ID, and stops at 250 distinct products per enabled retailer. It makes at most ten search requests per retailer per run. Search results, overlaps and retailer availability mean a run may return fewer than 250 products.

The app enforces at least five seconds between request starts across manual and scheduled sync jobs. Requests are serialised. It does not increase concurrency, rotate identities, bypass rate limits, or retry access-denied responses.

A run enabling both retailers can consume up to 20 credits (ten requests per retailer). Scavio's free tier is a one-time 50-credit allowance, not a weekly allowance. Failed requests are not charged according to the provider's documentation, but credit cost and availability can change; check the provider's current terms before use.

## Retailer terms and permissions

- **Coles:** Coles' website terms say the website and its content may only be used for personal purposes unless Coles gives express written consent, and restrict copying and excessive load. Enable the feed only for use that complies with the current terms.
- **Woolworths:** Woolworths' published online terms prohibit automated retrieval mechanisms. The Woolworths toggle is off by default and the app asks the operator to confirm they have written permission for automated retrieval and retention before enabling it. A third-party provider does not itself grant that permission.

The Scavio provider integration does not make either source an official retailer feed or waive source-platform conditions.

## Storage, errors and recovery

- Coles and Woolworths products remain separate database identities.
- Successful data is converted to dated price observations and appended to local SQLite storage; duplicate observation keys are ignored.
- Each product keeps its retailer product ID, available barcode, name, brand, size, price, was-price, promotion indication, store context, timestamp and provider source.
- Unavailable or missing prices are not converted to zero-price observations.
- A sync fetches its enabled retailer results before writing the collected rows. If a request fails partway through, the incomplete run does not write its pending results; a later manual or scheduled run can try again.
- Authentication, permission, credit and rate-limit errors stop that run. Network failures receive a small bounded WorkManager retry. AMP does not evade blocks or challenges.

## Scope

This is a search-based collector, not a complete crawl of every product in either supermarket. It collects up to 250 distinct products per retailer from the configured search terms on each run. It does not promise full-store coverage, historical backfill, member-only pricing, store-specific Woolworths pricing or exact Wednesday execution.
