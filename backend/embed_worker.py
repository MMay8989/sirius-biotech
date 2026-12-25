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
    model_version: str = engine.FALLBACK_MODEL_VERSION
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

    def encode_batch_with_versions(
        self,
        texts: Sequence[str],
        *,
        prefixes: Sequence[str] | None = None,
        extra_tags_list: Sequence[Sequence[str]] | None = None,
    ) -> list[tuple[list[float], str]]:
        """Encode batch and return `(vector_f32, actual_model_version)` pairs (P0-10, P2-11)."""
        vecs = self.encode_batch(texts, prefixes=prefixes, extra_tags_list=extra_tags_list)
        return [(v, self.model_version) for v in vecs]


def _format_e5_input(text: str, prefix: str = "") -> str:
    """Apply multilingual-E5 `query: ` / `passage: ` prefix consistently (P2-11)."""
    clean = engine.prepare_text(text, strip_hobbies=True, remove_pii=True) or "biotech"
    low = clean.lower()
    if low.startswith(("query:", "passage:")):
        return clean
    if low.startswith("query "):
        return "query: " + clean[6:].lstrip()
    if low.startswith("passage "):
        return "passage: " + clean[8:].lstrip()
    e5_pfx = "query" if prefix.strip().lower() in ("seek", "query") else "passage"
    return f"{e5_pfx}: {clean}"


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
        with model_path.open("rb") as fh:
            head_bytes = fh.read(65536)
        digest = hashlib.sha256(head_bytes).hexdigest()[:10]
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
            _format_e5_input(t, prefixes[idx] if prefixes and idx < len(prefixes) else "")
            for idx, t in enumerate(texts)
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

    def encode_batch_with_versions(
        self,
        texts: Sequence[str],
        *,
        prefixes: Sequence[str] | None = None,
        extra_tags_list: Sequence[Sequence[str]] | None = None,
    ) -> list[tuple[list[float], str]]:
        """Encode with unified punctuation-free tokenizer; tag 0-hit fallbacks honestly as fallback-v1 (P0-10, P2-11)."""
        out: list[tuple[list[float], str]] = []
        for idx, text in enumerate(texts):
            clean = engine.prepare_text(text, strip_hobbies=True, remove_pii=True)
            tokens = engine.tokenize_m2v_text(clean, self.vocab)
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
            if hits > 0:
                norm = math.sqrt(sum(v * v for v in acc))
                if norm > 1e-12:
                    out.append(([v / norm for v in acc], self.model_version))
                    continue
            pfx = prefixes[idx] if prefixes and idx < len(prefixes) else ""
            tags = extra_tags_list[idx] if extra_tags_list and idx < len(extra_tags_list) else None
            out.append((engine.encode_text_128d(text, prefix=pfx, extra_tags=tags), engine.FALLBACK_MODEL_VERSION))
        return out

    def encode_batch(
        self,
        texts: Sequence[str],
        *,
        prefixes: Sequence[str] | None = None,
        extra_tags_list: Sequence[Sequence[str]] | None = None,
    ) -> list[list[float]]:
        return [
            vec
            for vec, _ in self.encode_batch_with_versions(
                texts, prefixes=prefixes, extra_tags_list=extra_tags_list,
            )
        ]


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


def _person_state_fingerprint(
    person_row: sqlite3.Row | dict[str, Any],
    saved_row: sqlite3.Row | dict[str, Any] | None,
) -> str:
    """Cheap deterministic fingerprint of raw person + interest profile state (P0-08 stale-update guard)."""
    p_tuple = (
        str(person_row["role"] or ""),
        str(person_row["bio"] or ""),
        str(person_row["company"] or ""),
        str(person_row["position"] or ""),
        str(person_row["category"] or ""),
        str(person_row["interests"] or ""),
    )
    if saved_row is None:
        s_tuple: tuple[Any, ...] = ()
    else:
        s_tuple = (
            str(saved_row["persona"] or ""),
            str(saved_row["seeking_intents"] or ""),
            str(saved_row["offering_intents"] or ""),
            str(saved_row["dev_stages"] or ""),
            str(saved_row["modalities"] or ""),
            str(saved_row["therapeutic_areas"] or ""),
            int(bool(saved_row["skip_onboarding"])),
            str(saved_row["scrutable_excludes"] or ""),
            str(saved_row["updated_at"] or ""),
        )
    raw = json.dumps([p_tuple, s_tuple], ensure_ascii=False, separators=(",", ":"))
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()


