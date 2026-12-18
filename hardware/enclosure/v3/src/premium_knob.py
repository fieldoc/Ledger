# Replace the EC11 encoder and its 33 mm knob with the premium damped knob, which also presses in to click
# (18 Dec 2026).
# Run: python premium_knob.py <in commands.json> <out commands.json>
# Input is the command list after power_button.py. Everything is matched by feature name and asserted.
#
# Knob axis x 158.5, y 4.675, along z (as before). Front face of the frame z 5, oak face z 2.5, oak back z -5.4,
# back plate inside face z -21. Positions below are at rest (not pressed).
#
# What it does:
#   - A 37 mm knurled aluminium knob, 16 mm tall (80 V grooves), inside the oak window, stands 0.5 mm off the front face (z 5.5..27.5). Its underside
#     has a ring groove (r 7.7..15.3, 8.5 deep) that runs round a printed grease collar with 0.3 mm gaps on both
#     sides, filled with damping grease (Nyogel 767A). Its grub screw faces the floor, out of sight.
#   - A printed housing (r 20.5, flat at x 178 for the USB-C lead, z -20.7..-5.4) sits behind the oak in place of
#     the encoder bracket, with a boss (r 7.5) through a 15.9 mm (5/8 in) hole in the oak, standing 0.5 mm proud of
#     the oak face. It holds two MR106ZZ bearings (6 x 10 x 3) 8.9 mm apart, a wave washer between them for preload,
#     and the AS5600 board in a recess in its back face.
#   - The grease collar sits on the end of the boss, located by a spigot in the bearing pocket and turned against
#     by two tabs in two slots, so it moves with the housing and cannot turn. It clears the oak by 0.5 mm. Two small
#     grooves stop grease creeping to the bearing or out under the knob.
#   - Click: the housing slides along z on two guide pins printed on the back plate (r 2.0 in r 2.3 holes, as FDM holes print small). Two
#     springs (the power button's spring: 6.0 OD, 0.4 wire, 8 free, about 0.35 N/mm) push it forward against the
#     back of the oak, which in turn holds the oak against the frame lip. Pressing the knob pushes the whole unit
#     back 0.3 mm, until the housing's back face meets the back plate. On the way the AS5600 board's back presses
#     a 6 x 6 mm tactile switch (0.05 mm slack, then 0.25 mm of its travel) set in a pocket in the back plate on the knob's axis, so the press is straight, with
#     no tilt. About 2.2 N holds the unit forward; about 4 N clicks it.
#   - The 6 mm steel shaft (z -13.1..22) carries the knob (M3 grub screw on a flat), a 3.5 mm brass spacer that
#     pushes the top bearing's inner ring, and an aluminium magnet hub below the bottom bearing (M2.5 grub screw on
#     a flat, through an access hole in the housing). The diametric 6 x 2.5 magnet sits in the hub 1.0 mm below the
#     steel shaft end and 1.0 mm above the AS5600 chip; magnet and chip move together when the knob is pressed.
#   - Preload: the hub pushes the bottom inner ring up and the knob (through the spacer) pushes the top inner ring
#     down, squeezing the wave washer between the outer rings. Set it by pressing the knob down while tightening
#     its grub screw.
#   - The shell's own ESP32 and cradle stay and read the AS5600 and the switch (sensor wires through a channel in
#     the housing's back, switch wires in a channel in the back plate). The ESP32's USB-C lead is rerouted round the
#     housing at x 180.45.
#   - The four oak foam pads are gone: the housing itself holds the oak.
# Deleted: EncBody, EncBushing, EncShaft, EncNutRing, EncNutBore, KnobBlank, KnobEdge, KnobBore, KnobSetScrew,
#   KnobKnurl, KnobKnurls, BracketPlate, BracketPillar1-4, BracketEncHole, BracketInsert1-4, B2brkHole1-4,
#   B2brkCbore1-4, oak back 1-4, the Encoder bracket print face (bodies "Encoder EC11 (reference)",
#   "Encoder nut (reference)", "Knob (reference)", "Encoder bracket", "Foam oak back 1-4").
# Changed: OakShaftHole (r 3.7 -> 7.95), the ESP32 USB-C lead and the encoder wires (rerouted, now
#   "Sensor wires (reference)"), component and colour lists.
# Joints: the back plate is grounded; the housing and the parts that stay still with it slide on "Knob press"
#   (0 to 0.3 mm back), and the shaft and everything on it turn on "Knob rotation".
import json, sys

