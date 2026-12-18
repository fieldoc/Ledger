# cad run render.py <glb> <outdir> <shot> [samples]
import math, sys
from pathlib import Path
import bpy
from mathutils import Vector, Matrix
from cad.blender import load

glb, outdir, shot = sys.argv[1], Path(sys.argv[2]), sys.argv[3]
samples = int(sys.argv[4]) if len(sys.argv) > 4 else 96

bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
model = load(glb)
root = model.root
# Hang it on a wall: model +Z (screen normal) -> world -Y, model +Y (up) -> world +Z.
root.matrix_world = Matrix.Rotation(math.radians(90), 4, "X") @ root.matrix_world
bpy.context.view_layer.update()
normal = Vector((0, -1, 0))

objs = {o.name: o for o in scene.objects if o.type == "MESH"}

def look(name, rgb, metal=0.0, rough=0.5):
    m = bpy.data.materials.new(name); m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*rgb, 1)
    b.inputs["Metallic"].default_value = metal; b.inputs["Roughness"].default_value = rough
    return m
def oak_look(name, scale, axis, wave=25.0):
    m = bpy.data.materials.new(name); m.use_nodes = True
    nt = m.node_tree; b = nt.nodes["Principled BSDF"]
    b.inputs["Roughness"].default_value = 0.55
    tc = nt.nodes.new("ShaderNodeTexCoord")
    mp = nt.nodes.new("ShaderNodeMapping"); mp.inputs["Scale"].default_value = scale
    wv = nt.nodes.new("ShaderNodeTexWave"); wv.wave_type = "BANDS"; wv.bands_direction = axis
    wv.inputs["Scale"].default_value = wave; wv.inputs["Distortion"].default_value = 2.0
    wv.inputs["Detail"].default_value = 3.0; wv.inputs["Detail Scale"].default_value = 1.5
    ramp = nt.nodes.new("ShaderNodeValToRGB")
    ramp.color_ramp.elements[0].color = (0.19, 0.115, 0.055, 1)
    ramp.color_ramp.elements[1].color = (0.33, 0.22, 0.11, 1)
    nt.links.new(tc.outputs["Generated"], mp.inputs["Vector"])
    nt.links.new(mp.outputs["Vector"], wv.inputs["Vector"])
    nt.links.new(wv.outputs["Fac"], ramp.inputs["Fac"])
    nt.links.new(ramp.outputs["Color"], b.inputs["Base Color"])
    return m

variant = sys.argv[5] if len(sys.argv) > 5 else "white"
white = (0.84, 0.81, 0.76); oak = (0.60, 0.42, 0.24)
LOOKS = {"Shell": look("shell", white, 0, 0.6),
         "Bezel": oak_look("bezel_oak", (1, 1, 1), "Y", 22.0) if variant == "oak" else look("bezel", white, 0, 0.6),
         "Power plunger": look("plunger", white, 0, 0.6),
         "Knob": oak_look("knob_oak", (1, 1, 1), "X", 7.0),
         "Tablet (reference)": look("tablet", (0.01, 0.01, 0.012), 0, 0.4),
         "Encoder EC11 (reference)": look("steel", (0.6, 0.6, 0.62), 1, 0.35),
         "Encoder nut (reference)": look("steel2", (0.6, 0.6, 0.62), 1, 0.35),
         "ESP32 DevKit (reference)": look("pcb", (0.02, 0.15, 0.06), 0, 0.4)}
def world_box(o):
    pts = [o.matrix_world @ Vector(c) for c in o.bound_box]
    return (Vector((min(p.x for p in pts), min(p.y for p in pts), min(p.z for p in pts))),
            Vector((max(p.x for p in pts), max(p.y for p in pts), max(p.z for p in pts))))
SB0, SB1 = world_box(objs["Screen (reference)"])

def world_uv(nt):
    """u, v in 0..1 over the screen's world box (x right, z up)."""
    geo = nt.nodes.new("ShaderNodeNewGeometry"); sep = nt.nodes.new("ShaderNodeSeparateXYZ")
    nt.links.new(geo.outputs["Position"], sep.inputs[0])
    def lin(src, lo, hi):
        m = nt.nodes.new("ShaderNodeMapRange"); m.clamp = False
        nt.links.new(src, m.inputs["Value"])
        m.inputs["From Min"].default_value = lo; m.inputs["From Max"].default_value = hi
        return m.outputs["Result"]
    return lin(sep.outputs["X"], SB0.x, SB1.x), lin(sep.outputs["Z"], SB0.z, SB1.z)

