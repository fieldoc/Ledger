# Make the v3 frame and back plate 9 mm taller at the bottom only (18 Dec 2026), 165 -> 174 mm.
# Why: the screen window is about to get tighter, which leaves margins of about 38 mm at the top and 20 mm at the
# bottom. That looks top-heavy, so the extra 9 mm goes under the screen. The oak strip grows to match and the
# encoder assembly moves 4.5 mm down so the knob stays centred on the longer board.
#
# Run: python taller_frame.py <in commands.json> <out commands.json>
# Input is the command list after end_clearance.py. Everything is matched by feature name and asserted.
#
# What it changes:
#   - New parameter bottom_ext = 9 mm. FrameBlock, B1Block, OakPocket, OakWindow tool and OakBoard use it.
#   - Corner fillet picks (FrameCorners, B1Corners, OakWindow round, OakCorners) follow the new bottom edge.
#     The front chamfer and round picks name the top edge, so they are unchanged.
#   - New BottomBandHollow: a pocket open to the back in the new band, so it is not a solid 17 mm bar. It is
#     x -92..130, y -79.825..-73.325, z -21.1..-1: 2.5 mm to the bottom face, 6 mm behind the front face (more than
#     the 4 mm asked, because the current 4 mm chamfer and 7 mm round leave only about 2.1 mm at z = 0), and the 8 mm
#     wall to the tablet pocket is kept.
#   - OakWindow corner radius 3.2 -> 4.5 (concentric with the 14 mm frame corner). All OakSlot* grooves deleted.
#   - Encoder assembly (EC11, knob, nut, bracket, bracket holes in the back plate, oak shaft hole, pin relief,
#     foam pads under the oak, first wire segment) moves 4.5 mm down, to axis (158.5, 4.675).
#   - The last bends of the ESP32 USB-C lead move 1.5 mm right, clear of the lowered bracket.
#   - FixA VentBot1..6 now start at the new bottom face; FixA CableNotch reaches the new bottom edge;
#     SeamReveal runs on to the new bottom edge (it would otherwise stop 9 mm short).
import json, sys, math

src, dst = sys.argv[1], sys.argv[2]
cmds = json.load(open(src))['commands']

def find(name):
    hits = [c for c in cmds if c['params'].get('name') == name]
    assert len(hits) == 1, f'{name}: {len(hits)} matches'
    return hits[0]['params']

def eq(a, b): assert abs(a - b) < 1e-6, (a, b)

# 1. parameter
assert not [c for c in cmds if c['params'].get('name') == 'bottom_ext']
idx = max(i for i, c in enumerate(cmds) if c['command'] == 'parameters.add' and c['params']['name'] == 'end_clr')
cmds.insert(idx + 1, {'command': 'parameters.add', 'params': {
    'name': 'bottom_ext', 'expression': '9 mm',
    'comment': 'frame, back plate and oak strip grow this much at the bottom only (18 Dec 2026): with the tighter screen window the face was top-heavy (about 38 mm margin above, 20 mm below)'}})

OLD, NEW = -73.325, -82.325
# 2. frame and back plate blocks
for nm, z in (('FrameBlock', -21.0), ('B1Block', -25.8)):
    p = find(nm); eq(p['corner'][1], OLD); assert p['width'] == '165.0'
    p['corner'][1] = '-73.325-bottom_ext'; p['width'] = '165+bottom_ext'
for nm in ('FrameCorners', 'B1Corners'):
    p = find(nm); n = 0
    for e in p['edges']:
        if abs(e[1] - OLD) < 1e-6: e[1] = NEW; n += 1
    assert n == 2
# the front chamfer and round name only the top edge
for nm in ('FrameFrontChamfer', 'FrameFrontRound'):
    assert all(abs(e[1] - 91.675) < 1e-6 for e in find(nm)['edges'])

# 3. hollow in the new band, open to the back
i = cmds.index(next(c for c in cmds if c['params'].get('name') == 'SeamReveal'))
cmds.insert(i + 1, {'command': 'solid.box', 'params': {
    'name': 'BottomBandHollow', 'corner': [-92, '-73.325-bottom_ext+2.5', -21.1], 'length': '222',
    'width': '6.5', 'height': '20.1', 'operation': 'cut', 'targets': ['Frame whole']}})
s = find('SeamReveal'); eq(s['corner'][1], -74.325); assert s['width'] == '167.0'
s['corner'][1] = '-74.325-bottom_ext'; s['width'] = '167+bottom_ext'

