# Edge vents, wall-side shadow line and hidden power cable (18 Dec 2026).
# Run: python edges_back.py <in commands.json> <out commands.json>
# Input is the command list after taller_frame.py (and front_face.py). Everything is matched by feature name.
#
# What it changes:
#   - FixA VentTop1..6 / VentBot1..6 (6 x 9 mm notches) are replaced by 31 slots per edge, 1.5 mm (x) by 7 mm (z),
#     4 mm pitch, z -18.5..-11.5 (VentSlotTop01..31, VentSlotBot01..31). 31 x 10.5 = 325.5 mm2 per edge (was 324).
#     Top runs skip the four top screws and their pads, the alignment pins and the power button block; bottom runs
#     skip the bosses. Every slot cuts into the tablet pocket.
#   - PlateWallChamfer: 2 mm x 45 degree chamfer round the back plate's wall face. It is 2 mm, not 3 mm, because the
#     four top screws cannot move further from the top edge than the tablet pocket allows.
#   - The four top screws move from y 87.675 to 85.1 (frame pilot, plate hole, plate counterbore). EbTopPad1..4 add
#     material into the pocket edge (y 82.6..84.0, z -21..-14.5, top edge chamfered 1 mm so the underside is 45 degrees in print) so each pilot keeps 1.2 mm of wall to the pocket;
#     the pilots are 5 mm deep instead of 8.1 so they stay below the pads.
#   - FixA CableNotch (a notch seen from below) is removed. CableChannel is a 5.6 x 5.6 mm groove in the plate's wall
#     face from the cable entry hole straight down to the bottom edge, with a rib (EbChannelRib) on the plate's inner
#     side to leave 1.3 mm over the groove, and EbRibRelief in the frame's bottom wall for the rib.
#   - The power cable reference now lies in the channel (seg0 horizontal at z -23, joint1/seg1 changed).
import json, sys

src, dst = sys.argv[1], sys.argv[2]
cmds = json.load(open(src))['commands']

def idx(name):
    h = [i for i, c in enumerate(cmds) if c['params'].get('name') == name]
    assert len(h) == 1, f'{name}: {len(h)} matches'
    return h[0]
def find(name): return cmds[idx(name)]['params']
def box(name, corner, l, w, h, tgt):
    return {'command': 'solid.box', 'params': {'name': name, 'corner': corner, 'length': str(l), 'width': str(w),
            'height': str(h), 'operation': 'cut', 'targets': [tgt]}}

SLOT_W, SLOT_H, Z0 = 1.5, 7.0, -18.5
top_x = [-100, -96, -92, -88, -84] + [-56 + 4*i for i in range(6)] + [-2 + 4*i for i in range(8)] \
        + [48 + 4*i for i in range(10)] + [94, 98]
bot_x = [-96, -92, -88, -72, -68, -64, -60, -56, -52, -36, -32, -28, -24, -20, -4, 0, 4,
         20, 24, 28, 32, 36, 52, 56, 60, 64, 68, 72, 88, 92, 96]
assert len(top_x) == 31 and len(bot_x) == 31 and sorted(bot_x) == bot_x and sorted(top_x) == top_x

# 1. vents
i0 = idx('FixA VentTop1')
for k in range(1, 7):
    for p in ('FixA VentTop', 'FixA VentBot'):
        del cmds[idx(f'{p}{k}')]
i0 = min(i for i, c in enumerate(cmds) if c['params'].get('name', '').startswith('FixA TopScrewHole')) if False else i0
slots = []
for n, x in enumerate(top_x, 1):
    slots.append(box(f'VentSlotTop{n:02d}', [x - SLOT_W/2, 82.9, Z0], SLOT_W, 9.5, SLOT_H, 'Frame'))
for n, x in enumerate(bot_x, 1):
    slots.append(box(f'VentSlotBot{n:02d}', [x - SLOT_W/2, '-83-bottom_ext+9', Z0], SLOT_W, '19.0+bottom_ext-9', SLOT_H, 'Frame'))
# bottom face is at y = -73.325-bottom_ext; slot runs from 0.7 below it to y -64.4 (into the pocket)
for s in slots[31:]:
    s['params']['corner'][1] = '-73.325-bottom_ext-0.7'
    s['params']['width'] = '8.925+bottom_ext+0.7'
