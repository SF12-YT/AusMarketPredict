# Direct retailer feed setup

AMP connects directly to the retailer product-search interfaces. There is no Scavio integration, third-party API key, paid credit balance or external provider account.

## Configure

1. Open **Settings** in AMP.
2. Enable Coles, Woolworths, or both.
3. Save, then press **Sync now** to start a collection.
4. AMP schedules a best-effort weekly run for Wednesday at 8:00 AM local time.

No retailer passwords, session cookies or credentials are embedded in the APK or repository.

## Collection behaviour

- The collector searches several grocery terms and deduplicates by retailer product identifier.
- It saves up to 250 distinct products per retailer per run, subject to retailer responses and the ten-request cap.
- Requests are serialised with at least five seconds between request starts.
- Price, previous price when present, product identity, timestamp, promotion indication and source are saved as observations.
- Observations are append-only. Saved forecasts are evaluated against later observations; completed errors feed the existing bounded correction logic.
- A denied or rate-limited retailer request stops that run. AMP does not rotate identities or bypass access controls.

## Price context and availability

Retailer website interfaces can change without notice. Coles uses a changing Next.js build identifier, which AMP discovers from the homepage before searching. Woolworths uses its own JSON product-search endpoint. These are website interfaces, not guaranteed stable public developer APIs.

Prices can vary by store, location, customer state and promotion eligibility. AMP records the price context returned by the retailer and does not invent missing fields.

## Troubleshooting

- **401/403:** The retailer refused the request; AMP stops that run.
- **429:** The retailer rate-limited the request; AMP stops that run.
- **Build ID / response format error:** The retailer website may have changed and the adapter parser may need an update.
- **Network error:** WorkManager may make a small bounded retry.
