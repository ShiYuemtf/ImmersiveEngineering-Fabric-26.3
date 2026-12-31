"""Check that both benchmarks ran on the actual release JARs and publish the measured samples."""
from hashlib import sha256
import json
from pathlib import Path
import re
from shutil import copy2
from statistics import median
from zipfile import ZipFile

base = Path(__file__).resolve().parents[1]
assert base.drive.upper()=='E:'
build = base/'build'
out = base/'dist/performance'
out.mkdir(exist_ok=True)
results = {}
for tag, source in [('before',build/'previous-release2'),('after',base)]:
    run = build/('bench-'+tag)
    mod, = (source/'dist/mods').glob('ImmersiveEngineering-Fabric-*.jar')
    with ZipFile(mod) as jar:
        version = json.loads(jar.read('fabric.mod.json'))['version']
    assert mod.name.endswith('-'+version+'.jar')
    assert mod.read_bytes()==(run/'mods'/mod.name).read_bytes()
    api, = (source/'dist/mods').glob('fabric-api-*.jar')
    assert api.read_bytes()==(run/'mods'/api.name).read_bytes()
    frame = (build/('bench-'+tag+'.log')).read_text('utf8',errors='replace')
    memory = (build/('footprint-'+tag+'.log')).read_text('utf8',errors='replace')
    for log in (frame,memory):
        assert 'Stopping!' in log and 'forgeconfig' not in log.lower()
        assert re.search('immersiveengineering '+re.escape(version)+r'\s*$',log,re.MULTILINE)
        assert 'Loading Minecraft 26.3 with Fabric Loader 0.20.1' in log and 'fabric-api 0.167.0+26.3' in log
    settings = re.search(r'IE bench resolution=(.*)',frame)[1]
    gpu = re.search(r'Using graphics device: (.*)',frame)[1]
    driver = re.search(r'Using graphics backend (.*)',frame)[1]
    environment = settings,gpu,driver,sha256(api.read_bytes()).hexdigest()
    if tag=='before':
        baseline = environment
    else:
        assert environment==baseline
    rows = re.findall(r'IE bench sample angle=(\w+) run=(\d+) frames=(\d+) fps=([\d.]+) p50=([\d.]+) p95=([\d.]+) KiBPerFrame=([\d.]+)',frame)
    heaps = re.findall(r'IE bench heapMiB=(\d+) yaw=([\d.-]+)',frame)
    assert [float(yaw) for _,yaw in heaps]==[180,0]
    pipes = re.findall(r'IE footprint sample run=(\d+) entities=65536 retainedBytes=(\d+) perPipe=(\d+)',memory)
    assert [r[0] for r in pipes]==['1','2','3']
    lines = [mod.name,sha256(mod.read_bytes()).hexdigest(),api.name,environment[-1],gpu,driver]
    for angle in ('front','back'):
        samples = [r for r in rows if r[0]==angle]
        assert [r[1:3] for r in samples]==[('1','180'),('2','180'),('3','180')]
        results[tag,angle]=[median(float(r[i]) for r in samples) for i in range(3,7)]
        images = list((run/'screenshots').glob('*_bench-'+angle+'.png'))
        copy2(max(images,key=lambda p:p.stat().st_mtime),out/(tag+'-'+angle+'.png'))
    results[tag,'pipe']=median(int(r[1]) for r in pipes)/65536
    lines += [line[line.index('IE '):] for line in (frame+'\n'+memory).splitlines()
              if 'IE bench ' in line or 'IE footprint ' in line]
    (out/(tag+'.txt')).write_text('\n'.join(lines)+'\n',encoding='utf8')
    print(tag,version,'front/back [FPS, p50 ms, p95 ms, KiB per frame]',
          results[tag,'front'],results[tag,'back'],'retained bytes per pipe',results[tag,'pipe'])
