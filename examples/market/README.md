# Clojure market-analysis notebooks

Written for: notebook users exploring coordinated financial data engineering in Clojure.

Choose **Load → Clojure market analysis** to open Operations, Data, ML, and Report as
four independent, unstarted notebook peers. Start/run them in that order and
leave the Data and ML service cells active. The loader allocates distinct local
ports and configures Data/ML/Report to join Operations. Saved source/configuration pairs
are also available here; the checked-in YAML files use fixed example ports.

The complete dataset is offline, deterministic and synthetic: 36 daily bars for
each of fictional ALFA, BRAV, and CHAR, using seed 42. No market-data API,
credentials, network quotes, or external trading service is required.

| Peer | Reads | Writes / serves |
| --- | --- | --- |
| Operations | Optional PredictionResult from ML | 108 Bar records in `bars`; optional PredictionRequest in `models` |
| Data | Replicated Bar records from Operations | 90 Feature rows in `features`; signed AssetCard and AssetQuery/AssetResult worker in `data-requests` |
| ML | Data's advertised asset through a correlated space request | 30 Evaluation records in `evaluation`; signed ModelCard and PredictionRequest/PredictionResult worker in `models` |
| Report | AssetCard snapshot and ModelCard inference replies | Latest-day three-symbol watchlist, client/provenance metrics, XChart, HTML snapshot served by a signed AppCard |

Operations' final **Call the advertised market classifier** cell is excluded from
Run Notebook to avoid waiting for ML during initial startup. Run it manually after
ML's **Serve ModelCard** cell. This completes the Operations → Data → ML → Operations
round trip. Its response shows the matching request ID and model result. Cards
renew while their owning cells remain active. Stopping those cells closes their
workers and stops advertisement renewal; advertisements expire by their leases.

All code cells are Clojure. Data uses grouping, sorting, filtering, vector mapping,
and reductions to derive five-day momentum, trailing return volatility, and
relative volume. The next-day direction is a target only, excluded from features.
All transformations and the actual Tribuo CART training/evaluation are visible in
the notebooks. `MarketServices` bridges the existing managed Groovy agent binder
and signed card lifecycle to Clojure callbacks; it does not hide model training.

The ML runtime is the existing Apache-2.0 **Tribuo 4.3.2** dependency. The Clojure
runtime itself is EPL-1.0; see the [language notes](../../docs/console-clojure.md).
Training uses 60 feature rows before day 25; the chronological holdout has 30 rows
from days 25–34. Each feature uses current/past data, and the training labels end
before the first holdout prediction target. The three symbols occur in both
periods. This is a small demo holdout, not rolling backtesting or validation on
unseen instruments.

Inspect training counts, the majority baseline selected from training labels,
confusion counts, and all per-row outcomes via Result/Objects and Space Details.
The deterministic example currently measures about 36.7% CART accuracy versus a
60% majority baseline. Its poor result is part of the example: synthetic noise
does not establish a useful trading signal. It is not a trading recommendation.
The chart uses a fixed zero-to-one accuracy axis. Evaluation rows expire after
ten minutes; rerunning training replaces the previous report.

Cold or incomplete peers return **not ready**. Run upstream notebooks and retry
the data/ML handoff, then subsequent cells. Pending ML dataset requests are reused
for 30 seconds across retries. Incompatible schema/data or genuine execution
failures remain errors and appear in the workspace Errors tab.

`MarketSuiteTest` executes the actual notebook sources in four worker JVMs over
TCP, including cold startup, replicated data, AssetCard querying, Tribuo training,
evaluation replacement, ModelCard discovery and the prediction round trip.
`console/target/market-validation.json` captures its measured metrics and result.
Use the print icon for one four-chapter HTML presentation, and Project ZIP export
to package the notebooks and configurations for another developer.

### Final Publish cells

Data and ML now end with cells whose role is `publish`, backed by the shared
[notebook publication API](../../docs/console-publications.md). The cards declare
revision-specific request tags; the example clients send those tags. Use the
Publications tab in Space Details to inspect the active revision and endpoint,
stop it, or navigate to its publishing cell. The notebooks also declare serving
prerequisites, so an exported `project.json` can run with `--serve-project`. Open
a new built-in suite to load this source and metadata; existing saved copies keep
their original code.

## Capstone: a card-composed Clojure watchlist

Run **Report** fourth, after Data and ML's Publish cells are active. It is a new
peer with no trained model or copied feature state. The first code cell imports
and registers its wire contracts; the next discovers AssetCard and ModelCard,
queries all 90 feature rows through the asset endpoint, selects the latest feature
day per symbol, and sends three correlated model requests. `console.request` follows
the card's declared space and revision tag. No direct `features` or `evaluation`
reads are needed. The target `up` is excluded from inference inputs.

Inspect Result/Objects for ALFA, BRAV and CHAR with feature day, momentum,
volatility, predicted direction and response latency. The summary identifies both
provider cards/issuers, model version, source row count and total elapsed time.
The chart shows trailing momentum by symbol, so it stays informative even when all predictions are DOWN. The HTML embeds it and includes the ModelCard’s advertised evaluation metrics; predictions remain labels, not confidence scores.
The final Publish cell offers a **market-watchlist AppCard** serving the escaped
HTML snapshot. Find it in Fleet → Cards and open the Publish result's URL on this
machine. Use Print to export all four notebooks as one presentation.

Missing cards or replies return **not ready** without publishing partial output.
Rerun assembly, chart and Publish after discovery settles. Calls wait at most three
seconds per response with 30-second request leases; retries send fresh IDs and do
not cancel earlier requests. The report stays a snapshot until you assemble and
publish again. The HTML endpoint binds an allocated loopback port; sharing its URL
across computers needs explicit reachable-host configuration. Stopping Publish
closes the server and ends renewal. This is synthetic latest-day inference, not
out-of-sample scoring or trading advice; inspect ML's separate baseline comparison.

Checked-in `report.agconsole.json` uses `report.yaml` on port 7864. The built-in
loader allocates four available ports. Open a fresh suite to get the fourth tab;
saved notebooks retain their old source. `MarketSuiteTest` verifies the full remote
asset/model/report round trip and that Operations discovers the resulting AppCard.
