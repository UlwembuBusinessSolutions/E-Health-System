# Vitals additions and verification

The capture API accepts `additionalObservations` with `traumaPresent`, `weightKg`,
`heightCm`, `glucoseMmolL`, `haemoglobinGdl`, `urineProtein`, `urineGlucose`,
`urineKetones`, `urineBlood`, `urineLeukocytes`, `urineNitrites`, and `pregnancyTest`.
Migration V25 adds nullable columns to each assessment. Existing records remain
unknown, rather than being backfilled as negative/normal. Deploy frontend and
backend together: non-emergency captures now require an explicit trauma answer.

BMI is derived server-side from the saved weight and height, rounded to one decimal
place, and returned as `additionalObservations.bmi`. Clients cannot supply a BMI.
No adult BMI classification is applied to children. Units are fixed in the API and UI.
Urine results use named grades; pregnancy tests support negative, positive, and
indeterminate. Omitted tests remain null. Numeric values must be positive and finite;
implausible extremes require the existing confirmation workflow and are retained
with its validation warnings.

The capture form has grouped measurements, icons, a BMI preview, and optional urine
tests. History and the latest reading use labelled measurement tiles. Additional
measurements appear in the detail dialog and print view. The dialog supports Escape,
focus containment/return, background scroll locking, and narrow screens. History
refreshes after capture and exposes loading failures with a retry action.

## Scoring scope

Adult respiratory, temperature, consciousness and priority bands were checked against
the [EMSSA SATS Training Manual 2012](https://emssa.org.za/wp-content/uploads/2017/10/SATS-Manual.pdf),
pages 8 and 26. Trauma within 48 hours adds one point. Confusion is captured separately;
reduced consciousness and severe pain establish at least Orange. Measured glucose
below 3 mmol/L establishes Red. Other investigation results are recorded for clinical
review; they do not independently infer diagnoses or automate all SATS discriminators.

The algorithm version is now `SATS-DRAFT-2026.2`. Existing assessment scores are not
recomputed. This remains draft decision support: deployment-specific clinical approval,
the complete age-specific discriminator workflow, and automatic paediatric TEWS remain
outstanding. Paediatric colour confirmation is retained and cannot lower the calculated
minimum. The younger-child age fallback was corrected from under 1 to under 3 years;
profile selection remains clinician-overridable and does not automatically use height.

## Verification

- `npm.cmd run build` and `npm.cmd run lint` in Frontend.
- `mvn test` in Backend includes score boundaries, trauma priority changes, optional
  results, validation, capture persistence handoff, paediatric priority protection,
  and idempotent retries.
- Set `VITALS_TEST_JDBC_URL` to an **isolated test PostgreSQL database** before `mvn test`
  to run `VitalsPersistenceTest`. It creates a unique schema, applies migrations
  V22/V23/V25, validates Hibernate mappings, saves/reloads all new fields, checks null
  history behaviour, and drops its own schema. Without the variable, this test is skipped.
- Start Vite, then run `node tests/vitals.smoke.mjs` in Frontend with Playwright available.
  `PLAYWRIGHT_MODULE` may name an installed Playwright module URL; `PLAYWRIGHT_CHANNEL`
  defaults to Chrome and `VITALS_UI_URL` to `http://127.0.0.1:5178`. API responses are
  synthetic fixtures. The check covers validation, submitted values, missing versus
  negative results, history, mobile overflow, details, and print. Screenshots go to
  ignored `Frontend/test-results/`.

The PostgreSQL integration test uses real storage. Browser checks use API fixtures;
they do not represent a production deployment or clinical sign-off.
