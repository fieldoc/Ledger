# Give the tablet 2 mm more room end to end in the v3 wall enclosure (the real tablet was too tight, 18 Dec 2026).
# The right end stays registered to the power button (pin tip, button block, USB plug), so the whole 2 mm is
# added at the LEFT end, and a foam pad on each left rib holds the tablet against the right end.
# This works whether the real tablet is 210 mm long or up to 212 mm.
#
# Run: python end_clearance.py <in commands.json> <out commands.json>
# Input is the one-piece wall-enclosure-v3-commands.json (after one_piece.py).
#
# What it changes (all matched by feature name; the script fails loudly if one is missing):
#   - New parameter end_clr = 2 mm.
#   - TabletPocket tool / TabletPocket round: pocket left edge moves from x -106.5 to -108.5.
#   - FixA RibL_A / RibL_B: move 2 mm left (rib face now x -107.2, 2.2 mm from a 210 mm tablet).
#   - Left screw bosses 1 and 2, their insert holes, gussets, Boss2WebTrim and the back plate holes and
#     counterbores move 2 mm left, so they still merge into the left wall as before.
#   - Fit BarrelRecess grows 2 mm on the left (x -108.5, length 215).
#   - Two foam reference bodies, Foam end left A / B, on the left rib faces (3 mm tall band on the end face).
import json, sys

src, dst = sys.argv[1], sys.argv[2]
cmds = json.load(open(src))['commands']

def find(name):
    hits = [c for c in cmds if c['params'].get('name') == name]
    assert len(hits) == 1, f'{name}: {len(hits)} matches'
    return hits[0]['params']

# 1. parameter
assert not [c for c in cmds if c['params'].get('name') == 'end_clr']
idx = max(i for i, c in enumerate(cmds) if c['command'] == 'parameters.add' and c['params']['name'] == 'pocket_clr')
cmds.insert(idx + 1, {'command': 'parameters.add', 'params': {
    'name': 'end_clr', 'expression': '2 mm',
    'comment': "extra room at the tablet's left end (the real tablet was too tight end to end, 18 Dec 2026); the right end stays registered to the power button"}})

# 2. pocket
p = find('TabletPocket tool')
assert p['corner'][0] == '-(tablet_w/2+pocket_clr)' and p['length'] == '131.35+tablet_w/2+pocket_clr'
p['corner'][0] = '-(tablet_w/2+pocket_clr+end_clr)'
p['length'] = '131.35+tablet_w/2+pocket_clr+end_clr'
r = find('TabletPocket round')
n = 0
for e in r['edges']:
    if e[0] == -106.5: e[0] = -108.5; n += 1
assert n == 2

# 3. ribs
for nm in ('FixA RibL_A', 'FixA RibL_B'):
    q = find(nm); assert q['corner'][0] == -107.0; q['corner'][0] = -109.0

# 4. bosses 1, 2 and everything tied to them
for nm in ('Boss1', 'Boss2', 'InsertHole1', 'InsertHole2', 'B1sHole1', 'B1sCbore1', 'B1sHole2', 'B1sCbore2'):
    q = find(nm); assert q['base'][0] == -104.5, nm; q['base'][0] = -106.5
for nm in ('FixB GussetW1', 'FixB GussetW2'):
    q = find(nm); assert q['corner'][0] == -109.0; q['corner'][0] = -111.0
for nm in ('FixB GussetRot1', 'FixB GussetRot2'):
    q = find(nm); assert q['origin'][0] == -104.5; q['origin'][0] = -106.5
q = find('Fit Boss2WebTrim'); assert q['corner'][0] == -106.5; q['corner'][0] = -108.5

# 5. barrel recess
q = find('Fit BarrelRecess'); assert q['corner'][0] == -106.5 and q['length'] == '213'
q['corner'][0] = -108.5; q['length'] = '215'

# 6. foam pads on the left ribs (tablet end face is x -105; pad drawn 0.75 into it, like the others)
FOAM = ['Foam end left A', 'Foam end left B']
last = max(i for i, c in enumerate(cmds) if c['params'].get('name') == 'FixA foam slab back 4')
for k, (nm, yc) in enumerate(zip('AB', (-5, -45))):
    cmds.insert(last + 1 + k, {'command': 'solid.box', 'params': {
        'name': f'FixA foam end left {nm}', 'corner': [-107.2, yc - 4, -4.5], 'length': '2.95', 'width': '8', 'height': '3',
        'operation': 'new', 'body_name': f'Foam end left {nm}'}})
done = 0
for c in cmds:
    b = c['params'].get('bodies')
    if c['command'] == 'component.from_bodies' and 'Foam oak back 4' in b:
        b[b.index('Foam oak back 4') + 1:b.index('Foam oak back 4') + 1] = FOAM; done += 1
    if c['command'] == 'appearance.assign' and c['params'].get('name') == 'Foam':
        b += FOAM; done += 1
assert done == 2
json.dump({'commands': cmds}, open(dst, 'w'), indent=1)
print(len(cmds), 'commands')
