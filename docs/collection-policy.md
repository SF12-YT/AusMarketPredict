# AMP collection policy

## Schedule and limits

- Automatic target: Wednesday at 8:00 AM in the device's local time.
- WorkManager requires a connected network. Android may defer execution.
- Manual **Sync now** is available.
- The Woolworths feed defaults to off.
- Up to 250 distinct products per run.
- At most ten search requests per run.
- At least five seconds between request starts, serialised across workers.

## Direct retailer interface

AMP currently has one active read-only adapter:

| Retailer | Interface | Price context |
|---|---|---|
| Woolworths | Retailer's /apis/ui/Search/products JSON search | Website search response; location and customer context may affect price |

Coles collection is paused and the app makes no Coles requests. Historical Coles products and observations already stored on a device are retained. Coles can be reconsidered separately once a supported access method is available.

The Woolworths endpoint is a website implementation detail, not a guaranteed stable public developer API. If a request is denied or rate-limited, AMP stops the run.

## Data integrity

- Product identities remain retailer-specific in the database.
- Successful rows are written only after the Woolworths collection completes.
- Observations are appended to local SQLite history; duplicate observation keys are ignored.
- Missing or unavailable prices are not converted to zero.
- Each observation records retailer, product identifier, available barcode/name/brand/size, price, previous price, promotion flag, timestamp, store context and source.
- The app does not create historic observations for dates before collection began.
- Existing forecast ledger entries are evaluated against later observations and corrections are retained.

## Coverage limitations

This is a search-based collector, not a complete crawl of the Woolworths catalogue. It samples multiple product queries and may collect fewer than 250 distinct products when results overlap or the retailer returns fewer records. Retailer website changes may require parser updates. Weekly execution is best effort, not an exact alarm.
