import os
import json
import time
import pytest
import news
from news_demo import seed, TOPICS
from test_api import client, admin, participant, m


def test_bands():
    assert news.ordered(["new", "old", "best"], [0.71, 0.72, 0.84]) == [
        "best",
        "new",
        "old",
    ]
    assert news.feed([], "a") == []
    assert news.feed([{"id": "x"}], "a") == [{"id": "x"}]
    assert news.document({"tags": [], "description": None}) == ""


@pytest.fixture
def config(tmp_path, monkeypatch):
    path = tmp_path / "interests"
    path.write_text(json.dumps({"a": ["x"], "b": ["y"]}))
    monkeypatch.setenv("NEWS_INTERESTS_PATH", str(path))
    monkeypatch.setenv("NEWS_PERSONALIZATION_ENABLED", "true")
    monkeypatch.setenv("NEWS_MODEL_PATH", os.getenv("NEWS_MODEL_PATH", "missing"))
    news.vector.cache_clear()
    return path


def test_cache(config, monkeypatch):
    np = pytest.importorskip("numpy")
    calls = []

    def embed(prefix, text):
        calls.append((prefix, text))
        return np.eye(1, 384, int("y" in text))[0]

    monkeypatch.setattr(news, "encoder", lambda *_: embed)
    posts = [
        dict(id="1", title="x", date="2020-01-01"),
        dict(id="2", title="y", date="2021-01-01"),
    ]
    assert news.feed(posts, "a") == posts
    assert news.feed(posts, "a") == posts and len(calls) == 3
    assert news.feed(posts, "b") == posts[::-1]
    config.write_text('{"a":["y"]}')
    assert news.feed(posts, "a") == posts[::-1] and len(calls) == 5
    posts[0]["tags"] = ["edited"]
    news.feed(posts, "a")
    assert len(calls) == 6
    monkeypatch.setenv("NEWS_PERSONALIZATION_ENABLED", "false")
    assert news.feed(posts, "a") == posts[::-1] and len(calls) == 6


@pytest.mark.parametrize("failure", ["load", "compute", "nan", "zero", "shape"])
def test_failure(config, monkeypatch, failure):
    np = pytest.importorskip("numpy")

    def load(*_):
        if failure == "load":
            raise OSError()

        def embed(*_):
            if failure == "compute":
                raise RuntimeError()
            return (
                np.full(384, np.nan)
                if failure == "nan"
                else np.zeros(384 if failure == "zero" else 4)
            )

        return embed

    monkeypatch.setattr(news, "encoder", load)
    posts = [dict(id="a"), dict(id="b", date="2020-01-01")]
    assert news.feed(posts, "a") == posts[::-1]


@pytest.mark.skipif(not os.getenv("NEWS_MODEL_PATH"), reason="requires installed E5")
def test_real(client, config):
    headers = admin(client)
    users = [participant(client, headers, x) for x in "ABC"]
    config.write_text(json.dumps({u[0]["id"]: t for u, t in zip(users, TOPICS)}))
    with m.db() as c:
        seed(c)

    def fetch(i):
        start = time.monotonic()
        data = client.get("/api/v1/bootstrap", headers=users[i][1]).json()
        print(i, time.monotonic() - start)
        assert set(data) == {"people", "sessions", "partners", "posts"}
        ids = [int(p["id"][1:]) for p in data["posts"]]
        assert sorted(ids) == list(range(1, 17))
        return ids

    chronological = list(range(16, 0, -1))
    assert fetch(2) == chronological
    a = fetch(0)
    if a == chronological:
        news.worker.submit(lambda: None).result(timeout=60)
        a = fetch(0)
    b = fetch(1)
    print(a, b)
    assert (
        a[0] == 1 and b[0] == 2 and a.index(3) < b.index(3) and b.index(4) < a.index(4)
    )
    assert fetch(0) == a and fetch(2) == chronological


def test_missing_model(config, monkeypatch, tmp_path):
    monkeypatch.setenv("NEWS_MODEL_PATH", str(tmp_path))
    posts = [{"id": "a"}, {"id": "b", "date": "2027-01-02"}]
    assert news.feed(posts, "a") == posts[::-1]


def test_busy(config):
    posts = [{"id": "a"}, {"id": "b", "date": "2027-01-02"}]
    with news.gate:
        assert news.feed(posts, "a") == posts[::-1]