src, dst = sys.argv[1], sys.argv[2]
cmds = json.load(open(src))['commands']
AX, AY = 158.5, 4.675
TRAVEL = 0.6          # press travel at nominal oak thickness, housing back face to back plate
SW_PRESS = 0.25       # how far a full press pushes the switch button (its travel is about 0.25 +- 0.1)
# so the switch is SW_GAP = TRAVEL - SW_PRESS = 0.35 below the board at rest: the oak can be about 0.3 mm thinner or
# thicker than 7.9 and the knob still clicks
PIN_DY = 16.0         # guide pins and springs at (AX, AY +- PIN_DY)
PIN_R = 2.25          # guide pin radius; holes 0.25 bigger, as FDM holes print small
PIN_TOP = -8.0        # pin tips, for about 12.4 mm of engagement so a press near the rim does not jam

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
def cyl(name, x, y, z, r, h, op, body=None, axis=(0, 0, 1)):
    p = dict(name=name, base=[x, y, z], axis=list(axis), radius=f'{r:g}', height=f'{h:g}', operation=op)
    if op == 'new': p['body_name'] = body
    else: p['targets'] = [body]
    return cmd('solid.cylinder', **p)
def box(name, x, y, z, l, w, h, op, body):
    p = dict(name=name, corner=[x, y, z], length=f'{l:g}', width=f'{w:g}', height=f'{h:g}', operation=op)
    if op == 'new': p['body_name'] = body
    else: p['targets'] = [body]
    return cmd('solid.box', **p)
def ring_cut(name, body, z, r_in, r_out, h):
    # an annular groove: a tube tool cut from the body
    tool = 'tool_' + name.replace(' ', '_')
    return [cyl(name + ' tool', AX, AY, z, r_out, h, 'new', tool),
            cyl(name + ' tool bore', AX, AY, z - 0.1, r_in, h + 0.2, 'cut', tool),
            cmd('solid.combine', name=name, target=body, tools=[tool], operation='cut')]
def cable(prefix, body, pts, r):
    # cylinders along a polyline with a sphere at each bend, as the shell's other cables are drawn
    out = []
    for k in range(len(pts) - 1):
        a, b = pts[k], pts[k + 1]
        d = [b[j] - a[j] for j in range(3)]
        L = sum(v * v for v in d) ** 0.5
        p = dict(name=f'{prefix} seg{k}', base=list(a), axis=[v / L for v in d], radius=str(r),
                 height=f'{L:.4f}', operation='new' if k == 0 else 'join')
        if k == 0: p['body_name'] = body
        else: p['targets'] = [body]
        out.append(cmd('solid.cylinder', **p))
        if k < len(pts) - 2:
            out.append(cmd('solid.sphere', name=f'{prefix} joint{k + 1}', center=list(b), radius=str(r + 0.05),
                           operation='join', targets=[body]))
    return out

OLD = ['EncBody', 'EncBushing', 'EncShaft', 'EncNutRing', 'EncNutBore', 'KnobBlank', 'KnobEdge', 'KnobBore',
       'KnobSetScrew', 'KnobKnurl', 'KnobKnurls', 'BracketPlate', 'BracketEncHole'] + \
      [f'BracketPillar{i}' for i in range(1, 5)] + [f'BracketInsert{i}' for i in range(1, 5)]
