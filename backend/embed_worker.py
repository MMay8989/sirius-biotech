#!/usr/bin/env python3
"""Standalone Async/CLI Embedding Worker for Sirius Biotech 2027.

Checks `<backend>/models/model_int8.onnx` (and `tokenizer.json` /
`biotech_m2v_int8.bin`), executes low-RAM single-thread ONNX Runtime
(AVX-512 VNNI friendly) batch inference over profiles, sessions, partners,
and news, quantizes to L2-normalized 128D INT8, and upserts into SQLite
`entity_vectors`.

Cleanly falls back to `recsys_engine.encode_text_128d` when ONNX weights or
optional `onnxruntime`/`tokenizers` libraries are not yet installed.
Zero-PII invariant: never reads emails, phones, chat messages, or full names
into canonical embedding inputs.
"""
from __future__ import annotations

import argparse
import asyncio
import hashlib
import json
import math
import os
import signal
import sqlite3
import struct
import sys
import time
from contextlib import contextmanager
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Sequence

_BACKEND_DIR = Path(__file__).resolve().parent
if str(_BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(_BACKEND_DIR))

import recsys_engine as engine  # noqa: E402
import recsys_router  # noqa: E402

try:
    import numpy as np  # type: ignore
except ImportError:  # pragma: no cover
    np = None  # type: ignore

try:
    import onnxruntime as ort  # type: ignore
except ImportError:  # pragma: no cover
    ort = None  # type: ignore

try:
    from tokenizers import Tokenizer  # type: ignore
except ImportError:  # pragma: no cover
    Tokenizer = None  # type: ignore

DEFAULT_DB = os.environ.get("DATABASE_PATH", "/data/sbs.sqlite3")
DEFAULT_MODEL_DIR = Path(
    os.environ.get("RECSYS_MODEL_DIR", str(_BACKEND_DIR / "models"))
)

_running = True


def _stop(*_: Any) -> None:
    global _running
    _running = False


# ---------------------------------------------------------------------------
# Low-RAM Inference Backends (ONNX INT8 -> Model2Vec INT8 -> Fallback)
# ---------------------------------------------------------------------------

class BaseEmbedder:
    model_version: str = "fallback-v1"
    backend_name: str = "fallback"

    def encode_batch(
        self,
        texts: Sequence[str],
        *,
        prefixes: Sequence[str] | None = None,
        extra_tags_list: Sequence[Sequence[str]] | None = None,
    ) -> list[list[float]]:
        out: list[list[float]] = []
        for idx, text in enumerate(texts):
            pfx = prefixes[idx] if prefixes and idx < len(prefixes) else ""
            tags = extra_tags_list[idx] if extra_tags_list and idx < len(extra_tags_list) else None
            out.append(engine.encode_text_128d(text, prefix=pfx, extra_tags=tags))
        return out


