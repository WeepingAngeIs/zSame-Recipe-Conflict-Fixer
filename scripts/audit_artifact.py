"""Hosted-only final archive inspection; never packages test code in the mod."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import zipfile

jar = Path('build/libs/same-recipe-conflict-fixer-1.21.1-neoforge-0.1.0-beta.1.jar')
assert jar.is_file(), jar
with zipfile.ZipFile(jar) as archive:
    assert archive.testzip() is None
    names = archive.namelist()
    assert len(names) == len(set(names)), 'Duplicate archive entries'
    assert 'META-INF/neoforge.mods.toml' in names
    assert 'samerecipe.mixins.json' in names
    assert any(n.endswith('SameRecipe.class') for n in names)
    assert not any('gametest' in n.lower() or 'clienttest' in n.lower() or 'samerecipe_test' in n for n in names)
    assert not any(n.endswith('.jar') for n in names), 'Unexpected bundled dependency'
    assert not any(n.startswith(('net/minecraft/', 'net/neoforged/', 'com/illusivesoulworks/')) for n in names)
    for name in names:
        if name.endswith('.json'):
            json.loads(archive.read(name))
    metadata = archive.read('META-INF/neoforge.mods.toml').decode()
    assert '21.1.249' in metadata and '[1.21.1]' in metadata
    mixins = json.loads(archive.read('samerecipe.mixins.json'))
    assert mixins.get('required') is True

dest = Path('dist')
dest.mkdir(exist_ok=True)
shutil.copy2(jar, dest / jar.name)
sha = hashlib.sha256(jar.read_bytes()).hexdigest()
(dest / (jar.name + '.sha256')).write_text(sha + '  ' + jar.name + '\n')
provenance = {
    'file': jar.name,
    'sha256': sha,
    'bytes': jar.stat().st_size,
    'commit': os.environ.get('GITHUB_SHA'),
    'run': os.environ.get('GITHUB_RUN_ID'),
    'runUrl': f"https://github.com/{os.environ.get('GITHUB_REPOSITORY')}/actions/runs/{os.environ.get('GITHUB_RUN_ID')}",
    'minecraft': '1.21.1',
    'neoforge': '21.1.249',
    'java': 21,
    'archiveEntries': len(names),
    'bundledDependencies': [],
    'testFixturesBundled': False,
}
(dest / 'PROVENANCE.json').write_text(json.dumps(provenance, indent=2) + '\n')
for doc in ('README.md', 'docs/VERIFICATION.md', 'docs/COMPATIBILITY.md'):
    if Path(doc).exists():
        shutil.copy2(doc, dest / Path(doc).name)
print(json.dumps(provenance, indent=2))
