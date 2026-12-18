# SUPERSEDED (14 Dec 2026). This generator predates the bevelled window and the fitted tablet profile,
# and its helper gen.py is not archived, so it no longer runs. The live source is
# ../wall-enclosure-v3-commands.json, made from the pre-refit list by fit_tablet_profile.py.
# Numbers below that the refit changed: YR 72.2 -> 70.75 and ZP -10 -> -11.425 (barrel axis of the
# 22.85 mm barrel), barrel foam z -21 -> -23.85 in a plate recess, slab pillar tops -7.5 -> -9.27/-5.92/-9.27/-6.26.
# FixB generator. Rebuilds the whole design from scratch:
#   base_a.json (part A's finished command list, archived here) + fixa_add.json (part A's own block)
#   -> keeps part A's tablet/plates/parts, regenerates frame + all FixA/FixB additions.
# Run: python gen_b.py  -> out/wall-enclosure-v3-commands.json
import json, math, os
exec(open('gen.py').read().split("# ---------- constants ----------")[0])   # G class
base=json.load(open('base_a.json'))['commands']; add=json.load(open('fixa_add.json'))['commands']
I0=212; assert base[I0:I0+len(add)]==add
tail=base[I0+len(add):]; core=base[:I0]
X0,X1,Y0,Y1,ZB,ZF=-114.5,189.0,-73.325,91.675,-21.0,5.0
YE=9.175; XE=158.5; SY=YE+8.175; SYC=-41.175+SY; BY=-65.325+2
OY0,OY1=YE-75,YE+75
bosses=[(-104.5,-40),(-104.5,35)]+[(x,BY) for x in (-80,-45,-12,12,45,80,115)]+[(145,82.425),(172,82.425),(180.75,35),(180.75,-55)]
# wall normal for each boss (direction from wall into the pocket) as rotation angle of the +y gusset
bangle=[-90,-90]+[0]*7+[180,180,90,90]
pinx=[-80,-30,30,90,140]
PZ0,PZ1=-25.8,-21.0
# ---------------- FRAME ----------------
g=G(); F="Frame whole"
SC_Y0,SC_Y1=-53.85,53.85; BORDER=7.0
WY0,WY1=SC_Y0-BORDER,SC_Y1+BORDER          # window: even 7.0 mm border top and bottom
g.box("FrameBlock",X0,X1,Y0,Y1,ZB,ZF,"new",F)
g.add("solid.fillet",name="FrameCorners",body=F,edges=[[X0,Y0,-7],[X0,Y1,-7],[X1,Y0,-7],[X1,Y1,-7]],radius="14")
g.add("solid.chamfer",name="FrameFrontChamfer",body=F,edges=[[0,Y1,ZF]],distance="4")
g.add("solid.fillet",name="FrameFrontRound",body=F,edges=[[0,Y1,ZF-4]],radius="7")
g.rbox("TabletWindow",-102,102,WY0,WY1,0,8,8,F)
g.rbox("StepPocket",-105.5,105.5,WY0-3.5,WY1+3.5,4.0,8,11.5,F)
g.add("solid.chamfer",name="StepChamfer",body=F,edges=[[0,WY0-3.5,ZF]],distance="0.9")
g.add("solid.box",name="TabletPocket tool",body_name="tool_pocket",corner=["-(tablet_w/2+pocket_clr)","tablet_top-tablet_h-pocket_clr",-21.5],length="131.35+tablet_w/2+pocket_clr",width="tablet_h+2*pocket_clr",height="22.5",operation="new")
g.add("solid.fillet",name="TabletPocket round",body="tool_pocket",edges=[[-106.5,-65.325,-10],[-106.5,83.675,-10],[131.35,-65.325,-10],[131.35,83.675,-10]],radius="4")
g.add("solid.combine",name="TabletPocket",target=F,tools=["tool_pocket"],operation="cut")
OZ0,OZ1=-5.4,2.5
g.box("OakPocket",134.25,182.75,OY0-0.25,OY1+0.25,-21.5,OZ1,"cut",targets=[F])
g.rbox("OakWindow",137.5,179.5,OY0+3,OY1-3,OZ1-0.1,8,3.2,F)
g.box("CablePass",131.0,134.6,SYC-6.2,SYC+6.2,-13.5,-6.5,"cut",targets=[F])
g.box("SeamReveal",126.6,127.4,Y0-1,Y1+1,ZF-1.0,8,"cut",targets=[F])
g.box("SeamRevealTop",-0.4,0.4,WY1+0.05,Y1+1,ZF-1.0,8,"cut",targets=[F])      # x=0 seam, same 0.8 x 1.0 reveal
g.box("SeamRevealBot",-0.4,0.4,Y0-1,WY0-0.05,ZF-1.0,8,"cut",targets=[F])
SPY=[67.2+4.4*k for k in range(4)]
for side,(xa,xb) in (("L",(-104.0,-85.0)),("R",(85.0,104.0))):
    for k,y in enumerate(SPY): g.box(f"SpeakerSlot{side}{k+1}",xa,xb,y-1.0,y+1.0,0.5,6.0,"cut",targets=[F])
