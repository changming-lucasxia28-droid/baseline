# Baseline Project Export Summary

Generated: March 6, 2026

## 1) Project Overview
Baseline is a Java + JavaFX news intelligence app that:
- Ingests articles from multiple news outlets (RSS + scraping + optional NewsAPI metadata).
- Runs OpenAI analysis on ingested articles (summary, topics, source framing, bias label/rationale).
- Lets users browse results in Search mode and synthesize them in Digest mode.
- Adds a GDELT Trends mode to analyze global event stream data and auto-generate topic digests.
- Can email generated digests using MailerSend.

Core goal: compare multi-outlet coverage, detect consensus vs nuance, and generate digest outputs quickly.

## 2) Tech Stack
- Language/runtime: Java (OpenJDK 23 in local usage)
- Build: Maven
- UI: JavaFX
- Parsing/scraping: Jsoup + custom extractors
- JSON: Jackson
- Storage format: JSONL files under `data/`
- AI analysis: OpenAI Responses API
- Metadata enrichment: NewsAPI
- Email delivery: MailerSend Java SDK (`com.mailersend:java-sdk:1.4.1`)
- GDELT ingestion: HTTP download + ZIP extraction + CSV stream processing

## 3) Current High-Level Architecture
### Ingest pipeline
1. `OutletIngestApp` pulls candidate URLs from feeds/sitemaps and optional NewsAPI.
2. Per-outlet extractor parses title/content/date/image.
3. Field-level merge policy selects best field from extractor/feed/newsapi with provenance.
4. Writes normalized rows to `data/outlets/YYYY-MM-DD/<source>.jsonl`.

### Analyze pipeline
1. `OutletAnalyzeApp` reads outlet JSONL rows.
2. Filters article-like pages (`ArticleFilter`).
3. Calls OpenAI via `OpenAiResponsesClient`.
4. Writes analyzed rows to `data/analysis/YYYY-MM-DD/<source>.jsonl`.

### UI layer
- `AnalysisBrowserApp` (launched by `AnalysisBrowserMain`)
- Modes:
  - Search Mode
  - Digest Mode
  - GDELT Trends
- Includes source filtering, detail pane, digest generation, map/word-map visualization, and operational status info.

## 4) Sources and Coverage Added/Used
Configured outlet sources include:
- BBC, AP, NPR, Bloomberg, Guardian, France24, ProPublica, CFR, FT

NewsAPI mapped sources currently include:
- bbc, ap, bloomberg, guardian, france24, propublica, ft
(Notes: NPR/CFR are not NewsAPI-mapped in current source mapping.)

## 5) Major Work Completed in This Project
## 5.1 Ingestion reliability and source expansion
- Added/updated extractor coverage for requested outlets (including CFR/France24/ProPublica support paths).
- Improved fallback paths in ingest when extractor fails.
- Added merge strategy to avoid empty/low-quality fields.

## 5.2 Field-level NewsAPI merge strategy
Implemented balanced per-field merging in ingest:
- Fields: title, publishedAt, imageUrl, content
- Source provenance tracked for each field
- Quality indicators added
- Merge telemetry added (before/after completeness and NewsAPI field usage)

Data model updates (`OutletArticle`):
- `titleSource`, `publishedAtSource`, `imageSource`, `contentSource`
- `metadataConfidence` (`high|medium|low`)
- `metadataNotes`

## 5.3 UI provenance and quality visibility
In detail/digest views, metadata source and quality are surfaced as badges/chips.
Legacy rows without provenance are handled gracefully.

## 5.4 GDELT Trends mode (new section)
Implemented end-to-end GDELT workflow:
- Fetch latest file from GDELT events index
- Download latest `.export.CSV.zip`
- Unzip and parse CSV stream
- Derive top talked-about topics
- Build word-map visualization
- Build world hotspot visualization
- Add “Generate Digests” from top GDELT topics

## 5.5 Auto-digest generation and emailing
- Added MailerSend client integration (`MailerSendClient`)
- Added digest HTML/text generation for top topics
- Added sending flow from GDELT-generated digests
- Added behavior to skip email when only fallback/non-today analyzed data exists

## 5.6 UX improvements
- Outlet filters moved into a dropdown menu (less header clutter)
- Source-specific colors added for result cards/filters
- Scroll/corner styling improvements
- Added system status hover icon with service health summary
- Added NewsAPI status line in UI
- Reduced oversized header spacing

## 5.7 Runtime/config robustness
- Added `EnvVars` helper for env + JVM property lookup
- Added legacy/alias key support for common config mismatches
- Reduced failures due run-config differences between terminal and IntelliJ

## 5.8 Pipeline fixes for zero-analysis edge cases
- Fixed content normalization and filtering interplay that could drop valid rows
- Improved fallback loading behavior for days-back mode

## 5.9 Testing
Added/updated tests including:
- merge behavior
- date filtering
- default date handling
- fallback behavior
- parser/filter regressions

## 6) Environment Variables in Use
### OpenAI
- `OPENAI_API_KEY` (alias support: `OPENAI_KEY`)

### NewsAPI
- `NEWS_API_KEY` (alias support: `NEWSAPI_KEY`)

### MailerSend
- `MAILERSEND_API_KEY` (alias support: `MAILERSEND_TOKEN`)
- `MAILERSEND_FROM_EMAIL` (alias support: `SEND_FROM_MAIL`)
- `MAILERSEND_TO_EMAIL` (alias support: `SEND_TO_MAIL`)
- Optional:
  - `MAILERSEND_FROM_NAME`
  - `MAILERSEND_TO_NAME`

## 7) Data Layout
- Raw/merged outlet rows: `data/outlets/YYYY-MM-DD/<source>.jsonl`
- OpenAI analyzed rows: `data/analysis/YYYY-MM-DD/<source>.jsonl`
- GDELT archives: `data/gdelt/zip/`
- GDELT extracted CSVs: `data/gdelt/extracted/`

## 8) Current Known Limitations / Open Issues
1. GDELT map rendering still has unresolved visual mismatch in the current branch:
- User-reported point spread/placement remains inconsistent with map expectations.
- Recent iterations adjusted parser/projection/layout multiple times; this area still needs final stabilization.

2. Bias/reliability scoring remains heuristic:
- Current reliability chart is mostly source priors + small bias-based adjustment.
- This can produce repetitive/insensitive scores.
- A stronger evidence-based/calibrated model is still pending.

3. Auto-refresh/analyze behavior can consume tokens if always re-run:
- The system writes JSONL outputs by date and can reuse existing rows,
- but startup refresh strategy may still trigger ingest/analyze if configured to do so.
- Cache/checkpoint policy can be tightened further if token conservation is the priority.

## 9) Practical Export Notes
If you need to explain the system quickly:
- It is a multi-source news ingestion + AI analysis browser with digest and GDELT trend synthesis.
- It supports metadata enrichment (NewsAPI), digest emailing (MailerSend), and source transparency via provenance badges.
- The major unfinished items are (a) final GDELT map correctness and (b) replacing heuristic bias/reliability scoring with a calibrated model.

## 10) Suggested Next Engineering Priorities
1. Finalize GDELT map correctness with a deterministic coordinate debug overlay.
2. Replace bias/reliability heuristic with feature-based + calibrated scoring.
3. Add explicit run mode toggle:
- `Load from cache only` vs `Refresh ingest+analyze` to control token usage.
4. Add regression snapshots for UI map alignment and digest output quality.