def _collect_entities(
    c: sqlite3.Connection,
    *,
    person_fingerprints: dict[str, str] | None = None,
) -> list[dict[str, Any]]:
    """Collect Zero-PII canonical texts for people, sessions, partners, and news."""
    items: list[dict[str, Any]] = []

    saved_profiles: dict[str, dict[str, Any]] = {}
    saved_raw_rows: dict[str, sqlite3.Row] = {}
    if _table_exists(c, "user_interest_profiles"):
        for r in c.execute("SELECT * FROM user_interest_profiles"):
            saved_raw_rows[r["person_id"]] = r
            saved_profiles[r["person_id"]] = {
                "persona": r["persona"] or None,
                "seeking_intents": recsys_router._safe_json_list(r["seeking_intents"]),
                "offering_intents": recsys_router._safe_json_list(r["offering_intents"]),
                "dev_stages": recsys_router._safe_json_list(r["dev_stages"]),
                "modalities": recsys_router._safe_json_list(r["modalities"]),
                "therapeutic_areas": recsys_router._safe_json_list(r["therapeutic_areas"]),
                "skip_onboarding": bool(r["skip_onboarding"]),
                "scrutable_excludes": recsys_router._safe_json_list(r["scrutable_excludes"]),
            }

    # 1. People (Zero-PII: NEVER reads recovery_email, phone, messages, or full name into embedding text)
    if _table_exists(c, "people"):
        for r in c.execute(
            "SELECT id, role, bio, company, position, category, interests "
            "FROM people WHERE active=1 AND deleted=0 AND id NOT IN ('admin','admin_viewer')"
        ):
            pdict = dict(r)
            if person_fingerprints is not None:
                person_fingerprints[pdict["id"]] = _person_state_fingerprint(r, saved_raw_rows.get(pdict["id"]))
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

    # 3. Authoritative `partners` table (booths 9-31) + legacy DB partners (P1-21)
    auth_partners = recsys_router._load_partners_for_recsys(c)
    if db_partners:
        seen_ids = {str(p.get("id") or "") for p in auth_partners}
        for dp in db_partners:
            if str(dp.get("id") or "") not in seen_ids:
                auth_partners.append(dp)
    for partner in engine.get_all_partners(auth_partners):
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
    embedder: BaseEmbedder | None = None,
) -> dict[str, Any]:
    """Run one full incremental embedding & INT8 quantization pass into SQLite.

    P0-08 invariant: NEVER hold a SQLite connection or write-lock during model inference!
      1) Short read transaction -> collect entities & existing hashes -> CLOSE connection.
      2) Per-batch pure in-memory inference (ZERO open SQLite connections).
      3) Short per-batch BEGIN IMMEDIATE write transaction verifying `people` rows are
         still `active=1 AND deleted=0`, then immediate COMMIT & CLOSE.
    """
    t0 = time.monotonic()
    active_embedder = embedder if embedder is not None else load_embedder(model_dir)
    updated = 0
    skipped = 0

    # Phase 1: Short read-only snapshot (+ idempotent table init if missing), then CLOSE conn!
    person_fingerprints: dict[str, str] = {}
    with _connect(db_path) as c:
        recsys_router._ensure_tables(c)
        entities = _collect_entities(c, person_fingerprints=person_fingerprints)
        existing_hashes: dict[tuple[str, str], tuple[str, str]] = {
            (r["entity_type"], r["entity_id"]): (r["model_version"], r["text_hash"])
            for r in c.execute("SELECT entity_type, entity_id, model_version, text_hash FROM entity_vectors")
        }

    dirty: list[dict[str, Any]] = []
    for item in entities:
        thash = hashlib.sha256(item["text"].encode("utf-8")).hexdigest()
        key = (item["entity_type"], item["entity_id"])
        prev = existing_hashes.get(key)
        if not force and prev == (active_embedder.model_version, thash):
            skipped += 1
            continue
        item["text_hash"] = thash
        dirty.append(item)

    step = max(1, int(batch_size))
    for start in range(0, len(dirty), step):
        chunk = dirty[start:start + step]
        # Phase 2: Pure in-memory inference — ZERO SQLite connections open!
        vec_pairs = active_embedder.encode_batch_with_versions(
            [x["text"] for x in chunk],
            prefixes=[x["prefix"] for x in chunk],
            extra_tags_list=[x["extra_tags"] for x in chunk],
        )
        now_iso = datetime.now(timezone.utc).isoformat()
        prepared_rows: list[tuple[str, str, str, int, float, bytes, str, str]] = []
        person_ids_in_chunk: set[str] = set()
        for item, (vf, row_mv) in zip(chunk, vec_pairs):
            vec_bytes, scale = engine.quantize_int8(vf)
            etype = item["entity_type"]
            eid = item["entity_id"]
            if etype in ("person_seek", "person_offer"):
                person_ids_in_chunk.add(eid)
            prepared_rows.append((
                etype,
                eid,
                row_mv,
                engine.VECTOR_DIM,
                scale,
                vec_bytes,
                item["text_hash"],
                now_iso,
            ))

        # Phase 3: Short write transaction per batch with active=1 AND deleted=0 + stale-update guard & immediate commit
        with _connect(db_path) as c:
            c.execute("BEGIN IMMEDIATE")
            rows_to_upsert = prepared_rows
            if person_ids_in_chunk and _table_exists(c, "people"):
                ordered_pids = sorted(person_ids_in_chunk)
                marks = ",".join("?" for _ in ordered_pids)
                live_people = {
                    r["id"]: r
                    for r in c.execute(
                        f"SELECT id, role, bio, company, position, category, interests "
                        f"FROM people WHERE active=1 AND deleted=0 AND id IN ({marks})",
                        ordered_pids,
                    ).fetchall()
                }
                live_saved: dict[str, sqlite3.Row] = {}
                if live_people and _table_exists(c, "user_interest_profiles"):
                    lmarks = ",".join("?" for _ in live_people)
                    live_saved = {
                        r["person_id"]: r
                        for r in c.execute(
                            f"SELECT * FROM user_interest_profiles WHERE person_id IN ({lmarks})",
                            sorted(live_people),
                        ).fetchall()
                    }
                alive_ids = set(live_people.keys())
                dead_ids = person_ids_in_chunk - alive_ids
                if dead_ids:
                    dmarks = ",".join("?" for _ in dead_ids)
                    c.execute(
                        f"DELETE FROM entity_vectors WHERE entity_type IN ('person_seek','person_offer') AND entity_id IN ({dmarks})",
                        sorted(dead_ids),
                    )
                fresh_alive_ids = {
                    pid
                    for pid, prow in live_people.items()
                    if _person_state_fingerprint(prow, live_saved.get(pid)) == person_fingerprints.get(pid)
                }
                rows_to_upsert = [
                    row for row in prepared_rows
                    if row[0] not in ("person_seek", "person_offer") or row[1] in fresh_alive_ids
                ]
            if rows_to_upsert:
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
        "backend": active_embedder.backend_name,
        "model_version": active_embedder.model_version,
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
    embedder: BaseEmbedder | None = None,
) -> dict[str, Any]:
    """Async wrapper for FastAPI background tasks / asyncio event loops."""
    return await asyncio.to_thread(
        run_once,
        db_path=db_path,
        model_dir=model_dir,
        batch_size=batch_size,
        force=force,
        embedder=embedder,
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
    # P1-19: Load ONNX/M2V embedder ONCE before entering daemon loop (avoid reloading 118MB every cycle).
    daemon_embedder = load_embedder(args.model_dir)
    while _running:
        try:
            stats = run_once(
                db_path=args.db,
                model_dir=args.model_dir,
                batch_size=args.batch_size,
                force=False,
                embedder=daemon_embedder,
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
