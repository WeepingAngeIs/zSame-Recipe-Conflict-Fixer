"""Validate the existing ordinary overflow fixture and prepare exact approved hosted inputs."""
import hashlib
import json
import os
from pathlib import Path
import runpy

assert os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('RUNNER_ENVIRONMENT') == 'github-hosted'
root = Path(__file__).resolve().parents[1]
fixture = json.loads((root / 'packaged-verification/compact-overflow-fixture.json').read_text())
assert len(fixture['recipes']) == 18 and fixture['sourceCommit'] == 'a6253107c507151b25e42be0626caee0692a0695'
for entry in fixture['recipes']:
    path = root / entry['path']
    assert path.is_relative_to(root) and '..' not in path.relative_to(root).parts
    data = path.read_bytes()
    assert len(data) == entry['bytes'] and hashlib.sha256(data).hexdigest() == entry['sha256']
    recipe = json.loads(data)
    assert recipe['type'] == 'minecraft:crafting_shapeless'
    assert recipe['ingredients'] == [{'item': 'minecraft:nautilus_shell'}]
    assert recipe['result'] == entry['result']
runpy.run_path(str(root / 'scripts/focused_prepare.py'), run_name='__main__')
print('COMPACT_EXISTING_FIXTURE_VERIFIED: eighteen unchanged ordinary-item recipes; exact candidate and dependency hashes checked')
