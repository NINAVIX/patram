#!/usr/bin/env python3
"""Validate upstream listing structure without extra Python dependencies."""
from pathlib import Path
import re
import struct

root = Path(__file__).resolve().parents[1]
listing = root / 'fastlane/metadata/android/en-US'

def require(condition, message):
    if not condition:
        raise SystemExit(message)

for name, limit in [('title.txt', 30), ('short_description.txt', 80), ('full_description.txt', 4000)]:
    value = (listing / name).read_text(encoding='utf-8-sig').strip()
    require(bool(value) and len(value) <= limit, f'{name}: missing or longer than {limit} characters')

version = re.search(r'versionCode\s*=?\s*(\d+)', (root / 'app/build.gradle').read_text()).group(1)
changelog = (listing / 'changelogs' / f'{version}.txt').read_text(encoding='utf-8-sig').strip()
require(bool(changelog) and len(changelog) <= 500, 'Missing or oversized version-code changelog')

images = [listing / 'images/icon.png', *sorted((listing / 'images/phoneScreenshots').glob('*.png'))]
require(len(images) >= 3, 'Provide an icon and at least two phone screenshots')
for path in images:
    data = path.read_bytes()
    require(data[:8] == b'\x89PNG\r\n\x1a\n', f'{path}: not PNG')
    width, height = struct.unpack('>II', data[16:24])
    require(width > 0 and height > 0, f'{path}: invalid dimensions')
    if path.name == 'icon.png':
        require((width, height) == (512, 512), 'Listing icon must be 512x512')

recipe = (root / 'fdroid/metadata/com.patram.pdf.yml').read_text(encoding='utf-8-sig')
gradle = (root / 'app/build.gradle').read_text()
name = re.search(r"""versionName\s*=?\s*['"]([^'"]+)['"]""", gradle).group(1)
for field in [f'versionCode: {version}', f'CurrentVersionCode: {version}', f'versionName: {name}', f'CurrentVersion: {name}', f'commit: v{name}']:
    require(any(line.strip().removeprefix('- ') == field for line in recipe.splitlines()), f'Candidate recipe mismatch: {field}')
require('Binaries:' in recipe and 'AllowedAPKSigningKeys:' in recipe, 'Upstream signing verification configuration missing')
require((root / 'ASSETS.md').is_file(), 'Asset attribution missing')
print('PASS: listing descriptions, current changelog, PNG assets, candidate version and attribution')
