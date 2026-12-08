# Scheme Settle — Trade Claim Tracker

A free, local tool for FMCG distributors. It **models each company trade scheme** (value or quantity slabs, buy-X-get-Y, QPS targets), **accrues the claim automatically as sales post**, and **reconciles it against the credit notes the company actually settles**, so no scheme goes unclaimed, lapses past its deadline, or gets quietly short-paid.

Part of [Open MSME](https://sreenivas-sadhu-prabhakara.github.io/openmsme/), a set of open-source tools for micro and small businesses in India and the Philippines. Explainer: <https://sreenivas-sadhu-prabhakara.github.io/scheme-settle-trade-claim-tracker/>

## What it does

- **Schemes from the circular.** Each scheme has a company, circular reference, validity, claim deadline, the SKUs it covers (exact codes or prefix wildcards like `CLG-PASTE-*`), and an optional cap. Mechanics:
  - **slabs** on taxable value or on units. Each slab pays a % of value, an amount per unit, or a flat amount. The highest slab reached applies to the whole group.
  - **buy X get Y**: free units per complete set, reimbursed at the value per free unit the circular states.
  - evaluated **per invoice**, **per retailer over the period** (retailer QPS) or on the **distributor's total** (target/QPS).
- **Accrual from sales.** Post invoices in the interface or import a sales CSV (all-or-nothing). The claim is recomputed from the invoices every time, so it cannot drift from them. Returns reference the invoice they reverse and count in that invoice's group and period, even when dated after the scheme ended. You cannot return more than the invoice still has unreturned. Each group shows its headroom to the next slab or free set.
- **Claims lodged.** Record each claim. A claim for more than the sales support is refused. Sales posted later ask for a supplementary claim. Returns that undercut a lodged claim are flagged with the amount the company is likely to deduct.
- **Credit note reconciliation.** Record each company credit note (tax or financial, value before tax plus any tax) and spread it across the schemes it settles, checked against the scheme's company. Every scheme gets a status: running, to lodge, awaiting credit note, short-settled, settled, over-settled or closed (closing needs a written reason). Deadline warnings, lapsed claims, ageing unpaid claims and unallocated credit-note money are named with exact amounts.
- **Outputs.** A printable claim statement per scheme for the company's scheme team, its claim lines as CSV, and a register CSV (one row per scheme) for the accountant.

## Who it's for

FMCG sub-distributors and super-stockists running dozens of concurrent company schemes. They pass discounts to retailers and claim them back from principals, usually with one accountant, a billing/DMS export and a spreadsheet that no longer keeps up.

## The named rules it works with

| Rule | How the tool uses it |
| --- | --- |
| The principal's scheme circular | The source of truth. Slabs, rates, SKUs, validity and claim deadline are typed in from it, and its reference is kept on the scheme and printed on the claim statement. |
| India: CGST Act 2017, section 34 (credit and debit notes) | Credit notes are recorded as tax (with GST) or financial (without). Claims are reconciled on the value before tax. |
| India: CGST Act 2017, section 15(3) (discounts and the value of supply) | Referenced, not decided. Whether a post-sale scheme discount reduces the value of supply depends on the pre-agreed terms and ITC reversal; check with your accountant. |
| India: CBIC Circular No. 92/11/2019-GST (sales promotion schemes) | Referenced for reading on buy-one-get-one and discount schemes; not encoded. |
| Philippines: NIRC section 106 (VAT on sale of goods; returns, allowances, discounts) | VAT on a credit note is kept as a separate typed-in figure. Check current rules and BIR issuances. |

No tax rate is built in. Tolerance, deadline-warning days and follow-up age are your own settings, not rules.

## Install and run

Java 21 or later and Maven. Nothing outside the JDK at runtime (no Spring); JUnit is test-scope only.

```sh
git clone https://github.com/Sreenivas-Sadhu-Prabhakara/scheme-settle-trade-claim-tracker
cd scheme-settle-trade-claim-tracker
mvn -q package
java -jar target/scheme-settle-trade-claim-tracker.jar
# options: -addr 127.0.0.1:8080  -data ./scheme-settle-trade-claim-tracker-data.json
mvn -q test
```

Open `http://127.0.0.1:8080/`. It binds to loopback only. Data lives in one JSON file, written atomically with owner-only permissions. Money is kept in whole paise/centavos and percentages in basis points, never floating point. No outbound network call of any kind.

Sales CSV (header names in any order; `return_of` only for returns; dates YYYY-MM-DD; value = taxable line value):

```csv
invoice,date,retailer,sku,qty,value,return_of
INV-1002,2026-10-10,Lakshmi Traders,CLG-PASTE-100G,300,30000,
RET-1,2026-11-05,,CLG-PASTE-100G,50,5000,INV-1002
```

## Scope and accuracy

A reconciliation aid, not accounting or tax advice. It does **not**:

- read circulars or credit notes for you, or connect to a DMS, ERP or company portal;
- post accounting entries, or compute GST/VAT. Tax on a credit note is typed in, and whether a discount qualifies under section 15(3) is not decided;
- handle incremental slabs (paying only on the part above a threshold), per-SKU targets inside one basket scheme, or schemes that pay in goods valued at anything but a fixed rate per free unit;
- accept dates other than YYYY-MM-DD in the CSV import. Day/month order differs between India and the Philippines, so it refuses to guess;
- work in currencies other than INR and PHP (the currency only changes how amounts are shown).

Judgement calls made in this build:

- A return counts in the scheme period of the invoice it reverses, not by its own date.
- The highest slab reached applies to the whole value or quantity ("all-units" slabs).
- Lodging more than the current accrual is refused rather than warned.
- A short or partial settlement is shown as short-settled until it is credited in full or closed with a reason.

## Licence

MIT. See [LICENSE](LICENSE).
