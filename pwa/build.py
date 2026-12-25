#!/usr/bin/env python3
"""Build the dependency-free Sirius.Biotech 2027 attendee PWA cleanly."""
from pathlib import Path
import hashlib
import json
import shutil

ROOT = Path(__file__).resolve().parent
REPO_ROOT = ROOT.parent
DIST = ROOT / 'dist'
DIST.mkdir(parents=True, exist_ok=True)

FORBIDDEN_LEGACY_NAMES = {
    'floor1.bin',
    'floor3.bin',
    'nav1.u16',
    'nav1.u16.gz',
    'nav3.u16',
    'nav3.u16.gz',
}

REQUIRED_ASSETS = (
    'index.html',
    'tokens.css',
    'styles.css',
    'session-scenes.css',
    'mss-modules.css',
    'edge-recsys.js',
    'mss-modules.js',
    'app.js',
    'native-scenes.js',
    'session-scenes.js',
    'venue.js',
    'venue-map.js',
    'venue-engine.js',
    'venue-worker.js',
    'sw.js',
    'assets/map/floor2.bin',
    'assets/map/nav2.u16',
    'assets/map/nav2.u16.gz',
    'assets/map/meta.json',
    'assets/map/places.json',
    'assets/map/stairs.json',
    'assets/map/walked.json',
    'assets/map/event-map.json',
    'assets/venue/event-map.json',
)

# 1. Copy src/ and public/ trees cleanly (never copying forbidden legacy floor1/floor3 assets)
for source_root in (ROOT / 'src', ROOT / 'public'):
    if not source_root.exists():
        continue
    for source in sorted(source_root.rglob('*')):
        if not source.is_file():
            continue
        if source.name in FORBIDDEN_LEGACY_NAMES:
            continue
        target = DIST / source.relative_to(source_root)
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, target)

# 2. Remove any stale forbidden legacy floor1/floor3 files from dist
for existing in list(DIST.rglob('*')):
    if existing.is_file() and existing.name in FORBIDDEN_LEGACY_NAMES:
        existing.unlink()

# 3. Copy shared/app.json -> dist/shared.json when present
shared_app_json = REPO_ROOT / 'shared' / 'app.json'
if shared_app_json.is_file():
    shutil.copy2(shared_app_json, DIST / 'shared.json')

# 4. Stamp speaker photos (if present) and build digest comment into dist/sw.js
sw_path = DIST / 'sw.js'
if sw_path.is_file():
    speaker_photos = []
    speaker_fixture = REPO_ROOT / 'backend' / 'fixtures' / 'speaker-photos.json'
    if speaker_fixture.is_file():
        try:
            raw_map = json.loads(speaker_fixture.read_text(encoding='utf-8'))
            if isinstance(raw_map, dict):
                speaker_photos = [v for v in raw_map.values() if isinstance(v, str)]
        except Exception:
            speaker_photos = []

    build_hash = hashlib.sha256()
    for path in sorted(DIST.rglob('*')):
        if path.is_file() and path.name != 'sw.js':
            build_hash.update(path.relative_to(DIST).as_posix().encode('utf-8'))
            build_hash.update(path.read_bytes())

    sw_text = sw_path.read_text(encoding='utf-8')
    sw_text = sw_text.replace('/*__SPEAKER_PHOTOS__*/ []', json.dumps(speaker_photos, ensure_ascii=False))
    sw_text = sw_text.replace('__BUILD__', build_hash.hexdigest()[:16])
    sw_text = sw_text.rstrip() + f'\n// build-digest: {build_hash.hexdigest()[:16]}\n'
    sw_path.write_text(sw_text, encoding='utf-8')

# 5. Verify every required bundle file & sanitized Floor-2 map asset is present in dist
missing = [rel for rel in REQUIRED_ASSETS if not (DIST / rel).is_file()]
if missing:
    raise SystemExit(f'PWA build verification failed — missing required assets: {missing}')

print(f'Built Sirius.Biotech 2027 attendee PWA ({len(REQUIRED_ASSETS)} verified core assets): {DIST}')
