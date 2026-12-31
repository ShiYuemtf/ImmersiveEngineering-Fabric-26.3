"""Check the release with just Fabric API on the dedicated server up to its EULA prompt."""
import os
from pathlib import Path
import shutil
import subprocess

base = Path(__file__).resolve().parents[1]
assert base.drive.upper() == 'E:'
workspace = base.parents[1]
build = base/'build'
run = build/'packaged-server'
mods = run/'mods'
mods.mkdir(exist_ok=True,parents=True)
if (run/'eula.txt').exists():
    assert 'eula=false' in (run/'eula.txt').read_text().splitlines()
installed = list((base/'dist/mods').glob('*.jar'))
assert len(installed)==2 and any(p.name.startswith('fabric-api-') for p in installed)
assert {p.name for p in mods.glob('*.jar')} <= {p.name for p in installed}
for p in installed:
    shutil.copy2(p,mods)
    assert (mods/p.name).read_bytes()==p.read_bytes()

cp = (build/'cp.txt').read_text('utf8').strip().split(';')
assert not any(t in p.lower() for p in cp for t in ('forgeconfig','night-config','neoforged'))
runtime = [p for p in cp if not any(t in p for t in ('net.fabricmc.fabric-api','minecraft-merged','mixinextras-fabric'))]
runtime.append(str(workspace/'.gradle-home/caches/fabric-loom/26.3/minecraft-extracted_server.jar'))
assert all(Path(p).is_file() and Path(p).drive.upper()=='E:' for p in runtime)
tmp = str(workspace/'.tmp')
env = dict(os.environ, TEMP=tmp, TMP=tmp, TMPDIR=tmp)
args = ['C:/Program Files/Java/latest/jdk-25/bin/java.exe','-Duser.home='+str(workspace/'.ie-home'),
        '-Djava.io.tmpdir='+tmp,'--enable-native-access=ALL-UNNAMED','-Xmx2G','-cp',';'.join(runtime),
        'net.fabricmc.loader.impl.launch.knot.KnotServer','nogui']
with (build/'production.log').open('wb') as log:
    subprocess.run(args,cwd=run,env=env,stdout=log,stderr=subprocess.STDOUT,timeout=90,check=True)
text = (build/'production.log').read_text('utf8',errors='replace')
assert 'IE Fabric: 243 blocks' in text and 'EULA' in text and 'forgeconfig' not in text.lower()
assert (run/'config/immersiveengineering-common.toml').is_file()
print('Dedicated server loaded both release files; stopped at EULA.')
