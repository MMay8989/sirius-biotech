"""Run only with a fresh browser_stand directory."""

import sqlite3
import json
import os
import time
import httpx
from browser_admission import base, stand, codes, enter_app, sign_in, sync_playwright
from news_demo import TOPICS, seed, titles

enabled = os.getenv("NEWS_PERSONALIZATION_ENABLED") == "true"
demo = stand / "users.json"
if not demo.exists():
    with httpx.Client(base_url=base) as c:
        csrf = c.post("/admin/login", json={"code": codes["ADMIN_CODE"]}).json()[
            "csrf_token"
        ]
        users = [
            c.post(
                "/admin/api/participants",
                headers={"X-CSRF-Token": csrf},
                json={"name": "Профиль " + x, "role": "attendee"},
            ).json()
            for x in "ABC"
        ]
        (stand / "topics.json").write_text(
            json.dumps({u["profile"]["id"]: t for u, t in zip(users, TOPICS)})
        )
        with sqlite3.connect(stand / "demo.sqlite3") as db:
            seed(db)
        demo.write_text(json.dumps([u["code"] for u in users]))
pins = json.loads(demo.read_text())


def check():
    p.get_by_text("Новости", exact=True).first.click()
    rows = p.locator(".mss-news-text")
    rows.nth(15).wait_for()
    order = [titles.index(s.splitlines()[0]) + 1 for s in rows.all_text_contents()]
    assert sorted(order) == list(range(1, 17))
    return order


with sync_playwright() as pw:
    b = pw.chromium.launch()
    p = b.new_page(viewport={"width": 390, "height": 844})
    p.set_default_timeout(6000)
    p.on("pageerror", lambda e: print("error", e))
    p.on("console", lambda m: print(m.text[:120]) if m.type == "error" else None)
    p.on(
        "response",
        lambda r: print(r.status, r.url.split("?")[0]) if r.status >= 400 else None,
    )
    p.goto(base + "/app/")
    for _ in range(3):
        p.get_by_role("button", name="Продолжить", exact=True).click()
    for i in range(2):
        p.locator(f"input[name=agreement{i}]").check()
    p.get_by_role("button", name="Продолжить", exact=True).click()
    enter_app(p)
    for i, pin in enumerate(pins):
        if i:
            enter_app(p)
        sign_in(p, pin)
        order = check()
        print(i, order, flush=True)
        if enabled and i == 0 and order[0] == 16:
            time.sleep(4)
            p.reload()
            order = check()
            print("warm", order)
        if enabled and i < 2:
            assert order[0] == i + 1
        else:
            assert order == list(range(16, 0, -1))
        p.screenshot(path=str(stand / f"news-{enabled}-{i}.png"))
        p.get_by_text("Читать далее", exact=True).first.click()
        p.reload()
        assert check() == order
        if i == 0:
            p.evaluate("navigator.serviceWorker.ready.then(()=>true)")
            p.context.set_offline(True)
            p.reload()
            assert check() == order
            p.context.set_offline(False)
            p.reload()
            assert check() == order
        p.reload()
        p.get_by_role("button", name="Настройки", exact=True).click()
        p.get_by_text("Выйти", exact=True).click()
    b.close()