if variant == "noir":
    def glass_look():
        # Dead-front: black-backed glass, clear only over the screen's active area.
        m = bpy.data.materials.new("cover_glass"); m.use_nodes = True
        nt = m.node_tree; nt.nodes.clear()
        out = nt.nodes.new("ShaderNodeOutputMaterial")
        black = nt.nodes.new("ShaderNodeBsdfPrincipled")
        black.inputs["Base Color"].default_value = (0.004, 0.004, 0.005, 1)
        black.inputs["Roughness"].default_value = 0.04
        black.inputs["Specular IOR Level"].default_value = 0.6
        clear = nt.nodes.new("ShaderNodeMixShader")
        tr = nt.nodes.new("ShaderNodeBsdfTransparent")
        gl = nt.nodes.new("ShaderNodeBsdfGlossy"); gl.inputs["Roughness"].default_value = 0.03
        lw = nt.nodes.new("ShaderNodeLayerWeight"); lw.inputs["Blend"].default_value = 0.08
        nt.links.new(lw.outputs["Fresnel"], clear.inputs[0])
        nt.links.new(tr.outputs[0], clear.inputs[1]); nt.links.new(gl.outputs[0], clear.inputs[2])
        U, V = world_uv(nt)
        def cmp(src, edge, op):
            n = nt.nodes.new("ShaderNodeMath"); n.operation = op
            nt.links.new(src, n.inputs[0]); n.inputs[1].default_value = edge
            return n.outputs[0]
        def mul(a, b):
            n = nt.nodes.new("ShaderNodeMath"); n.operation = "MULTIPLY"
            nt.links.new(a, n.inputs[0]); nt.links.new(b, n.inputs[1]); return n.outputs[0]
        mask = mul(mul(cmp(U, 0.0, "GREATER_THAN"), cmp(U, 1.0, "LESS_THAN")),
                   mul(cmp(V, 0.0, "GREATER_THAN"), cmp(V, 1.0, "LESS_THAN")))
        mix = nt.nodes.new("ShaderNodeMixShader")
        nt.links.new(mask, mix.inputs[0])
        nt.links.new(black.outputs[0], mix.inputs[1]); nt.links.new(clear.outputs[0], mix.inputs[2])
        nt.links.new(mix.outputs[0], out.inputs[0])
        return m
    def glow_look():
        m = bpy.data.materials.new("halo"); m.use_nodes = True
        b = m.node_tree.nodes["Principled BSDF"]
        b.inputs["Base Color"].default_value = (0.9, 0.88, 0.84, 1)
        b.inputs["Roughness"].default_value = 0.6
        b.inputs["Emission Color"].default_value = (1.0, 0.93, 0.82, 1)
        b.inputs["Emission Strength"].default_value = 9.0
        return m
    LOOKS = {"Shell": look("band", (0.50, 0.46, 0.40), 1, 0.33),
             "Power plunger": look("band2", (0.50, 0.46, 0.40), 1, 0.33),
             "Bezel": look("black", (0.008, 0.008, 0.009), 0, 0.5),
             "Cover glass": glass_look(),
             "Knob": look("steel_knob", (0.62, 0.62, 0.62), 1, 0.28),
             "Light ring diffuser": glow_look(),
             "Tablet (reference)": look("tablet", (0.01, 0.01, 0.012), 0, 0.4),
             "Encoder EC11 (reference)": look("steel", (0.6, 0.6, 0.62), 1, 0.35),
             "Encoder nut (reference)": look("steel2", (0.6, 0.6, 0.62), 1, 0.35),
             "LED ring 12x WS2812 (reference)": look("pcb2", (0.02, 0.02, 0.02), 0, 0.4),
             "ESP32 DevKit (reference)": look("pcb", (0.02, 0.15, 0.06), 0, 0.4)}
felt = look("felt", (0.27, 0.25, 0.24), 0, 1.0)
for n in [k for k in objs if k.startswith("Felt pad")]:
    LOOKS[n] = felt
for n, m in LOOKS.items():
    o = objs[n]; o.data.materials.clear(); o.data.materials.append(m)
    for poly in o.data.polygons: poly.material_index = 0

# Screen glows faintly, as if the wall app is on.
for o in objs.values():
    if o.name.startswith("Screen"):
        m = bpy.data.materials.new("screen_on"); m.use_nodes = True
        nt = m.node_tree; nt.nodes.clear()
        out = nt.nodes.new("ShaderNodeOutputMaterial")
        bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
        bsdf.inputs["Base Color"].default_value = (0.01, 0.012, 0.016, 1)
        bsdf.inputs["Roughness"].default_value = 0.05
        bsdf.inputs["Emission Color"].default_value = (0.05, 0.065, 0.09, 1)
        bsdf.inputs["Emission Strength"].default_value = 0.6
        nt.links.new(bsdf.outputs[0], out.inputs[0])
        if variant == "noir":
            tex = nt.nodes.new("ShaderNodeTexImage")
            tex.image = bpy.data.images.load(str(Path(__file__).resolve().parent / "screen_ui.png"))
            U, V = world_uv(nt)
            cv = nt.nodes.new("ShaderNodeCombineXYZ")
            nt.links.new(U, cv.inputs["X"]); nt.links.new(V, cv.inputs["Y"])
            nt.links.new(cv.outputs[0], tex.inputs["Vector"])
            nt.links.new(tex.outputs["Color"], bsdf.inputs["Emission Color"])
            bsdf.inputs["Emission Strength"].default_value = 2.2
        o.data.materials.clear(); o.data.materials.append(m)

