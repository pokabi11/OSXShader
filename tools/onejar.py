# Original code of this project.
"""onejar.py METAL.jar SHADERS.jar OUT.jar: puts the second jar into the first, where Fabric finds it, so that there is one file to install."""
import json
import sys
import zipfile
from pathlib import Path

metal, shaders, out = map(Path, sys.argv[1:])
inside = f'META-INF/jars/{shaders.name}'
draft = out.with_suffix('.part')
with zipfile.ZipFile(metal) as given, zipfile.ZipFile(draft, 'w', zipfile.ZIP_DEFLATED) as made:
	for entry in given.infolist():
		content = given.read(entry)
		if entry.filename == 'fabric.mod.json':
			content = json.dumps(json.loads(content) | {'jars': [{'file': inside}]}, indent='\t')
		made.writestr(entry, content)
	# (a fixed date: the same input gives the same file, by which the caches of the mod know it)
	made.writestr(zipfile.ZipInfo(inside, (2026, 1, 1, 0, 0, 0)), shaders.read_bytes())
draft.replace(out)
