# AMP weekly collection policy

## Intended schedule

- Target day: Wednesday, local device time.
- Logical progress batch: up to 250 distinct product records.
- Minimum spacing: 5 seconds between every outbound retailer HTTP request.
- Retailers are processed sequentially, not concurrently.
- Save each successful page immediately and checkpoint pagination progress.
- On loss of connectivity, retain the checkpoint and resume when network connectivity returns.
- On HTTP 429, 403, bot challenge, or repeated server errors, pause the affected retailer and use bounded backoff. Never rotate identities, evade a challenge, or retry continuously.

## Logical batches vs HTTP pages

A 250-product logical batch is a progress/reporting unit. It does not mean every retailer endpoint accepts 250 products in one HTTP request.

Current research indicates these page/request sizes:

| Interface | Observed page/request size |
|---|---:|
| Coles website Next.js product results | 48 |
| Woolworths category browse | 36 |
| Woolworths product-by-stockcode lookup | 20 |

These are observations from independently maintained research, not retailer guarantees. Treat them as configurable ceilings and verify against current first-party responses before enabling a live adapter. Do not increase them merely because a request appears to accept a larger number.

## Approximate timing for a 25,000-product catalogue

At five seconds between each HTTP request, excluding retries and processing:

| Retailer interface | Requests | Approximate request spacing time |
|---|---:|---:|
| Coles, 48 per page | 521 | 43m 25s |
| Woolworths, 36 per page | 695 | 57m 55s |
| Both sequentially | 1,216 | 1h 41m 20s |

The earlier estimate of 8m 20s per retailer assumes 250 products are returned by each HTTP request. That is not supported by the currently identified endpoint limits.

## Current implementation status

CollectionPolicy.kt contains the batching and pacing rules and unit tests. The live retailer adapters, catalogue/category enumeration, persistent WorkManager orchestration, and background notification are not yet connected. The app must continue to show no live-feed status until those pieces are implemented and verified. Do not manufacture product records or price observations.

## Data handling

- Keep Coles and Woolworths product identities separate.
- Append dated observations; never overwrite historical prices.
- Store retailer product ID, barcode when available, observed timestamp, store context, price, was-price, unit price, promotion fields and source attribution.
- Treat unavailable products as availability observations, not zero-price products.