for i,(x,y) in enumerate(bosses): g.cyl(f"Boss{i+1}",x,y,-21,-12.5,4.5,"join",targets=[F])
for i,(x,y) in enumerate(bosses): g.cyl(f"InsertHole{i+1}",x,y,-21.1,-15.3,2.0,"cut",targets=[F])
g.add("solid.cylinder",name="JackBore",base=[-115.5,"jack_y","jack_z"],axis=[1,0,0],radius="4.5",height="10",operation="cut",targets=[F])
for i,x in enumerate(pinx): g.cyl(f"PlatePinHole{i+1}",x,87.675,-21.1,-16.5,1.7,"cut",targets=[F])
# boss gussets: 45 deg triangle webs from the wall under each boss so bosses print front-down without supports
for i,(x,y) in enumerate(bosses):
    nm=f"gw{i+1}"
    g.add("solid.wedge",name=f"FixB GussetW{i+1}",body_name=nm,corner=[x-4.5,y-2.2,-12.5],length="9",width="5.2",height="5.2",top_x_min="0",top_x_max="9",top_z_min="0",top_z_max="0.05",operation="new")
    if bangle[i]: g.add("solid.move",name=f"FixB GussetRot{i+1}",bodies=[nm],angle=str(bangle[i]),axis=[0,0,1],origin=[x,y,0])
    g.add("solid.combine",name=f"FixB GussetJoin{i+1}",target=F,tools=[nm],operation="join")
g.add("solid.move",name="FrameCopy",bodies=[F],translate=[0,0,0],copy=True,body_name="Frame left")
g.box("CutRightHalf",0,X1+5,Y0-5,Y1+5,-30,15,"cut",targets=["Frame left"])
g.box("CutLeftHalf",X0-5,0,Y0-5,Y1+5,-30,15,"cut",targets=[F])
g.add("body.rename",body=F,name="Frame right")
for z in (-10,-17):
    g.cyl(f"SeamPin_87.675_{z}",0,0,0,0,1.5,"join",targets=["Frame left"],axis=[1,0,0],base=[-0.5,87.675,z],h=5.5)
    g.cyl(f"SeamHole_87.675_{z}",0,0,0,0,1.7,"cut",targets=["Frame right"],axis=[1,0,0],base=[-0.1,87.675,z],h=5.6)
