# Turn the v3 wall enclosure's split frame and split back plate into one-piece parts.
# The Creality K2 Plus (350 x 350 mm bed, 18 Dec 2026) takes the 303.5 x 165 mm frame and plate whole,
# so neither needs cutting in two any more.
#
# Run: python one_piece.py <in commands.json> <out commands.json>
# Input is the split wall-enclosure-v3-commands.json (kept in backup-2026-12-18-before-split-removal).
#
# What it changes (all matched by feature name; the script fails loudly if one is missing):
#   Frame:
#     - FrameCopy, CutRightHalf, CutLeftHalf are dropped, so "Frame whole" stays one body and is renamed "Frame".
#     - The seam pins and holes (SeamPin/SeamHole, FixA SeamPinB/SeamHoleB) are dropped.
#     - SeamRevealTop/SeamRevealBot (0.8 mm grooves at x = 0 that hid the split line) are dropped.
#       SeamReveal at x = 127 (design line beside the oak strip) stays.
#   Back plate:
#     - B1Block now spans the whole width (303.5 mm, x -114.5 to 189) and is the body "Back plate".
#     - B1Corners rounds all four outer vertical corners (r 14).
#     - The lap tabs and the whole second plate (B1TabA/B, B2Block, B2Corners, B2PocketA/B) are dropped.
#   Every reference to the old halves (Frame left/right, Back plate left/right) points to Frame / Back plate,
#   lists are de-duplicated, the print-face picks are one per part, and the assembly and colour lists use the
#   new names.
import json, sys

src, dst = sys.argv[1], sys.argv[2]
cmds = json.load(open(src))['commands']

def find(name):
    hits = [c for c in cmds if c['params'].get('name') == name]
    assert len(hits) == 1, f'{name}: {len(hits)} matches'
    return hits[0]

DROP = ['FrameCopy', 'CutRightHalf', 'CutLeftHalf',
        'SeamPin_87.675_-10', 'SeamHole_87.675_-10', 'SeamPin_87.675_-17', 'SeamHole_87.675_-17',
        'FixA SeamPinB_-10', 'FixA SeamHoleB_-10', 'FixA SeamPinB_-17', 'FixA SeamHoleB_-17',
        'SeamRevealTop', 'SeamRevealBot',
        'B1TabA', 'B1TabB', 'B2Block', 'B2Corners', 'B2PocketA', 'B2PocketB']
drop_ids = set()
for n in DROP:
    drop_ids.add(id(find(n)))
find('SeamReveal'); find('B1Corners')

# rename Frame whole -> Frame
ren = [c for c in cmds if c['command'] == 'body.rename' and c['params'].get('body') == 'Frame whole'
       and c['params'].get('name') == 'Frame right']
assert len(ren) == 1
ren[0]['params']['name'] = 'Frame'

# back plate block and corners
b1 = find('B1Block')['params']
assert b1['length'] == '174.5' and b1['body_name'] == 'Back plate left'
b1['length'] = '303.5'; b1['body_name'] = 'Back plate'
bc = find('B1Corners')['params']
assert len(bc['edges']) == 2
bc['edges'] += [[189.0, -73.325, -23], [189.0, 91.675, -23]]

cmds = [c for c in cmds if id(c) not in drop_ids]

# print faces: keep one per new part
pf = [c for c in cmds if c['command'] == 'body.print_face'
      and c['params']['body'] in ('Frame left', 'Frame right', 'Back plate left', 'Back plate right')]
assert len(pf) == 4
for c in pf:
    if c['params']['body'].startswith('Frame'):
        c['params'].update(body='Frame', point=[60, -67.3, 5.0])
    else:
        c['params'].update(body='Back plate', point=[-60, -30, -25.8])
seen = set(); out = []
for c in cmds:
    if c in pf:
        k = c['params']['body']
        if k in seen: continue
        seen.add(k)
    out.append(c)
cmds = out

MAP = {'Frame left': 'Frame', 'Frame right': 'Frame', 'Back plate left': 'Back plate', 'Back plate right': 'Back plate'}
def fix(v):
    if isinstance(v, str): return MAP.get(v, v)
    if isinstance(v, list):
        r = []
        for x in (fix(x) for x in v):
            if isinstance(x, str) and x in r: continue
            r.append(x)
        return r
    if isinstance(v, dict): return {k: fix(x) for k, x in v.items()}
    return v
cmds = [fix(c) for c in cmds]

# final checks
text = json.dumps(cmds)
for bad in ('Frame left', 'Frame right', 'Back plate left', 'Back plate right'):
    assert bad not in text, bad
import re
assert not [m for m in re.findall(r'[A-Za-z_ ]*Seam[A-Za-z_]*', text) if m.strip() != 'SeamReveal'], 'seam left'
json.dump({'commands': cmds}, open(dst, 'w'), indent=1)
print(len(cmds), 'commands')