for n in OLD + [f'B2brkHole{i}' for i in range(1, 5)] + [f'B2brkCbore{i}' for i in range(1, 5)] + \
         [f'oak back {i}' for i in range(1, 5)]:
    idx(n)
assert not [c for c in cmds if c['params'].get('name', '').startswith('PK ')]
s = find('EncShaft'); eq(s['base'][0], AX); eq(s['base'][1], AY)
r = find('EncoderPinRelief'); eq(r['corner'][2], -23.4)   # the switch pocket sits inside this relief

# 1. back plate: the bracket's four screw holes go; two guide pins, the switch pocket and its wire channel come
PB = 'Back plate'
plate = [cyl(f'PK GuidePin{i}', AX, AY + sy * PIN_DY, -21.05, PIN_R, PIN_TOP + 21.05, 'join', PB) for i, sy in ((1, 1), (2, -1))]
plate += [cmd('solid.chamfer', name=f'PK GuidePinTip{i}', body=PB, edges=[[AX + PIN_R, AY + sy * PIN_DY, PIN_TOP]], distance='0.5')
          for i, sy in ((1, 1), (2, -1))]
# switch: body on the pocket floor (0.85 mm of plate left under it), button top SW_TOP
SW_TOP = -21.0 + 0.1 + SW_PRESS                     # board back is 0.1 above the housing back; full press = SW_PRESS
plate += [box('PK SwitchPocket', AX - 3.15, AY - 3.15, SW_TOP - 4.3, 6.3, 6.3, 4.3 - 0.25, 'cut', PB),
          box('PK SwitchWireA', 151.5, AY - 1.0, -22.6, 4.0, 2.0, 1.7, 'cut', PB),
          box('PK SwitchWireB', 151.5, AY - 1.0, -22.6, 2.0, 22.5, 1.7, 'cut', PB)]
replace('B2brkHole1', plate)
for n in ['B2brkCbore1'] + [f'B2brk{k}{i}' for i in range(2, 5) for k in ('Hole', 'Cbore')]:
    drop(n)

# 2. oak: 15.9 mm (5/8 in) hole for the housing boss
h = find('OakShaftHole'); eq(h['radius'], 3.7); h['radius'] = '7.95'

# 3. the knob unit, in place of the encoder, its nut, the old knob and the bracket
H, C, K = 'Knob housing', 'Grease collar', 'Knob'
ZB = -21.0 + TRAVEL   # housing back face at rest, -20.4
BT = 3.8              # boss end (front of the housing)
KB = 6.3              # underside of the knob, 1.3 mm off the frame face
KR, KH = 18.5, 16.0   # knob radius and height: 37 mm across, inside the 42 mm oak window with 2.5 mm of oak each side
unit = []
# housing (printed PETG, back face down). Bearing stack, back to front: bottom bearing seated against the web's
# back face (z -6.1), web (z -6.1..-1.0), wave washer on the web's front face, top bearing floating on it.
unit += [cyl('PK Housing', AX, AY, ZB, 20.5, -5.4 - ZB, 'new', H),
         cyl('PK HousingBoss', AX, AY, -5.4, 7.5, BT + 5.4, 'join', H),
         cmd('solid.chamfer', name='PK HousingEdge', body=H, edges=[[AX - 20.5, AY, -5.4]], distance='1.0'),
         box('PK HousingFlat', AX + 19.5, AY - 25.0, -21.5, 5.0, 50.0, 17.0, 'cut', H),
         cyl('PK TopPocket', AX, AY, -1.0, 5.1, BT + 1.1, 'cut', H),        # slip fit: this bearing floats on the washer
         cyl('PK Ledge', AX, AY, -6.2, 4.2, 5.3, 'cut', H),
         cyl('PK BottomPocket', AX, AY, -9.1, 5.05, 3.0, 'cut', H),
         cyl('PK HousingHubBore', AX, AY, ZB + 1.0, 6.5, -9.1 - ZB - 1.0, 'cut', H),
         # the board is glued forward against a 1.75 mm ledge round its edge, with 1.25 mm of room over the rest of
         # it for its small parts; its back sits 0.1 mm inside the housing's back face
         box('PK BoardRecess', AX - 11.75, AY - 11.75, ZB - 0.1, 23.5, 23.5, 1.8, 'cut', H),
         box('PK BoardClearance', AX - 10.0, AY - 10.0, ZB + 1.65, 20.0, 20.0, 1.3, 'cut', H),
         box('PK WireChannel', 150.0, AY + 10.825, ZB - 0.1, 4.0, 12.0, 4.1, 'cut', H),
         box('PK KeySlot1', AX + 5.0, AY - 1.5, BT - 1.0, 2.6, 3.0, 1.1, 'cut', H),
         box('PK KeySlot2', AX - 7.6, AY - 1.5, BT - 1.0, 2.6, 3.0, 1.1, 'cut', H),
         cyl('PK GrubAccess', AX + 6.0, AY, -11.1, 1.6, 16.0, 'cut', H, axis=(1, 0, 0))]
