"""Lenovo Yoga Tab 3 8 (YT3-850F) edge-on profile, as fitted by test prints.
Width from Lenovo's spec sheet (146 mm). Thicknesses are the photo-read values
x 1.15 + 1 mm, from two fit prints (13 Dec 2026): 110% was too tight, 115% was
still ~1 mm tight in thickness and ~25 mm too long."""
import json, sys
from shapely.geometry import Point, Polygon, box
k=1.15; add=1.0
W=146.0                       # spec width; the 115% print was ~22 mm too long
D=19.0*k+add                  # barrel diameter 22.85
R_B=D/2
T_EDGE=3.0*k+add              # 4.45 at the far edge
T_FLARE=7.0*k+add             # 9.05 where the back flares into the barrel
X_FLARE=30.0*k                # 34.5 from the barrel side
R_SWEEP=20.0*k                # concave sweep from back into barrel
R_EDGE=1.4*k+add/2            # rounded far edge
C=0.5                         # clearance each side (print size, not scaled)
barrel=Point(R_B,R_B).buffer(R_B,quad_segs=64)
slope=(T_FLARE-T_EDGE)/(W-X_FLARE)
u_at=lambda x: T_EDGE+(W-x)*slope
wedge=Polygon([(R_B,0),(W,0),(W,T_EDGE),(R_B,u_at(R_B))])
tab=barrel.union(wedge)
tab=tab.buffer(R_SWEEP,quad_segs=64).buffer(-R_SWEEP,quad_segs=64)
tab=tab.buffer(-R_EDGE,quad_segs=32).buffer(R_EDGE,quad_segs=32)
slot=tab.buffer(C,quad_segs=32)
# barrel collar: slot + 2.6 mm wall, kept to the swept end, its cut end rounded
collar=slot.buffer(2.6,quad_segs=32).intersection(box(-10,-10,48,40))
collar=collar.buffer(-4,quad_segs=32).buffer(4,quad_segs=32)
def pts(g,tol=0.02):
    g=g.simplify(tol); return [[round(x,3),round(y,3)] for x,y in list(g.exterior.coords)[:-1]]
from shapely.geometry import LineString
def thick(x):
    s=tab.intersection(LineString([(x,-1),(x,40)])); return round(s.length,2)
print("tab bounds",[round(v,2) for v in tab.bounds],"thickness at x=5,11.4,25,40,80,140:",[thick(x) for x in (5,11.425,25,40,80,140)])
print("slot bounds",[round(v,2) for v in slot.bounds],"collar bounds",[round(v,2) for v in collar.bounds])
json.dump(dict(tab=pts(tab),slot=pts(slot),collar=pts(collar),W=W),open(sys.argv[1] if len(sys.argv)>1 else "profiles.json","w"))