frame_cmds=g.c
# ---------------- OAK + KNOB ----------------
g=G(); O="Oak insert (reference)"
OX0,OX1=XE-23.75,XE+23.75     # 47.5 wide: 0.5 clearance per side across the grain in the 48.5 pocket
g.box("OakBoard",OX0,OX1,OY0,OY1,OZ0,OZ1,"new",O)
g.add("solid.fillet",name="OakCorners",body=O,edges=[[OX0,OY0,-1],[OX0,OY1,-1],[OX1,OY0,-1],[OX1,OY1,-1]],radius="3.2")
g.cyl("OakShaftHole",XE,YE,OZ0-0.1,OZ1+0.1,3.7,"cut",targets=[O])
YA,YB=OY0+8,OY1-8; RL=8.0; SLD=3.0
for k in range(-4,5):
    dx=4.5*k; x=XE+dx; segs=[(YA,YB)]
    if abs(dx)+0.75<RL:
        h=math.sqrt(RL**2-(abs(dx)+0.75)**2); segs=[(YA,YE-h),(YE+h,YB)]
    for j,(a,b) in enumerate(segs):
        n=f"OakSlot{k+4}_{j}"
        g.box(n+"b",x-0.7,x+0.7,a+0.75,b-0.75,OZ1-SLD,OZ1+0.1,"cut",targets=[O])
        g.cyl(n+"a",x,a+0.75,OZ1-SLD,OZ1+0.1,0.75,"cut",targets=[O]); g.cyl(n+"c",x,b-0.75,OZ1-SLD,OZ1+0.1,0.75,"cut",targets=[O])
oak_cmds=g.c
g=G(); K="Knob (reference)"; KR=16.5; KB=OZ1+1.5; KT=22.5
g.cyl("KnobBlank",XE,YE,KB,KT,KR,"new",K)
g.add("solid.chamfer",name="KnobEdge",body=K,edges=[[XE+KR,YE,KT]],distance="0.8")
g.cyl("KnobBore",XE,YE,KB-0.1,20.0,3.0,"cut",targets=[K])
g.cyl("KnobSetScrew",0,0,0,0,1.5,"cut",targets=[K],axis=[1,0,0],base=[XE,YE,10.5],h=20)
g.cyl("KnobKnurl",XE+KR,YE,6.0,20.0,0.35,"cut",targets=[K])
g.add("solid.pattern.circular",name="KnobKnurls",features=["KnobKnurl"],count="90",axis={"origin":[XE,YE,0],"dir":[0,0,1]})
knob_cmds=g.c
# ---------------- FIXB ADDITIONS (part A's block, reworked) ----------------
g=G()
FL,FR="Frame left","Frame right"; B1,B2="Back plate left","Back plate right"
def half(x): return FL if x<0 else FR
g.box("FixA RibR_A",105.2,108.9,-20,10,-21,3,"join",targets=[FR]); g.box("FixA RibR_B",105.2,108.9,-60,-30,-21,3,"join",targets=[FR])
g.box("FixA RibL_A",-107.0,-105.2,-20,10,-21,3,"join",targets=[FL]); g.box("FixA RibL_B",-107.0,-105.2,-60,-30,-21,3,"join",targets=[FL])
g.box("FixA CablePassDrop",131.0,134.6,SYC-6.2,SYC+6.2,-21.1,-13.0,"cut",targets=[FR])
for i,x in enumerate((-97,-62,-28,28,62,97)):
    t=half(x)
    g.box(f"FixA VentTop{i+1}",x-3,x+3,83.0,92.0,-10.0,-1.0,"cut",targets=[t]); g.box(f"FixA VentBot{i+1}",x-3,x+3,-74.0,-64.9,-10.0,-1.0,"cut",targets=[t])
for i,x in enumerate((-65,-10,40,105)):
    g.cyl(f"FixA TopScrewHole{i+1}",x,87.675,-21.1,-13.0,1.3,"cut",targets=[half(x)])
    pl=B1 if x<60 else B2
    g.cyl(f"FixA TopPlateHole{i+1}",x,87.675,PZ0-0.1,PZ1+0.1,1.7,"cut",targets=[pl]); g.cyl(f"FixA TopPlateCbore{i+1}",x,87.675,PZ0-0.1,PZ0+2.3,3.1,"cut",targets=[pl])