for i, sy in ((1, 1), (2, -1)):
    unit += [cyl(f'PK GuideHole{i}', AX, AY + sy * PIN_DY, ZB - 0.1, PIN_R + 0.25, -6.4 - ZB + 0.1, 'cut', H),
             cyl(f'PK SpringPocket{i}', AX, AY + sy * PIN_DY, ZB - 0.1, 3.25, 4.6, 'cut', H)]
# grease collar (printed, ring top down): base on the boss end, spigot in the bearing pocket, two key tabs
unit += [cyl('PK CollarBase', AX, AY, BT, 15.0, 1.5, 'new', C),
         cyl('PK CollarSpigot', AX, AY, BT - 0.5, 4.8, 0.55, 'join', C),
         cyl('PK CollarRing', AX, AY, BT + 1.5, 15.0, 8.5, 'join', C),
         cyl('PK CollarRingBore', AX, AY, BT + 1.5, 8.0, 8.6, 'cut', C),
         cyl('PK CollarBore', AX, AY, BT - 0.6, 3.9, 2.2, 'cut', C),
         box('PK CollarTab1', AX + 5.3, AY - 1.3, BT - 0.9, 2.0, 2.6, 0.95, 'join', C),
         box('PK CollarTab2', AX - 7.3, AY - 1.3, BT - 0.9, 2.0, 2.6, 0.95, 'join', C)]
unit += ring_cut('PK CollarInnerTrap', C, BT + 0.9, 3.85, 7.0, 0.65)
unit += ring_cut('PK CollarOuterTrap', C, BT + 2.6, 14.4, 15.1, 0.8)
unit += [cmd('solid.chamfer', name='PK CollarTipEdges', body=C, edges=[[AX + 15.0, AY, BT + 10.0], [AX + 8.0, AY, BT + 10.0]],
             distance='0.4')]
# knob (machined aluminium): skirt, ring groove, hub, blind bore, knurl; grub screw faces the floor (-y)
unit += [cyl('PK KnobBlank', AX, AY, KB, KR, KH, 'new', K),
         cyl('PK KnobGroove', AX, AY, KB - 0.1, 15.3, 8.6, 'cut', K),
         cyl('PK KnobHub', AX, AY, KB, 7.7, 8.6, 'join', K),
         cyl('PK KnobBore', AX, AY, KB - 0.1, 3.015, KH - 2.4 + 0.1, 'cut', K),
         cmd('solid.chamfer', name='PK KnobTopEdge', body=K, edges=[[AX + KR, AY, KB + KH]], distance='0.6'),
         cmd('solid.chamfer', name='PK KnobBottomEdge', body=K, edges=[[AX + KR, AY, KB]], distance='0.4'),
         cyl('PK KnobGrubHole', AX, AY, KB + 11.0, 1.5, 30.0, 'cut', K, axis=(0, -1, 0)),
         cmd('sketch.create', name='PK Knurl profile', plane={'origin': [0, 0, KB + 2.5], 'x_dir': [1, 0, 0], 'y_dir': [0, 1, 0]}),
         cmd('sketch.line', points=[[AX + KR - 0.45, AY], [AX + KR + 0.3, AY + 0.55], [AX + KR + 0.3, AY - 0.55], [AX + KR - 0.45, AY]]),
         cmd('sketch.finish'),
         cmd('solid.extrude', name='PK KnobKnurl', sketch='PK Knurl profile', distance=f'{KH - 5.0:g}', direction='positive',
             operation='cut', targets=[K]),
         cmd('solid.pattern.circular', name='PK KnobKnurls', features=['PK KnobKnurl'], count='80',
             axis={'origin': [AX, AY, 0], 'dir': [0, 0, 1]})]
