# Sirius.Biotech 2027 — Master Architecture Plan

> **Event:** Sirius.Biotech 2027 · May 20–22, 2027 · Sirius University of Science and Technology (ФТ «Сириус», MSK)  
> **Release Baseline:** `v2.0.0` · Unified Monorepo (`/sirius-biotech-2027`)  
> **Core Architectural Verdict:** Abandon runtime repacking/patching of the decompiled legacy `ru.mss` APK. Build a single clean, store-compliant platform unifying **FastAPI Backend + Hybrid 4-Stage RecSys + KMP Compose (`composeApp`) + Synchronized PWA (`pwa/`) + Fused Floor-2/Multi-Floor Map + Colab A100 ML Pipeline + Hardened Cloud Ops**.

---

## 1. Monorepo Architecture Overview

```text
sirius-biotech-2027/
├── shared/
│   ├── design-tokens.json          # Single source of truth: Light/Dark tokens, Montserrat, radii, MSS badges
│   ├── interest-taxonomy.json      # WF6 3-Axis Biotech Matching Matrix (RU+EN), compatibility rules & limits
│   └── app.json                    # Summit 2027 manifest (May 20–22, v2.0.0, feature flags, sections)
├── scripts/
│   └── generate_design_tokens.py   # Codegen -> GeneratedTokens.kt (Compose) + tokens.css (PWA)
├── backend/                        # Unified FastAPI + SQLite WAL (PostgreSQL-ready), SSE, mailer, admin
├── composeApp/                     # Clean KMP/Compose client (Android + iOS) with GeneratedTokens.kt
├── pwa/                            # Dependency-free PWA (iOS Safari + Desktop) with tokens.css & WebGL2 map
├── benchmarks/                     # siriusbiotech_participants_120.jsonl & OOD regression fixtures
├── ml-colab/                       # Offline Google Colab A100/H100 training, distillation & ARES eval pipeline
└── deploy/                         # Hardened Yandex Cloud Docker Compose, Nginx 1.28, TLS & backup scripts
```

---

## 2. Unified Design System & Shared Contracts

All visual and domain contracts live in `shared/` and stay synchronized across Android, iOS, and Web PWA:

- **Brand Palette (`shared/design-tokens.json`):** Primary Teal `#249BA0`, Deep Teal `#0F6D72`, Mint Soft `#E6F5F4`, Light Canvas `#F1F5F8`, Light Card `#FFFFFF`, Dark Surface `#0F161D`, Dark Card `#17222D`, Ink `#111827`, Muted `#64748B`, Success `#16A34A`, Warning `#D97706`, Danger `#DC2626`, Accent Purple `#7C3AED`. Legacy MSS indigo/lavender (`#252650`, `#EEEEF4`, `#356AFF`) and `Roboto` are eliminated.
- **Typography & Geometry:** `Montserrat` with `tabular-nums` (`tnum`) across all timers, session clocks, tables, and poll percentages; 4-tier corner radii (`8dp` compact / `12dp` controls / `16dp` cards / `20dp` sheets + `999dp` pills); subtle `SiriusPressIndication` (`scale = 0.985`, `80ms`); MSS-derived badge tokens (`UnreadDot`, `LiveSession`, `PresenceOnline`, `MatchMutual`, `ExploreSerendipity`, `MenuHubTile` with `minCellWidth = 110dp`, `2..5` columns).
- **Automated Token Sync:** `python3 scripts/generate_design_tokens.py` validates Light/Dark key parity and generates:
  - `composeApp/src/commonMain/kotlin/ru/siriusbiotech/app/design/GeneratedTokens.kt` (`SiriusPalette`, `SiriusColorTokens`, `GeneratedTokens.Light`, `GeneratedTokens.Dark`, `Spacing`, `Radii`, `Elevation`, `Typography`, `Motion`, `Badges`).
  - `pwa/src/tokens.css` (`:root` light variables, `[data-theme="dark"]` dark overrides, `@media (prefers-color-scheme: dark)` opt-in, plus backwards-compatible PWA variable aliases).
- **Feature-Flagged Manifest (`shared/app.json`):** Controls `polls`, `partners`, `qr`, `recsys`, `floor2_map`, `dark_mode`, and `i18n` (`ru`/`en`) alongside May 20–22, 2027 dates without requiring app-store rebuilds.

---

## 3. Unified Backend (`backend/`)

Single FastAPI service (Python 3.12, SQLite WAL with PostgreSQL-compatible DDL) consolidating `Axolotlya_D`, `SBS` hardening, and `PR #1` reliability:

- **Security & Reliability Hardening (P0):**
  - `BEGIN IMMEDIATE` transactional lock in `authenticate()` eliminating PIN/OTP TOCTOU races, plus read-only `admin_viewer` role.
  - Transactional table booking (`BEGIN IMMEDIATE` + partial unique index on `(starts_at, table_id)` for active meetings + idempotent `client_id`) preventing double-booked meeting tables.
  - Stored-XSS defense on `chat_files`: strict MIME allowlist + magic-bytes validation + `Content-Disposition: attachment` + `X-Content-Type-Options: nosniff`.
  - Non-blocking `asyncio.Queue` for SSE `/api/v1/events` (removing blocking thread-pool reads).
  - Dynamic `/api/v1/config` serving summit dates, archive/maintenance modes, and `EventComponent` feature flags.
- **Summit Parity Modules:**
  - **Polls & Live Voting (`/api/v1/polls*`):** single/multi-choice, text (1500 chars), 1–5 rating, live percentage bars.
  - **Partners & Exhibitors (`/api/v1/partners*`):** normalized `organizations` directory linking 23 Floor-2 stands (`stand-9..stand-31`), brochures, satellite sessions, and company representatives.
  - **Session Engagement (`/api/v1/sessions/{id}/{questions,rating,materials}`):** Q&A with anonymity/upvotes, 5-star ratings, downloadable decks, `.ics` calendar export.
  - **Digital QR Badge & Check-in (`/api/v1/qr/{resolve,checkin}`):** standard vCard 3.0 (`X-EVQR:`) exchange and 5-minute table check-in auto-release.
  - **Async Embedding Worker (`embed_worker.py`):** decoupled from HTTP request paths; strips all PII (`Zero-PII`) and writes `128D INT8` vectors (`entity_embeddings`) for `person_seek`, `person_offer`, `partner`, `session`, and `news`.

---

## 4. Hybrid RecSys & WF6 3-Axis Biotech Matching Matrix

Designed for 500–5,000 summit attendees under Day-0 cold-start and acute market asymmetry (few Pharma BD/VC hubs vs. many startups/academics):

- **3-Axis Biotech Matching Matrix (`shared/interest-taxonomy.json`):**
  1. **Axis 1 — Persona & Directional Intent (`Supply ↔ Demand`):** 5 single-select personas (`pharma_bd`, `biotech_startup`, `investor_vc`, `academia_talent`, `cro_cdmo`) branching into persona-specific intents with explicit `compatibility_matrix` hard gates (e.g., `academia_talent:job_mentorship` has `0.0` compatibility with `pharma_bd:in_licensing` and `investor_vc:deal_flow`, while `biotech_startup:out_licensing ↔ pharma_bd:in_licensing` = `1.0` and `biotech_startup:fundraising ↔ investor_vc:deal_flow` = `1.0`).
  2. **Axis 2 — Development Stage / Career Level:** 4 R&D/deal stages (`discovery`, `preclinical_ind`, `phase_1_2`, `phase_3_gmp`) and 3 career levels (`student_phd`, `postdoc_junior`, `senior_pi`) enforcing stage-gate windows.
  3. **Axis 3 — Modality × Therapeutic Area:** 6 modalities (`small_molecules`, `biologics_adc`, `cell_gene`, `rna_mrna`, `diagnostics_ai`, `gmp_cdmo`) × 6 macro therapeutic areas (`oncology`, `immunology`, `cns_neuro`, `rare_orphan`, `metabolic_infectious`, `platform_agnostic`), capped at `max_chips_step4 = 5` and protected by `ignored_topics_stoplist`.
- **4-Stage Server Ranking Cascade:**
  - **Stage 1 (Multi-Channel Retrieval, `<50ms`):** Asymmetric Two-Tower exact BLAS dot-product (`seek_u · offer_v`), 2-hop PPR + EASE session/bookmark graph, SQLite FTS5 exact biotech-token index, and pessimistic-prior LinTS/LinUCB bandit fallback.
  - **Stage 2 (Reciprocal Ranking):** LightGBM `LambdaRank` / CatBoost `YetiRank` over 20–35 scalar cross-features + calibrated bilateral harmonic aggregation $H(p_{uv}, p_{vu})$ with Platt/Temperature scaling ($\text{ECE} < 0.05$) and TreeSHAP grounded explanations.
  - **Stage 3 (Listwise Re-ranking):** Hard masks (blocks, `slot_overlap == 0`, same-company dedup), LinkedIn-style Impression Discounting, DPP/MMR diversity, and 4 diagnostic `hide_reasons` (`already_know`, `wrong_role_stage`, `no_time_today`, `not_my_topic`) with distinct attribution effects.
  - **Stage 4 (Market Congestion & Slot Control):** Sinkhorn-Knopp / Nash Social Welfare batch balancing + online Lagrangian Shadow Pricing $\lambda_v$ throttling superstar inbox overload; **Calibrated Abstention** ($\tau = 0.35$, never padding with random profiles); Slot-Aware Min-Cost Max-Flow over 30-min slots and Floor-2 tables.
