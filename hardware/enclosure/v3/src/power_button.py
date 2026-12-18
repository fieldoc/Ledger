# Hide the power button's retaining ring (18 Dec 2026): the outside shows only a round cap, 1.0 mm proud of the top face,
# in a shallow 45 degree finger dimple 14 mm across.
# Run: python power_button.py <in commands.json> <out commands.json>
# Input is the command list after edges_back.py. Everything is matched by feature name and asserted.
#
# What it does (button axis x 123.077, z -11.425, along y; the top face is y 91.675):
#   - The plunger loses its flange and its 4.5 mm neck. Its top part is now one cylinder r 3.7 that runs in a bore
#     r 3.9 from y 78.7 to the top face. A groove (core r 2.5, 5.0 long) sits under the cap. The cap is 1.4 thick,
#     its top at y 92.675 (1.0 proud). The lower end of the groove is a 45 degree cone so it prints without support
#     (the plunger prints cap down).
#   - The retainer is a small flat printed fork (PLA, 12.2 x 14 x 1.8) that slides in from the back along z into a slot
#     in the frame's top wall (y 86.075..88.075) and into the groove. It cannot get out: the back plate closes the
#     slot's open end. No ring, no screws (the two M3 x 8 ring screws and their pilot holes are gone).
#   - Dimple: a cone cut, r 5 at the floor y 89.675 to r 7 at the top face (45 degrees), so the cap can be pressed
#     the full 3 mm until it is level with the floor.
#   - FixB BtnBlock is 1.4 mm longer in x (wall beside the bore).
#   - Spring seat moves down 5.2 mm (to y 78.7) so the neck (which has no flange) has room. Guide bore r 2.4 -> 2.5.
#   - Tooth, pin and pin spring are untouched: same 1.4 mm pin travel for the 3 mm press.
# Deleted: FixB RingPilot-9, RingPilot9, PlungerFlange, RingBar, RingHole, RingScrew-9, RingScrew9 (body "Power button ring").
# Added bodies: "Power button retainer". Changed: BtnBlock, PlungerNeck, PlungerStem, BtnGuideBore, BtnWideBore, SpringBlank, SpringBore.
import json, sys

src, dst = sys.argv[1], sys.argv[2]
cmds = json.load(open(src))['commands']
X0, Z0 = 123.07749238624349, -11.424999999999999

def idx(name):
    h = [i for i, c in enumerate(cmds) if c['params'].get('name') == name]
    assert len(h) == 1, f'{name}: {len(h)} matches'
    return h[0]
def find(name): return cmds[idx(name)]['params']
def eq(a, b): assert abs(float(a) - b) < 1e-6, (a, b)
def drop(name): del cmds[idx(name)]
def replace(name, new):
    i = idx(name); cmds[i:i + 1] = new
def cmd(c, **p): return {'command': c, 'params': p}

# the old button must be as expected
for n in ('FixB RingBar', 'FixB RingHole', 'FixB RingScrew-9', 'FixB RingScrew9', 'FixB PlungerFlange',
          'FixB RingPilot-9', 'FixB RingPilot9'):
    idx(n)
for n in ('PB Dimple', 'PB RetainerSlot', 'PB Fork'):
    assert not [c for c in cmds if c['params'].get('name') == n]

# 1. frame bores. The block grows 1.4 mm to +x so the wall beside the new bore is 2.6 mm (it was 1.2).
b = find('FixB BtnBlock'); eq(b['length'], 22.6); b['length'] = '24.0'
g = find('FixB BtnGuideBore'); eq(g['base'][1], 76.05); eq(g['radius'], 2.4)
g['radius'] = '2.5'; g['height'] = '3.2'                       # y 76.05..79.25, opens into the wide bore
w = find('FixB BtnWideBore'); eq(w['base'][1], 83.9); eq(w['radius'], 5.3)
w['base'][1] = 78.7; w['radius'] = '3.9'; w['height'] = '13.5'  # y 78.7..92.2, through the top face

# 2. dimple and retainer slot (cuts in the frame), in place of the two screw pilots
dimple = cmd('solid.cone', name='PB Dimple', base=[X0, 89.675, Z0], axis=[0, 1, 0], radius='5.0', height='3.0',
             top_radius='8.0', operation='cut', targets=['Frame'])
slot = cmd('solid.box', name='PB RetainerSlot', corner=[X0 - 6.3, 86.075, -21.1], length='12.6', width='2.0',
           height='14.5', operation='cut', targets=['Frame'])
replace('FixB RingPilot-9', [dimple, slot]); drop('FixB RingPilot9')

# 3. plunger: lower neck, cone, core, cap in place of the flange; stem to the new neck bottom
n = find('FixB PlungerNeck'); eq(n['radius'], 3.7)
n['base'][1] = 84.075; n['height'] = '1.25'                   # lower neck y 84.075..85.325 (sits on the spring)
st = find('FixB PlungerStem'); eq(st['base'][1], 72.95); st['height'] = '11.2'   # to y 84.15
replace('FixB PlungerFlange', [
    cmd('solid.cone', name='PB NeckCone', base=[X0, 85.325, Z0], axis=[0, 1, 0], radius='3.7', height='1.2',
        top_radius='2.5', operation='join', targets=['Power button plunger']),
    cmd('solid.cylinder', name='PB Core', base=[X0, 86.4, Z0], axis=[0, 1, 0], radius='2.5', height='5.0',
        operation='join', targets=['Power button plunger']),
    cmd('solid.cylinder', name='PB Cap', base=[X0, 91.275, Z0], axis=[0, 1, 0], radius='3.7', height='1.4',
        operation='join', targets=['Power button plunger'])])

# 4. retainer fork in place of the ring; slides in along +z from the back, open end of the U towards the front
for k in ('FixB RingHole', 'FixB RingScrew-9', 'FixB RingScrew9'): drop(k)
replace('FixB RingBar', [
    cmd('solid.box', name='PB Fork', corner=[X0 - 6.1, 86.275, -21.0], length='12.2', width='1.8', height='14.0',
        operation='new', body_name='Power button retainer'),
    cmd('solid.cylinder', name='PB ForkNotch', base=[X0, 86.0, Z0], axis=[0, 1, 0], radius='2.75', height='2.4',
        operation='cut', targets=['Power button retainer']),
    cmd('solid.box', name='PB ForkMouth', corner=[X0 - 2.75, 86.0, Z0], length='5.5', width='2.4', height='4.6',
        operation='cut', targets=['Power button retainer']),
    cmd('solid.cylinder', name='PB ForkPull', base=[X0, 86.0, -19.5], axis=[0, 1, 0], radius='1.0', height='2.4',
        operation='cut', targets=['Power button retainer'])])

# 5. spring reference moves with the new seat (rest length 5.375 as before, y 78.7..84.075)
sb = find('FixB SpringBlank'); eq(sb['base'][1], 83.9); eq(sb['height'], 5.375); sb['base'][1] = 78.7
sr = find('FixB SpringBore'); eq(sr['base'][1], 83.8); sr['base'][1] = 78.6

# 6. the colour / component lists that named the ring now name the fork
n_ref = 0
for c in cmds:
    for k, v in c['params'].items():
        if isinstance(v, list) and 'Power button ring' in v:
            v[v.index('Power button ring')] = 'Power button retainer'; n_ref += 1
assert n_ref >= 1, n_ref
assert 'Power button ring' not in json.dumps(cmds)

json.dump({'commands': cmds}, open(dst, 'w'), indent=1)
print(len(cmds), 'commands')
