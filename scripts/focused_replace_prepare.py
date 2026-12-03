"""Prepare only exact approved hosted inputs and existing ordinary conflict/tag recipes."""
import hashlib
import json
import os
from pathlib import Path
import runpy

assert os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('RUNNER_ENVIRONMENT') == 'github-hosted'
root = Path(__file__).resolve().parents[1]
fixture = json.loads((root / 'packaged-verification/input-replacement-fixture.json').read_text())
assert fixture['sourceCommit'] == 'a6253107c507151b25e42be0626caee0692a0695' and len(fixture['files']) == 5
for entry in fixture['files']:
    path = root / entry['path']
    assert path.is_relative_to(root) and '..' not in path.relative_to(root).parts
    data = path.read_bytes()
    assert len(data) == entry['bytes'] and hashlib.sha256(data).hexdigest() == entry['sha256']
    json.loads(data)
runpy.run_path(str(root / 'scripts/focused_prepare.py'), run_name='__main__')
print('INPUT_REPLACEMENT_EXISTING_FIXTURE_VERIFIED: four unchanged ordinary recipes and one unchanged tag; exact candidate/dependencies checked')
