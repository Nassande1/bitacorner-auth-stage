#!/usr/bin/env python3
"""Prepare Android Firebase resources locally; never print configuration values."""
import json, os, sys, tempfile
from pathlib import Path
from xml.etree import ElementTree as ET

PACKAGE = 'ug.futubiz.bitacorner.fulluiauthtest'

def resources(config):
    project = config.get('project_info', {})
    candidates = [x for x in config.get('client', []) if x.get('client_info', {}).get('android_client_info', {}).get('package_name') == PACKAGE]
    if len(candidates) != 1: raise ValueError('Expected exactly one matching Android app')
    c = candidates[0]
    keys = [x.get('current_key') for x in c.get('api_key', []) if x.get('current_key')]
    web = [x.get('client_id') for x in c.get('oauth_client', []) if x.get('client_type') == 3 and x.get('client_id')]
    vals = {'firebase_api_key': keys[0] if len(keys) == 1 else None,
            'firebase_application_id': c.get('client_info', {}).get('mobilesdk_app_id'),
            'firebase_project_id': project.get('project_id'),
            'google_web_client_id': web[0] if len(web) == 1 else None}
    if any(not isinstance(v, str) or not v.strip() or 'REPLACE_WITH_' in v for v in vals.values()):
        raise ValueError('Missing or ambiguous configuration')
    root = ET.Element('resources')
    for k, v in vals.items():
        e = ET.SubElement(root, 'string', name=k, translatable='false'); e.text = v
    return ET.tostring(root, encoding='utf-8', xml_declaration=True)

def main():
    if len(sys.argv) != 4: raise ValueError('Expected config, resource and Gradle paths')
    config = json.loads(Path(sys.argv[1]).read_text(encoding='utf-8'))
    data = resources(config)
    target, gradle = Path(sys.argv[2]), Path(sys.argv[3])
    old = target.read_text(encoding='utf-8')
    if 'REPLACE_WITH_' not in old: raise ValueError('Expected checked-in placeholders')
    g = gradle.read_text(encoding='utf-8')
    old_id = "applicationId 'ug.futubiz.bitacorner'"
    new_id = "applicationId 'ug.futubiz.bitacorner.fulluiauthtest'"
    if g.count(old_id) != 1: raise ValueError('Unexpected applicationId')
    target.write_bytes(data)
    os.chmod(target, 0o600)
    gradle.write_text(g.replace(old_id, new_id), encoding='utf-8')
    print('Prepared isolated test identity and validated configuration.')

if __name__ == '__main__':
    try: main()
    except Exception as e:
        print('Configuration preparation failed:', type(e).__name__, str(e), file=sys.stderr); sys.exit(1)
