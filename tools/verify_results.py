"""Gather evidence only after the final release, tests and packaged startup pass."""
from pathlib import Path
from hashlib import sha256
import json
import re
import tomllib
from zipfile import ZipFile
from shutil import copy2
from xml.etree import ElementTree as xml

base = Path(__file__).resolve().parents[1]
build, dist = base/'build', base/'dist'
assert base.drive.upper() == 'E:'
old = build/'previous-release1'
previous = '12.4.3-fabric.26.3'
version, = (line.split('=',1)[1] for line in (base/'gradle.properties').read_text('utf8').splitlines()
            if line.startswith('mod_version='))
mod, = (dist/'mods').glob('ImmersiveEngineering-Fabric-*.jar')
assert mod.name==f'ImmersiveEngineering-Fabric-26.3-{version}.jar'
entries = (dist/'SHA256SUMS.txt').read_text().splitlines()
assert len(entries)==2 and {e.split('  ')[1] for e in entries}=={f'mods/{p.name}' for p in (dist/'mods').glob('*.jar')}
for entry in entries:
    digest, name = entry.split('  ')
    assert sha256((dist/name).read_bytes()).hexdigest() == digest

with ZipFile(mod) as current, ZipFile(old/'dist/mods'/f'ImmersiveEngineering-Fabric-{previous}.jar') as prior:
    assert json.loads(current.read('fabric.mod.json'))['version']==version
    def data_files(jar):
        return {p for p in jar.namelist() if p.startswith(('data/','ie/','assets/'))}
    game_files = data_files(current)
    belts = ['conveyor_'+t for t in ('basic','dropper','redstone','vertical')]
    extra = {f'assets/immersiveengineering/models/block/{b}_off.json' for b in belts}
    updated = {f'assets/immersiveengineering/blockstates/{b}.json' for b in belts}
    updated.update('ie/mesh/'+n+'.json' for n in ('arc_furnace','auto_workbench','cloche'))
    assert game_files==data_files(prior)|extra
    for path in game_files-extra-updated:
        assert current.read(path)==prior.read(path),path
    for b in belts:
        states=json.loads(current.read(f'assets/immersiveengineering/blockstates/{b}.json'))['variants']
        for facing in ('north','east','south','west'):
            for power,suffix in [('true','_off'),('false','')]:
                assert states[f'facing={facing},powered={power}']['model']=='immersiveengineering:block/'+b+suffix
    # MachineMesh transforms one normal per quad. Reject assets that require smooth shading.
    meshes = [p for p in game_files if p.startswith('ie/mesh/') and p.endswith('.json')]
    quads = 0
    for name in meshes:
        for group in json.loads(current.read(name))['groups']:
            vertices = group['vertices']
            assert len(vertices)%32==0,name
            for start in range(0,len(vertices),32):
                normal = vertices[start+5:start+8]
                assert all(vertices[i+5:i+8]==normal for i in range(start+8,start+32,8)),name
                quads += 1

for instance in ('test-save','test-live','test-server','packaged-client','packaged-server'):
    config = build/instance/'config/immersiveengineering-common.toml'
    legacy = old/(instance+'.toml')
    if instance=='packaged-server':
        assert tomllib.loads(config.read_text('utf8'))==tomllib.loads(legacy.read_text('utf8'))
    else:
        assert config.read_bytes()==legacy.read_bytes(),instance

logs = {}
for name in ('writer','reader','restore','previous-restore','seed','soak','reopen','long','build','production','packaged'):
    history = name in ('seed','writer')
    text = ((old if history else build)/(name+'.log')).read_text(encoding='utf8',errors='replace')
    logs[name] = text
    if name not in ('production','packaged'):
        assert 'BUILD SUCCESSFUL' in text, name
    if not history:
        assert not any(t in text.lower() for t in ('forgeconfig','night-config','neoforged')),name
    if name not in ('seed','writer','build'):
        assert re.search(r'immersiveengineering '+re.escape(version)+r'\s*$',text,re.MULTILINE), name
    for line in text.splitlines():
        assert '/FATAL]' not in line, line
        if '/ERROR]' in line:
            if name=='long' and line.endswith('Failed to load properties from file: server.properties'):
                # A fresh, isolated GameTest server creates this file on first launch.
                assert 'java.nio.file.NoSuchFileException: server.properties' in text, line
                continue
            if name.startswith('packaged') and re.search(r"\[Download-\d+/ERROR\]: (Failed to fetch user properties|Failed to fetch Realms feature flags|Couldn't connect to realms)$",line):
                continue
            assert 'Illegal option value 0 for Anisotropic Filtering' in line, line

assert 'IE save CLOSED mode=seed' in logs['seed'] and 'alpha.2' in logs['seed']
assert 'immersiveengineering '+previous+'-beta.1' in logs['writer']
assert 'IE live CLOSED mode=restore' in logs['previous-restore']
prior_work = int((old/'ie-flush.txt').read_text('utf8').splitlines()[1])
resumed = re.search(r'IE live PASS round=1 token=7 work=(\d+).* IF=(\d+)',logs['previous-restore'])
assert resumed and int(resumed[1])>prior_work and int(resumed[1])*40+int(resumed[2])==3999999
for task in ('writer','reader','restore'):
    assert 'IE live CLOSED mode='+task in logs[task],task
