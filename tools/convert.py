"""Build the 26.3 resource and data packs from the checked-out IE data generators' output."""
import json
import re
import shutil
import sys
import gzip
import struct
import obj
from collections import defaultdict
from pathlib import Path
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
OUT = Path(sys.argv[1]).resolve()
assert OUT == (ROOT / 'build/converted').resolve()
if OUT.exists():
    shutil.rmtree(OUT)
MOD = 'immersiveengineering'
IE = MOD + ':'
GEN = ROOT.parent / 'src/generated/resources'
MAIN = ROOT.parent / 'src/main/resources'
ASSETS = GEN / 'assets' / MOD
ART = MAIN / 'assets' / MOD
DATA = GEN / 'data' / MOD
A = 'assets/' + MOD + '/'
D = 'data/' + MOD + '/'
vanilla = ZipFile(ROOT.parents[1] / '.gradle-home/caches/fabric-loom/26.3/minecraft-client.jar')


def load(path):
    return json.loads(path.read_text(encoding='utf-8-sig'))


def write(path, value):
    dest = OUT / (path + '.json')
    dest.parent.mkdir(exist_ok=True, parents=True)
    dest.write_text(json.dumps(value, ensure_ascii=False, separators=(',', ':')), encoding='utf8')


def template(file, **replace):
    text = vanilla.read('data/minecraft/' + file + '.json').decode()
    for key, value in replace.items():
        text = text.replace('minecraft:' + key + '"', IE + value + '"')
    return json.loads(text)


def names(path):
    return {f.stem for f in path.glob('*.json')}


all_blocks = names(ASSETS / 'blockstates')
all_items = names(ASSETS / 'models/item')
blocks = {}
machines = set('advanced_blast_furnace auto_workbench assembler silo tank excavator '
               'coke_oven blast_furnace alloy_smelter crusher metal_press arc_furnace sawmill '
               'squeezer fermenter refinery diesel_generator mixer bottling_machine'.split())
devices = set('cloche dynamo thermoelectric_generator capacitor_lv capacitor_mv capacitor_hv capacitor_creative '
              'connector_lv connector_mv connector_hv connector_lv_relay connector_mv_relay connector_hv_relay '
              'electric_lantern crate reinforced_crate windmill watermill wooden_barrel fluid_pipe fluid_pump workbench'.split())
belts = set('conveyor_basic conveyor_dropper conveyor_vertical conveyor_redstone'.split())
for b in sorted(all_blocks):
    kind = None
    if b in devices or b in machines:
        kind = 'machine'
    elif b in belts:
        kind = 'belt'
    elif b == 'hemp':
        kind = 'crop'
    elif b.startswith(('slab_', 'stairs_', 'wall_')):
        kind = b.split('_')[0]
    elif b.startswith(('coil_',)) or b.endswith('_pillar'):
        kind = 'pillar'
    elif b.endswith('_fence_gate'):
        kind = 'gate'
    elif b.endswith('_fence'):
        kind = 'fence'
    elif '_door' in b or '_trapdoor' in b:
        kind = 'trapdoor' if 'trapdoor' in b else 'door'
    elif b.startswith(('ore_', 'deepslate_ore_', 'storage_', 'raw_block_', 'sheetmetal_', 'treated_wood_',
                       'concrete', 'hempcrete', 'steel_scaffolding_', 'alu_scaffolding_')) and 'sign' not in b:
        if b not in ('concrete_fluid_block', 'concrete_sprayed', 'concrete_three_quarter',
                     'concrete_sheet', 'concrete_quarter'):
            kind = 'cube'
    elif b in ('cokebrick blastbrick blastbrick_reinforced alloybrick coke clinker_brick slag_brick '
               'slag_glass insulating_glass slag_gravel grit_sand duroplast fiberboard basic_engineering '
               'light_engineering heavy_engineering rs_engineering resonanz_engineering radiator cushion '
               'craftingtable generator treated_scaffold').split():
        kind = 'cube'
    if kind:
        blocks[b] = kind

items = {n for n in all_items - all_blocks if not n.endswith('_trim') and
         (n.startswith(('armor_', 'ingot_', 'raw_', 'nugget_', 'plate_', 'dust_', 'stick_', 'wire_', 'component_',
                        'mold_', 'wirecoil_copper', 'wirecoil_electrum')) or n in
          ('hammer screwdriver manual wirecutter voltmeter wirecoil_steel axe_steel sword_steel hoe_steel '
           'shovel_steel pickaxe_steel windmill_blade windmill_sail waterwheel_segment slag seed hemp_fiber '
           'hemp_fabric ersatz_leather coal_coke circuit_board electron_tube light_bulb wooden_grip empty_casing '
           'empty_shell creosote_bucket ethanol_bucket biodiesel_bucket plantoil_bucket fertilizer').split())}
items |= blocks.keys() - {'hemp'}
items.update(['survey_tools','blueprint','redstone_acid_bucket', 'acetaldehyde_bucket','phenolic_resin_bucket','concrete_bucket',
              'recovered_fluid','silo_stock'])
write('ie/registry', {'blocks': blocks, 'items': sorted(items), 'machines': sorted(machines)})


