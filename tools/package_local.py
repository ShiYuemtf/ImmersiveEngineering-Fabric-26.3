"""Verify the non-test JAR and collect the two local runtime files on E:."""
from hashlib import sha256
import json
from pathlib import Path
from shutil import copy2
from zipfile import ZipFile

root = Path(__file__).resolve().parents[1]
if root.drive.upper() != 'E:':
    raise RuntimeError('Use the E: workspace')
props = dict(line.split('=',1) for line in (root/'gradle.properties').read_text('utf8').splitlines()
             if line.startswith(('minecraft_version=', 'mod_version=')))
mod = root/'build/libs'/f"ImmersiveEngineering-Fabric-{props['minecraft_version']}-{props['mod_version']}.jar"
fabric, = (root.parents[1]/'.gradle-home/caches/modules-2/files-2.1/net.fabricmc.fabric-api/fabric-api/0.167.0+26.3').glob('*/*.jar')
if sha256(fabric.read_bytes()).hexdigest() != 'ec6c9dbd884d68ae071fdc96cbdd91f2a5256bf3085a3b457e475827b31cad19':
    raise ValueError(f'Unexpected Fabric API: {fabric}')
with ZipFile(mod) as jar:
    assert jar.testzip() is None
    meta = json.loads(jar.read('fabric.mod.json'))
    assert meta['version']==props['mod_version']
    assert meta['depends']['minecraft']=='26.3'
    assert set(meta['entrypoints'])=={'main','client'}
    assert set(meta['depends']) == {'fabric-api','fabricloader','java','minecraft'}
    assert not meta.get('jars') and not any(n.endswith('.jar') for n in jar.namelist())
    for name in jar.namelist():
        if name.endswith('.class'):
            bytecode = jar.read(name).lower()
            assert not any(key in bytecode for key in (b'forgeconfigapiport', b'net/neoforged/', b'nightconfig')), name
    for entries in meta['entrypoints'].values():
        for entry in entries:
            assert entry.replace('.','/')+'.class' in jar.NameToInfo
    assert not any(test in n for n in jar.namelist() for test in ('EngineeringTests','ClientSmoke','SaveCycles','LiveCycles','FactoryBenchmark','EntityFootprint','AnimationProbe'))
    assert 'META-INF/immersiveengineering/LICENSE' in jar.NameToInfo
    registry = json.loads(jar.read('ie/registry.json'))
    for block in [*registry['blocks'],'multiblock_part']:
        assert f'assets/immersiveengineering/blockstates/{block}.json' in jar.NameToInfo
    for item in registry['items']:
        assert f'assets/immersiveengineering/items/{item}.json' in jar.NameToInfo
    for machine in [*registry['machines'],'windmill','watermill','cloche']:
        mesh = json.loads(jar.read(f'ie/mesh/{machine}.json'))
        for g in mesh['groups']:
            file = g['texture'].replace(':','/textures/')
            assert 'assets/'+file+'.png' in jar.NameToInfo, file
    assert 'assets/immersiveengineering/textures/block/conveyor/off.png' in jar.NameToInfo
    counts = {prefix:sum(n.startswith(prefix) and n.endswith('.json') for n in jar.namelist())
              for prefix in ['data/immersiveengineering/recipe/','data/immersiveengineering/advancement/recipes/',
                             'assets/immersiveengineering/blockstates/','assets/immersiveengineering/items/']}
    for entry in ['ie/processes.json','ie/structures.json']:
        counts[entry]=len(json.loads(jar.read(entry)))
    print(meta['version'],counts)
dest = root/'dist/mods'
dest.mkdir(exist_ok=True,parents=True)
for path in dest.glob('*.jar'):
    if path.name not in {mod.name, fabric.name}:
        raise RuntimeError(f'Move the unexpected mod out of the release folder first: {path.name}')
lines = []
for path in [mod, fabric]:
    installed = copy2(path,dest)
    lines.append(sha256(Path(installed).read_bytes()).hexdigest()+'  mods/'+path.name)
(dest.parent/'SHA256SUMS.txt').write_text('\n'.join(lines)+'\n',encoding='utf8')
print('\n'.join(lines))