if shot == "exploded":
    offsets = {"Shell": 0, "ESP32 DevKit (reference)": 10, "Encoder EC11 (reference)": 22,
               "Tablet (reference)": 34, "Screen (reference)": 34, "Bezel": 70,
               "Encoder nut (reference)": 92, "Knob": 112}
    if variant == "noir":
        offsets.update({"LED ring 12x WS2812 (reference)": 16, "Bezel": 60,
                        "Light ring diffuser": 78, "Cover glass": 94,
                        "Encoder nut (reference)": 104, "Knob": 124})
    for name, off in offsets.items():
        if name not in objs: continue
        o = objs[name]
        o.matrix_world = Matrix.Translation(normal * off / 1000) @ o.matrix_world

bpy.context.view_layer.update()
pts = [o.matrix_world @ Vector(c) for o in objs.values() for c in o.bound_box]
lo = Vector((min(p.x for p in pts), min(p.y for p in pts), min(p.z for p in pts)))
hi = Vector((max(p.x for p in pts), max(p.y for p in pts), max(p.z for p in pts)))
center, size = (lo + hi) / 2, hi - lo

wall = shot in ("hero", "front", "side", "detail")
if wall:
    bpy.ops.mesh.primitive_plane_add(size=6, location=(center.x, hi.y + 0.0005, center.z), rotation=(math.radians(90), 0, 0))
    w = bpy.context.active_object
    wm = bpy.data.materials.new("wall"); wm.use_nodes = True
    b = wm.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (0.62, 0.58, 0.52, 1); b.inputs["Roughness"].default_value = 0.9
    w.data.materials.append(wm)
else:
    bpy.ops.mesh.primitive_plane_add(size=4, location=(center.x, center.y, lo.z - 0.02))
    f = bpy.context.active_object
    fm = bpy.data.materials.new("floor"); fm.use_nodes = True
    b = fm.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (0.55, 0.55, 0.56, 1); b.inputs["Roughness"].default_value = 0.7
    f.data.materials.append(fm)

res = (1800, 1100)
scene.render.resolution_x, scene.render.resolution_y = res
aim = bpy.data.objects.new("aim", None); aim.location = center
cam = bpy.data.objects.new("camera", bpy.data.cameras.new("camera"))
cam.data.lens = {"front": 70, "detail": 100}.get(shot, 60)
dirs = {"hero": (-0.55, -1, 0.18), "front": (0, -1, 0.0), "back": (-0.75, 1, 0.55),
        "exploded": (-0.9, -1, 0.55), "detail": (0.45, -1, 0.35), "side": (1, -0.32, 0.12)}
d = Vector(dirs[shot]).normalized()
if shot == "detail":
    kb = [objs["Knob"].matrix_world @ Vector(c) for c in objs["Knob"].bound_box]; aim.location = sum(kb, Vector()) / 8
    dist = 0.26
else:
    view = math.tan(cam.data.angle / 2) * min(1, res[1] / res[0])
    dist = size.length / 2 / view * (1.05 if shot != "exploded" else 1.0)
cam.location = aim.location + d * dist
cam.constraints.new("TRACK_TO").target = aim
scene.collection.objects.link(aim); scene.collection.objects.link(cam)
scene.camera = cam

def area(name, loc, energy, size, colour=(1, 1, 1)):
    L = bpy.data.objects.new(name, bpy.data.lights.new(name, "AREA"))
    L.data.energy, L.data.size, L.data.color = energy, size, colour
    L.location = loc
    c = L.constraints.new("TRACK_TO"); c.target = aim
    scene.collection.objects.link(L)

c = aim.location
area("key", c + Vector((-0.6, -0.7, 0.7)), 70, 0.8, (1.0, 0.95, 0.88))
area("fill", c + Vector((0.8, -0.6, 0.1)), 22, 1.0, (0.85, 0.9, 1.0))
area("rim", c + Vector((0.3, 0.6 if not wall else -0.2, 0.9)), 35, 0.6)

scene.world = bpy.data.worlds.new("world"); scene.world.use_nodes = True
bg = scene.world.node_tree.nodes["Background"]
bg.inputs["Color"].default_value = (0.9, 0.9, 0.92, 1); bg.inputs["Strength"].default_value = 0.12

scene.render.engine = "CYCLES"
prefs = bpy.context.preferences.addons["cycles"].preferences
for kind in ("OPTIX", "CUDA"):
    try:
        prefs.compute_device_type = kind; prefs.get_devices()
        for dev in prefs.devices: dev.use = dev.type == kind
        scene.cycles.device = "GPU"; break
    except Exception:
        continue
scene.cycles.samples = samples
scene.cycles.use_denoising = True
scene.view_settings.view_transform = "AgX"
scene.view_settings.look = "AgX - Punchy"
scene.view_settings.exposure = -0.6
outdir.mkdir(parents=True, exist_ok=True)
scene.render.filepath = str(outdir / (f"{shot}-{variant}.png" if variant != "white" else f"{shot}.png"))
bpy.ops.render.render(write_still=True)
print("WROTE", scene.render.filepath)