# shaft (6 mm stainless, two 0.5 mm flats), spacer (brass), magnet hub (aluminium), grub screws, magnet.
# Hub -16.2..-9.4 with a boss to -9.1 on the bottom bearing's inner ring; magnet face 1.0 mm above the chip,
# 1.0 mm of aluminium between the magnet and the shaft end (-12.7).
unit += [cyl('PK Shaft', AX, AY, -12.7, 3.0, KB + KH - 2.9 + 12.7, 'new', 'Knob shaft'),
         box('PK ShaftKnobFlat', AX - 3.5, AY - 3.5, KB + 4.5, 7.0, 1.0, KH - 7.3, 'cut', 'Knob shaft'),
         box('PK ShaftHubFlat', AX + 2.5, AY - 3.5, -12.8, 1.0, 7.0, 3.25, 'cut', 'Knob shaft'),
         cyl('PK Spacer', AX, AY, 2.8, 3.5, KB - 2.8, 'new', 'Knob spacer'),
         cyl('PK SpacerBore', AX, AY, 2.7, 3.05, KB - 2.6, 'cut', 'Knob spacer'),
         cyl('PK Hub', AX, AY, -16.2, 6.0, 6.8, 'new', 'Magnet hub'),
         cyl('PK HubBoss', AX, AY, -9.4, 3.6, 0.3, 'join', 'Magnet hub'),
         cyl('PK HubBore', AX, AY, -12.7, 3.015, 3.7, 'cut', 'Magnet hub'),
         cyl('PK HubMagnetPocket', AX, AY, -16.3, 3.0, 2.6, 'cut', 'Magnet hub'),
         cyl('PK HubGrubHole', AX + 2.0, AY, -11.1, 1.25, 4.2, 'cut', 'Magnet hub', axis=(1, 0, 0)),
         cyl('PK KnobGrub', AX, AY - 2.5, KB + 11.0, 1.5, 3.5, 'new', 'Knob grub screw (reference)', axis=(0, -1, 0)),
         cyl('PK HubGrub', AX + 2.5, AY, -11.1, 1.25, 3.5, 'new', 'Hub grub screw (reference)', axis=(1, 0, 0)),
         cyl('PK Magnet', AX, AY, -16.2, 3.0, 2.5, 'new', 'Magnet (reference)')]
# MR106ZZ bearings (6 x 10 x 3): inner ring turns with the shaft, outer ring (with its shields) stays
for tag, z0 in (('Top', -0.2), ('Bottom', -9.1)):
    unit += [cyl(f'PK {tag}Inner', AX, AY, z0, 3.65, 3.0, 'new', f'{tag} bearing inner ring (reference)'),
             cyl(f'PK {tag}InnerBore', AX, AY, z0 - 0.1, 3.0, 3.2, 'cut', f'{tag} bearing inner ring (reference)'),
             cyl(f'PK {tag}Outer', AX, AY, z0, 5.0, 3.0, 'new', f'{tag} bearing outer ring (reference)'),
             cyl(f'PK {tag}OuterBore', AX, AY, z0 - 0.1, 3.75, 3.2, 'cut', f'{tag} bearing outer ring (reference)')]