class OnnxInt8Embedder(BaseEmbedder):
    """Low-RAM single-thread ONNX Runtime INT8 encoder (MRL-128D)."""

    def __init__(self, model_path: Path, tokenizer_path: Path) -> None:
        if ort is None or np is None or Tokenizer is None:
            raise RuntimeError("onnxruntime, numpy, and tokenizers are required for ONNX backend")
        opts = ort.SessionOptions()
        opts.intra_op_num_threads = 1
        opts.inter_op_num_threads = 1
        opts.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
        opts.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
        opts.enable_mem_pattern = True
        opts.enable_cpu_mem_arena = True

        self.session = ort.InferenceSession(
            str(model_path),
            sess_options=opts,
            providers=["CPUExecutionProvider"],
        )
        self.tokenizer = Tokenizer.from_file(str(tokenizer_path))
        self.tokenizer.enable_truncation(max_length=256)
        self.tokenizer.enable_padding(pad_id=0, pad_token="[PAD]")
        self.input_names = {inp.name for inp in self.session.get_inputs()}
        digest = hashlib.sha256(model_path.read_bytes()[:65536]).hexdigest()[:10]
        self.model_version = f"onnx-int8-{digest}"
        self.backend_name = "onnx_int8"

    def encode_batch(
        self,
        texts: Sequence[str],
        *,
        prefixes: Sequence[str] | None = None,
        extra_tags_list: Sequence[Sequence[str]] | None = None,
    ) -> list[list[float]]:
        if not texts:
            return []
        prepared = [
            engine.prepare_text(t, strip_hobbies=True, remove_pii=True) or "biotech"
            for t in texts
        ]
        encodings = self.tokenizer.encode_batch(prepared)
        input_ids = np.asarray([e.ids for e in encodings], dtype=np.int64)
        attention_mask = np.asarray([e.attention_mask for e in encodings], dtype=np.int64)
        feeds: dict[str, Any] = {}
        if "input_ids" in self.input_names:
            feeds["input_ids"] = input_ids
        if "attention_mask" in self.input_names:
            feeds["attention_mask"] = attention_mask
        if "token_type_ids" in self.input_names:
            feeds["token_type_ids"] = np.zeros_like(input_ids, dtype=np.int64)

        outputs = self.session.run(None, feeds)
        arr = np.asarray(outputs[0], dtype=np.float32)
        if arr.ndim == 3:
            # Mean pooling masked by attention_mask
            mask = attention_mask[..., None].astype(np.float32)
            arr = (arr * mask).sum(axis=1) / np.maximum(mask.sum(axis=1), 1e-6)

        # Slice or pad to 128D MRL and L2-normalize
        results: list[list[float]] = []
        for row in arr:
            if row.shape[0] >= engine.VECTOR_DIM:
                sub = row[:engine.VECTOR_DIM]
            else:
                sub = np.pad(row, (0, engine.VECTOR_DIM - row.shape[0]))
            norm = float(np.linalg.norm(sub))
            if norm > 1e-12:
                sub = sub / norm
            results.append([float(x) for x in sub.tolist()])
        return results


class StaticModel2VecEmbedder(BaseEmbedder):
    """Pure-Python static INT8 lookup embedder for `biotech_m2v_int8.bin`.

    Binary format expected when exported by Colab Track 2:
      magic b"M2V1" (4B), dim u16, vocab_count u32
      followed by `vocab_count` entries:
        token_len u16, token utf8, scale f32, vec int8[dim]
    """

    def __init__(self, bin_path: Path) -> None:
        raw = bin_path.read_bytes()
        if len(raw) < 12 or raw[:4] != b"M2V1":
            raise ValueError("Invalid biotech_m2v_int8.bin header")
        ver_or_dim, dim_v1, count_v1 = struct.unpack_from("<HHI", raw, 4)
        self.vocab: dict[str, tuple[float, float, bytes]] = {}
        if ver_or_dim == 1 and 0 < dim_v1 <= 1024 and count_v1 > 0:
            self.dim = dim_v1
            offset = 12
            for _ in range(count_v1):
                if offset + 10 > len(raw):
                    break
                tlen, sif_w, scale = struct.unpack_from("<Hff", raw, offset)
                offset += 10
                tok = raw[offset:offset + tlen].decode("utf-8", errors="ignore")
                offset += tlen
                vec_b = raw[offset:offset + dim_v1]
                offset += dim_v1
                if tok and len(vec_b) == dim_v1:
                    self.vocab[tok] = (float(sif_w), float(scale), vec_b)
        else:
            dim, vocab_count = struct.unpack_from("<HI", raw, 4)
            if dim <= 0 or dim > 1024:
                raise ValueError(f"Unsupported Model2Vec dim: {dim}")
            self.dim = dim
            offset = 10
            for _ in range(vocab_count):
                if offset + 2 > len(raw):
                    break
                (tlen,) = struct.unpack_from("<H", raw, offset)
                offset += 2
                tok = raw[offset:offset + tlen].decode("utf-8", errors="ignore")
                offset += tlen
                if offset + 4 + dim > len(raw):
                    break
                (scale,) = struct.unpack_from("<f", raw, offset)
                offset += 4
                vec_b = raw[offset:offset + dim]
                offset += dim
                if tok and len(vec_b) == dim:
                    self.vocab[tok] = (1.0, float(scale), vec_b)
        digest = hashlib.sha256(raw[:65536]).hexdigest()[:10]
        self.model_version = f"m2v-int8-{digest}"
        self.backend_name = "model2vec_int8"

    def encode_batch(
        self,
        texts: Sequence[str],
        *,
        prefixes: Sequence[str] | None = None,
        extra_tags_list: Sequence[Sequence[str]] | None = None,
    ) -> list[list[float]]:
        out: list[list[float]] = []
        for idx, text in enumerate(texts):
            clean = engine.prepare_text(text, strip_hobbies=True, remove_pii=True).casefold()
            tokens = [t for t in clean.split() if t]
            acc = [0.0] * engine.VECTOR_DIM
            hits = 0
            for tok in tokens:
                entry = self.vocab.get(tok)
                if not entry:
                    continue
                sif_w, scale, vec_b = entry
                vals = struct.unpack(f"<{self.dim}b", vec_b)
                lim = min(self.dim, engine.VECTOR_DIM)
                for i in range(lim):
                    acc[i] += sif_w * vals[i] * scale
                hits += 1
            if hits == 0:
                pfx = prefixes[idx] if prefixes and idx < len(prefixes) else ""
                tags = extra_tags_list[idx] if extra_tags_list and idx < len(extra_tags_list) else None
                out.append(engine.encode_text_128d(text, prefix=pfx, extra_tags=tags))
            else:
                norm = math.sqrt(sum(v * v for v in acc))
                out.append([v / norm for v in acc] if norm > 1e-12 else [0.0] * engine.VECTOR_DIM)
        return out


