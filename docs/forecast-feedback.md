# AMP forecast feedback loop

## Weekly lifecycle

1. After a product's newest observation is imported, AMP stores one immutable prediction for seven days after that observation.
2. The stored record includes its creation/knowledge timestamp, target timestamp, predicted price, lower/upper range and model version.
3. When a later observation arrives at or after the target timestamp, AMP evaluates the pending prediction against that actual price. The original prediction is not changed.
4. AMP stores the actual price and signed error (actual minus predicted). Positive error means AMP underpredicted; negative means it overpredicted.
5. The next prediction uses completed errors for that same product only. Coles and Woolworths products are already separate identities, so feedback cannot cross retailers.

## Correction rule

The correction is the median of up to the 12 most recent completed signed errors, shrunk towards zero by n/(n+4), then capped to +/-10% of the current observed price. The correction is added to the deterministic median-plus-trend forecast and its interval.

This is deliberately conservative: one unusual weekly price movement cannot immediately move the model by the full error. No future observations are used, and pending predictions never train the correction.

## Accuracy shown

For completed checks, AMP displays:
- check count;
- MAE (mean absolute error);
- RMSE (root mean squared error);
- mean signed error (positive means underprediction).

## Important scope

- The database schema is upgraded without deleting existing product or observation history.
- A prediction is created when price observations are imported. A later import performs the due check and creates the next prediction.
- This feedback loop is local to the device and currently runs on imported observations. It does not itself schedule a retailer collection, fetch live prices, or guarantee an automatic Wednesday run.
- Existing historical CSV rows do not recreate missing past predictions. AMP does not invent historical forecasts or claim accuracy checks that were never made.
- Products need a subsequent observation at/after the prediction target before they can show a completed check.