- **UX Guardrails & Edge-Cloud Split:**
  - **≤15s Chip Onboarding:** 4 branching steps, 0 text inputs, `endowed_progress_base = 35%` pre-filled from registration, skippable without wiping drafts.
  - **Curated Daily Slate:** `daily_top_matches = 3`, `max_pending_outgoing = 6`, grounded editable icebreakers in 3 tones (`business`, `brief`, `scientific`) with non-confidential 15-min triage framing.
  - **On-Device Intelligence (`<2ms`, Zero WASM/ONNX on Client):** Binary `SBSV` 128D INT8 vector pack (~250 KB for 2,000 entities) + local private Rocchio EMA & Sherman-Morrison LinUCB (raw dwell/skips never leave the device) + optional lazy pure-Kotlin/JS **Biotech Model2Vec INT8** (6–11 MB) for offline semantic search.

---

## 5. Cross-Platform Clients: KMP (`composeApp/`) & PWA (`pwa/`)

- **Shared Navigation Shell:** 5 root tabs (`Home`, `Schedule`, `People`, `Chats`, `Map`) + `SharedHeader` (QR badge button, notifications, profile) + server-driven adaptive MSS hub grid (`minCellWidth = 110dp`) on `Home` for Partners, Polls, Materials/FAQ, Meeting Availability, and About Summit. Desktop PWA (`>= 900px`) promotes the tab bar to a 240px `NavigationRail` with master-detail splits.
- **KMP (`composeApp/`):** Kotlin Multiplatform + Compose Multiplatform targeting Android (`minSdk 30`, `targetSdk 35`) and iOS. Integrates `AndroidKeyStore` AES/GCM `SessionStore`, offline SQLite `ChatCache` (`noBackupFilesDir`, cleared on logout/`401`), multi-attachment `ChatMedia`, `MeetingAvailabilityScreen`, `PhotoPull`, QR vCard 3.0 renderer (always on white `#FFFFFF` quiet zone even in Dark Mode), and `RU`/`EN` switcher.
- **PWA (`pwa/`):** Dependency-free vanilla ES6 + Service Worker (`sw.js`) + token-scoped `IndexedDB` (`sbs-private-v1`, wiped on logout) strictly honoring CSP without `'wasm-unsafe-eval'`, synchronized to `pwa/src/tokens.css`, `Montserrat`, and full feature parity (Polls, Q&A, Partners, QR, Dark Mode, Floor-2 Map).

---

## 6. Fused Floor-2 Venue Map & Multi-Floor A* Navigation

Unifies the high-resolution Sirius Biotech Floor-2 visual plan (`composeApp/.../MapVenueData.kt`) with the multi-floor A* routing engine (`pwa/navigator/` / `navigator-core`):

- **Fused Floor-2 Geometry:** 2096×1430 interactive canvas with pinch/zoom/rotate, searchable polygons and aliases for all conference halls (e.g., `hall-1` «Мишень», `hall-2` «Зима», plenary halls), **23 exhibitor stands (`stand-9`–`stand-31`)**, and **20 B2B meeting tables**, styled with `#249BA0` / `#2EC4C9` active highlights in Light/Dark modes.
- **A* Indoor Routing & Deep-Links:** Integrates `NavigatorEngine` multi-floor A* pathfinding + walking-time buffers into `MapZoneCard` («Маршрут сюда / отсюда») and WebGL2 `venue-map.js`.
- **Cross-Module Integration:** One-tap jumps from `SessionDetail` (hall), `PartnerDetail` (stand `9..31`), and `BookingScreen` (table `1..20`), plus a **Live T-15 Min HUD** showing walking time and room capacity badges (`#16A34A` free / `#D97706` filling / `#DC2626` full). Venue polygons and routing graphs migrate to a versioned `/api/v1/venue-bundle` payload for zero-rebuild 2027 layout updates.

---

## 7. Offline Colab A100 ML Pipeline (`ml-colab/`)

