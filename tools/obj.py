"""Convert the rectangular faces of IE's axis-aligned OBJ devices to vanilla model elements."""
from pathlib import Path
from math import hypot


def mesh(path, textures, offset=None, split=False):
    """Flatten textured OBJ quads into vertex buffers for the Fabric block entity renderer."""
    positions, uv, groups = [], [], {}
    mappings = {}
    part = ''
    lines = path.read_text(encoding='utf8').splitlines()
    # Some faces in the sawmill refer to UV coordinates in later OBJ groups.
    for line in sorted(lines, key=lambda s: not s.startswith(('v ', 'vt '))):
        if not line.strip():
            continue
        op, *args = line.split()
        if op == 'mtllib':
            for entry in (path.parent / args[0]).read_text(encoding='utf8').splitlines():
                if entry.startswith('newmtl '):
                    name = entry.split()[1]
                if entry.startswith('map_Kd '):
                    ref = entry.split()[1]
                    mappings[name] = textures[ref[1:]] if ref.startswith('#') else ref
        elif op == 'o' and split:
            part = args[0]
        elif op == 'usemtl':
            texture = mappings[args[0]]
        elif op == 'v':
            positions.append(tuple(round(float(x), 4) for x in args[:3]))
        elif op == 'vt':
            uv.append((round(float(args[0]),6),round(1-float(args[1]),6)))
        elif op == 'f':
            indices = [v.split('/') for v in args]
            points = [positions[int(v[0])-1] for v in indices]
            coords = [uv[int(v[1])-1] for v in indices]
            a, b = [[p-q for p,q in zip(points[i],points[0])] for i in (1,2)]
            normal = [a[i-2]*b[i-1] - a[i-1]*b[i-2] for i in range(3)]
            norm = hypot(*normal)
            if not norm:
                continue
            normal = [round(x/norm,5) for x in normal]
            # The waterwheel has pentagons. Emit fans as degenerate quads for the entity pipeline.
            faces = [(0,1,2,3)] if len(points)==4 else [(0,j,j+1,j+1) for j in range(1,len(points)-1)]
            for face in faces:
                for j in face:
                    groups.setdefault((texture,part),[]).extend((*points[j],*coords[j],*normal))
    if offset is None:
        offset = [-round(min(c)) for c in zip(*positions)]
    return offset, [dict(texture=key, vertices=verts, **({'part':part} if split else {}))
                    for (key,part),verts in groups.items()]


def model(path: Path, texture: str):
    positions, uv, elements = [], [], []
    textures = {'particle': texture, 'default': texture}
    material = 'default'
    # Each direction's (right, down) axes in Minecraft's block model convention.
    axes = {'east': (-3, -2), 'west': (3, -2), 'up': (1, 3),
            'down': (1, -3), 'south': (1, -2), 'north': (-1, -2)}

    def coord(point, axis):
        return point[abs(axis)-1] * (1 if axis > 0 else -1)

    for line in path.read_text(encoding='utf8').splitlines():
        if not line.strip():
            continue
        kind, *args = line.split()
        if kind == 'v':
            positions.append(tuple(round(float(s)*16, 3) for s in args[:3]))
        elif kind == 'vt':
            uv.append((round(float(args[0])*16, 3), round((1-float(args[1]))*16, 3)))
        elif kind == 'usemtl' and path.stem == 'craftingtable':
            material = args[0]
            textures[material] = 'immersiveengineering:block/wooden_device/' + material
        elif kind == 'f' and len(args)==4:
            indices = [s.split('/') for s in args]
            pts = [positions[int(i[0])-1] for i in indices]
            coords = [uv[int(i[1])-1] for i in indices]
            lo, hi = [list(map(fn, zip(*pts))) for fn in (min,max)]
            a,b = [[p-q for p,q in zip(pts[i],pts[0])] for i in (1,2)]
            normal = [a[i-2]*b[i-1] - a[i-1]*b[i-2] for i in range(3)]
            i = max(range(3), key=lambda k: abs(normal[k]))
            if lo[i]!=hi[i] or not normal[i]:
                continue
            face = (('west','east'), ('down','up'), ('north','south'))[i][normal[i]>0]
            x,y = axes[face]
            pairs = sorted(zip(pts,coords),key=lambda v:(coord(v[0],y),coord(v[0],x)))
            tl,tr,bl,br = [entry[1] for entry in pairs]
            result = {'texture':'#'+material, 'uv':[*tl,*br]}
            if tl[0]==tr[0]:
                result.update(rotation=90,uv=[*bl,*tr])
            elements.append({'from':lo, 'to':hi, 'faces':{face:result}})
    if not elements:
        raise ValueError(f'No rectangular geometry in {path}')
    return {'parent':'minecraft:block/block','textures':textures,'elements':elements}
