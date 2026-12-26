# AMP collection policy

## Schedule and limits

- Automatic target: Wednesday at 8:00 AM in the device's local time.
- WorkManager requires a connected network. Android may defer execution.
- Manual **Sync now** is available.
- Retailer feeds default to off.
- Up to 250 distinct products per retailer per run.
- At most ten search requests per retailer per run.
- At least five seconds between request starts, serialised across workers.

## Direct retailer interfaces

AMP has separate read-only adapters for Coles and Woolworths. It does not use Scavio or another paid intermediary.

| Retailer | Interface | Price context |
|---|---|---|
| Woolworths | Retailer's /apis/ui/Search/products JSON search | Website search response; location and customer context may affect price |
| Coles | Retailer's Next.js search data route; build ID discovered from homepage | Website search response; store context depends on retailer response |

These are website implementation details, not guaranteed stable public developer APIs. If a request is denied or rate-limited, AMP stops that retailer run.

## Data integrity

- Coles and Woolworths product identities remain separate.
- Successful rows are written only after enabled retailer collections complete.
- Observations are appended to local SQLite history; duplicate observation keys are ignored.
- Missing or unavailable prices are not converted to zero.
- Each observation records retailer, product identifier, available barcode/name/brand/size, price, previous price, promotion flag, timestamp, store context and source.
- The app does not create historic observations for dates before collection began.
- Existing forecast ledger entries are evaluated against later observations and corrections are retained.

## Coverage limitations

This is a search-based collector, not a complete crawl of either supermarket catalogue. It samples multiple product queries and may collect fewer than 250 distinct products when results overlap or a retailer returns fewer records. Retailer website changes may require parser updates. Weekly execution is best effort, not an exact alarm.