Executed offline on Google Colab **NVIDIA A100 / H100 / L4** GPUs to produce versioned release bundles (`sbs_ai_v1_<rev>.tar.gz`) with zero runtime GPU dependency:

- **Zero-Leakage Evaluation Split:** Graph-aware split of `benchmarks/siriusbiotech_participants_120.jsonl` across its 6 connected components (`Train`: 68 profiles / 17 quartets; `Val`: 24 / 6 quartets; untouched `Golden Holdout Test`: `FullComp 1`, 28 profiles / 7 quartets covering all 5 `reasonCode`s) plus OOD layout regression (`recommendation-profiles.json`).
- **Offline JTBD & Synthetic Quartet Augmentation:** `vLLM` (`Qwen2.5-32B` / `14B-AWQ`) generates 6,000–8,000 biotech profiles grounded in `programme-adapted-2027.json` (109 talks) and the 3-Axis taxonomy, deduplicated ($\cos < 0.80$ vs Val/Test) and consistency-filtered by fine-tuned `BAAI/bge-reranker-v2-m3`.
- **Dual-Track Distillation & Export:**
  - **Track 1 (Server ONNX INT8, 128D MRL):** Benchmarks `intfloat/multilingual-e5-small` vs `sergeyzh/rubert-mini-frida` vs `cointegrated/rubert-tiny2` trained with `MatryoshkaLoss` (MNRL + Triplet + Teacher MarginMSE + Negative-Control Hinge), exported with ONNX O3 + dynamic INT8 (`35–125 MB`, `<40ms` CPU, `<350 MB` RSS).
  - **Track 2 (Edge Biotech Model2Vec INT8):** Vocabulary-pruned (35k–45k tokens) static distillation + post-distillation contrastive fine-tuning with role tokens aligned to the server 128D space (`6–11 MB`, `<0.5ms` pure Kotlin/JS).
- **Pre-Launch Multi-Backbone Agent Simulation (ARES Protocol):** Simulates 3 summit days across 500–2,000 synthetic delegates using multiple open-weight LLM backbones to calibrate $\lambda_v$, Sinkhorn caps, and abstention threshold $\tau = 0.35$.
- **Release Acceptance Gates:** Track 1 `NDCG@5 >= 0.88`, `Recall@5 >= 0.92`, `Hard-Negative Win-Rate >= 90%`, `excludedMatches Violation Rate = 0.0%`, `ignoredTopics Invariance <= 0.02`, and `100%` negative-control rejection.

---

## 8. Production Cloud Deployment & Rollout

- **Hardened Topology (`deploy/compose.cloud.yaml` & `cloud-nginx.conf`):**
  - `server` (`FastAPI`, `mem_limit: 768m`, `read_only: true`, `cap_drop: [ALL]`, `no-new-privileges`, `/tmp` 16m tmpfs, healthcheck `/health`).
  - `mailer` (`mail_worker.py`, `mem_limit: 192m`, hardened sandbox + heartbeat healthcheck).
  - `embed_worker` (`embed_worker.py`, isolated CPU ONNX INT8 worker reading `embedding_jobs` without duplicating RAM across HTTP workers).
  - `proxy` (`nginx:1.28-alpine`, `mem_limit: 128m`, TLS 1.2/1.3, strict CSP with `object-src 'none'` and no `'wasm-unsafe-eval'`, trusted `X-Real-IP` rate-limiting, origin verification).
  - Automated operations: `deploy/renew-public-tls.sh` and `deploy/cloud-backup.sh` (hot SQLite backups).
- **Target Summit KPIs:** Onboarding TTV `<= 15–60s` · Profile Completion `> 70%` · Pre-Event Meeting Bookings `40–60%` · Mutual Meeting Acceptance Rate (MAR) `40–60%` · Kept Meeting Rate `>= 80%` · Zero-Match User Rate `< 10–15%`.
- **Phased Execution Roadmap:**
  - **Phase 0:** Security P0 fixes (TOCTOU, XSS-safe files, transactional tables, KeyStore `SessionStore`, async SSE).
  - **Phase 1:** Unified Design System (`design-tokens.json` -> `GeneratedTokens.kt` + `tokens.css`), Dark Mode, `RU`/`EN` i18n, stub removal.
  - **Phase 2:** Summit Parity (Q&A, 5★ ratings, Polls, Partners catalog, Meeting Availability, QR vCard 3.0, offline `ChatCache`).
  - **Phase 3:** Fused Floor-2 Map + A* Routing + 4-Stage Hybrid RecSys + Colab A100 model bundle + Load/ARES QA & Cloud Launch.
