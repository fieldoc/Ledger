# Short right end ribs (18 Dec 2026): on the first test print FixA RibR_A / RibR_B (24 mm deep, z -21..3) stopped the tablet
# swinging into the frame and had to be snapped off. The tablet's edge at those ribs is only 4.6 to 7.6 mm thick, so the
# ribs now reach back only to the tablet's back face plus 1 mm, with a 2 mm 45 degree lead-in on the back edge, tablet side.
# Run: python short_end_ribs.py <in commands.json> <out commands.json>   (after premium_face.py)
#
# Tablet back face (the "Tablet (fitted dummy)" profile's long straight back edge, from y 44.187 z -9.093 to y -61.909 z -4.53):
# z = -9.093 + (y - 44.187) * (4.563 / -106.096). Deepest over each rib's y range (the wedge gets thinner toward -y):
#   RibR_A y -20..10  : deepest at y 10  -> z -7.62 -> rib back at z -8.62 (z -8.62..3, 11.62 tall)
#   RibR_B y -60..-30 : deepest at y -30 -> z -5.90 -> rib back at z -6.90 (z -6.90..3, 9.90 tall)
# The front end (z 3), x 105.2..108.9 and the y ranges are unchanged. Left ribs and foam are not touched.
import json, sys
src, dst = sys.argv[1], sys.argv[2]
cmds = json.load(open(src))['commands']

def idx(name):
    h = [i for i, c in enumerate(cmds) if c['params'].get('name') == name]
    assert len(h) == 1, f'{name}: {len(h)}'
    return h[0]

def back_z(y): return -9.093 + (y - 44.187) * (4.563 / -106.096)

CH = 2.0
for nm, y0, y1 in (('FixA RibR_A', -20, 10), ('FixA RibR_B', -60, -30)):
    i = idx(nm); p = cmds[i]['params']
    assert p['corner'] == [105.2, y0, -21] and p['height'] == '24' and p['width'] == '30' and p['length'] == '3.7'
    zb = round(min(back_z(y0), back_z(y1)) - 1.0 - 0.005, 2)   # deepest tablet back face, minus 1 mm, rounded outward
    p['corner'][2] = zb
    p['height'] = str(round(3 - zb, 2))
    cmds.insert(i + 1, {'command': 'solid.chamfer', 'params': {
        'name': 'SR LeadIn ' + nm[-1], 'body': 'Frame', 'edges': [[105.2, (y0 + y1) / 2, zb]], 'distance': str(CH)}})
    print(nm, 'z', zb, 'to 3')
json.dump({'commands': cmds}, open(dst, 'w'), indent=1)
