# Provider setup

## 1. Get a provider key

AMP's live search integration uses Scavio. Create a provider API key through its dashboard and keep it private. Do not paste the key into GitHub, an issue, a commit, or a screenshot.

The provider documents a one-time free allowance of 50 credits. Search requests for both supported retailers cost one credit each. AMP caps each retailer at ten requests per run, so a run with both feeds enabled can use up to 20 credits. The free allowance is not a recurring weekly allowance.

## 2. Configure AMP

1. Install AMP and open **Settings** in the **Price Data** panel.
2. Paste the provider API key into the masked field.
3. Select only retailer feeds whose current terms and permissions allow your intended use.
4. Choose a Coles store ID if the default visitor store is not the one relevant to your prices.
5. Save settings.
6. Press **Sync now** to start the first run while connected to the internet.

The key is encrypted using Android Keystore and saved on the device. AMP does not embed a provider key in its APK or source repository.

## 3. Understand what is collected

- Coles search returns store-specific listed prices for the selected Coles store.
- Woolworths search returns the online visitor price. It is not a store-specific or Everyday Rewards member price.
- AMP searches several grocery terms, deduplicates results and saves up to 250 distinct products per enabled retailer.
- A completed sync appends the dated observations to local SQLite history. It does not create historic prices for dates before the first collection.
- The weekly job targets Wednesday at 8:00 AM local time, but Android may defer it until network and system conditions permit.

## 4. Source terms matter

Scavio is a third-party API. Its terms say the returned data originates from third-party platforms and that the API user must comply with those platforms' terms.

Coles' website terms restrict use to personal purposes unless Coles gives written consent and include restrictions on copying and excessive load. Woolworths' terms prohibit automated retrieval mechanisms; leave that feed off unless you have written permission covering the proposed retrieval and retention.

Links:
- [Scavio API documentation](https://scavio.dev/docs/api-reference)
- [Scavio terms](https://scavio.dev/terms)
- [Coles website terms](https://www.coles.com.au/important-information/terms/website-terms-conditions)
- [Woolworths online terms](https://www.woolworths.com.au/shop/services/terms-and-conditions)

## 5. If a sync fails

- **401:** The provider key was rejected; check the key saved in Settings.
- **402:** The provider credit balance is exhausted. AMP stops; CSV import remains available.
- **403:** The provider denied the request. Do not try to bypass the denial.
- **429:** The provider rate-limited the request. AMP stops without evading the limit.
- **Network error:** WorkManager may make a small, bounded retry; a later manual or scheduled run can try again.

You can remove the saved key from Settings at any time.