assert re.findall(r'IE reload PASS cycle=(\d+) unloaded=8', logs['reader']) == list(map(str,range(9)))
live = re.findall(r'IE live PASS round=(\d+) token=(\d+) work=(\d+) plates=(\d+) press=(\d+) wheat=(\d+) garden=(\d+) steel=(\d+) furnace=(\d+) IF=(\d+)',
                  logs['writer']+logs['reader']+logs['restore'])
assert len(live)==8,live
prev=-1
for n,row in enumerate(live):
    idx,token,work,plates,press,wheat,garden,steel,furnace,energy=map(int,row)
    assert idx==(1 if n==7 else n) and token==max(1,n)
    assert work>prev and work==plates*60+press and work*40+energy==3999999
    assert wheat//2*640+garden==work-1 and steel*1200+furnace==work+1
    if n==6:
        assert 'IE live FLUSH token=7 later=35 work='+str(work) in logs['reader']
    prev=work
assert 'IE save CLOSED mode=10' in logs['soak'] and 'IE save CLOSED mode=config' in logs['reopen']
assert 'IE config PASS stored=3999999 capacity=300000 oldDuration=6000 newDuration=1500' in logs['reopen']
assert 'IE custom TOML PASS unchanged=true' in logs['reopen']
assert 'IE common config PASS settings=23 legacy=true fallback=true unchanged=true' in logs['long']
assert 'restored=26 refund=1 reconnect=OK' in logs['soak']
assert 'new link survived restart' in logs['soak']
rounds = re.findall(r'IE save PASS round=(\d+) tick=(\d+) structures=19 positions=583 silo=41472 tank=511999 remaining=(\d+)',
                    logs['seed']+logs['soak']+logs['reopen'])
assert len(rounds)==12, rounds
last_tick = -1
for n, (idx, tick, remaining) in enumerate(rounds):
    assert int(idx)==n and int(remaining)==38399-n and int(tick)>last_tick
    last_tick = int(tick)
cycles = re.findall(r'IE factory PASS ticks=(\d+) cycle=(\d+) coke=64 oil=32000 wheat=96',logs['long'])
assert cycles == [(str(n*31200),str(n)) for n in range(1,58)]
for marker in ('IE mining PASS checked=38400 depleted=true','IE structure matrix PASS layouts=76 restored=2256',
               'IE stale wire PASS replacement=fluid_pipe water=999',
               'IE jam PASS ticks=12100 partial=3 held=6 horizontal=20','IE drops PASS blocks=242 ores=10 double=60 doors=3',
               'IE shared PASS output=64 first=3 hopper=1 second=60','IE loops PASS wires=5 voltageTiers=3',
               'IE tested recipe book: 509','IE tested machine recipes: 304 ticks=75618 reloads=286 IF=4560240'):
    assert marker in logs['long'], marker
report = build/'test-server/reports/gametests.xml'
suite = xml.parse(report)
cases = suite.findall('.//testcase')
assert not suite.findall('.//failure') and not suite.findall('.//error') and len(cases)>=36
assert f'All {len(cases)} required tests passed' in logs['long']
assert logs['packaged'].count('IE client:')>=2
assert 'IE client: remote excavator shell menu and removal verified' in logs['packaged']
assert 'ie_release_probe 1.0.0' in logs['packaged'] and 'Stopping!' in logs['packaged']
for path in (dist/'mods').glob('*.jar'):
    for target in ('packaged-client','packaged-server'):
        assert path.read_bytes()==(build/target/'mods'/path.name).read_bytes()
assert 'IE Fabric: 243 blocks, 367 items, 304 machine recipes, 19 structures' in logs['production']
assert 'EULA' in logs['production']
copy2(report,dist/'gametests.xml')
copy2(base/'移植说明.md',dist)
screens = sorted((build/'packaged-client/screenshots').glob('*_ie-*.png'),key=lambda p:p.stat().st_mtime)[-12:]
assert len(set(p.name.split('_ie-')[-1] for p in screens))==12
for p in screens:
    copy2(p,dist/'screenshots')
with (dist/'verification.txt').open('w',encoding='utf8') as f:
    print('Current version:',version,'|',len(game_files-extra-updated),'game data and asset entries identical to',previous,
          '|',len(extra|updated),'animation resource changes',file=f)
    print('Mesh check:',len(meshes),'models;',quads,'quads with shared face normals.',file=f)
    print('Previous common TOML: 4 files byte-identical; dedicated server config matches all 23 settings.',file=f)
    print('Current launches: Fabric API + IE; no Forge Config API Port or NightConfig loaded.',file=f)
    for name, text in logs.items():
        print('\n['+name+(' - archived fixture creation' if name in ('writer','seed') else '')+']',file=f)
        for line in text.splitlines():
            if any(key in line for key in ('IE ', 'BUILD SUCCESSFUL','required tests passed','GAME TESTS COMPLETE',
                                           '/ERROR]', 'Stopping!', 'ie_release_probe 1.0.0',
                                           'EULA','- immersiveengineering ','- fabric-api ','Loading Minecraft 26.3')):
                print(line,file=f)
print(version,len(cases),'tests;',len(cycles),'cycles;',len(rounds)-1,'Alpha reopens;',len(live)-1,'Beta reopens incl. snapshot;',len(screens),'screenshots')