for z in (-10,-17):
    g.cyl(f"FixA SeamPinB_{z}",0,0,0,0,1.5,"join",targets=[FL],axis=[1,0,0],base=[-0.5,-69.325,z],h=5.5)
    g.cyl(f"FixA SeamHoleB_{z}",0,0,0,0,1.7,"cut",targets=[FR],axis=[1,0,0],base=[-0.1,-69.325,z],h=5.6)
# ---- power button (FixB): top-face push button -> 25 deg wedge -> horizontal pin onto the tablet's power button
YR,ZP=72.2,-10.0; K25=math.tan(math.radians(25)); XT=122.0          # XT = x of the pin's wedge face at y=72.2 (rest)
def xr(y,off=0.0): return XT+off-K25*(y-72.2)                         # leaning face x at height y
TT=74.5; TB=69.0                                                      # tooth top / bottom y at rest
XL_T=xr(TT,0.05); XW=XL_T+3.8; XP=XL_T+2.1                           # tooth left edge, right edge, plunger axis x
YFLOOR=83.9; YFACE=Y1; YFL=89.275
g.box("FixB BtnBlock",105.6,128.2,62.9,84.2,-21,1.2,"join",targets=[FR])
g.box("FixB BtnCavity",108.0,125.6,65.7,78.5,-21.1,-6.9,"cut",targets=[FR])
g.cyl("FixB BtnRodBore",0,0,0,0,2.3,"cut",targets=[FR],axis=[1,0,0],base=[105.0,YR,ZP],h=3.2)
g.cyl("FixB BtnGuideBore",0,0,0,0,2.4,"cut",targets=[FR],axis=[0,1,0],base=[XP,77.5,ZP],h=YFLOOR-77.5+0.2)
g.cyl("FixB BtnWideBore",0,0,0,0,5.3,"cut",targets=[FR],axis=[0,1,0],base=[XP,YFLOOR,ZP],h=YFACE+0.6-YFLOOR)
for sx in (-9.0,9.0): g.cyl(f"FixB RingPilot{int(sx)}",0,0,0,0,1.2,"cut",targets=[FR],axis=[0,1,0],base=[XP+sx,YFACE-6.0,ZP],h=6.6)
P="Power pin"; XB0=113.9
g.cyl("FixB PinRod",0,0,0,0,2.0,"new",body=P,axis=[1,0,0],base=[105.45,YR,ZP],h=XB0+0.1-105.45)
g.add("solid.wedge",name="FixB PinBlock",corner=[XB0,67.0,ZP-2],length=str(round(xr(67.0)-XB0,4)),width="10.2",height="4",top_x_min="0",top_x_max=str(round(xr(77.2)-XB0,4)),top_z_min="0",top_z_max="4",operation="join",targets=[P])
Q="Power button plunger"
g.cyl("FixB PlungerNeck",0,0,0,0,3.7,"new",body=Q,axis=[0,1,0],base=[XP,YFACE-0.1,ZP],h=4.5)
g.cyl("FixB PlungerFlange",0,0,0,0,5.0,"join",targets=[Q],axis=[0,1,0],base=[XP,YFL,ZP],h=2.4)
g.cyl("FixB PlungerStem",0,0,0,0,2.0,"join",targets=[Q],axis=[0,1,0],base=[XP,TT-0.1,ZP],h=YFL-TT+0.2)
g.add("solid.wedge",name="FixB PlungerTooth",corner=[xr(TB,0.05),TB,ZP-1.2],length=str(round(XW-xr(TB,0.05),4)),width=str(TT-TB),height="2.4",top_x_min=str(round(XL_T-xr(TB,0.05),4)),top_x_max=str(round(XW-xr(TB,0.05),4)),top_z_min="0",top_z_max="2.4",operation="join",targets=[Q])
R_="Power button ring"
g.box("FixB RingBar",XP-10.5,XP+10.5,YFACE,YFACE+2.4,ZP-5,ZP+5,"new",R_)
g.cyl("FixB RingHole",0,0,0,0,4.0,"cut",targets=[R_],axis=[0,1,0],base=[XP,YFACE-0.1,ZP],h=2.6)
for sx in (-9.0,9.0): g.cyl(f"FixB RingScrew{int(sx)}",0,0,0,0,1.7,"cut",targets=[R_],axis=[0,1,0],base=[XP+sx,YFACE-0.1,ZP],h=2.6)
g.cyl("FixB SpringBlank",0,0,0,0,3.0,"new",body="Power spring (reference)",axis=[0,1,0],base=[XP,YFLOOR,ZP],h=YFL-YFLOOR)
g.cyl("FixB SpringBore",0,0,0,0,2.6,"cut",targets=["Power spring (reference)"],axis=[0,1,0],base=[XP,YFLOOR-0.1,ZP],h=YFL-YFLOOR+0.2)
g.cyl("FixB PinSpringBlank",0,0,0,0,3.0,"new",body="Pin return spring (reference)",axis=[1,0,0],base=[108.0,YR,ZP],h=XB0-108.0)
g.cyl("FixB PinSpringBore",0,0,0,0,2.6,"cut",targets=["Pin return spring (reference)"],axis=[1,0,0],base=[107.9,YR,ZP],h=XB0-108.0+0.2)
g.box("FixB BtnPad",108.4,125.3,65.9,78.3,-21.1,-13.1,"join",targets=[B2])
# keyholes
for tag,x,pl in (("L",-48.0,B1),("R",120.0,B2)):
    g.cyl(f"FixA Kh{tag}Round",x,30.0,PZ0-0.1,PZ1+0.1,5.0,"cut",targets=[pl]); g.box(f"FixA Kh{tag}Slot",x-2.3,x+2.3,30.0,42.0,PZ0-0.1,PZ1+0.1,"cut",targets=[pl])
    g.box(f"FixA Kh{tag}Recess",x-5.0,x+5.0,30.0,42.0,-23.4,PZ1+0.1,"cut",targets=[pl]); g.cyl(f"FixA Kh{tag}RecessEnd",x,42.0,-23.4,PZ1+0.1,5.0,"cut",targets=[pl])