def load_embedder(model_dir: Path | str = DEFAULT_MODEL_DIR) -> BaseEmbedder:
    """Inspect model_dir and load the best available backend with graceful fallback."""
    mdir = Path(model_dir)
    onnx_path = mdir / "model_int8.onnx"
    tok_path = mdir / "tokenizer.json"
    m2v_path = mdir / "biotech_m2v_int8.bin"

    if onnx_path.is_file() and tok_path.is_file() and ort is not None and np is not None and Tokenizer is not None:
        try:
            return OnnxInt8Embedder(onnx_path, tok_path)
        except Exception:
            pass

    if m2v_path.is_file():
        try:
            return StaticModel2VecEmbedder(m2v_path)
        except Exception:
            pass

    return BaseEmbedder()


# ---------------------------------------------------------------------------
# Database Upsert Cycle
# ---------------------------------------------------------------------------

@contextmanager
def _connect(db_path: str | Path):
    conn = sqlite3.connect(str(db_path), timeout=15)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys=ON")
    try:
        yield conn
        conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()


def _table_exists(c: sqlite3.Connection, name: str) -> bool:
    return bool(c.execute("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", (name,)).fetchone())


def _collect_entities(c: sqlite3.Connection) -> list[dict[str, Any]]:
    """Collect Zero-PII canonical texts for people, sessions, partners, and news."""
    items: list[dict[str, Any]] = []

    saved_profiles: dict[str, dict[str, Any]] = {}
    if _table_exists(c, "user_interest_profiles"):
        for r in c.execute("SELECT * FROM user_interest_profiles"):
            saved_profiles[r["person_id"]] = {
                "persona": r["persona"] or None,
                "seeking_intents": json.loads(r["seeking_intents"] or "[]"),
                "offering_intents": json.loads(r["offering_intents"] or "[]"),
                "dev_stages": json.loads(r["dev_stages"] or "[]"),
                "modalities": json.loads(r["modalities"] or "[]"),
                "therapeutic_areas": json.loads(r["therapeutic_areas"] or "[]"),
                "skip_onboarding": bool(r["skip_onboarding"]),
                "scrutable_excludes": json.loads(r["scrutable_excludes"] or "[]"),
            }

    # 1. People (Zero-PII: NEVER reads recovery_email, phone, messages, or full name into embedding text)
    if _table_exists(c, "people"):
        for r in c.execute(
            "SELECT id, role, bio, company, position, category, interests "
            "FROM people WHERE active=1 AND deleted=0 AND id NOT IN ('admin','admin_viewer')"
        ):
            pdict = dict(r)
            resolved = engine.resolve_profile(pdict, saved_profiles.get(pdict["id"]))
            seek_txt, offer_txt = engine.build_canonical_texts(resolved)
            tags = resolved["modalities"] + resolved["therapeutic_areas"]
            items.append({
                "entity_type": "person_seek",
                "entity_id": pdict["id"],
                "text": seek_txt,
                "prefix": "seek",
                "extra_tags": tags,
            })
            items.append({
                "entity_type": "person_offer",
                "entity_id": pdict["id"],
                "text": offer_txt,
                "prefix": "offer",
                "extra_tags": tags,
            })

    # 2. Content: sessions, partners, posts(news)
    db_partners: list[dict[str, Any]] = []
    if _table_exists(c, "content"):
        for r in c.execute("SELECT kind, id, data FROM content"):
            kind = r["kind"]
            try:
                payload = json.loads(r["data"])
            except Exception:
                continue
            label = payload.get("label")
            if label not in ("PUBLISHED", "ARCHIVE2026", "ADAPTED2027"):
                continue
            if kind == "sessions":
                talks = " ".join(
                    str(t.get("title") or "")
                    for t in (payload.get("talks") or [])
                    if isinstance(t, dict)
                )
                txt = engine.prepare_text(
                    f"{payload.get('title', '')} {payload.get('description', '')} {talks}",
                    strip_hobbies=False,
                    remove_pii=True,
                )
                items.append({
                    "entity_type": "session",
                    "entity_id": str(payload.get("id") or r["id"]),
                    "text": txt,
                    "prefix": "session",
                    "extra_tags": [],
                })
            elif kind == "partners":
                db_partners.append(payload)
            elif kind == "posts":
                txt = engine.prepare_text(
                    f"{payload.get('title', '')} {payload.get('description', '') or payload.get('summary', '')}",
                    strip_hobbies=False,
                    remove_pii=True,
                )
                items.append({
                    "entity_type": "news",
                    "entity_id": str(payload.get("id") or r["id"]),
                    "text": txt,
                    "prefix": "news",
                    "extra_tags": [],
                })

    # 3. Canonical booths 9-31 + DB partners
    for partner in engine.get_all_partners(db_partners):
        txt = engine.prepare_text(
            f"{partner.get('name', '')} {partner.get('description', '')}",
            strip_hobbies=False,
            remove_pii=True,
        )
        items.append({
            "entity_type": "partner",
            "entity_id": str(partner["id"]),
            "text": txt,
            "prefix": "partner",
            "extra_tags": list(partner.get("modalities") or []) + list(partner.get("therapeutic_areas") or []),
        })

    return items


