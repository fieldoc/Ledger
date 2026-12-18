# Front face overhaul (18 Dec 2026): tight screen window, sensor hole, round speaker holes, crisper edge profile.
# Run: python front_face.py <in commands.json> <out commands.json>   (input = command list after taller_frame.py)
# Everything is matched by feature name and asserted.
#   - New parameters scr_cx, scr_cy, scr_w, scr_h, scr_hide, win_land, sens_x, sens_y.
#   - TabletWindow tool/round/TabletWindow/BevelWindowChamfer rewritten in place: window at the glass side is
#     (scr_w-2*scr_hide) x (scr_h-2*scr_hide), R1, then a 45 degree bevel of (4 - win_land) out to the front face.
#   - SeamReveal deleted. SpeakerSlotL1..4 / R1..4 replaced by SpeakerHolesL / SpeakerHolesR (2.0 mm holes, 2.8 pitch, staggered 7/6 per row, 39 per side).
#   - SensorHole + SensorCountersink added.
#   - FrameFrontChamfer 4 -> 1.5 mm, FrameFrontRound 7 -> 3 mm (pick moved to the chamfer's back edge).
import json, sys
src, dst = sys.argv[1], sys.argv[2]
cmds = json.load(open(src))['commands']

def idx(name):
    h = [i for i, c in enumerate(cmds) if c['params'].get('name') == name]
    assert len(h) == 1, f'{name}: {len(h)}'
    return h[0]
def find(name): return cmds[idx(name)]['params']

# parameters
PLACE = 'PLACEHOLDER from the old Fusion model, not measured; set from calipers on the real tablet before printing'
i = idx('bottom_ext') + 1
for n, e, cm in [
    ('scr_cx', '0 mm', 'centre x of the active display area. ' + PLACE),
    ('scr_cy', '0 mm', 'centre y of the active display area. ' + PLACE),
    ('scr_w', '172.3 mm', 'active area width, 8.0 in 16:10 panel (nominal, verify)'),
    ('scr_h', '107.7 mm', 'active area height, 8.0 in 16:10 panel (nominal, verify)'),
    ('scr_hide', '0.5 mm', 'active area hidden under the lip on each side, for tablet movement and print tolerance'),
    ('win_land', '0.7 mm', 'vertical land at the glass side of the lip before the 45 degree bevel'),
    ('sens_x', '0 mm', 'ambient light sensor x. ' + PLACE),
    ('sens_y', '62 mm', 'ambient light sensor y (glass border on the barrel side). ' + PLACE)]:
    cmds.insert(i, {'command': 'parameters.add', 'params': {'name': n, 'expression': e, 'comment': cm}}); i += 1

# front edge profile
p = find('FrameFrontChamfer'); p['distance'] = '1.5'
p = find('FrameFrontRound'); p['edges'] = [[0, 91.675, 3.5]]; p['radius'] = '3'

# window
WW, WH = '(scr_w-2*scr_hide)', '(scr_h-2*scr_hide)'
p = find('TabletWindow tool')
p['corner'] = [f'scr_cx-{WW}/2', f'scr_cy-{WH}/2', 0]; p['length'] = WW; p['width'] = WH; p['height'] = '8'
p = find('TabletWindow round')
hw, hh = 171.3/2, 106.7/2
p['edges'] = [[-hw, -hh, 4.0], [-hw, hh, 4.0], [hw, -hh, 4.0], [hw, hh, 4.0]]; p['radius'] = '1'
p = find('BevelWindowChamfer')
p['edges'] = [[0, hh, 5.0]]; p['distance'] = '4-win_land'

# seam reveal out
del cmds[idx('SeamReveal')]

# speaker holes
first = idx('SpeakerSlotL1')
for n in [f'SpeakerSlot{s}{k}' for s in 'LR' for k in range(1, 5)]:
    del cmds[idx(n)]
new = []
# staggered grille, 2.0 mm holes, 2.8 pitch (web 0.8): rows alternate 7 and 6 holes, row step 2.425, footprint x +-9.5, y 66.2..81.4
for s, xc in (('L', -94.5), ('R', 94.5)):
    for t, xo, nx in (('', -8.4, '7'), ('B', -7.0, '6')):
        yo = 67.7375 + (2.425 if t else 0)
        new.append({'command': 'solid.cylinder', 'params': {'name': f'SpeakerHole{t}{s}1', 'base': [round(xc + xo, 4), round(yo, 4), 0.5], 'axis': [0, 0, 1],
            'radius': '1.0', 'height': '5.5', 'operation': 'cut', 'targets': ['Frame whole']}})
        new.append({'command': 'solid.pattern.rectangular', 'params': {'name': f'SpeakerHoles{t}{s}', 'features': [f'SpeakerHole{t}{s}1'],
            'dir1': [1, 0, 0], 'count1': nx, 'spacing1': '2.8', 'dir2': [0, 1, 0], 'count2': '3', 'spacing2': '4.85'}})
new.append({'command': 'solid.cylinder', 'params': {'name': 'SensorHole', 'base': ['sens_x', 'sens_y', 0.5], 'axis': [0, 0, 1],
    'radius': '1.5', 'height': '5.5', 'operation': 'cut', 'targets': ['Frame whole']}})
new.append({'command': 'solid.chamfer', 'params': {'name': 'SensorCountersink', 'body': 'Frame whole',
    'edges': [[1.5, 62, 5.0]], 'distance': '1'}})
cmds[first:first] = new
json.dump({'commands': cmds}, open(dst, 'w'), indent=1)