g.box("FixA CableNotch",139,151,-74.5,SYC-23,PZ0-0.1,PZ1+0.1,"cut",targets=[B2])
g.cyl("FixA B1Pillar2",-98,-58,-21.1,-7.5,5.0,"join",targets=[B1])
def foam(n,x0,x1,y0,y1,z0,z1): g.box("FixA foam "+n,x0,x1,y0,y1,z0,z1,"new","Foam "+n)
foam("front left",-104.75,-102.25,-58,58,-0.75,1); foam("front right",102.25,104.75,-58,58,-0.75,1); foam("front bottom",-95,95,-63.3,-61.3,-0.75,1)
foam("barrel back A",-50,-30,69.175,75.175,-21,-19.25); foam("barrel back B",30,50,69.175,75.175,-21,-19.25)
for i,(x,y) in enumerate([(-98,20),(-98,-58),(98,20),(98,-50)]): foam(f"slab back {i+1}",x-2,x+2,y-4,y+4,-7.5,-5.75)
C="ESP32 cradle"; SY2=SY
g.box("FixA CradleBlock",158.8,182.2,29.5+SY2,57.4+SY2,-21,-9.8,"new",C)
g.box("FixA CradleCavity",161.35,179.65,31.95+SY2,54.75+SY2,-12.8,-9.0,"cut",targets=[C])
g.box("FixA CradlePortSlot",163.75,177.25,28.5+SY2,32.5+SY2,-12.8,-7.0,"cut",targets=[C])
g.box("FixA CradleWireSlot",158.0,161.6,31.95+SY2,43+SY2,-12.8,-8.0,"cut",targets=[C])
g.box("FixA CradleBumpL",160.9,162.15,44+SY2,52+SY2,-11.55,-10.9,"join",targets=[C]); g.box("FixA CradleBumpR",178.85,180.1,40+SY2,48+SY2,-11.55,-10.9,"join",targets=[C])
for i,(x,y) in enumerate([(165.5,43.5+SY2),(175.5,43.5+SY2)]):
    g.cyl(f"FixA CradleInsert{i+1}",x,y,-21.1,-15.3,2.0,"cut",targets=[C]); g.cyl(f"FixA B2espHole{i+1}",x,y,PZ0-0.1,PZ1+0.1,1.7,"cut",targets=[B2]); g.cyl(f"FixA B2espCbore{i+1}",x,y,PZ0-0.1,PZ0+2.3,3.1,"cut",targets=[B2])