# place the slots where VentTop1 was (i0 may have shifted: put them before the top screw holes)
j = idx('FixA TopScrewHole1')
# pads first, then screws
YS = 85.1
pads = [{'command': 'solid.box', 'params': {'name': f'EbTopPad{n}', 'corner': [x - 5.5, 82.6, -21.0], 'length': '11',
         'width': '1.4', 'height': '6.5', 'operation': 'join', 'targets': ['Frame']}}
        for n, x in enumerate((-65, -10, 40, 105), 1)]
padcut = [{'command': 'solid.chamfer', 'params': {'name': 'EbTopPadChamfer', 'body': 'Frame',
          'edges': [[x, 82.6, -14.5] for x in (-65, -10, 40, 105)], 'distance': '1.0'}}]
cmds[j:j] = pads + padcut + slots

# 2. top screws down
for n, x in enumerate((-65, -10, 40, 105), 1):
    p = find(f'FixA TopScrewHole{n}'); assert p['base'][0] == x; p['base'][1] = YS; p['height'] = '5.0'
    p = find(f'FixA TopPlateHole{n}'); assert p['base'][0] == x; p['base'][1] = YS
    p = find(f'FixA TopPlateCbore{n}'); assert p['base'][0] == x; p['base'][1] = YS

# 3. chamfer, channel, rib, relief (where the notch was)
k = idx('FixA CableNotch')
assert find('FixA CableNotch')['targets'] == ['Back plate']
edges = [[0, 91.675, -25.8], [0, -82.325, -25.8], [-114.5, 4, -25.8], [189.0, 4, -25.8],
         [-110.4, -78.225, -25.8], [-110.4, 87.575, -25.8], [184.9, -78.225, -25.8], [184.9, 87.575, -25.8]]
CX, CY, CZ = 145.0, -46.825, -23.0
new = [
    {'command': 'solid.chamfer', 'params': {'name': 'PlateWallChamfer', 'body': 'Back plate', 'edges': edges, 'distance': '2'}},
    {'command': 'solid.box', 'params': {'name': 'EbChannelRib', 'corner': [CX - 4.0, '-73.325-bottom_ext', -21.1],
        'length': '8', 'width': '24.0+bottom_ext-9+0.0+9-0.0', 'height': '2.2', 'operation': 'join', 'targets': ['Back plate']}},
    {'command': 'solid.cylinder', 'params': {'name': 'EbEntryRecut', 'base': [CX, CY, -25.9], 'axis': [0, 0, 1],
        'radius': '6.0', 'height': '7.0', 'operation': 'cut', 'targets': ['Back plate']}},
    {'command': 'solid.box', 'params': {'name': 'CableChannel', 'corner': [CX - 2.8, '-73.325-bottom_ext-1', -25.9],
        'length': '5.6', 'width': '1+26.5+bottom_ext+0.0', 'height': '5.7', 'operation': 'cut', 'targets': ['Back plate']}},
    {'command': 'solid.box', 'params': {'name': 'EbRibRelief', 'corner': [CX - 4.3, '-73.325-bottom_ext-1', -21.1],
        'length': '8.6', 'width': '1+0.0+bottom_ext+1.0+0.0', 'height': '2.5', 'operation': 'cut', 'targets': ['Frame']}},
]
cmds[k:k+1] = new
# rib: from the bottom edge to y -50 ; channel: bottom edge to the entry centre ; relief: bottom edge to y -74.9
rib = find('EbChannelRib');  rib['corner'][1] = '-73.325-bottom_ext'; rib['width'] = '23.325+bottom_ext'
ch = find('CableChannel');   ch['corner'][1] = '-73.325-bottom_ext-1'; ch['width'] = '1+26.5+bottom_ext'
rl = find('EbRibRelief');    rl['corner'][1] = '-73.325-bottom_ext-1'; rl['width'] = '1+bottom_ext+1.2'; rl['height'] = '2.5'

# 4. cable reference lies in the channel
J1 = (CX, -52.4, CZ); J2 = (145, -48.71388739433602, -21.117714323462188)
v = [J2[i] - J1[i] for i in range(3)]; L = sum(a*a for a in v) ** 0.5
s0 = find('Power cable from wall (reference) seg0')
s0['base'] = [CX, -95.0, CZ]; s0['axis'] = [0.0, 1.0, 0.0]; s0['height'] = str(round(J1[1] + 95.0, 4))
find('Power cable from wall (reference) joint1')['center'] = list(J1)
s1 = find('Power cable from wall (reference) seg1')
s1['base'] = list(J1); s1['axis'] = [round(a / L, 9) for a in v]; s1['height'] = str(round(L, 4))
json.dump({'commands': cmds}, open(dst, 'w'), indent=1)
print('ok', len(cmds))