unit += [cyl('PK WaveWasher', AX, AY, -1.0, 4.95, 0.8, 'new', 'Wave washer (reference)'),
         cyl('PK WaveWasherBore', AX, AY, -1.1, 3.9, 1.0, 'cut', 'Wave washer (reference)'),
         box('PK SensorBoard', AX - 11.5, AY - 11.5, ZB + 0.1, 23.0, 23.0, 1.6, 'new', 'AS5600 board (reference)'),
         box('PK SensorChip', AX - 2.5, AY - 2.0, ZB + 1.7, 5.0, 4.0, 1.5, 'join', 'AS5600 board (reference)'),
         # 6 x 6 x 4.3 mm tactile switch on the pocket floor; its button is SW_GAP below the board's back at rest
         box('PK SwitchBody', AX - 3.0, AY - 3.0, SW_TOP - 4.3, 6.0, 6.0, 3.5, 'new', 'Click switch (reference)'),
         cyl('PK SwitchActuator', AX, AY, SW_TOP - 0.8, 1.75, 0.8, 'join', 'Click switch (reference)')]
for i, sy in ((1, 1), (2, -1)):
    unit += [cyl(f'PK Spring{i}', AX, AY + sy * PIN_DY, -21.0, 3.0, ZB - 0.1 + 4.6 + 21.0, 'new', f'Knob spring {i} (reference)'),
             cyl(f'PK Spring{i}Bore', AX, AY + sy * PIN_DY, -21.1, 2.6, 6.0, 'cut', f'Knob spring {i} (reference)')]
replace('EncBody', unit)
for n in OLD[1:] + [f'oak back {i}' for i in range(1, 5)]:
    drop(n)

# 4. cables: the ESP32 USB-C lead goes round the housing; the sensor wires leave through the housing's channel
def cable_names(prefix): return [c['params']['name'] for c in cmds if c['params'].get('name', '').startswith(prefix + ' ')]
def swap(names, new):
    at = idx(names[0])
    for n in names: drop(n)
    cmds[at:at] = new
usb = cable_names('ESP32 USB-C lead (reference)')
assert len(usb) == 15, usb
swap(usb, cable('ESP32 USB-C lead (reference)', 'ESP32 USB-C lead (reference)',
                [(153.1, -23.825, -10.0), (176.0, -23.825, -10.0), (180.45, -19.4, -10.0),
                 (180.45, 21.0, -10.0), (172.0, 32.0, -10.0), (172.0, 48.95, -10.0)], 2.25))
enc = cable_names('Encoder wires (reference)')
assert len(enc) == 7, enc
swap(enc, cable('Sensor wires (reference)', 'Sensor wires (reference)',
                [(152.0, 16.5, -18.7), (152.0, 41.35, -18.7), (156.6, 50.35, -11.2),
                 (160.0, 55.35, -11.2)], 1.5))

# 5. print faces, components, colours
pf = [i for i, c in enumerate(cmds) if c['command'] == 'body.print_face' and c['params']['body'] == 'Encoder bracket']
assert len(pf) == 1; cmds[pf[0]:pf[0] + 1] = [
    cmd('body.print_face', body=H, point=[AX - 12.0, AY - 12.0, ZB]),
    cmd('body.print_face', body=C, point=[AX + 11.5, AY, 13.0])]
NEW = [H, C, K, 'Knob shaft', 'Knob spacer', 'Magnet hub', 'Knob grub screw (reference)', 'Hub grub screw (reference)',
       'Magnet (reference)', 'Top bearing inner ring (reference)', 'Top bearing outer ring (reference)',
       'Bottom bearing inner ring (reference)', 'Bottom bearing outer ring (reference)', 'Wave washer (reference)',
       'AS5600 board (reference)', 'Click switch (reference)', 'Knob spring 1 (reference)', 'Knob spring 2 (reference)']
