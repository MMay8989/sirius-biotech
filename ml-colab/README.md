# Sirius.Biotech 2027 — GPU ML Training, Distillation & Evaluation Pipeline (`ml-colab`)

Self-contained 6-stage training, ONNX INT8 quantization, edge Model2Vec distillation, LightGBM LambdaRank + calibration, and 3-day market simulation pipeline for the **Sirius.Biotech 2027** hybrid on-device/server recommendation engine.

Target GPU environment: **Google Colab NVIDIA A100-SXM4-40GB** (`torch 2.14.1+cu130`, `transformers 4.57.6`, `sentence-transformers 5.7.0`, `onnxruntime 1.32.0`, `optimum[onnxruntime]`, `model2vec`, `lightgbm 4.6.0`, `scikit-learn`, `scipy`).

---

## 1. Quick Start

### A. Live Google Colab A100-SXM4-40GB (`sbs-colab`)

All 4 canonical dataset files are staged in `/tmp/verdant_stage/sbs_ml`:
- `siriusbiotech_participants_120.jsonl`
- `recommendation-profiles.json`
- `programme-adapted-2027.json`
- `official-2026-content.json`

Run the full GPU training, distillation, quantization, and evaluation pipeline (~2–4 minutes total on A100 bf16):

```bash
python3 train_biotech_recsys.py \
  --data-dir /tmp/verdant_stage/sbs_ml \
  --out-dir /tmp/verdant_stage/sbs_ml_out \
  --epochs 4 \
  --batch-size 32 \
  --lr 2e-5 \
  --dim 128 \
  --device cuda
```

Inspect the final JSON report:

```bash
cat /tmp/verdant_stage/sbs_ml_out/eval/benchmark_report.json
```

### B. Local Fast Smoke Test (CPU, `<15s`, Zero HF Downloads)

Automatically resolves dataset files either from a flat directory or from the monorepo layout (`benchmarks/` + `backend/fixtures/`):

```bash
python3 -m py_compile ml-colab/train_biotech_recsys.py

python3 ml-colab/train_biotech_recsys.py \
  --data-dir /Users/nikitasyzdykov/Desktop/SBS/sirius-biotech-2027 \
  --out-dir /tmp/sbs_ml_smoke \
  --smoke
```

---

## 2. Pipeline Architecture (6 Stages)

| Stage | Component | What It Does |
| :---: | :--- | :--- |
| **1** | **Data Loader & 3-Axis Synthetic Pair Generator** | Parses all 4 JSON/JSONL files with Zero-PII & hobby-sentence hygiene + US-QWERTY layout recovery (`nika`). Computes an exact **Zero-Leakage Connected-Component Graph Split** over `candidateId`, `lowerPriorityCandidateId`, and `excludedMatches` (`Train=68`, `Val=24`, `Golden Holdout=28`, plus `8` isolated OOD profiles in `recommendation-profiles.json`). Generates RU+EN `seeking_text` / `offering_text` complementary pairs (`Startup <-> VC`, `Startup <-> Pharma BD`, `R&D <-> CRO/CDMO`, `Participant <-> 2027 Session`) and adversarial Similarity-Trap hard negatives (`PhD Oncology vs Phase-III Pharma BD`, `Startup vs Startup`, `CDMO vs CDMO`, and every `excludedMatches` hobby trap). |
| **2** | **Backbone Benchmark & Asymmetric MRL-128D Fine-Tuning** | Benchmarks zero-shot baselines (`intfloat/multilingual-e5-small`, `sergeyzh/rubert-mini-frida`, `sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2`) on `Val`, warm-starts a 128D linear MRL head via domain SVD, and fine-tunes on A100 bf16 with multi-scale Matryoshka loss (`128D + 64D + full dim`) combining `MultipleNegativesRankingLoss`, Cosine Margin Hard-Negative loss, and Negative-Control calibration hinge. |
| **3** | **ONNX FP32 -> INT8 Quantization & CPU Verification** | Exports PyTorch encoder + 128D MRL projection head to `model_fp32.onnx` (`opset_version=17`), applies `onnxruntime.quantization.quantize_dynamic(QuantType.QInt8)` on `MatMul`/`Gemm` -> `model_int8.onnx`, saves `tokenizer.json`/`tokenizer_config.json`, and verifies single-thread CPU latency (p50/p95 ms), peak RSS, and PyTorch-vs-INT8 cosine parity (`>0.985`). |
| **4** | **Biotech Model2Vec INT8 + `SBSV` 128D Vector Pack** | Distills the fine-tuned 128D encoder into a compact domain-pruned static **Biotech Model2Vec INT8** (`biotech_m2v_int8.bin`, `<15 MB`, `<0.5 ms` pure CPU/Kotlin/JS lookup, teacher-aligned to Track 1 128D space with hobby-token damping). Exports `taxonomy_chips_128d.bin`, `catalog_vectors.sbsv`, and cross-platform `golden_vectors.json`. |
| **5** | **White-Box LightGBM LambdaRank + Calibration** | Extracts **24 white-box scalar cross-features** (`cos_seek_offer`, `cos_offer_seek`, `harmonic_proxy`, `persona_compat`, `goal_supply_demand_fit`, `stage_compat`, `modality_jaccard`, `ta_jaccard`, `chip_jaccard`, `hobby_only_trap`, `slot_overlap_ratio`, `congestion_load_v`, `same_company`, etc. — zero raw 128D coords). Trains `lightgbm.LGBMRanker` (`max_depth=5`, `min_child_samples=15`) and fits Platt + Temperature calibration on `Val` (`ECE < 0.05`) + Calibrated Abstention threshold $\tau$. |
| **6** | **Golden Holdout & 3-Day Market Simulation** | Benchmarks Zero-Shot vs Fine-Tuned ONNX INT8 vs Model2Vec INT8 vs Full Hybrid (`ONNX + LightGBM + Reciprocal Harmonic + λ_v`) on `NDCG@5`, `Recall@5`, `MRR`, `Hard-Negative Win-Rate`, `excludedMatches_leak_rate` (`0.0%`), `ECE`, OOD `nika` layout recovery, and a 3-day 120-participant market simulation comparing **Greedy One-Sided** vs **Reciprocal + Sinkhorn-Knopp + Online Shadow Pricing $\lambda_v$** (`Gini Exposure Index`, `Zero-Match Rate`, `Mutual Acceptance Rate`). |