# 4. oak strip
p = find('OakPocket'); eq(p['corner'][1], -66.075); assert p['width'] == '150.5'
p['corner'][1] = '-66.075-bottom_ext'; p['width'] = '150.5+bottom_ext'
p = find('OakWindow tool'); eq(p['corner'][1], -62.825); assert p['width'] == '144.0'
p['corner'][1] = '-62.825-bottom_ext'; p['width'] = '144+bottom_ext'
p = find('OakWindow round'); assert p['radius'] == '3.2'; p['radius'] = '4.5'
n = 0
for e in p['edges']:
    if abs(e[1] + 62.825) < 1e-6: e[1] = -71.825; n += 1
assert n == 2
p = find('OakBoard'); eq(p['corner'][1], -65.825); assert p['width'] == '150.0'
p['corner'][1] = '-65.825-bottom_ext'; p['width'] = '150+bottom_ext'
p = find('OakCorners'); n = 0
for e in p['edges']:
    if abs(e[1] + 65.825) < 1e-6: e[1] = -74.825; n += 1
assert n == 2

# 5. plain board
before = len(cmds)
cmds[:] = [c for c in cmds if not c['params'].get('name', '').startswith('OakSlot')]
assert before - len(cmds) == 36, before - len(cmds)

# 6. encoder assembly 4.5 mm down
DY = -4.5
def sh(v): return round(v + DY, 6)
for nm in ('EncBody', 'EncBushing', 'EncShaft', 'EncNutRing', 'EncNutBore', 'KnobBlank', 'KnobBore', 'KnobSetScrew',
           'KnobKnurl', 'OakShaftHole', 'BracketPlate', 'BracketPillar1', 'BracketPillar2', 'BracketPillar3',
           'BracketPillar4', 'BracketEncHole', 'BracketInsert1', 'BracketInsert2', 'BracketInsert3', 'BracketInsert4',
           'B2brkHole1', 'B2brkCbore1', 'B2brkHole2', 'B2brkCbore2', 'B2brkHole3', 'B2brkCbore3', 'B2brkHole4',
           'B2brkCbore4', 'EncoderPinRelief', 'oak back 1', 'oak back 2', 'oak back 3', 'oak back 4'):
    p = find(nm); k = 'base' if 'base' in p else 'corner'
    p[k][1] = sh(p[k][1])
p = find('KnobEdge'); assert len(p['edges']) == 1; p['edges'][0][1] = sh(p['edges'][0][1])
p = find('KnobKnurls'); p['axis']['origin'][1] = sh(p['axis']['origin'][1])
eq(find('OakShaftHole')['base'][1], 4.675)
# first wire segment: the base end follows the encoder, the first joint stays put
w = find('Encoder wires (reference) seg0'); j = find('Encoder wires (reference) joint1')
b = [w['base'][0], sh(w['base'][1]), w['base'][2]]
d = [j['center'][k] - b[k] for k in range(3)]; L = math.sqrt(sum(x * x for x in d))
w['base'] = b; w['axis'] = [x / L for x in d]; w['height'] = str(round(L, 4))

# The ESP32 USB-C lead's bend at (168.5, -16.3) now clips the bracket's lower right corner (0.3 mm3), so the last
# bends and the long run up move 1.5 mm right (still on the USB-C plug, which spans x 166.5..174.5).
LX = 1.5
P = 'ESP32 USB-C lead (reference) '
for k in (5, 6, 7):
    find(P + f'joint{k}')['center'][0] += LX
def aim(seg, a, b):
    d = [b[i] - a[i] for i in range(3)]; L = math.sqrt(sum(x * x for x in d))
    q = find(P + seg); q['base'] = list(a); q['axis'] = [x / L for x in d]; q['height'] = str(round(L, 4))
J = lambda k: find(P + f'joint{k}')['center']
aim('seg4', J(4), J(5)); aim('seg5', J(5), J(6)); aim('seg6', J(6), J(7))
q = find(P + 'seg7'); eq(q['base'][0], 170.5); q['base'][0] += LX

# 7. vents and cable notch reach the new bottom
for k in range(1, 7):
    v = find(f'FixA VentBot{k}'); eq(v['corner'][1], -74.0); assert v['width'] == '9.1'
    v['corner'][1] = '-74-bottom_ext'; v['width'] = '9.1+bottom_ext'
n = find('FixA CableNotch'); eq(n['corner'][1], -74.5); assert n['width'] == '27.675'
n['corner'][1] = '-74.5-bottom_ext'; n['width'] = '27.675+bottom_ext'

json.dump({'commands': cmds}, open(dst, 'w'), indent=1)
print(len(cmds), 'commands')
