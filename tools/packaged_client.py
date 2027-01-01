"""Run the unchanged release JAR in an isolated Fabric client. Test entrypoint is a separate mod."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import argparse
from zipfile import ZipFile

base = Path(__file__).resolve().parents[1]
assert base.drive.upper() == 'E:'
workspace = base.parents[1]
cache = workspace/'.gradle-home/caches'
loom = cache/'fabric-loom'
build = base/'build'
parser = argparse.ArgumentParser()
parser.add_argument('--benchmark',choices=['before','after'])
parser.add_argument('--footprint',action='store_true')
parser.add_argument('--candidate',type=Path,help='Test a local build in isolation before replacing dist/mods')
parser.add_argument('--animation',nargs='?',const='frames',choices=['frames','detail','belts','angles'],
                    help='Film machinery, overhead views and clock rollovers, or conveyor transport')
parser.add_argument('--farmers-delight', type=Path, help='Optional local Farmer’s Delight JAR for the integration smoke test')
options = parser.parse_args()
bench = options.benchmark
farmers = options.farmers_delight
if options.animation and (bench or farmers):
    parser.error('--animation uses its own test instance')
if farmers and (bench or not farmers.is_file() or farmers.suffix != '.jar'):
    parser.error('--farmers-delight requires a local JAR and cannot be combined with --benchmark')
if options.footprint and not bench:
    parser.error('--footprint requires --benchmark before or after')
mode = 'footprint-' if options.footprint else 'bench-'
if options.candidate and (bench or not options.candidate.resolve().is_relative_to(build/'libs')):
    parser.error('Use a JAR from build/libs for candidate tests')
instance = 'animation' if options.animation else 'bench-'+bench if bench else 'packaged-farmers' if farmers else 'packaged-client'
run = build/(instance+'-candidate' if options.candidate and not options.animation else instance)
mods = run/'mods'
mods.mkdir(parents=True,exist_ok=True)
tmp = workspace/'.tmp'
env = os.environ.copy()
env.update(TEMP=str(tmp), TMP=str(tmp), TMPDIR=str(tmp),
           JAVA_TOOL_OPTIONS=f'-Djava.io.tmpdir={tmp} -Duser.home={workspace/".ie-home"}')
java = Path('C:/Program Files/Java/latest/jdk-25/bin')
source = (build/'previous-release2' if bench=='before' else base)/'dist/mods'
release, = source.glob('ImmersiveEngineering-Fabric-*.jar')
installed = list(source.glob('*.jar'))
assert len(installed)==2 and any(p.name.startswith('fabric-api-') for p in installed)
if options.candidate:
    installed.remove(release)
    release = options.candidate.resolve(strict=True)
    with ZipFile(release) as jar:
        assert set(json.loads(jar.read('fabric.mod.json'))['entrypoints'])=={'main','client'}
    installed.append(release)
if farmers:
    with ZipFile(farmers) as jar:
        assert json.loads(jar.read('fabric.mod.json'))['id']=='farmersdelight'
    installed.append(farmers)
cp = [Path(p) for p in (build/'cp.txt').read_text('utf8').strip().split(';')]
assert not any(t in str(p).lower() for p in cp for t in ('forgeconfig','night-config','neoforged'))
testapi, = [p for p in cp if p.name.startswith('fabric-client-gametest-api-')]
probe = mods/'ie-release-probe.jar'
assert {p.name for p in mods.glob('*.jar')} <= {p.name for p in [*installed,testapi,probe]}
for f in [*installed,testapi]:
    shutil.copy2(f,mods)
    assert (mods/f.name).read_bytes()==f.read_bytes()

# Compile only the smoke probe. There are no development copies of the mod on the runtime classpath.
classes = run/'probe'
classes.mkdir(exist_ok=True)
entry = 'AnimationProbe' if options.animation else 'EntityFootprint' if options.footprint else 'FactoryBenchmark' if bench else 'ClientSmoke'
src, = (base/'src'/('animation' if options.animation else 'bench' if bench else 'smoke')/'java').rglob(entry+'.java')
assert all(p.is_file() and p.drive.upper()=='E:' for p in cp)
classpath = ';'.join(p.as_posix() for p in [release,*cp])
params = run/'compile.args'
params.write_text(f'-encoding UTF-8 -proc:none -classpath "{classpath}" -d "{classes.as_posix()}" "{src.as_posix()}"',encoding='utf8')
subprocess.run([java/'javac.exe','@'+str(params)],env=env,cwd=run,check=True)
with ZipFile(probe,'w') as z:
    z.writestr('fabric.mod.json',json.dumps({'schemaVersion':1,'id':'ie_release_probe','version':'1.0.0',
        'environment':'client','entrypoints':{'fabric-client-gametest':['blusunrize.immersiveengineering.fabric.'+entry]}}))
    for f in classes.rglob(entry+'*.class'):
        z.write(f,f.relative_to(classes).as_posix())

runtime = [p for p in cp if not any(exclude in str(p) for exclude in
           ('net.fabricmc.fabric-api','minecraft-merged','mixinextras-fabric'))]
runtime.append(loom/'26.3/minecraft-client.jar')
info = json.loads((loom/'26.3/mojang_minecraft_info.json').read_text(encoding='utf8'))
for lib in info['libraries']:
    if lib['name'].endswith(':natives-windows'):
        group,name,version,_ = lib['name'].split(':')
        native, = (cache/'modules-2/files-2.1'/group/name/version).glob('*/*-natives-windows.jar')
        runtime.append(native)
assert all(p.is_file() and p.drive.upper()=='E:' for p in runtime)
natives=run/'natives'
for name in ('java','jna','lwjgl','netty'):
    (natives/name).mkdir(parents=True,exist_ok=True)
args = ['-Xmx3G','-XX:StackShadowPages=32','--enable-native-access=ALL-UNNAMED',
        '--add-exports','java.base/jdk.internal.misc=ALL-UNNAMED',
        '-Djava.library.path='+str(natives/'java'),'-Djna.tmpdir='+str(natives/'jna'),
        '-Dorg.lwjgl.system.SharedLibraryExtractPath='+str(natives/'lwjgl'),
        '-Dio.netty.native.workdir='+str(natives/'netty'),
        '-Dfabric.client.gametest','-Dfabric.client.gametest.modid=ie_release_probe',
        '-Dfabric.client.gametest.testModResourcesPath='+str(base/'src/smoke/resources'),
        '-cp',';'.join(map(str,runtime)),'net.fabricmc.loader.impl.launch.knot.KnotClient',
        '--gameDir',str(run),'--assetsDir',str(loom/'assets'),'--assetIndex','26.3-34',
        '--version','26.3','--username','FabricMC','--accessToken','FabricMC']
screens = run/'screenshots'
before = {p:p.stat().st_mtime_ns for p in screens.glob('*_ie-*.png')}
if farmers:
    args.insert(0,'-Die.testFarmersDelight=true')
if options.animation:
    args.insert(0,'-Die.animation='+options.animation)
    log_path = build/('animation.log' if options.animation=='frames' else 'animation-'+options.animation+'.log')
else:
    log_path = build/(mode+bench+'.log' if bench else 'packaged-farmers.log' if farmers else 'packaged.log')
with log_path.open('wb') as log:
    subprocess.run([java/'java.exe',*args],cwd=run,env=env,stdout=log,stderr=subprocess.STDOUT,timeout=480 if options.animation else 220,check=True)
text = log_path.read_text(encoding='utf8',errors='replace')
assert 'Stopping!' in text
assert 'forgeconfig' not in text.lower()
if farmers:
    assert 'IE client: 16 Farmer' in text
if options.animation:
    assert 'IE animation PASS' in text
    print('\n'.join(line for line in text.splitlines() if 'IE animation' in line))
elif options.footprint:
    assert text.count('IE footprint sample')==3
    print('\n'.join(line for line in text.splitlines() if 'IE footprint' in line))
elif bench:
    assert text.count('IE bench sample')==6
    print('\n'.join(line for line in text.splitlines() if 'IE bench' in line))
else:
    assert text.count('IE client:')>=2
    assert sum(p.stat().st_mtime_ns != before.get(p) for p in screens.glob('*_ie-*.png'))>=12
print('Packaged client verified:',release.name)