def structure(path):
    """Read the pre-flattening NBT palettes in the 1.21.1 multiblock templates."""
    with gzip.open(path) as f:
        def read(t):
            if t in range(1, 7):
                fmt = '>' + 'bhiqfd'[t-1]
                return struct.unpack(fmt, f.read(struct.calcsize(fmt)))[0]
            if t == 8:
                return f.read(read(2)).decode()
            if t == 9:
                element = read(1)
                return [read(element) for _ in range(read(3))]
            if t == 10:
                obj = {}
                while k := read(1):
                    name = read(8)
                    obj[name] = read(k)
                return obj
            if t in (7, 11, 12):
                return [read({7: 1, 11: 3, 12: 4}[t]) for _ in range(read(3))]
            raise ValueError(f'Unexpected tag {t} in {path}')
        assert read(1) == 10 and read(8) == ''
        nbt = read(10)
        parts = []
        for part in nbt['blocks']:
            name = nbt['palette'][part['state']]['Name']
            assert not name.startswith(IE) or name[len(IE):] in blocks, name
            x, y, z = part['pos']
            parts.append(dict(x=x, y=y, z=z, name=name))
        return parts


templates = []
for machine in sorted(machines, key=lambda s: (s=='tank',s)):
    filename = {'arc_furnace':'arcfurnace','advanced_blast_furnace':'improved_blast_furnace',
                'tank':'sheetmetal_tank','excavator':'excavator_full'}.get(machine,machine)
    template_file = next((MAIN / 'data' / MOD / 'structure').rglob(filename + '.nbt'))
    templates.append(dict(machine=machine, parts=structure(template_file)))
write('ie/structures', templates)

def molten_box(motion, texture, radius):
    # Unit height, scaled in the renderer as the stream extends and the crucible fills.
    x, X, z, Z = .5-radius, .5+radius, 2.5-radius, 2.5+radius
    corners = [(x,0,z),(X,0,z),(X,0,Z),(x,0,Z),(x,1,z),(X,1,z),(X,1,Z),(x,1,Z)]
    vertices = []
    for face,normal in [((0,4,5,1),(0,0,-1)),((1,5,6,2),(1,0,0)),
                        ((2,6,7,3),(0,0,1)),((3,7,4,0),(-1,0,0)),
                        ((4,7,6,5),(0,1,0)),((3,0,1,2),(0,-1,0))]:
        for i,uv in zip(face,[(0,1),(0,0),(1,0),(1,1)]):
            vertices.extend((*corners[i],*uv,*normal))
    return dict(motion=motion, texture=IE+'block/fluid/hot_metal_'+texture, vertices=vertices)

moving = {
    'excavator': ['bucket_wheel.obj.ie'],
    'auto_workbench': ['auto_workbench_animated.obj.ie'],
    'metal_press': ['metal_press_piston.obj'],
    'crusher': ['crusher_drum_left.obj', 'crusher_drum_right.obj'],
    'arc_furnace': ['arc_furnace_electrodes.obj.ie'],
    'sawmill': ['sawmill_animated.obj'],
    'mixer': ['mixer_agitator.obj'],
    'squeezer': ['squeezer_piston.obj'],
    'diesel_generator': ['diesel_generator_fan.obj'],
    'bottling_machine': ['bottling_machine_animated.obj.ie'],
}
for machine in sorted(machines):
    stone = machine in ('alloy_smelter','coke_oven','blast_furnace')
    if stone:
        model = load(ASSETS / f'models/block/{machine}_off_split.json')['inner_model']
        source = ART / model['model'][len(IE):]
        textures = model['textures']
    elif machine == 'advanced_blast_furnace':
        source = ART / 'models/block/blastfurnace_advanced.obj'
        textures = {}
    else:
        source = ART / 'models/block/metal_multiblock' / (machine + ('.obj.ie' if machine=='bottling_machine' else '.obj'))
        textures = {}
    origin, groups = obj.mesh(source,textures)
    if machine=='excavator':
        origin = [1,3,7]
    for group in groups:
        group['motion'] = 'base'
    for file in moving.get(machine,[]):
        _, extra = obj.mesh(source.parent / file,{},origin,split=machine in ('auto_workbench','arc_furnace'))
        for group in extra:
            part = group.pop('part',None)
            if machine=='auto_workbench':
                group['motion'] = 'workbench_'+part if part!='blueprint' else 'base'
            elif machine=='arc_furnace':
                group['motion'] = 'arc_active' if part=='active' else 'base'
            else:
                group['motion'] = file.split('.')[0]
        groups.extend(extra)
    if machine=='arc_furnace':
        groups.extend([molten_box('arc_flow','flow',.118),molten_box('arc_pool','still',.37)])
    write('ie/mesh/'+machine,dict(origin=origin,groups=groups))
for rotor in ['windmill','watermill']:
    source = ART / 'models/block/wooden_device' / (rotor + ('.obj.ie' if rotor=='windmill' else '.obj'))
    origin, groups = obj.mesh(source,{},[0,0,0])
    for group in groups:
        group['motion'] = rotor
    write('ie/mesh/'+rotor,dict(origin=origin,groups=groups))
