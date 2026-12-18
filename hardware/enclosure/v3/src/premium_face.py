# Premium face and wall edge (18 Dec 2026): finer speaker grilles, quieter light sensor, shadow gap at the wall,
# and an even top vent row.
# Run: python premium_face.py <in commands.json> <out commands.json>   (input = command list after premium_knob.py)
# Everything is matched by feature name and asserted. Nothing named "PK ..." is touched.
#
#   1. Speaker grilles: the 2.0 mm / 2.8 mm staggered holes (SpeakerHole[B]L1/R1 and their patterns) are replaced by a
#      hexagonal perforation, 1.2 mm holes on a 1.9 mm pitch. Rows alternate 13 and 12 holes, 8 rows, row step
#      1.9*sqrt(3)/2 = 1.6454, so each patch is 24.0 x 12.7 mm, 100 holes, 113 mm2 open. Centres moved to x +-93.3 (were 94.5: the right patch ran into the power button block, which starts at x 105.6)
#      (y 73.8 unchanged). Each patch is symmetric about its own centre, so the right one is the exact mirror of the left.
#      The holes run z 0.5..6 as before: they open into the tablet pocket (pocket roof z 1.0, glass z 0).
#   2. SensorCountersink 1 mm -> 0.3 mm. SensorHole (3 mm, on sens_x / sens_y) is unchanged.
#   3. Shadow gap: the back plate's outer band is recessed. From the wall face (z -25.8) the plate keeps a vertical lip
#      1.0 mm tall at 3.5 mm in from the outline (2.2 mm in along the top edge, where the top screw counterbores
#      reach y 88.2), then a 45 degree slope out to z -22.2, so the rim at the outline is 1.2 mm thick (z -22.2..-21).
#      The slope is what lets it print wall-face-down with no supports. PlateWallChamfer is deleted (the slope replaces it).
#   4. Top vents: VentSlotTop01..31 were skipped around the four screw pads, so they showed up as uneven groups. They
#      are replaced by 31 identical 1.5 x 7 slots at an even 6 mm pitch, moved up 4.5 mm (z -14..-7) so they clear
#      the pads (top z -14.5) and screw holes (top z -16.1). Open area is the same, 325.5 mm2. The bottom row is left:
#      its slots are blocked by the seven round screw bosses and their gussets (z -21..-7), which cannot move.
import json, sys, math
src, dst = sys.argv[1], sys.argv[2]
cmds = json.load(open(src))['commands']

def idx(name):
    h = [i for i, c in enumerate(cmds) if c['params'].get('name') == name]
    assert len(h) == 1, f'{name}: {len(h)}'
    return h[0]
def find(name): return cmds[idx(name)]['params']

# ---- 1. speaker grilles
first = idx('SpeakerHoleL1')
old = ['SpeakerHoleL1', 'SpeakerHolesL', 'SpeakerHoleBL1', 'SpeakerHolesBL', 'SpeakerHoleR1', 'SpeakerHolesR', 'SpeakerHoleBR1', 'SpeakerHolesBR']
for n in old:
    del cmds[idx(n)]
P = 1.9; RS = P * math.sqrt(3) / 2; NROW = 8
new = []
for s, xc in (('L', -93.3), ('R', 93.3)):
    y0 = 73.8 - (NROW - 1) * RS / 2
    for t, nx, yo in (('A', 13, 0), ('B', 12, RS)):
        new.append({'command': 'solid.cylinder', 'params': {'name': f'PF SpeakerHole{t}{s}1',
            'base': [round(xc - (nx - 1) * P / 2, 4), round(y0 + yo, 4), 0.5], 'axis': [0, 0, 1],
            'radius': '0.6', 'height': '5.5', 'operation': 'cut', 'targets': ['Frame whole']}})
        new.append({'command': 'solid.pattern.rectangular', 'params': {'name': f'PF SpeakerHoles{t}{s}', 'features': [f'PF SpeakerHole{t}{s}1'],
            'dir1': [1, 0, 0], 'count1': str(nx), 'spacing1': '1.9', 'dir2': [0, 1, 0], 'count2': str(NROW // 2), 'spacing2': str(round(2 * RS, 4))}})
cmds[first:first] = new

# ---- 2. light sensor countersink
find('SensorCountersink')['distance'] = '0.3'

# ---- 3. shadow gap rebate
i = idx('PlateWallChamfer')
assert find('PlateWallChamfer')['body'] == 'Back plate'
del cmds[i]
Y0 = '-73.325-bottom_ext'
def box(name, body, x0, x1, ya, yb, z0, z1):
    # ya, yb: offsets from the plate's bottom and top edge (y -82.325 and 91.675), positive inwards
    return {'command': 'solid.box', 'params': {'name': name, 'body_name': body, 'corner': [x0, f'{Y0}+({ya})', z0],
        'length': round(x1 - x0, 4), 'width': f'165+bottom_ext-({ya})-({yb})', 'height': round(z1 - z0, 4), 'operation': 'new'}}
X0, X1 = -114.5, 189.0
reb = [
 box('PF RebateOuter', 'pf_rebate_outer', X0 - 5.5, X1 + 5.5, -7, -7, -26.0, -22.2),
 box('PF RebateLip', 'pf_rebate_lip', X0 + 3.5, X1 - 3.5, 3.5, 2.2, -26.0, -24.7),
 {'command': 'solid.fillet', 'params': {'name': 'PF RebateLipRound', 'body': 'pf_rebate_lip',
   'edges': [[X0 + 3.5, -78.825, -25.5], [X0 + 3.5, 89.475, -25.5], [X1 - 3.5, -78.825, -25.5], [X1 - 3.5, 89.475, -25.5]], 'radius': '10.5'}},
 box('PF RebateTaper', 'pf_rebate_taper', X0 + 0.9, X1 - 0.9, 0.9, -0.4, -24.8, -21.4),
 {'command': 'solid.fillet', 'params': {'name': 'PF RebateTaperRound', 'body': 'pf_rebate_taper',
   'edges': [[X0 + 0.9, -81.425, -23.0], [X0 + 0.9, 92.075, -23.0], [X1 - 0.9, -81.425, -23.0], [X1 - 0.9, 92.075, -23.0]], 'radius': '13.1'}},
 {'command': 'solid.chamfer', 'params': {'name': 'PF RebateTaperSlope', 'body': 'pf_rebate_taper', 'edges': [[0, -81.425, -24.8]], 'distance': '2.6'}},
 {'command': 'solid.combine', 'params': {'name': 'PF RebateTool', 'target': 'pf_rebate_outer', 'tools': ['pf_rebate_lip', 'pf_rebate_taper'], 'operation': 'cut'}},
 {'command': 'solid.combine', 'params': {'name': 'PF RebateCut', 'target': 'Back plate', 'tools': ['pf_rebate_outer'], 'operation': 'cut'}},
]
cmds[i:i] = reb

# ---- 4. top vents: even pitch, identical, above the screw pads
tops = [f'VentSlotTop{k:02d}' for k in range(1, 32)]
first = idx(tops[0])
for n in tops:
    assert find(n)['targets'] == ['Frame'] and find(n)['width'] == '9.5'
    del cmds[idx(n)]
slots = [{'command': 'solid.box', 'params': {'name': f'PF VentTop{k+1:02d}', 'corner': [round(-90.75 + 6 * k, 4), 82.9, -14.0], 'length': '1.5',
          'width': '9.5', 'height': '7.0', 'operation': 'cut', 'targets': ['Frame']}} for k in range(31)]
cmds[first:first] = slots
json.dump({'commands': cmds}, open(dst, 'w'), indent=1)
