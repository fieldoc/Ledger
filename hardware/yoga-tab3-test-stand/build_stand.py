"""Builds the desk stand: one smooth side profile swept across the width, a collar
that hugs the barrel end, a rounded plan, then the tablet slot. Writes SolidCraft steps."""
import json, sys, math
prof=json.load(open(sys.argv[1])); out=sys.argv[2]
W=prof["W"]
th=math.radians(20); s,c=math.sin(th),math.cos(th)
Z0=10.6                                   # slot floor height at the screen face
OX=-W/2
t=[0,c,-s]
P={"origin":[OX,0,Z0],"x_dir":[1,0,0],"y_dir":t}
HALF=W/2+3.5                              # 3 mm end walls beyond the 0.5 mm slot clearance
YF,YB=-16.0,76.0                          # toe and tail on the desk
side=[[76,1.2],[74,2.0],[72,2.4],[64,3.0],[50,3.6],[36,4.7],[28,6.6],[23,10],[20.6,14.5],
      [19.3,18.8],[17.7,21.2],[14,22.4],[8,22.6],[2.6,22.6],[0.9,22.0],[-0.6,20.5],
      [-3.3,12.5],[-5.0,8.0],[-7.5,4.0],[-11,1.8],[-16,1.2]]
def rrect(x0,x1,y0,y1,rf,rb,n=12):
    pts=[]
    def arc(cx,cy,r,a0,a1):
        for i in range(n+1):
            a=math.radians(a0+(a1-a0)*i/n); pts.append([round(cx+r*math.cos(a),3),round(cy+r*math.sin(a),3)])
    arc(x1-rf,y0+rf,rf,-90,0); arc(x1-rb,y1-rb,rb,0,90); arc(x0+rb,y1-rb,rb,90,180); arc(x0+rf,y0+rf,rf,180,270)
    return pts
def sk(name,plane=P,offset=0):
    p={"plane":plane,"name":name}
    if offset: p["offset"]=offset
    return {"command":"sketch.create","params":p}
fin={"command":"sketch.finish","params":{}}
def poly(pts): return {"command":"sketch.line","params":{"points":pts,"closed":True}}
cmd=[]
cmd+=[sk("SideProfileSk","YZ"),
      {"command":"sketch.line","params":{"points":[[YF,1.2],[YF,0],[YB,0],[YB,1.2]]}},
      {"command":"sketch.spline.fit_point","params":{"points":["l3.end"]+side[1:-1]+["l1.start"]}}, fin,
      {"command":"solid.extrude","params":{"distance":2*HALF,"direction":"symmetric","name":"Body","body_name":"Stand"}}]
cmd+=[sk("BarrelCollarSk",P,-6), poly(prof["collar"]), fin,
      {"command":"solid.extrude","params":{"distance":23.5,"operation":"join","name":"BarrelCollar"}}]
cmd+=[sk("PlanSk","XY"), poly([[-HALF,YF],[HALF,YF],[HALF,YB],[-HALF,YB]]),
      {"command":"sketch.fillet","params":{"points":[{"a":"l1","b":"l2"},{"a":"l4","b":"l1"}],"radius":8}},
      {"command":"sketch.fillet","params":{"points":[{"a":"l2","b":"l3"},{"a":"l3","b":"l4"}],"radius":22}}, fin,
      {"command":"solid.extrude","params":{"distance":60,"operation":"intersect","name":"PlanShape"}}]
cmd+=[sk("SlotSk"), poly(prof["slot"]), fin,
      {"command":"solid.extrude","params":{"distance":200,"operation":"cut","name":"TabletSlot"}}]
json.dump({"commands":cmd},open(out,"w"))
dummy=[sk("TabletDummySk"), poly(prof["tab"]), fin,
       {"command":"solid.extrude","params":{"distance":210,"operation":"new","name":"TabletDummy","body_name":"Tablet"}}]
json.dump({"commands":dummy},open(out.replace(".json","_dummy.json"),"w"))
print(len(cmd),"steps, half width",HALF)