origin, groups = obj.mesh(ART/'models/block/metal_device/cloche.obj.ie',{},[0,0,0],split=True)
for group in groups:
    group['motion'] = 'glass' if group.pop('part')=='glass' else 'base'
write('ie/mesh/cloche',dict(origin=origin,groups=groups))
write(A+'blockstates/multiblock_part', {'variants': {'': {'model': IE+'block/rs_engineering'}}})

for f in sorted((ART / 'lang').glob('*.json')) + list((ASSETS / 'lang').glob('*.json')):
    lang = load(f)
    if f.stem == 'en_us':
        lang = {**load(ART / 'lang_base/en_us.json'), **lang}
    lang['itemGroup.immersiveengineering'] = '沉浸工程' if f.stem == 'zh_cn' else 'Immersive Engineering'
    lang['item.immersiveengineering.recovered_fluid'] = '回收液体' if f.stem == 'zh_cn' else 'Recovered Fluid'
    lang['item.immersiveengineering.silo_stock'] = '筒仓库存包' if f.stem == 'zh_cn' else 'Silo Stock'
    lang['item.immersiveengineering.silo_stock.filled'] = ('筒仓库存包：%s × %s' if f.stem == 'zh_cn'
                                                          else 'Silo Stock: %s × %s')
    lang['item.immersiveengineering.recovered_fluid.filled'] = ('回收液体：%s（%s mB）' if f.stem == 'zh_cn'
                                                              else 'Recovered %s (%s mB)')
    write(A + 'lang/' + f.stem, lang)

for kind in ['steel', 'faraday']:
    layers = {}
    for i, part in enumerate(['humanoid', 'humanoid_leggings'], 1):
        src = ART / f'textures/models/armor/{kind}_layer_{i}.png'
        dest = OUT / A / f'textures/entity/equipment/{part}/{kind}.png'
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dest)
        layers[part] = [{'texture': IE + kind}]
    write(A + 'equipment/' + kind, {'layers': layers})

for fuel, ticks in {'coal_coke': 3200, 'coke': 32000, 'dust_wood': 100, 'stick_treated': 100}.items():
    write(D + 'context_int_provider/' + fuel, {**template('context_int_provider/cooking/time_coal'), 'left': ticks})

for b, kind in blocks.items():
    if kind == 'crop':
        loot = template('loot_table/blocks/wheat', wheat_seeds='seed', wheat='hemp')
        loot['pools'][0]['entries'][0]['children'][0]['name'] = IE + 'hemp_fiber'
    elif b in machines:
        material = {'alloy_smelter': 'alloybrick', 'blast_furnace': 'blastbrick', 'coke_oven': 'cokebrick',
                    'advanced_blast_furnace':'blastbrick_reinforced','silo':'sheetmetal_iron','tank':'sheetmetal_iron'}
        loot = template('loot_table/blocks/iron_block', iron_block=material.get(b, 'rs_engineering'))
    elif b.startswith(('ore_', 'deepslate_ore_')):
        loot = template('loot_table/blocks/iron_ore', iron_ore=b, raw_iron='raw_' + b.split('ore_')[1])
    elif kind == 'slab':
        loot = template('loot_table/blocks/cobblestone_slab', cobblestone_slab=b)
    elif kind == 'door':
        loot = template('loot_table/blocks/oak_door', oak_door=b)
    else:
        loot = template('loot_table/blocks/iron_block', iron_block=b)
    loot['random_sequence'] = IE + 'blocks/' + b
    write(D + 'loot_table/blocks/' + b, loot)

ore_defaults = (ROOT.parent / 'src/main/java/blusunrize/immersiveengineering/common/config/IEServerConfig.java').read_text()
veins = {}
for name, metal, shape, air, size, start, end, count in re.findall(
        r'(\w+)\(EnumMetals\.(\w+), OreDistribution\.(\w+), ([\d.]+), (\d+), (-?\d+), (-?\d+), (\d+)\)', ore_defaults):
    name = name.lower()
    veins[name] = metal.lower()
    feature = template('worldgen/feature/ore_iron', iron_ore='ore_' + metal.lower(),
                       deepslate_iron_ore='deepslate_ore_' + metal.lower())
    feature.update(size=int(size), discard_chance_on_air_exposure=float(air))
    write(D + 'worldgen/feature/' + name, feature)
    placed = template('worldgen/placed_feature/ore_iron_small', ore_iron_small=name)
    placed['placement'][0]['count'] = int(count)
    placed['placement'][2]['height'] = dict(type='minecraft:' + shape.lower(),
                                            min_inclusive={'absolute': int(start)}, max_inclusive={'absolute': int(end)})
    write(D + 'worldgen/placed_feature/' + name, placed)
assert len(veins) == 6
write('ie/veins', veins)

# Resolve only referenced models. 26.3 has an extra client-item definition per item.
models = {}


def resolve(key):
    if not key.startswith(IE) or key in models:
        return
    path = 'models/' + key[len(IE):] + '.json'
    src = next(f / path for f in (ASSETS, ART) if (f / path).exists())
    model = load(src)
    if 'loader' in model:
        raise ValueError(f'Unsupported loader for {key}: {model["loader"]}')
    for k in ('render_type', 'overrides', 'display', 'transform', 'ambientocclusion'):
        model.pop(k, None)
    models[key] = model
    resolve(model.get('parent', ''))


