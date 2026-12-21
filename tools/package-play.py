#!/usr/bin/env python3
"""Validate Play metadata and package an existing signed playRelease AAB. Requires Pillow."""
from pathlib import Path
from PIL import Image
import argparse
import hashlib
import shutil
import subprocess
import tempfile
import zipfile

from release import ROOT, check

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--phone-screenshots', type=Path, help='Play-only PNG captures grouped by locale')
custom = parser.parse_args().phone_screenshots
info = check()
metadata = ROOT / 'fastlane/metadata/android'
screenshots = {}
for locale in ('ja-JP', 'en-US'):
    folder = metadata / locale
    icon = folder / 'images/icon.png'
    with Image.open(icon) as im:
        assert im.size == (512, 512) and im.mode == 'RGBA'
    assert icon.stat().st_size <= 1024 * 1024
    with Image.open(folder / 'images/featureGraphic.png') as im:
        assert im.size == (1024, 500) and im.mode == 'RGB'
    source = custom / locale if custom else folder / 'images/phoneScreenshots'
    shots = sorted(source.glob('*.png'))
    assert 4 <= len(shots) <= 8, source
    screenshots[locale] = shots
    for shot in shots:
        with Image.open(shot) as im:
            assert im.format == 'PNG' and im.width * 16 == im.height * 9, shot
            assert im.width >= 1080 and im.height <= 3840 and shot.stat().st_size <= 8 * 1024**2, shot
            im.verify()

aab = ROOT / 'app/build/outputs/bundle/playRelease/app-play-release.aab'
with zipfile.ZipFile(aab) as archive:
    assert any(name.endswith(('.RSA', '.DSA', '.EC')) for name in archive.namelist()), 'AAB is unsigned'
    assert not any(name.endswith('.so') for name in archive.namelist())
# Validate the JAR signature rather than relying on a filename inside the archive.
subprocess.run(['jarsigner', '-verify', str(aab)], check=True)
dist = ROOT / 'dist'
dist.mkdir(exist_ok=True)
name = f"5igna1-v{info['versionName']}-google-play"
# Stage a clean archive even if an earlier run left unrelated files under dist.
with tempfile.TemporaryDirectory(dir=dist) as tmp:
    out = Path(tmp) / name
    out.mkdir()
    shutil.copy2(aab, out / f"5igna1-v{info['versionName']}.aab")
    # Only explicit public documentation/assets are copied. No key or signing properties.
    for doc in ('README.md', 'console-declarations.md', 'asset-provenance.md'):
        shutil.copy2(ROOT / 'store/google-play' / doc, out / doc)
    shutil.copytree(ROOT / 'store/google-play/privacy', out / 'privacy', dirs_exist_ok=True)
    target = out / 'metadata/android'
    shutil.copytree(metadata, target, ignore=shutil.ignore_patterns('phoneScreenshots'))
    for locale, shots in screenshots.items():
        dest = target / locale / 'images/phoneScreenshots'
        dest.mkdir()
        for shot in shots:
            shutil.copyfile(shot, dest / shot.name)
    files = sorted(path for path in out.rglob('*') if path.is_file() and path.name != 'SHA256SUMS.txt')
    assert not any(path.suffix in ('.p12', '.pfx', '.jks', '.keystore', '.properties', '.pem') for path in files)
    (out / 'SHA256SUMS.txt').write_text(''.join(hashlib.sha256(path.read_bytes()).hexdigest() + '  ' + str(path.relative_to(out)) + '\n' for path in files))
    archive = shutil.make_archive(str(dist / out.name), 'zip', out.parent, out.name)
    # Refresh the unpacked copy while preserving any other user files.
    previous = dist / out.name / 'SHA256SUMS.txt'
    recorded = {}
    if previous.is_file():
        for line in previous.read_text().splitlines():
            digest, _, relative = line.partition('  ')
            recorded[dist / out.name / relative] = digest
    for locale, shots in screenshots.items():
        directory = dist / out.name / 'metadata/android' / locale / 'images/phoneScreenshots'
        for old in directory.glob('*.png'):
            if (old.name not in {shot.name for shot in shots} and old in recorded
                    and hashlib.sha256(old.read_bytes()).hexdigest() == recorded[old]):
                old.unlink()
    shutil.copytree(out, dist / out.name, dirs_exist_ok=True)
print('Validated and packaged:', archive)
