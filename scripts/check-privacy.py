"""Check the release manifest and document-sharing boundaries using the standard library."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

main = Path(__file__).resolve().parents[1] / 'app/src/main'
android = '{http://schemas.android.com/apk/res/android}'
manifest = ET.parse(sys.argv[1] if len(sys.argv) > 1 else main / 'AndroidManifest.xml')

def require(condition, message):
    if not condition:
        raise SystemExit(message)

app = manifest.find('application')
for key in ['allowBackup', 'fullBackupContent', 'usesCleartextTraffic']:
    require(app.get(android + key) == 'false', 'Unexpected value for ' + key)
require(app.get(android + 'dataExtractionRules') == '@xml/data_extraction_rules', 'Missing backup rules')
permissions = {el.get(android + 'name') for el in manifest.getroot() if el.tag.startswith('uses-permission')}
require(permissions <= {'android.permission.INTERNET', 'com.patram.pdf.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'}, 'Review new permissions')
for provider in app.findall('provider'):
    require(provider.get(android + 'exported') == 'false', 'Exported provider')
paths = ET.parse(main / 'res/xml/file_paths.xml').getroot()
# Only completed reader documents and temporary export previews can receive URI grants.
expected = {
    ('files-path', 'reader_documents', 'reader/'),
    ('cache-path', 'reader', 'reader/'),
    ('cache-path', 'exports', 'exports/'),
}
require(len(paths) == len(expected) and
        {(node.tag, node.get('name'), node.get('path')) for node in paths} == expected,
        'Unexpected shared directories')
providers = [p for p in app.findall('provider') if p.get(android + 'name') == 'androidx.core.content.FileProvider']
require(len(providers) == 1 and providers[0].get(android + 'grantUriPermissions') == 'true'
        and any(m.get(android + 'name') == 'android.support.FILE_PROVIDER_PATHS'
                and m.get(android + 'resource') == '@xml/file_paths' for m in providers[0].findall('meta-data')),
        'Check FileProvider grants and paths')
rules = ET.parse(main / 'res/xml/data_extraction_rules.xml')
for section in ['cloud-backup', 'device-transfer']:
    excluded = {node.get('domain') for node in rules.findall(section + '/exclude') if node.get('path') == '.'}
    require({'root','file','database','sharedpref','external','device_root','device_file','device_database','device_sharedpref'} <= excluded, 'Missing exclusions for ' + section)
require((main / 'assets/privacy.txt').stat().st_size > 0, 'Missing privacy notice')
print('PASS: privacy manifest, backup exclusions, sharing paths and offline notice')