def box(lo, hi, top='side'):
    return dict(zip(('from', 'to'), (lo, hi)), faces={
        side: {'texture': '#' + (top if side == 'up' else 'side')}
        for side in ('up', 'down', 'north', 'south', 'east', 'west')})


def geometry(texture, elements, top=None):
    return {'parent': 'minecraft:block/block', 'textures': {
        'particle': texture, 'side': texture, 'top': top or texture}, 'elements': elements}


def horizontal(key):
    return {'variants': {f'facing={face}': {'model': key, 'y': i * 90}
                         for i, face in enumerate(('north', 'east', 'south', 'west'))}}


custom = devices | machines | belts
models[IE + 'block/wooden_device/craftingtable'] = obj.model(
    ART/'models/block/wooden_device/craftingtable.obj', IE+'block/wooden_device/craftingtable')
models[IE + 'item/craftingtable'] = {'parent': IE + 'block/wooden_device/craftingtable'}
for b, kind in blocks.items():
    base = IE + 'block/' + b
    states = load(ASSETS / f'blockstates/{b}.json')
    if b == 'craftingtable':
        states = {'variants': {'': {'model': IE + 'block/wooden_device/craftingtable'}}}
    if b in custom:
        states = horizontal(base)
        if b in machines:
            texture = IE + 'block/multiblocks/' + {'auto_workbench':'autoworkbench',
                      'advanced_blast_furnace':'blast_furnace_advanced'}.get(b,b)
            if b in {'coke_oven', 'blast_furnace', 'alloy_smelter'}:
                side = texture + ('_side' if b == 'alloy_smelter' else '')
                states = {'variants': {}}
                for active in ('true', 'false'):
                    key = base + '_' + active
                    models[key] = {'parent': 'minecraft:block/orientable', 'textures': {
                        'front': texture + ('_on' if active == 'true' else '_off'), 'side': side,
                        'top': texture + '_top' if b == 'alloy_smelter' else side}}
                    for state, model in horizontal(key)['variants'].items():
                        states['variants'][state + ',lit=' + active] = model
                models[base] = {'parent': base + '_false'}
            else:
                models[base] = {'parent': 'minecraft:block/cube_all', 'textures': {'all': texture}}
        elif b=='cloche':
            models[base] = geometry(IE+'block/metal_device/cloche',[box([3,0,3],[13,16,13])])
        elif b.startswith('capacitor_'):
            texture = IE + 'block/metal_device/' + b
            models[base] = {'parent': 'minecraft:block/cube_bottom_top', 'textures': {
                'top': texture + '_up_in', 'bottom': texture + '_down_out', 'side': texture + '_side_none'}}
        elif b.startswith('connector_'):
            name = 'relay_'+b.split('_')[1] if b.endswith('_relay') else b
            source = load(ASSETS / f'models/block/connector/{name}.json')
            models[base] = obj.model(ART / source['model'][len(IE):], source['textures']['particle'])
        elif b in belts:
            states = {'variants': {}}
            for powered,key,texture in [('false',base,'conveyor'),('true',base+'_off','off')]:
                models[key] = geometry(IE + 'block/conveyor/casing_side',
                                       [box([0, 0, 0], [16, 2, 16], 'top')], IE + 'block/conveyor/'+texture)
                for facing,variant in horizontal(key)['variants'].items():
                    states['variants'][f'{facing},powered={powered}'] = variant
        elif b in ('windmill', 'watermill'):
            parts = [box([6, 6, 0], [10, 10, 16]), box([1, 7, 6], [15, 9, 10]), box([7, 1, 6], [9, 15, 10])]
            if b == 'watermill':
                parts += [box([1, y, 4], [15, y + 2, 12]) for y in (1, 13)]
                parts += [box([x, 3, 4], [x + 2, 13, 12]) for x in (1, 13)]
            else:
                parts += [box([1, 9, 7], [7, 11, 9]), box([9, 5, 7], [15, 7, 9]),
                          box([9, 9, 7], [11, 15, 9]), box([5, 1, 7], [7, 7, 9])]
            models[base] = geometry(IE + 'block/wooden_decoration/treated_wood_horizontal', parts)
        elif b == 'electric_lantern':
            states = {'variants': {}}
            for lit in ('false','true'):
                key = base+'_'+lit
                tex = IE+'block/metal_device/electric_lantern'+('_on' if lit=='true' else '')
                models[key] = obj.model(ART/'models/block/metal_device/e_lantern.obj',tex)
                states['variants']['lit='+lit] = {'model':key,'x':180}
            models[base] = {'parent':base+'_false'}
        elif b == 'fluid_pipe':
            models[base] = geometry(IE + 'block/metal/storage_steel', [box([4, 4, 0], [12, 12, 16])])
        elif b == 'fluid_pump':
            models[base] = geometry(IE + 'block/metal/storage_steel', [box([1, 0, 1], [15, 5, 15]),
                                   box([3, 5, 3], [13, 14, 13]), box([5, 14, 5], [11, 16, 11])])
        elif b == 'workbench':
            models[base] = geometry(IE+'block/wooden_decoration/treated_wood_horizontal',
                                    [box([0, 12, 0], [16, 16, 16]), box([1, 0, 1], [5, 12, 15]),
                                     box([11, 0, 1], [15, 12, 15])])
        elif b == 'wooden_barrel':
            models[base] = {'parent': 'minecraft:block/barrel'}
        elif b == 'dynamo':
            models[base] = {'parent': IE + 'block/kinetic_dynamo'}
            resolve(IE + 'block/kinetic_dynamo')
    if kind == 'crop':
        states = {'variants': {f'age={i}': {'model': IE + 'block/hemp/bottom' + str(round(i * 4 / 7))}
                               for i in range(8)}}
    write(A + 'blockstates/' + b, states)
    for model in re.findall(r'"model": "([^"]+)"', json.dumps(states)):
        resolve(model)