FOAM = [f'Foam oak back {i}' for i in range(1, 5)]
GONE = ['Encoder EC11 (reference)', 'Encoder nut (reference)', 'Knob (reference)', 'Encoder bracket'] + FOAM
comp = [c for c in cmds if c['command'] == 'component.from_bodies']; assert len(comp) == 1
b = comp[0]['params']['bodies']
for g in GONE: b.remove(g)
b[b.index('Encoder wires (reference)')] = 'Sensor wires (reference)'
i = b.index('ESP32 cradle'); b[i:i] = NEW
colours = {c['params']['name']: c['params'] for c in cmds if c['command'] == 'appearance.assign'}
colours['Charcoal']['bodies'].remove('Encoder bracket'); colours['Charcoal']['bodies'] += [H, C]
colours['Aluminium']['bodies'] = ['Magnet hub']
colours['BrushedAluminium']['bodies'] = [K]
for f in FOAM: colours['Foam']['bodies'].remove(f)
cb = colours['Cable']['bodies']; cb[cb.index('Encoder wires (reference)')] = 'Sensor wires (reference)'
cmds += [cmd('appearance.assign', bodies=['Knob shaft', 'Top bearing inner ring (reference)', 'Top bearing outer ring (reference)',
                                          'Bottom bearing inner ring (reference)', 'Bottom bearing outer ring (reference)',
                                          'Wave washer (reference)', 'Knob spring 1 (reference)', 'Knob spring 2 (reference)'],
             color=[170, 174, 181], name='Steel'),
         cmd('appearance.assign', bodies=['Knob grub screw (reference)', 'Hub grub screw (reference)', 'Click switch (reference)'],
             color=[58, 58, 58], name='BlackOxide'),
         cmd('appearance.assign', bodies=['Knob spacer'], color=[184, 144, 46], name='Brass'),
         cmd('appearance.assign', bodies=['Magnet (reference)'], color=[208, 208, 208], name='Nickel'),
         cmd('appearance.assign', bodies=['AS5600 board (reference)'], color=[91, 44, 131], name='SensorPCB')]

# 6. joints: the back plate is grounded (with the switch on it). The housing and the parts that stay still with it
#    slide back on "Knob press" (0 to 0.3 mm); the shaft and everything on it turn on "Knob rotation".
#    The rest of the shell is unjointed, as before.
STILL = [H, C, 'Top bearing outer ring (reference)', 'Bottom bearing outer ring (reference)', 'Wave washer (reference)',
         'AS5600 board (reference)']
TURN = ['Knob shaft', K, 'Knob spacer', 'Magnet hub', 'Knob grub screw (reference)', 'Hub grub screw (reference)',
        'Magnet (reference)', 'Top bearing inner ring (reference)', 'Bottom bearing inner ring (reference)']
org = {'point': [AX, AY, 0], 'z': [0, 0, 1], 'x': [1, 0, 0]}
cmds += [cmd('occurrence.ground', occurrence=PB + ':1'),
         cmd('joint.rigid_group', occurrences=[PB + ':1', 'Click switch (reference):1']),
         cmd('joint.rigid_group', occurrences=[n + ':1' for n in STILL]),
         cmd('joint.rigid_group', occurrences=[n + ':1' for n in TURN]),
         cmd('joint.create', type='slider', name='Knob press', a=dict(occurrence=PB + ':1', **org),
             b=dict(occurrence=H + ':1', **org), flip=True, limits=[[-TRAVEL, 0]]),
         cmd('joint.create', type='revolute', name='Knob rotation', a=dict(occurrence=H + ':1', **org),
             b=dict(occurrence='Knob shaft:1', **org), flip=True)]

text = json.dumps(cmds)
for g in GONE + ['Encoder wires (reference)']:
    assert g not in text, g
json.dump({'commands': cmds}, open(dst, 'w'), indent=1)
print(len(cmds), 'commands')
