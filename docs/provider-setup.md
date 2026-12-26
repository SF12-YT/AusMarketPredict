# Woolworths feed setup

AMP connects directly to the Woolworths product-search interface. There is no Scavio integration, third-party API key, paid credit balance or external provider account.

## Configure

1. Open **Settings** in AMP.
2. Enable **Collect Woolworths products**.
3. Save, then press **Sync now** to start a collection.
4. AMP schedules a best-effort weekly run for Wednesday at 8:00 AM local time.

Coles collection is paused. The app does not send requests to Coles. Existing Coles observations in an upgraded local database are retained.

No retailer passwords, session cookies or credentials are embedded in the APK or repository.

## Collection behaviour

- The collector searches several grocery terms and deduplicates by retailer product identifier.
- It saves up to 250 distinct products per run, subject to the retailer response and ten-request cap.
- Requests are serialised with at least five seconds between request starts.
- Price, previous price when present, product identity, timestamp, promotion indication and source are saved as observations.
- Observations are append-only. Saved forecasts are evaluated against later observations; completed errors feed the existing bounded correction logic.
- A denied or rate-limited retailer request stops that run. AMP does not rotate identities or bypass access controls.

## Price context and availability

The Woolworths website interface can change without notice. AMP uses the retailer's JSON product-search endpoint, which is not a guaranteed stable public developer API.

Prices can vary by store, location, customer state and promotion eligibility. AMP records the price context returned by the retailer and does not invent missing fields.

## Troubleshooting

- **401/403:** Woolworths refused the request; AMP stops the run.
- **429:** Woolworths rate-limited the request; AMP stops the run.
- **Network error:** WorkManager may make a small bounded retry.