---

## 3. Binary Artifact Formats

### `catalog_vectors.sbsv` & `taxonomy_chips_128d.bin` (Little-Endian `SBSV` v1)
- **Header (12 bytes):** `magic = b"SBSV"` (`4s`), `version = 1` (`u16`), `dim = 128` (`u16`), `count` (`u32`).
- **Entry (`2 + id_len + 4 + 128` bytes):** `type` (`u8`), `id_len` (`u8`), `id` (`utf-8`), `scale` (`f32`), `vec` (`int8[128]`).
- **Entity `type` codes:** `1 = person_seek`, `2 = person_offer`, `3 = session`, `4 = partner`, `5 = news`, `6 = speaker`, `7 = taxonomy_chip`.

### `biotech_m2v_int8.bin` (Little-Endian `M2V1` v1)
- **Header (12 bytes):** `magic = b"M2V1"` (`4s`), `version = 1` (`u16`), `dim = 128` (`u16`), `vocab_size` (`u32`).
- **Entry (`10 + tok_len + 128` bytes):** `tok_len` (`u16`), `sif_weight` (`f32`), `scale` (`f32`), `token` (`utf-8`), `vec` (`int8[128]`).

---

## 4. Artifact Deployment into Monorepo (`backend/models/` & `shared/ml/`)

After pulling `/tmp/verdant_stage/sbs_ml_out` from `sbs-colab`, deploy artifacts into the unified monorepo as follows:

```bash
# 1. Server-side async embed_worker & White-Box LightGBM Ranker -> backend/models/
mkdir -p backend/models
cp /tmp/verdant_stage/sbs_ml_out/server/model_int8.onnx       backend/models/
cp /tmp/verdant_stage/sbs_ml_out/server/tokenizer.json        backend/models/
cp /tmp/verdant_stage/sbs_ml_out/server/tokenizer_config.json backend/models/
cp /tmp/verdant_stage/sbs_ml_out/server/model_meta.json       backend/models/
cp /tmp/verdant_stage/sbs_ml_out/server/lgbm_ranker.txt       backend/models/
cp /tmp/verdant_stage/sbs_ml_out/server/calibration.json      backend/models/

# 2. Edge / Shared ML Vector Packs & Model2Vec -> shared/ml/
mkdir -p shared/ml
cp /tmp/verdant_stage/sbs_ml_out/client/biotech_m2v_int8.bin   shared/ml/
cp /tmp/verdant_stage/sbs_ml_out/client/taxonomy_chips_128d.bin shared/ml/
cp /tmp/verdant_stage/sbs_ml_out/client/catalog_vectors.sbsv   shared/ml/
cp /tmp/verdant_stage/sbs_ml_out/client/golden_vectors.json    shared/ml/

# 3. Evaluation Audit Report -> shared/ml/ (or benchmarks/)
cp /tmp/verdant_stage/sbs_ml_out/eval/benchmark_report.json    shared/ml/benchmark_report.json
```

> **Note:** Keep `model_fp32.onnx` archived in Colab/Drive storage only; deploy **`model_int8.onnx`** to `backend/models/` to stay strictly within the Yandex Cloud `mem_limit: 768m` container budget.
