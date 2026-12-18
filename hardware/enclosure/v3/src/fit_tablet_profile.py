# Refit the v3 enclosure to the Yoga Tab 3 8 edge-on profile measured by the desk test stand
# (hardware/yoga-tab3-test-stand/tablet_profile.py, fit prints of 13 Dec 2026).
#
# Run: python fit_tablet_profile.py <in commands.json> <out commands.json>
# Input is the pre-refit wall-enclosure-v3-commands.json (kept in backup-2026-12-14-before-fitted-profile).
#
# What it changes:
#   - Tablet (reference): the Fusion STEP (20 mm barrel) is replaced by an extruded dummy of the fitted
#     profile: 146 mm deep, 22.85 mm barrel, back 9.05 mm at the flare and 4.45 mm at the far edge,
#     23 mm concave sweep into the barrel.
#   - Back plates: a recess behind the barrel so the barrel keeps the same 1.0 mm foam gap the old
#     design had (floor at z = -23.85, plate 1.95 mm thick there).
#   - Barrel foam pads move into that recess; slab pillars and their pads are re-heighted to the
#     sloping back, 1.0 mm gap.
#   - Power button mechanism, headphone jack: moved onto the new barrel axis (y 70.75, z -11.425).
#   - Micro-USB plug and lead: z moved to mid-thickness of the new section at the port.
import json, math, sys
from shapely.geometry import Point, Polygon, LineString

# ---- fitted profile (same construction as tablet_profile.py) ----
k, add = 1.15, 1.0
W = 146.0
D = 19.0*k+add; R_B = D/2
T_EDGE = 3.0*k+add; T_FLARE = 7.0*k+add; X_FLARE = 30.0*k
R_SWEEP = 20.0*k; R_EDGE = 1.4*k+add/2
barrel = Point(R_B, R_B).buffer(R_B, quad_segs=64)
slope = (T_FLARE-T_EDGE)/(W-X_FLARE)
u_at = lambda x: T_EDGE+(W-x)*slope
tab = barrel.union(Polygon([(R_B, 0), (W, 0), (W, T_EDGE), (R_B, u_at(R_B))]))
tab = tab.buffer(R_SWEEP, quad_segs=64).buffer(-R_SWEEP, quad_segs=64)
tab = tab.buffer(-R_EDGE, quad_segs=32).buffer(R_EDGE, quad_segs=32)

TOP = 82.175                       # world y of the barrel-side edge (tablet_top)
YR, ZP = TOP-R_B, -R_B             # barrel axis in world: y 70.75, z -11.425
GAP = 1.0                          # tablet to plate/pillar gap, as the old design (foam 1.5-2 mm squeezed)

def depth(y):                      # tablet depth behind the glass at world y
    s = tab.intersection(LineString([(TOP-y, -1), (TOP-y, 40)]))
    return s.bounds[3]

profile_pts = [[round(TOP-x, 3), round(-y, 3)] for x, y in list(tab.simplify(0.03).exterior.coords)[:-1]]

src, dst = sys.argv[1], sys.argv[2]
doc = json.load(open(src)); cmds = doc['commands']
byname = {c['params'].get('name'): c for c in cmds if c['params'].get('name')}
P = lambda n: byname[n]['params']

# ---- parameters ----
USB_Z_OLD, USB_Z = -3.0, -round(depth(57.175)/2, 2)
for c in cmds[:11]:
    p = c['params']
    if p['name'] == 'tablet_h': p['comment'] = "tablet height (Lenovo PSREF 146). Edge-on section from the desk stand fit prints: barrel 22.85, back 9.05 at the flare, 4.45 at the far edge"
    if p['name'] in ('button_y', 'jack_y'): p['expression'] = f"{YR:.3f} mm"
    if p['name'] in ('button_z', 'jack_z'): p['expression'] = f"{ZP:.3f} mm"
    if p['name'] == 'button_z': p['comment'] = "power button z (barrel axis, 22.85 mm barrel)"
    if p['name'] == 'usb_z':
        p['expression'] = f"{USB_Z} mm"
        p['comment'] = "micro-USB port z: mid-thickness of the fitted section at usb_y. Approximate"