for n in sorted(items):
    key = IE + 'item/' + n
    if n in custom:
        models[key] = {'parent': IE + 'block/' + n}
    elif n == 'silo_stock':
        models[key] = {'parent':'minecraft:item/generated','textures':{'layer0':'minecraft:item/bundle'}}
    elif n == 'recovered_fluid':
        models[key] = {'parent':'minecraft:item/generated','textures':{'layer0':IE+'item/jerrycan'}}
    elif n in ('redstone_acid_bucket','acetaldehyde_bucket','phenolic_resin_bucket','concrete_bucket'):
        models[key] = {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'minecraft:item/bucket',
                       'layer1': 'minecraft:item/'+{'redstone_acid_bucket':'redstone',
                       'acetaldehyde_bucket':'sugar','phenolic_resin_bucket':'resin_clump','concrete_bucket':'clay_ball'}[n]}}
    elif n.endswith('_bucket') or n == 'voltmeter':
        tex = 'tool_voltmeter' if n == 'voltmeter' else 'fluid_containers_bucket_' + n[:-7]
        models[key] = {'parent': 'minecraft:item/generated', 'textures': {'layer0': IE + 'item/' + tex}}
    resolve(key)
    write(A + 'items/' + n, {'model': {'type': 'minecraft:model', 'model': key}})
for key, model in models.items():
    if 'wall_side' in model.get('textures', {}):
        model['textures']['wall'] = '#wall_side'
    write(A + 'models/' + key[len(IE):], model)

# Keep the upstream tags, pruning references to unported objects. Add missing 1.21
# NeoForge conventions which are not populated by Fabric's conventional tags.
tags = defaultdict(list)
for section, valid in [('item', items), ('block', blocks)]:
    for ns in ['c', MOD, 'minecraft']:
        root = GEN / 'data' / ns / 'tags' / section
        for file in root.rglob('*.json'):
            key = ns + ':' + file.relative_to(root).with_suffix('').as_posix()
            values = [v for v in load(file)['values'] if isinstance(v, str) and
                      v.startswith(IE) and v[len(IE):] in valid]
            if section == 'item':
                tags[key] += values
            elif values:
                write(f'data/{ns}/tags/block/{key.split(":")[1]}', {'values': values})
for tag, ids in {
    'bricks': 'brick', 'bricks/nether': 'nether_brick', 'clay': 'clay_ball', 'strings': 'string',
    'ingots/iron': 'iron_ingot', 'ingots/gold': 'gold_ingot', 'ingots/copper': 'copper_ingot',
    'nuggets/iron': 'iron_nugget', 'nuggets/gold': 'gold_nugget', 'nuggets/copper': 'copper_nugget',
    'dusts/redstone': 'redstone', 'dusts/glowstone': 'glowstone_dust', 'dusts/blaze': 'blaze_powder',
    'rods/wooden': 'stick', 'storage_blocks/coal': 'coal_block', 'storage_blocks/iron': 'iron_block',
    'storage_blocks/gold': 'gold_block', 'storage_blocks/copper': 'copper_block', 'gravels': 'gravel',
    'sands': 'sand red_sand', 'sands/colorless': 'sand', 'sandstone/blocks': 'sandstone red_sandstone',
    'gunpowders': 'gunpowder', 'paper': 'paper', 'leathers': 'leather', 'glass_blocks': 'glass',
    'glass_blocks/colorless': 'glass', 'glass_panes': 'glass_pane', 'gems/diamond': 'diamond',
    'gems/quartz': 'quartz', 'gems/emerald': 'emerald', 'charcoal': 'charcoal', 'dyes/black': 'black_dye',
    'ores/iron': 'iron_ore deepslate_iron_ore', 'ores/copper': 'copper_ore deepslate_copper_ore',
    'ores/gold': 'gold_ore deepslate_gold_ore', 'raw_materials/iron': 'raw_iron',
    'raw_materials/copper': 'raw_copper', 'raw_materials/gold': 'raw_gold',
    'gems/lapis': 'lapis_lazuli', 'gems/amethyst': 'amethyst_shard',
    'sandstone/uncolored_blocks': 'sandstone', 'sandstone/red_blocks': 'red_sandstone',
    'rods/blaze': 'blaze_rod', 'ores/coal':'coal_ore deepslate_coal_ore',
    'ingots/netherite': 'netherite_ingot', 'cobblestones':'cobblestone cobbled_deepslate',
    'ores/lapis':'lapis_ore deepslate_lapis_ore', 'ores/quartz':'nether_quartz_ore',
    'ores/diamond':'diamond_ore deepslate_diamond_ore', 'ores/emerald':'emerald_ore deepslate_emerald_ore',
    'ores/redstone':'redstone_ore deepslate_redstone_ore', 'gems/coal':'coal',
}.items():
    tags['c:' + tag] += ['minecraft:' + i for i in ids.split()]
