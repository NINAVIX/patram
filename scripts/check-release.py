"""Verify Patram release metadata and optional signed assets without signing secrets."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess

PIN = '452c590d6b83531d1ca3f29bf7b267192642092c888ea2e82d27ea99f6f36a57'
PACKAGE = 'com.patram.pdf'


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def read(path):
    return Path(path).read_text(encoding='utf-8-sig')


def field(pattern, text):
    match = re.search(pattern, text, re.M)
    require(match, 'Missing release field ' + pattern)
    return match.group(1)


def verify(directory, tag, name, code, tools):
    apk = directory / f'Patram-{tag}-release.apk'
    checksum = directory / f'Patram-{tag}-SHA256.txt'
    require(apk.is_file() and checksum.is_file(), 'APK or checksum missing')
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    require(read(checksum).split() == [digest, apk.name], 'APK checksum mismatch')
    windows = os.name == 'nt'
    signer = tools / ('apksigner.bat' if windows else 'apksigner')
    aapt = tools / ('aapt.exe' if windows else 'aapt')
    signature = subprocess.check_output([str(signer), 'verify', '--print-certs', str(apk)], text=True)
    signers = re.findall(r'^Signer #\d+ certificate SHA-256 digest: ([a-fA-F0-9]+)', signature, re.M)
    require(signers == [PIN], 'APK signer does not match Patram')
    info = subprocess.check_output([str(aapt),'dump','badging',str(apk)], encoding='utf-8',errors='replace')
    expected = f"package: name='{PACKAGE}' versionCode='{code}' versionName='{name}'"
    require(info.startswith(expected + ' ') or info.splitlines()[0] == expected, 'APK application ID or version mismatch')
    print('PASS signed APK, version, certificate and SHA-256')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--tag')
    parser.add_argument('--assets', type=Path)
    parser.add_argument('--build-tools', type=Path)
    args = parser.parse_args()
    gradle = read('app/build.gradle')
    name = field(r"^\s*versionName\s*=\s*'([0-9]+\.[0-9]+\.[0-9]+)'", gradle)
    code = field(r'^\s*versionCode\s*=\s*(\d+)',gradle)
    require(field(r"applicationId\s*=\s*'([^']+)'",gradle) == PACKAGE, 'Application ID mismatch')
    tag = 'v' + name
    require(args.tag is None or args.tag == tag, 'Tag does not match Gradle version')
    require(read('RELEASE-NOTES.txt').splitlines()[0] == f'Patram {name} (version code {code})','Release notes mismatch')
    require(read(f'fastlane/metadata/android/en-US/changelogs/{code}.txt').strip(), 'Empty changelog')
    recipe = read('fdroid/metadata/com.patram.pdf.yml')
    require(field(r'^AllowedAPKSigningKeys:\s*-\s*([a-f0-9]+)',recipe) == PIN, 'Unexpected F-Droid signer')
    require(field(r'^CurrentVersion: (\S+)',recipe)==name and
            field(r'^CurrentVersionCode: (\d+)',recipe)==code,'F-Droid version mismatch')
    url = f'https://github.com/NINAVIX/patram/releases/download/{tag}/Patram-{tag}-release.apk'
    require(Path('docs/index.html').is_file(),'Website is missing')
    for page in Path('docs').rglob('index.html'):
        html = read(page)
        links = re.findall(r'href="([^"]*releases/download/[^"]+)"', html)
        if page == Path("docs/privacy/index.html") and not links:
            continue
        require(links and all(link == url for link in links), f'Incorrect APK link in {page}')
        if 'data-version' in html or page == Path('docs/index.html'):
            require(field(r'data-version>([^<]+)', html) == tag, f'Incorrect version in {page}')
            require('/releases/tag/' + tag + '"' in html, f'Missing release link in {page}')
    print('PASS metadata and website links for', tag)
    if args.assets:
        tools = args.build_tools or Path(os.environ['ANDROID_HOME'])/'build-tools'/field(r"buildToolsVersion = '([^']+)'",gradle)
        verify(args.assets,tag,name,code,tools)


if __name__ == '__main__':
    main()