# ---- tablet: fitted dummy in place of the Fusion STEP and its squeeze cuts ----
i0 = next(i for i, c in enumerate(cmds) if c['command'] == 'file.insert_step')
assert [c['params'].get('name') for c in cmds[i0+1:i0+6]] == ['TabletJoin', 'Tablet (reference)', 'SqueezeEndL', 'SqueezeEndR', 'SqueezeFar']
dummy = [
    {"command": "sketch.create", "params": {"name": "Tablet profile (fitted)", "plane": {"origin": [-105, 0, 0], "x_dir": [0, 1, 0], "y_dir": [0, 0, 1]}}},
    {"command": "sketch.line", "params": {"points": profile_pts, "closed": True, "infer": False}},
    {"command": "sketch.finish", "params": {}},
    {"command": "solid.extrude", "params": {"name": "Tablet (fitted dummy)", "sketch": "Tablet profile (fitted)", "distance": "tablet_w", "direction": "positive", "operation": "new", "body_name": "Tablet (reference)"}},
]
cmds[i0:i0+6] = dummy

# ---- back plates: recess behind the barrel ----
Z_REC = -(D+GAP)                                  # -23.85
Y_REC0, Y_REC1 = 60.5, 81.0                       # barrel is deeper than 20 mm (old flat face - gap) from y 63.2 to 78.3
recess = {"command": "solid.box", "params": {"name": "Fit BarrelRecess", "corner": [-106.5, Y_REC0, round(Z_REC, 3)], "length": "213", "width": str(Y_REC1-Y_REC0), "height": str(round(-21+0.1-Z_REC, 3)), "operation": "cut", "targets": ["Back plate left", "Back plate right"]}}
j = next(i for i, c in enumerate(cmds) if c['params'].get('name') == 'FixA foam front left')
cmds.insert(j, recess)
# Boss 2 (-104.5, 35) sits behind the tablet; its 45 degree print web rises to z -7.3 at the pocket wall,
# which the thicker back (8.9 mm at y 39.5) now nearly touches. Flatten the web 1 mm behind the back.
Z_WEB = -(depth(40.5)+GAP)
trim = {"command": "solid.box", "params": {"name": "Fit Boss2WebTrim", "corner": [-106.5, 29.5, round(Z_WEB, 3)], "length": "7.5", "width": "11", "height": str(round(0.9-Z_WEB, 3)), "operation": "cut", "targets": ["Frame left"]}}
cmds.insert(j, trim)

# ---- foam: barrel pads into the recess, slab pillars and pads to the sloping back ----
for n in ('FixA foam barrel back A', 'FixA foam barrel back B'):
    p = P(n); p['corner'] = [p['corner'][0], round(YR-3, 3), round(Z_REC, 3)]
pillars = {'B1Pillar1': (20, 'FixA foam slab back 1'), 'FixA B1Pillar2': (-58, 'FixA foam slab back 2'),
           'B2Pillar1': (20, 'FixA foam slab back 3'), 'B2Pillar2': (-50, 'FixA foam slab back 4')}
report = {}
for n, (y, pad) in pillars.items():
    top = -(max(depth(y+5), depth(y-5))+GAP)       # pillar is 5 mm in radius
    P(n)['height'] = str(round(top+21.1, 3))
    pp = P(pad); pp['corner'] = [pp['corner'][0], pp['corner'][1], round(top, 3)]
    report[n] = round(top, 3)