tags[IE+'connector_insulator'].append('#minecraft:terracotta')
tags['c:sheetmetals'] = [IE+n for n in items if n.startswith('sheetmetal_')]
tags['c:rods/all_metal'] = [IE+i for i in items if i.startswith('stick_') and i != 'stick_treated']
for color in ('black blue brown cyan gray green light_blue light_gray lime magenta orange pink purple red white yellow').split():
    tags['c:dyes/'+color] = ['minecraft:' + color + '_dye']
    tags['c:concrete'].append('minecraft:' + color + '_concrete')
for n, vs in tags.items():
    ns, key = n.split(':')
    if vs and ns != 'minecraft':
        write(f'data/{ns}/tags/item/{key}', {'values': sorted(set(vs))})
for key in ('pickaxe', 'axe', 'shovel', 'sword', 'hoe'):
    write(f'data/minecraft/tags/item/{key}s', {'values': [IE + key + '_steel']})
for key, suffix in [('mineable/pickaxe', 'pick'), ('mineable/axe', 'axe'), ('mineable/shovel', 'shovel'),
                    ('needs_iron_tool', 'ore')]:
    def tool(n):
        if 'treated_' in n or n in ('crate', 'windmill', 'watermill', 'craftingtable', 'fiberboard'):
            return 'axe'
        return 'shovel' if n in ('slag_gravel', 'grit_sand') else 'pick'
    values = [IE+n for n in blocks if n != 'hemp' and
              (n.startswith(('ore_', 'deepslate_ore_')) if suffix == 'ore' else tool(n) == suffix)]
    if suffix == 'pick':
        values.append(IE+'multiblock_part')
    write('data/minecraft/tags/block/' + key, {'values': values})

vanilla_items = {'minecraft:' + f[23:-5] for f in vanilla.namelist()
                 if f.startswith('assets/minecraft/items/') and f.endswith('.json')}
valid_ids = {IE+n for n in items} | vanilla_items


def valid_id(value):
    return value if value in valid_ids else None


def ingredient(obj):
    if isinstance(obj, list):
        values = [x for o in obj if (x := ingredient(o))]
        if not values:
            return None
        key = 'any_of/' + '_or_'.join(v.lstrip('#').replace(':', '_').replace('/', '_') for v in values)
        write(D+'tags/item/'+key, {'values': values})
        return '#' + IE + key
    if 'basePredicate' in obj:
        return ingredient(obj['basePredicate'])
    if obj.get('type') == IE+'fluid_stack':
        fluid = obj['tag'].split(':')[1]
        return valid_id(('minecraft:' if fluid == 'water' else IE) + fluid + '_bucket')
    if 'tag' in obj:
        tag = obj['tag']
        if tags.get(tag) or (tag.startswith('minecraft:') and
                             f'data/minecraft/tags/item/{tag[10:]}.json' in vanilla.NameToInfo):
            return '#' + tag
        return None
    return valid_id(obj.get('item', obj.get('id')))


def output(obj):
    if not obj:
        return None
    n = ingredient(obj)
    if not isinstance(n, str):
        return None
    if n.startswith('#'):
        n = next((i for i in tags[n[1:]] if i in valid_ids), None)
    return {'id': n, 'count': obj.get('count', 1)} if n else None


def crafting(r):
    if r.get('baseRecipe',{}).get('result',{}).get('id')==IE+'survey_tools':
        r = r['baseRecipe']
    result = output(r.get('result'))
    if result and result['id'] == IE+'blueprint' and r['result'].get('components',{}).get(IE+'blueprint') in ('molds','components'):
        category = r['result']['components'][IE+'blueprint']
        r = dict(r, result={'id': IE+'blueprint'})
        result['components'] = {'minecraft:custom_data': {'ie_blueprint': category},
                                'minecraft:item_name': {'translate': 'desc.immersiveengineering.info.blueprint.' + category}}
    if not result or r['result'].get('components'):
        return
    recipe = dict(result=result)
    kind = r['type'].split(':')[1]
    if kind in ('crafting_shaped', 'shaped_fluid', 'turn_and_copy'):
        keys = {k: ingredient(v) for k, v in r['key'].items()}
        if not all(keys.values()):
            return
        recipe.update(type='minecraft:crafting_shaped', pattern=r['pattern'], key=keys)
    elif kind in ('crafting_shapeless', 'shapeless_fluid', 'hammer_crushing'):
        parts = r.get('ingredients', r.get('inputs', []))
        if kind == 'hammer_crushing':
            parts = [r['input'], {'item': IE + 'hammer'}]
        converted = [ingredient(p) for p in parts for _ in range(p.get('count', 1) if isinstance(p, dict) else 1)]
        if not converted or not all(converted) or len(converted) > 9:
            return
        recipe.update(type='minecraft:crafting_shapeless', ingredients=converted)
    elif kind in ('smelting', 'blasting', 'smoking', 'stonecutting') and ingredient(r['ingredient']):
        recipe.update(type=r['type'], ingredient=ingredient(r['ingredient']))
        if kind != 'stonecutting':
            recipe.update(experience=r['experience'], cookingtime=r['cookingtime'])
    else:
        return
    return recipe


