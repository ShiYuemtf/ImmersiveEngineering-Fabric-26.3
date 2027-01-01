"""Check recorded server and client clocks, and compare unobstructed belt pixels (Pillow)."""
from pathlib import Path
from collections import defaultdict
import csv
from PIL import Image

root = Path(__file__).resolve().parents[1]/'build/animation'
for mode, count in [('frames',2227),('detail',522),('belts',110),('angles',696)]:
    shots=defaultdict(list)
    with (root/mode/'trace.csv').open(encoding='utf8') as stream:
        for row in csv.DictReader(stream):
            shots[row['machine']].append(row)
    assert sum(map(len,shots.values()))==count
    for name, rows in shots.items():
        for i,r in enumerate(rows):
            assert int(r['frame'])==i and (root/mode/name/f'{i:04d}.png').is_file()
            for key in ('server_tick','client_tick'):
                assert int(r[key])==int(rows[0][key])+i,(name,i,key)
            if i and mode!='belts':
                delta=(int(r['client_motion'])-int(rows[i-1]['client_motion']))%7200
                assert delta==int(r['running']=='true'),(name,i,delta,r['running'])
        if mode=='belts':
            assert all(r['signal']=='true' for r in rows[47:73])
            assert len({r['offset'] for r in rows[47:73]})==1 and rows[-1]['delivered']=='7'
            def surface(n):
                with Image.open(root/mode/name/f'{n:04d}.png') as frame:
                    return frame.crop((343,230,577,258)).convert('RGB').tobytes()
            assert len({surface(i) for i in range(50,72)})==1,'moving while locked'
            assert len({surface(i) for i in range(79,100)})>1,'still after restart'
        elif mode=='detail' and name in ('excavator','crusher'):
            assert int(rows[45]['client_tick'])=={'excavator':24000,'crusher':48000}[name]
            assert all(r['running']==r['lit']=='true' for r in rows[40:51])
        else:
            assert all(r['running']=='false' for r in rows[43:54])
            assert len({r['progress'] for r in rows[39:55]})==1
            assert all(r['running']=='true' for r in rows[60:])
            if name=='metal_press':
                assert all(r['client_progress']=='28' for r in rows[40:56])
                assert int(rows[86]['items'])>0
            if mode=='frames' and name not in ('windmill','watermill','diesel_generator'):
                assert int(rows[-1]['items']) or int(rows[-1]['mb']),name
    print(mode,len(shots),'shots',count,'frames PASS')
