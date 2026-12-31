"""Refresh the newest offline release notes and check the build before signing."""
import argparse
import json
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1]
build = (root / 'app/build.gradle.kts').read_text()
version = re.search(r'versionName = "([^"]+)"', build)[1]
code = int(re.search(r'versionCode = (\d+)', build)[1])
preview = json.loads((root / 'updates/android.json').read_text())['preview']
notes = (root / f'docs/RELEASE_NOTES_{version}.md').read_text().splitlines()
if (notes[0] != f'# 런모니 {version}' or code < preview['versionCode'] or
        (code == preview['versionCode'] and version != preview['version'])):
    raise SystemExit('Check release notes, versionName and versionCode')
path = root / 'app/src/main/java/com/runmoni/app/domain/AppRelease.kt'
text = path.read_text()
header, entries = text.split('val bundledAppHistory = listOf(\n', 1)
first, rest = entries.split('\n    )),', 1)
title = first.splitlines()[0]
if not title.startswith(f'    AppVersionEntry("{version}",'):
    raise SystemExit('Add the new history heading first')
lines = [line[2:] for line in notes if line.startswith('- ')]
if not lines:
    raise SystemExit('Missing notes')
new = title + ''.join('\n        ' + json.dumps(line, ensure_ascii=False).replace('$', '\\$') + ',' for line in lines)
parser = argparse.ArgumentParser()
parser.add_argument('--write', action='store_true')
if parser.parse_args().write:
    path.write_text(header + 'val bundledAppHistory = listOf(\n' + new + '\n    )),' + rest)
elif first != new:
    raise SystemExit('Run python3 scripts/sync-app-history.py --write')