def process(r):
    kind = r['type'].split(':')[1]
    if kind=='cloche':
        plant, soil = ingredient(r['input']), ingredient(r['soil'])
        results = []
        for entry in r['results']:
            result = output(entry.get('output',entry))
            if result:
                results.append(dict(result,chance=entry.get('chance',1)))
        if plant and soil and results:
            return dict(machine=kind,inputs=[],liquids=[dict(id='minecraft:water',count=250)],
                        results=results,plant=plant,mold=soil,time=r['time'],energy=r['time']*8,
                        amount=0,fluid='minecraft:water')
        return
    if kind == 'alloy':
        kind = 'alloy_smelter'
    if kind == 'blueprint' and r.get('category') in ('molds','components'):
        kind = 'workbench'
    if kind not in machines | {'workbench'} or kind == 'diesel_generator':
        return
    fluids = []
    if kind in ('mixer', 'refinery', 'bottling_machine'):
        liquids = [r[k] for k in ('fluid','input0','input1') if k in r]
        for liquid in liquids:
            if 'tag' not in liquid:
                return
            name = liquid['tag'].replace('c:',IE)
            if name+'_bucket' not in valid_ids:
                return
            fluids.append({'id':name,'count':liquid['amount']})
    if kind == 'refinery':
        parts = []
    elif 'inputs' in r:
        parts = r['inputs']
    else:
        parts = [r['input0'], r['input1']] if 'input0' in r else [r['input'], *r.get('additives', [])]
    inputs = []
    for part in parts:
        key = ingredient(part)
        if not isinstance(key, str):
            return
        inputs.append({'id': key, 'count': part.get('count', 1) if isinstance(part, dict) else 1})
    results = [] if kind in ('mixer','refinery') else [
        output(i) for i in r.get('results', [r['result']] if 'result' in r else [])]
    if not all(results):
        return
    if 'slag' in r:
        results.append(output(r['slag']))
    for secondary in r.get('secondaries', []) + r.get('secondaryOutputs', []):
        extra = output(secondary.get('output', secondary))
        if extra:
            results.append(dict(extra, chance=secondary.get('chance', 1)))
    if kind in ('mixer','refinery'):
        fluid = r['result']
    else:
        fluid = r['fluid'] if kind in ('squeezer','fermenter') and 'fluid' in r else {
            'id': IE + 'creosote', 'amount': r.get('creosote', 0)}
    if not results and not fluid['amount']:
        return
    if fluid['amount'] and fluid['id']+'_bucket' not in valid_ids:
        return
    if r.get('mold') and r['mold'] not in valid_ids:
        return
    return dict(machine=kind, inputs=inputs, liquids=fluids, results=results,
                blueprint=r.get('category') if kind=='workbench' else None,
                mold=ingredient(r['catalyst']) if 'catalyst' in r else r.get('mold'),
                energy=r.get('energy', 500 if kind=='bottling_machine' else 0),
                time=r.get('time', {'metal_press': 60, 'crusher': 50, 'sawmill': 80,
                                    'workbench': 1, 'refinery': 1,'bottling_machine':60}.get(kind, 200)),
                fluid=fluid['id'], amount=fluid['amount'])


processes, recipes = [], {}
for f in sorted((DATA / 'recipe').rglob('*.json')):
    recipe = load(f)
    if converted := crafting(recipe):
        key = f.relative_to(DATA).with_suffix('').as_posix()
        # Copper nuggets are vanilla since 1.21.9. Keep older stacks usable without
        # creating two competing results for the exact same copper ingot.
        if key == 'recipe/crafting/copper_ingot_to_nugget_copper':
            key = 'recipe/crafting/legacy_copper_nugget'
            converted = dict(type='minecraft:crafting_shapeless', ingredients=[IE+'nugget_copper'],
                             result={'id':'minecraft:copper_nugget','count':1})
        recipes[key] = converted
        write(D + key, converted)
        # In 26.3 the recipe book unlocks entries via advancements with a plural "recipes" key.
        ingredients = list(converted.get('key',{}).values()) or converted.get('ingredients') or [converted.get('ingredient')]
        unlock = next((i for i in ingredients if i.lstrip('#').startswith(IE)),ingredients[0])
        name = IE + key.removeprefix('recipe/')
        write(D + 'advancement/recipes/' + key.removeprefix('recipe/'), {
            'parent': 'minecraft:recipes/root',
            'criteria': {
                'material': {'trigger':'minecraft:inventory_changed','conditions':{'items':[{'items':unlock}]}},
                'unlocked': {'trigger':'minecraft:recipe_unlocked','conditions':{'recipes':name}}},
            'requirements': [['material','unlocked']], 'rewards':{'recipes':[name]}})
    elif converted := process(recipe):
        converted['key'] = f.relative_to(DATA / 'recipe').with_suffix('').as_posix()
        processes.append(converted)
