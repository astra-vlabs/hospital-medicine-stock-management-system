# Pharmacy operations user guide

Sign in with your application username and password. A temporary password must be changed before viewing stock. Passwords require 12–128 characters with uppercase, lowercase and a number. Three consecutive failed attempts lock the account until an authorized administrator resets it. Use Sign out when leaving a shared workstation.

On a new installation without demonstration data, the first launch shows **First-time setup** instead of the sign-in card. Enter a username and a password twice to create the System Administrator account, then sign in with it and add staff accounts under Users & audit.

The overview presents available units and live alerts. Available stock excludes batches expiring today or earlier; on-hand totals include those holding batches. Low-stock alerts use available stock at or below the medicine reorder level. Expiry alerts cover the next 30 days inclusive. Expired/hold alerts remain visible while stock remains. Screens refresh every 15 seconds; writes update the next displayed view immediately.

## Storekeeper

Create and edit medicines under Medicines, including code/barcode, unit and reorder level. Search accepts a keyboard-wedge barcode scanner. Deactivate obsolete medicines rather than deleting history. Manage supplier contacts under Suppliers.

Use Receive stock for a delivery note. Select medicine and supplier, enter the packaging's batch number, quantity, expiry and receipt date, and record the delivery-note reference. Expiry must be after today and receipt must not be future dated. An existing medicine/batch must retain its supplier and expiry date. A supplier delivery-note/batch combination cannot be entered twice.

An explicitly selected requisition must match medicine and supplier and be approved, ordered or partially delivered. When no requisition is selected, a single matching approved/ordered/partial order is matched automatically; multiple matches require a selection. Over-delivery is rejected. The whole receipt, matching update, movement and audit record commit together.

## Pharmacist

Use Issue medicine to select an active medicine and view availability, then enter a positive quantity, ward and unique operational reference. Review the FEFO batch allocation before confirmation: the confirmation lists each batch number, its expiry date and the quantity taken from it. Ward and reference are checked before the allocation is shown. Allocation consumes the earliest eligible expiry, splitting across multiple batches when necessary. The ID breaks expiry-date ties. Stock is rechecked at commit; insufficient stock causes no deduction. Do not use this application as a clinical prescribing or patient medication record.

## Requisitions and suppliers

Storekeepers, pharmacists and administrators can raise a medicine/supplier requisition with quantity and due date. Administrators approve eligible orders, mark approved orders as Ordered after placing them with the supplier, or cancel eligible undelivered orders. A pending order cannot receive stock. Partial deliveries update delivered quantity; full delivery marks the order fulfilled. Orders with recorded partial delivery cannot be cancelled by this workflow. Export the selected requisition as a PDF for supplier communication.

Supplier reports count receipt lines, received quantity, matched lines, on-time lines and late lines for the selected receipt date range. On-time percentage divides on-time matched lines by all matched lines. Unmatched lines do not count as on-time or late. Order accuracy and price variance are averages of dated supplier reviews in the selected period; positive price variance means an increase relative to the quotation. Reviews in this demonstration are fictional evaluations loaded with the demonstration seed, rather than a financial purchasing or invoicing module.

## Administrator

Stock counts reconcile a selected batch with a nonnegative physical count and mandatory reason. The application saves expected quantity, counted quantity and variance, then records a signed adjustment if needed. Do not use a count to relabel batches; batch identity remains traceable.

Reports include stock opening/closing balances, received, issued and adjustments; consumption by medicine/ward; variance counts with the responsible user; supplier performance; and expiry batches. Stock report balances include all physical stock, including expired holds. The nearest expiry field reflects the current positive batch inventory, while movement balances reflect the selected dates. Export produces a paginated PDF of the generated result, preserving the selected period even if controls are subsequently changed.

Users & audit supports adding, editing, disabling and resetting accounts. User creation and reset issue a temporary password that must be changed at next sign-in. Administrators may manage Storekeeper, Pharmacist and Administrator accounts; only System Administrators may create or manage System Administrator accounts. Users cannot disable themselves or change their own role, and the last active System Administrator is protected.

## System Administrator

This role can access all operations and the Database backup screen. Review the security audit and stock movements regularly.

All data is held in one SQLite database file, shown at the top of the Database backup screen. **Create verified backup** writes a complete copy to a new `.db` file (a timestamped name in the backup folder is suggested; Browse chooses another location, such as a USB drive) and then checks the copy's integrity before reporting success. The first time the application opens each day it also saves an automatic copy named `HospitalMedicine-auto-yyyyMMdd.db` and keeps the newest copies configured by `backup.keep` (14 by default). Copy backups to separate storage regularly; a backup on the same disk does not protect against disk loss.

**Restore from backup** replaces all current stock, catalogue, user and audit records with a chosen backup. The backup is checked first, and the current data is saved to `HospitalMedicine-before-restore-<time>.db` in the backup folder before anything is replaced. The replacement is a single transaction: it either completes fully or leaves the current data untouched. Everyone, including you, must sign in again afterwards, using the accounts and passwords stored in the restored backup. Backup and restore are audited.

The movement trail identifies batch, action, signed quantity, ward/reference, user, business date and capture time. Backdated receipts appear under their received date in stock reports; audit timestamps retain when they were actually captured. Deactivated medicines and suppliers retain their historical records.
