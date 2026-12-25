# Server ML Models (`backend/models/`)

Compact edge/ranker artifacts are committed directly in Git:
- `biotech_m2v_int8.bin` (0.51 MiB, 0.16 ms CPU, Biotech Model2Vec INT8)
- `catalog_vectors.sbsv` (46 KiB, 128D INT8 catalog pack)
- `taxonomy_chips_128d.bin` (5 KiB, onboarding chip embeddings)
- `lgbm_ranker.txt` (21 KiB, White-Box 24-feature LightGBM LambdaRank)
- `calibration.json` (Platt/Temperature scaling, ECE = 0.0333)
- `model_meta.json`, `tokenizer_config.json`

Heavy server ONNX weights (`model_int8.onnx` ~113 MiB, `tokenizer.json` ~16 MiB) exceed GitHub's 100 MiB file limit and are excluded via `.gitignore`. Reproduce or fetch them via `ml-colab/train_biotech_recsys.py` (see `ml-colab/README.md`) or pull from Drive archive `VerdantEngine/artifacts/sbs_biotech_2027_v1/server/`. When absent locally, `embed_worker.py` automatically falls back to `biotech_m2v_int8.bin`.
