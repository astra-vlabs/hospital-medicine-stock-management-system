# Academic demonstration dataset

All medicines, quantities, contacts, evaluations and transactions are synthetic. Supplier names and people are fictional; .example email domains cannot deliver mail. Stock units count tablets, capsules, vials, inhalers, sachets or ml; the combined available-units card sums those units and is not a monetary or clinical measure.

## Opening state

| Item | Expected |
|---|---:|
| Medicines | 12 |
| Suppliers | 5 |
| Batches | 22 |
| Receipts / issues | 22 / 24 |
| Signed stock movements | 50 |
| Requisitions / open | 12 / 5 |
| Physical counts | 3 |
| Supplier reviews | 10 |
| Seed audit entries | 100 (subsequent logins add entries) |
| Available stock units | 12,192 |
| Physical stock units | 12,204 |
| Low-stock / expiring / expired-hold alerts | 3 / 3 / 1 |

The dashboard shows 12 medicines, 12,192 available units and seven attention rows. Low stock: ORS (70, reorder 100), Salbutamol (18, reorder 30), Insulin (0 available, reorder 20). Insulin has 12 expired vials on hold. Expiring positive batches: Paracetamol in 12 days, Amoxicillin in 25 days and Ceftriaxone in 28 days. Seed dates are relative to the day the database file is created. A restored backup preserves its original dates, so alert counts naturally change with time; reset the demo (below) to rebase dates.

## Medicine balances

| Medicine | Unit | On hand | Reorder |
|---|---|---:|---:|
| Paracetamol 500mg | tablets | 1,945 | 500 |
| Amoxicillin 500mg | capsules | 1,150 | 300 |
| Ibuprofen 400mg | tablets | 1,100 | 250 |
| Metformin 500mg | tablets | 2,304 | 500 |
| Amlodipine 5mg | tablets | 820 | 200 |
| Ceftriaxone 1g | vials | 125 | 40 |
| Oral Rehydration Salts | sachets | 70 | 100 |
| Salbutamol 100mcg Inhaler | inhalers | 18 | 30 |
| Co-trimoxazole 480mg | tablets | 1,000 | 200 |
| Omeprazole 20mg | capsules | 660 | 150 |
| Insulin 100 IU/ml | vials | 12 (expired) | 20 |
| Amoxicillin 125mg/5ml Suspension | ml | 3,000 | 1,000 |

## Demonstration sequence

1. Sign in using one of the four demo accounts with DemoHospital2026! on a new demonstration database; complete the required first password change. Passwords you set remain until the demo is reset.
2. Overview shows the seven alert rows. Medicines and Batches show distinct stock units and different reorder/expiry values.
3. As a Pharmacist, preview issuing 500 Paracetamol tablets to Medical Ward A. FEFO selects 445 from PARA500-2026-01, then 55 from PARA500-2026-02. Confirmation reduces total Paracetamol from 1,945 to 1,445 and creates matching movements/audit entries. Use a unique issue reference. This example changes demonstration balances; reset the demo afterward if you need the opening state.
4. Requisitions show one Pending, one Approved, one Ordered, two Partially Delivered and seven Completed records. Stored values are PENDING, APPROVED, ORDERED, PARTIAL and FULFILLED. Administrators can mark an approved requisition ordered. Linked delivery totals match each requisition's delivered quantity exactly.
5. Review the five fictional suppliers and generate Supplier report over the previous 60 days. Timeliness varies; dated reviews include distinct order-accuracy and price-variance percentages. Positive price variance means above the quoted baseline. These are synthetic review scores, not inferred financial invoices.
6. Generate Stock and Consumption reports for the previous 60 days; also try the default current month, which includes recent issues and receipts. Stock opening plus receipts minus issues plus adjustments equals closing. Closing balances reconcile to all physical batches, including expired holdings.
7. Variance report shows -5 damaged Paracetamol tablets, +4 Metformin tablets found in a return tray and a zero-variance Ceftriaxone check. Stock counts and signed adjustments agree.
8. Expiry report: choose today minus five days through today plus 30 days to include the expired hold and near-expiry batches. Movement history includes receipts, ward issues and physical-count adjustments. Users & audit shows dated catalogue, requisition, review, receipt, issue and count events.

Example PDFs and refreshed screenshots are included under docs/examples. docs/demo-manifest.json records the deterministic opening counts/balances; DemoDatasetTest loads the same seed into a temporary SQLite database on every build and verifies them. Production data must never be replaced with this academic dataset.

## Loading and resetting the demonstration

With `database.demo=true` in `config/database.properties`, the application loads this dataset automatically when it creates a new database file; an existing database is never reseeded. To return to the opening state with dates rebased to today, close the application and run `scripts/Reset-Demo.ps1`. It refuses to run unless `database.demo=true`, moves the current database into the backup folder as `HospitalMedicine-before-demo-reset-<time>.db`, and the next launch creates a fresh demonstration database. Demo accounts then use `DemoHospital2026!` again and must change it at first sign-in.

The seed SQL (`src/main/resources/db/demo-seed.sql`) and manifest are generated by `python scripts/Generate-DemoSeed.py`; change the generator rather than the SQL.
