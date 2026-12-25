"""Optional local E5 ranking. Only authorized posts enter this module."""

import json
import logging
import os
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime
from functools import lru_cache
from pathlib import Path
from threading import Lock

REVISION = "614241f622f53c4eeff9890bdc4f31cfecc418b3"
log = logging.getLogger(__name__)
worker = ThreadPoolExecutor(1, thread_name_prefix="news")
gate = Lock()


@lru_cache(maxsize=1)
def archive_dates():
    source = Path(__file__).parent / "fixtures/official-2026-content.json"
    if not source.is_file():
        return {}
    return {
        p["id"]: p.get("publishedAt") or p.get("date")
        for p in json.loads(source.read_text(encoding="utf8"))["news"]
    }


def date(post):
    value = post.get("date") or archive_dates().get(post["id"])
    try:
        return datetime.fromisoformat(value).replace(tzinfo=None)
    except (ValueError, TypeError):
        return datetime.min


def document(post):
    fields = []
    for key in ("title", "description", "tags", "category", "categories"):
        value = post.get(key)
        for part in value if isinstance(value, list) else [value]:
            if isinstance(part, str) and part.strip():
                fields.append(part.strip())
    return " ".join(fields)


class Encoder:
    def __init__(self, path):
        import onnxruntime as ort
        from tokenizers import Tokenizer

        opts = ort.SessionOptions()
        opts.intra_op_num_threads = 2
        self.session = ort.InferenceSession(
            str(path / "model.onnx"), opts, providers=["CPUExecutionProvider"]
        )
        self.tokens = Tokenizer.from_file(str(path / "tokenizer.json"))
        self.tokens.no_padding()
        self.tokens.no_truncation()

    def __call__(self, prefix, text):
        import numpy as np

        ids = self.tokens.encode(text, add_special_tokens=False).ids
        head = self.tokens.encode(prefix + ":", add_special_tokens=False).ids
        vectors = []
        for start in range(0, max(1, len(ids)), 448):
            tokens = np.array(
                [[0, *head, *ids[start : start + 480], 2]], dtype=np.int64
            )
            # Single unpadded sequence, all tokens participate in mean pooling.
            hidden = self.session.run(
                None,
                dict(
                    input_ids=tokens,
                    attention_mask=np.ones_like(tokens),
                    token_type_ids=np.zeros_like(tokens),
                ),
            )[0]
            vectors.append(hidden[0].mean(axis=0))
            if start + 480 >= len(ids):
                break
        return np.mean(vectors, axis=0)


@lru_cache(maxsize=1)
def encoder(path, revision):
    return Encoder(Path(path))


@lru_cache(maxsize=1024)
def vector(path, revision, scope, prefix, text):
    import numpy as np

    v = encoder(path, revision)(prefix, text)
    norm = np.linalg.norm(v)
    if v.shape != (384,) or not np.isfinite(norm) or norm <= 0:
        raise ValueError("Invalid news embedding")
    return v / norm


def ordered(posts, scores):
    # Input is chronological. Anchor each band at its highest score.
    remaining = sorted(range(len(posts)), key=scores.__getitem__, reverse=True)
    result = []
    i = 0
    while i < len(remaining):
        j = i + 1
        while (
            j < len(remaining) and scores[remaining[i]] - scores[remaining[j]] <= 0.02
        ):
            j += 1
        result.extend(posts[k] for k in sorted(remaining[i:j]))
        i = j
    return result


def rank(posts, user, topics, path):
    queries = [vector(path, REVISION, user, "query", t) for t in topics]
    scores = []
    for post in posts:
        passage = vector(path, REVISION, None, "passage", document(post))
        scores.append(max(float(q @ passage) for q in queries))
    return ordered(posts, scores)


def feed(posts, user):
    chronological = sorted(sorted(posts, key=lambda p: p["id"]), key=date, reverse=True)
    if (
        len(posts) < 2
        or os.getenv("NEWS_PERSONALIZATION_ENABLED", "").lower() != "true"
    ):
        return chronological
    try:
        config = json.loads(
            Path(os.environ["NEWS_INTERESTS_PATH"]).read_text(encoding="utf8")
        )
        topics = config.get(user, [])
        if not isinstance(topics, list):
            raise ValueError()
        topics = [v.strip() for v in topics if isinstance(v, str) and v.strip()]
        if not topics:
            return chronological
        path = os.environ["NEWS_MODEL_PATH"]
        if not gate.acquire(blocking=False):
            log.debug("News worker busy, serving chronological posts")
            return chronological
        try:
            job = worker.submit(rank, chronological, user, topics, path)
        except Exception:
            gate.release()
            raise
        job.add_done_callback(lambda _: gate.release())
        return job.result(timeout=3)
    except Exception as exc:
        log.warning(
            "News ranking unavailable (%s), using chronological posts",
            type(exc).__name__,
        )
        return chronological