write('ie/processes', processes)

# Missing tag titles otherwise show as internal IDs in recipe viewers. Use the
# upstream translated item name for single-material groups, and explicit labels
# for shared groups that do not have a one-to-one item equivalent.
tag_names = {
    'c:charcoal': ('Charcoal','木炭'), 'c:clay': ('Clay','黏土'), 'c:concrete': ('Concrete','混凝土'),
    'c:paper': ('Paper','纸'), 'c:dusts/blaze': ('Blaze Powder','烈焰粉'), 'c:gems/coal': ('Coal','煤炭'),
    'c:sheetmetals': ('Sheetmetal','板金属'), 'c:sheetmetal_slabs': ('Sheetmetal Slabs','板金属台阶'),
    'c:rods/all_metal': ('Metal Rods','金属杆'),
    IE+'connector_insulator': ('Connector Insulators','接线器绝缘材料'),
    IE+'treated_wood': ('Treated Wood','防腐木'), IE+'treated_wood_slab': ('Treated Wood Slabs','防腐木台阶'),
    IE+'circuits/logic': ('Logic Circuits','逻辑电路'), IE+'circuits/pcb': ('Circuit Boards','电路板'),
    IE+'recycling/ignored_components': ('Excluded from Recycling','不可回收的部件'),
    IE+'toolbox/tools': ('Toolbox Tools','工具箱工具'), IE+'toolbox/wiring': ('Wiring Supplies','接线材料'),
    IE+'any_of/c_paper_or_minecraft_bamboo': ('Paper or Bamboo','纸或竹子'),
    IE+'any_of/c_plates_iron_or_c_plates_steel': ('Iron or Steel Plates','铁板或钢板'),
    IE+'any_of/c_rods_iron_or_c_rods_steel': ('Iron or Steel Rods','铁杆或钢杆'),
    IE+'any_of/immersiveengineering_insulating_glass_or_immersiveengineering_slag_glass':
        ('Insulating or Slag Glass','绝缘玻璃或矿渣玻璃'),
    IE+'any_of/minecraft_mycelium_or_minecraft_podzol': ('Mycelium or Podzol','菌丝或灰化土')
}
for metal, zh in [('steel','钢'),('aluminum','铝')]:
    for group, suffix, cn in [('scaffoldings','Scaffolding','脚手架'),('scaffolding_slabs','Scaffolding Slabs','脚手架台阶'),
                              ('scaffolding_stairs','Scaffolding Stairs','脚手架楼梯')]:
        tag_names[IE+group+'/'+metal]=(metal.title()+' '+suffix, zh+cn)
for index, locale in enumerate(['en_us','zh_cn']):
    path = A+'lang/'+locale
    lang = load(OUT/(path+'.json'))
    for namespace in [MOD,'c']:
        directory = OUT/'data'/namespace/'tags/item'
        for file in sorted(directory.rglob('*.json')):
            tag = namespace+':'+file.relative_to(directory).with_suffix('').as_posix()
            key = 'tag.item.'+tag.replace(':','.').replace('/','.')
            entries = load(file)['values']
            if tag in tag_names:
                lang[key] = tag_names[tag][index]
            elif tag.startswith(IE+'any_of/minecraft_stripped_'):
                wood = entries[0].split('stripped_')[1].rsplit('_',1)[0]
                woods = {'oak':'橡','spruce':'云杉','birch':'白桦','jungle':'丛林','acacia':'金合欢','dark_oak':'深色橡',
                         'mangrove':'红树','cherry':'樱花','crimson':'绯红','warped':'诡异'}
                lang[key] = ('Stripped '+wood.replace('_',' ').title()+' Wood' if index==0 else '去皮'+woods[wood]+'木')
            elif tag.startswith('c:ores/') or len(entries)==1:
                for entry in entries:
                    if not entry.startswith(IE) or 'deepslate_ore_' in entry:
                        continue
                    prefix = 'block.' if entry[len(IE):] in blocks else 'item.'
                    lang[key] = lang[prefix+entry.replace(':','.')]
                    break
    write(path,lang)
for f in (DATA/'tags/worldgen/biome').glob('*.json'):
    write(D+'tags/worldgen/biome/'+f.stem,load(f))
minerals=[]
for f in sorted((DATA/'recipe/mineral').glob('*.json')):
    mineral=load(f)
    if any(not tags.get(c.get('value',{}).get('tag')) for c in mineral.get('neoforge:conditions',[])):
        continue
    for key in ['ores','spoils']:
        mineral[key]=[dict(value,chance=v['chance']) for v in mineral[key] if (value:=output(v['output']))]
    if mineral['ores'] and mineral['spoils']:
        minerals.append(dict(mineral,name=f.stem))
write('ie/minerals',minerals)
print(f'{len(blocks)+1} blocks (including multiblock part), {len(items)} items, {len(recipes)} vanilla recipes, {len(processes)} machine recipes')