def run_once(
    *,
    db_path: str | Path = DEFAULT_DB,
    model_dir: str | Path = DEFAULT_MODEL_DIR,
    batch_size: int = 32,
    force: bool = False,
) -> dict[str, Any]:
    """Run one full incremental embedding & INT8 quantization pass into SQLite."""
    t0 = time.monotonic()
    embedder = load_embedder(model_dir)
    updated = 0
    skipped = 0

    with _connect(db_path) as c:
        recsys_router.init_tables(c)
        entities = _collect_entities(c)

        existing_hashes: dict[tuple[str, str], tuple[str, str]] = {
            (r["entity_type"], r["entity_id"]): (r["model_version"], r["text_hash"])
            for r in c.execute("SELECT entity_type, entity_id, model_version, text_hash FROM entity_vectors")
        }

        dirty: list[dict[str, Any]] = []
        for item in entities:
            thash = hashlib.sha256(item["text"].encode("utf-8")).hexdigest()
            key = (item["entity_type"], item["entity_id"])
            prev = existing_hashes.get(key)
            if not force and prev == (embedder.model_version, thash):
                skipped += 1
                continue
            item["text_hash"] = thash
            dirty.append(item)

        now_iso = datetime.now(timezone.utc).isoformat()
        for start in range(0, len(dirty), max(1, batch_size)):
            chunk = dirty[start:start + batch_size]
            vecs = embedder.encode_batch(
                [x["text"] for x in chunk],
                prefixes=[x["prefix"] for x in chunk],
                extra_tags_list=[x["extra_tags"] for x in chunk],
            )
            rows_to_upsert = []
            for item, vf in zip(chunk, vecs):
                vec_bytes, scale = engine.quantize_int8(vf)
                rows_to_upsert.append((
                    item["entity_type"],
                    item["entity_id"],
                    embedder.model_version,
                    engine.VECTOR_DIM,
                    scale,
                    vec_bytes,
                    item["text_hash"],
                    now_iso,
                ))
            c.executemany(
                "INSERT INTO entity_vectors("
                "entity_type,entity_id,model_version,dim,scale,vec_int8,text_hash,updated_at) "
                "VALUES(?,?,?,?,?,?,?,?) "
                "ON CONFLICT(entity_type,entity_id) DO UPDATE SET "
                "model_version=excluded.model_version, dim=excluded.dim, scale=excluded.scale, "
                "vec_int8=excluded.vec_int8, text_hash=excluded.text_hash, updated_at=excluded.updated_at",
                rows_to_upsert,
            )
            updated += len(rows_to_upsert)

    elapsed_ms = round((time.monotonic() - t0) * 1000.0, 2)
    return {
        "backend": embedder.backend_name,
        "model_version": embedder.model_version,
        "total": updated + skipped,
        "updated": updated,
        "skipped": skipped,
        "elapsed_ms": elapsed_ms,
    }