S="ESP32-C3 SuperMini (reference)"
g.box("FixA EspBoard",161.5,179.5,32.1+SY2,54.6+SY2,-12.8,-11.6,"new",S); g.box("FixA EspModule",164,177,36+SY2,52+SY2,-11.6,-9.3,"join",targets=[S]); g.box("FixA EspUsbC",166.5,174.5,31.6+SY2,38.0+SY2,-11.6,-9.0,"join",targets=[S])
CR=2.25; d2r=math.radians; ZL=-10.0
L="ESP32 USB-C lead (reference)"; W="Encoder wires (reference)"
def sweep(body,pts,r=CR):
    for i in range(len(pts)-1):
        a,b=pts[i],pts[i+1]; d=[b[k]-a[k] for k in range(3)]; Ln=math.sqrt(sum(v*v for v in d))
        if Ln<1e-6: continue
        if i>0: g.add("solid.sphere",name=f"{body} joint{i}",center=a,radius=str(round(r+0.05,3)),operation="join",targets=[body])
        p=dict(name=f"{body} seg{i}",base=a,axis=[v/Ln for v in d],radius=str(r),height=str(round(Ln,4)),operation="new" if i==0 else "join")
        if i==0: p["body_name"]=body
        else: p["targets"]=[body]
        g.add("solid.cylinder",**p)
pts=[[155.5+15*math.sin(d2r(t)),SYC+15-15*math.cos(d2r(t)),ZL] for t in range(0,91,15)]
sweep(L,[[153.1,SYC,ZL]]+pts+[[170.5,31.6+SY2,ZL]])
sweep(W,[[157.0,-12+SY,-19],[156.6,-2+SY,-19],[156.6,24+SY2,-19],[156.6,33+SY2,-11.2],[160.0,38+SY2,-11.2]],r=1.5)
for n,pt in (("Frame right",[60,-67.3,5.0]),("Frame left",[-60,-67.3,5.0]),("Back plate right",[170,-30,-25.8]),("Back plate left",[-60,-30,-25.8]),("Encoder bracket",[146.5,9,-7.7]),("ESP32 cradle",[160,50,-21.0])):
    g.add("body.print_face",name="FixB print face "+n,body=n,point=pt)
fixb=g.c
# ---------------- ASSEMBLE ----------------
cmds=core[0:19]+frame_cmds+core[75:129]+oak_cmds+core[133:138]+knob_cmds+core[144:208]+fixb
for x in cmds:
    n=x['params'].get('name')
    if n=="EncShaft": x['params']['height']="25.1"
    if n and n.startswith("oak back "): x['params']['height']="2.3"
for x in tail:
    p=x['params']; b=p.get('bodies')
    if b:
        for old in ("Power plunger collar","Power plunger"):
            if old in b: b.remove(old)
        if "Power spring (reference)" in b and x['command']=="component.from_bodies": b[b.index("Power spring (reference)"):b.index("Power spring (reference)")+1]=["Power spring (reference)","Pin return spring (reference)","Power pin","Power button plunger","Power button ring"]
        elif "Power spring (reference)" in b: b+=["Pin return spring (reference)","Power pin","Power button plunger","Power button ring"]
tail.append({"command":"appearance.assign","params":{"bodies":["Knob (reference)"],"color":[205,207,210],"name":"BrushedAluminium"}})
os.makedirs('out',exist_ok=True)
json.dump({"commands":cmds+tail},open('out/wall-enclosure-v3-commands.json','w'))
print(len(cmds)+len(tail),"commands")