# ---- power button mechanism onto the new barrel axis (gen_b.py formulas, YR/ZP replaced) ----
K25 = math.tan(math.radians(25)); XT = 122.0
xr = lambda y, off=0.0: XT+off-K25*(y-YR)
TT, TB = YR+2.3, YR-3.2
XL_T = xr(TT, 0.05); XP = XL_T+2.1
YFLOOR, YFACE, YFL = 83.9, 91.675, 89.275
assert abs(XP-P('FixB BtnGuideBore')['base'][0]) < 1e-6
def setz(n, z=ZP): b = P(n)['base']; P(n)['base'] = [b[0], b[1], z]
P('FixB BtnBlock').update(corner=[105.6, round(YR-9.3, 4), -21], width=str(round(84.2-(YR-9.3), 4)))
P('FixB BtnCavity').update(corner=[108.0, round(YR-6.5, 4), -21.1], height=str(round(ZP+3.1+21.1, 4)))
P('FixB BtnRodBore')['base'] = [105.0, YR, ZP]
P('FixB BtnGuideBore').update(base=[XP, round(YR+5.3, 4), ZP], height=str(round(YFLOOR-(YR+5.3)+0.2, 4)))
for n in ('FixB BtnWideBore', 'FixB RingPilot-9', 'FixB RingPilot9', 'FixB PlungerNeck', 'FixB PlungerFlange',
          'FixB RingHole', 'FixB RingScrew-9', 'FixB RingScrew9', 'FixB SpringBlank', 'FixB SpringBore'): setz(n)
P('FixB PinRod')['base'] = [105.45, YR, ZP]
P('FixB PinBlock')['corner'] = [113.9, round(YR-5.2, 4), round(ZP-2, 4)]
P('FixB PlungerStem').update(base=[XP, round(TT-0.1, 4), ZP], height=str(round(YFL-TT+0.2, 4)))
c = P('FixB PlungerTooth')['corner']; P('FixB PlungerTooth')['corner'] = [c[0], round(TB, 4), round(ZP-1.2, 4)]
c = P('FixB RingBar')['corner']; P('FixB RingBar')['corner'] = [c[0], c[1], round(ZP-5, 4)]
P('FixB PinSpringBlank')['base'] = [108.0, YR, ZP]
P('FixB PinSpringBore')['base'] = [107.9, YR, ZP]
P('FixB BtnPad')['corner'] = [108.4, round(YR-6.3, 4), round(ZP-11.1, 4)]

# ---- micro-USB lead: start at the new port height, blend into the old run at z -10.02 ----
LEAD = "Micro-USB lead (reference)"
ZEND = P(LEAD+" seg10")['base'][2]
def mz(z):
    w = min(max((z-ZEND)/(USB_Z_OLD-ZEND), 0.0), 1.0)
    return z+(USB_Z-USB_Z_OLD)*w
for c in cmds:
    p = c['params']; n = p.get('name', '')
    if not n.startswith(LEAD): continue
    if c['command'] == 'solid.sphere':
        a = p['center']; p['center'] = [a[0], a[1], mz(a[2])]
    elif c['command'] == 'solid.cylinder':
        b, ax, h = p['base'], p['axis'], float(p['height'])
        e = [b[i]+ax[i]*h for i in range(3)]
        b2 = [b[0], b[1], mz(b[2])]; e2 = [e[0], e[1], mz(e[2])]
        d = [e2[i]-b2[i] for i in range(3)]; L = math.sqrt(sum(v*v for v in d))
        p['base'] = b2; p['axis'] = [v/L for v in d]; p['height'] = str(round(L, 4))

# ---- the current SolidCraft refuses `name` on body.print_face ----
for c in cmds:
    if c['command'] == 'body.print_face': c['params'].pop('name', None)

json.dump(doc, open(dst, 'w'), indent=1)
print("barrel axis y,z", round(YR, 3), round(ZP, 3), "recess floor", round(Z_REC, 3), "usb_z", USB_Z)
print("pillar tops", report)
print("depth at y 63.2/70.75/78.3:", [round(depth(y), 3) for y in (63.2, 70.75, 78.3)], "at recess edges 60.5/81:", round(depth(60.5), 2), round(depth(81.0), 2))
print(len(cmds), "commands")