async def run_once_async(
    *,
    db_path: str | Path = DEFAULT_DB,
    model_dir: str | Path = DEFAULT_MODEL_DIR,
    batch_size: int = 32,
    force: bool = False,
) -> dict[str, Any]:
    """Async wrapper for FastAPI background tasks / asyncio event loops."""
    return await asyncio.to_thread(
        run_once,
        db_path=db_path,
        model_dir=model_dir,
        batch_size=batch_size,
        force=force,
    )


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Sirius Biotech 2027 128D INT8 Embedding Worker")
    parser.add_argument("--db", default=DEFAULT_DB, help="Path to SQLite database")
    parser.add_argument("--model-dir", default=str(DEFAULT_MODEL_DIR), help="Directory with model_int8.onnx / tokenizer.json")
    parser.add_argument("--batch-size", type=int, default=32, help="Batch size for inference")
    parser.add_argument("--once", action="store_true", help="Run a single cycle and exit")
    parser.add_argument("--force", action="store_true", help="Re-embed all entities regardless of text_hash")
    parser.add_argument("--interval", type=float, default=5.0, help="Polling interval in seconds for daemon mode")
    args = parser.parse_args(argv)

    if args.once:
        stats = run_once(
            db_path=args.db,
            model_dir=args.model_dir,
            batch_size=args.batch_size,
            force=args.force,
        )
        print(json.dumps(stats, ensure_ascii=False), flush=True)
        return 0

    signal.signal(signal.SIGTERM, _stop)
    signal.signal(signal.SIGINT, _stop)
    while _running:
        try:
            stats = run_once(
                db_path=args.db,
                model_dir=args.model_dir,
                batch_size=args.batch_size,
                force=False,
            )
            if stats["updated"] > 0:
                print(json.dumps(stats, ensure_ascii=False), flush=True)
            try:
                Path("/tmp/embed-worker-heartbeat").write_text(str(time.time()), encoding="ascii")
            except OSError:
                pass
        except Exception:
            # Never log sensitive profile details
            print("Embed worker cycle failed; retrying.", flush=True)
        if _running:
            time.sleep(max(0.5, args.interval))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
