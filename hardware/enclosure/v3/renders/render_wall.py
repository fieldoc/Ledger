"""
Wall-mounted tablet enclosure product render (Blender 4.2, Cycles, headless).

  blender -b -P render_wall.py -- <glb> <screen.png> <out.png> <preview|final> [key=value ...]

Model units are mm, +Z out of the wall towards the viewer, z=0 at the tablet glass,
z=-25.8 at the wall.  Optional overrides (key=value): az el dist fstop sun key fill
exposure screen_strength lens samples res_pct seed
"""
import bpy, sys, os, math, time, random
from mathutils import Vector

# ----------------------------------------------------------------- args
argv = sys.argv
args = argv[argv.index('--') + 1:] if '--' in argv else []
if len(args) < 4:
    raise SystemExit("usage: blender -b -P render_wall.py -- <glb> <screen.png> <out.png> <preview|final> [k=v ...]")
GLB, SCREEN, OUT, QUALITY = args[:4]
OPT = dict(a.split('=', 1) for a in args[4:] if '=' in a)
def opt(k, d): return float(OPT[k]) if k in OPT else d
MM = 0.001
t0 = time.time()

# ----------------------------------------------------------------- scene
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
bpy.ops.import_scene.gltf(filepath=GLB)

from mathutils import Matrix
def look_q(direction, up=Vector((0, 1, 0))):
    # camera/light-style rotation: local -Z along `direction`, local +Y as close to world +Y (model "up") as possible
    z = (-direction).normalized(); x = up.cross(z).normalized(); y = z.cross(x)
    return Matrix(((x[0], y[0], z[0]), (x[1], y[1], z[1]), (x[2], y[2], z[2]))).to_quaternion()

def wbox(o):
    pts = [o.matrix_world @ Vector(c) for c in o.bound_box]
    return (Vector((min(p[i] for p in pts) for i in range(3))), Vector((max(p[i] for p in pts) for i in range(3))))

meshes = {o.name: o for o in bpy.data.objects if o.type == 'MESH'}

# ----------------------------------------------------------------- node helpers
def new_mat(name):
    m = bpy.data.materials.new(name); m.use_nodes = True
    nt = m.node_tree; nt.nodes.clear()
    out = nt.nodes.new('ShaderNodeOutputMaterial')
    b = nt.nodes.new('ShaderNodeBsdfPrincipled')
    nt.links.new(b.outputs['BSDF'], out.inputs['Surface'])
    return m, nt, b

def N(nt, typ, **kw):
    n = nt.nodes.new(typ)
    for k, v in kw.items(): setattr(n, k, v)
    return n

def L(nt, a, b): nt.links.new(a, b)

def math_node(nt, op, a=None, b=None):
    n = N(nt, 'ShaderNodeMath', operation=op)
    if a is not None:
        if isinstance(a, (int, float)): n.inputs[0].default_value = a
        else: L(nt, a, n.inputs[0])
    if b is not None:
        if isinstance(b, (int, float)): n.inputs[1].default_value = b
        else: L(nt, b, n.inputs[1])
    return n.outputs[0]

def S(b, name, v):
    b.inputs[name].default_value = v

def srgb(r, g, b_):  # sRGB 0-255 -> linear rgba
    f = lambda c: ((c/255)/12.92) if c/255 <= 0.04045 else (((c/255)+0.055)/1.055)**2.4
    return (f(r), f(g), f(b_), 1)

# ----------------------------------------------------------------- materials
def mat_pla_charcoal():
    m, nt, b = new_mat("PETG charcoal")
    S(b, 'Base Color', srgb(34, 34, 37)); S(b, 'Roughness', 0.55)
    S(b, 'Specular IOR Level', 0.45)
    geo = N(nt, 'ShaderNodeNewGeometry')
    sep = N(nt, 'ShaderNodeSeparateXYZ'); L(nt, geo.outputs['Position'], sep.inputs[0])
    pitch = 0.0002  # 0.2 mm layer height, world Y (metres)
    saw = math_node(nt, 'PINGPONG', math_node(nt, 'DIVIDE', sep.outputs['Y'], pitch), 1.0)
    # faint low-frequency breakup of the layer lines so they don't look CG-perfect
    nz = N(nt, 'ShaderNodeTexNoise'); nz.inputs['Scale'].default_value = 60; nz.inputs['Detail'].default_value = 4
    L(nt, geo.outputs['Position'], nz.inputs['Vector'])
    h = math_node(nt, 'ADD', math_node(nt, 'MULTIPLY', saw, 1.0), math_node(nt, 'MULTIPLY', nz.outputs['Fac'], 0.6))
    bump = N(nt, 'ShaderNodeBump'); bump.inputs['Strength'].default_value = 0.30; bump.inputs['Distance'].default_value = 0.0002
    L(nt, h, bump.inputs['Height']); L(nt, bump.outputs['Normal'], b.inputs['Normal'])
    # slight roughness variation
    rr = math_node(nt, 'ADD', 0.5, math_node(nt, 'MULTIPLY', nz.outputs['Fac'], 0.12))
    L(nt, rr, b.inputs['Roughness'])
    return m

def mat_oak():
    m, nt, b = new_mat("Oiled oak")
    geo = N(nt, 'ShaderNodeNewGeometry')
    mp = N(nt, 'ShaderNodeMapping')
    mp.inputs['Scale'].default_value = (0.14*1000, 0.004*1000, 0.14*1000)  # position in m -> stretched along Y
    L(nt, geo.outputs['Position'], mp.inputs['Vector'])
    wv = N(nt, 'ShaderNodeTexWave', wave_type='BANDS', bands_direction='X', wave_profile='SIN')
    wv.inputs['Scale'].default_value = 1.6; wv.inputs['Distortion'].default_value = 12.0
    wv.inputs['Detail'].default_value = 3; wv.inputs['Detail Scale'].default_value = 1.4; wv.inputs['Detail Roughness'].default_value = 0.6
    L(nt, mp.outputs[0], wv.inputs['Vector'])
    # fine pores/streaks, very stretched along Y
    mp2 = N(nt, 'ShaderNodeMapping'); mp2.inputs['Scale'].default_value = (900, 25, 900)
    L(nt, geo.outputs['Position'], mp2.inputs['Vector'])
    nz = N(nt, 'ShaderNodeTexNoise'); nz.inputs['Scale'].default_value = 1.0; nz.inputs['Detail'].default_value = 5
    L(nt, mp2.outputs[0], nz.inputs['Vector'])
    ramp = N(nt, 'ShaderNodeValToRGB')
    ramp.color_ramp.elements[0].position = 0.25; ramp.color_ramp.elements[0].color = srgb(146, 104, 62)
    ramp.color_ramp.elements[1].position = 0.85; ramp.color_ramp.elements[1].color = srgb(192, 148, 98)
    mixv = math_node(nt, 'ADD', math_node(nt, 'MULTIPLY', wv.outputs['Fac'], 0.45), math_node(nt, 'MULTIPLY', nz.outputs['Fac'], 0.5))
    L(nt, mixv, ramp.inputs['Fac'])
    L(nt, ramp.outputs['Color'], b.inputs['Base Color'])
    S(b, 'Roughness', 0.38); S(b, 'Coat Weight', 0.15); S(b, 'Coat Roughness', 0.3)
    r = math_node(nt, 'ADD', 0.30, math_node(nt, 'MULTIPLY', nz.outputs['Fac'], 0.2))
    L(nt, r, b.inputs['Roughness'])
    bump = N(nt, 'ShaderNodeBump'); bump.inputs['Strength'].default_value = 0.12; bump.inputs['Distance'].default_value = 0.0002
    L(nt, nz.outputs['Fac'], bump.inputs['Height']); L(nt, bump.outputs['Normal'], b.inputs['Normal'])
    return m

def mat_aluminium(cx, cy):
    m, nt, b = new_mat("Brushed aluminium")
    S(b, 'Base Color', (0.91, 0.92, 0.93, 1)); S(b, 'Metallic', 1.0); S(b, 'Roughness', 0.30)
    S(b, 'Anisotropic', 0.55)
    geo = N(nt, 'ShaderNodeNewGeometry')
    c = N(nt, 'ShaderNodeVectorMath', operation='SUBTRACT'); L(nt, geo.outputs['Position'], c.inputs[0]); c.inputs[1].default_value = (cx, cy, 0)
    cr = N(nt, 'ShaderNodeVectorMath', operation='CROSS_PRODUCT'); L(nt, c.outputs[0], cr.inputs[0]); cr.inputs[1].default_value = (0, 0, 1)
    nm = N(nt, 'ShaderNodeVectorMath', operation='NORMALIZE'); L(nt, cr.outputs[0], nm.inputs[0])
    L(nt, nm.outputs[0], b.inputs['Tangent'])
    # fine brushed streaks: noise stretched around/along the machining direction -> roughness + bump
    mp = N(nt, 'ShaderNodeMapping'); mp.inputs['Scale'].default_value = (4000, 4000, 4000)
    L(nt, geo.outputs['Position'], mp.inputs['Vector'])
    nz = N(nt, 'ShaderNodeTexNoise'); nz.inputs['Scale'].default_value = 1.0; nz.inputs['Detail'].default_value = 3
    L(nt, mp.outputs[0], nz.inputs['Vector'])
    L(nt, math_node(nt, 'ADD', 0.27, math_node(nt, 'MULTIPLY', nz.outputs['Fac'], 0.08)), b.inputs['Roughness'])
    bump = N(nt, 'ShaderNodeBump'); bump.inputs['Strength'].default_value = 0.03; bump.inputs['Distance'].default_value = 0.0001
    L(nt, nz.outputs['Fac'], bump.inputs['Height']); L(nt, bump.outputs['Normal'], b.inputs['Normal'])
    return m

def mat_black_glass():
    m, nt, b = new_mat("Tablet black glass")
    S(b, 'Base Color', (0.006, 0.006, 0.007, 1)); S(b, 'Roughness', 0.06); S(b, 'Specular IOR Level', 0.6)
    return m

def mat_screen(path, strength):
    m, nt, b = new_mat("Screen")
    img = N(nt, 'ShaderNodeTexImage'); img.image = bpy.data.images.load(path) if os.path.exists(path) else make_placeholder()
    img.image.colorspace_settings.name = 'sRGB'; img.interpolation = 'Cubic'; img.extension = 'CLIP'
    S(b, 'Base Color', (0.004, 0.004, 0.005, 1)); S(b, 'Roughness', 0.05); S(b, 'Specular IOR Level', 0.5)
    S(b, 'Coat Weight', 0.2); S(b, 'Coat Roughness', 0.02)
    # AgX flattens a bright emissive screen; a gamma lift on the image keeps the UI's text and lines crisp
    gm = N(nt, 'ShaderNodeGamma'); gm.inputs['Gamma'].default_value = opt('screen_gamma', 1.0)
    L(nt, img.outputs['Color'], gm.inputs['Color']); L(nt, gm.outputs['Color'], b.inputs['Emission Color']); S(b, 'Emission Strength', strength)
    return m

def mat_wall():
    m, nt, b = new_mat("Painted wall")
    geo = N(nt, 'ShaderNodeNewGeometry')
    big = N(nt, 'ShaderNodeTexNoise'); big.inputs['Scale'].default_value = 3.0; big.inputs['Detail'].default_value = 6; big.inputs['Roughness'].default_value = 0.6
    L(nt, geo.outputs['Position'], big.inputs['Vector'])
    ramp = N(nt, 'ShaderNodeValToRGB')
    ramp.color_ramp.elements[0].position = 0.35; ramp.color_ramp.elements[0].color = srgb(224, 218, 205)
    ramp.color_ramp.elements[1].position = 0.65; ramp.color_ramp.elements[1].color = srgb(236, 231, 220)
    L(nt, big.outputs['Fac'], ramp.inputs['Fac']); L(nt, ramp.outputs['Color'], b.inputs['Base Color'])
    S(b, 'Roughness', 0.88); S(b, 'Specular IOR Level', 0.25)
    # roller stipple + faint trowel marks
    fine = N(nt, 'ShaderNodeTexNoise'); fine.inputs['Scale'].default_value = 700; fine.inputs['Detail'].default_value = 3
    med = N(nt, 'ShaderNodeTexNoise'); med.inputs['Scale'].default_value = 45; med.inputs['Detail'].default_value = 5
    L(nt, geo.outputs['Position'], fine.inputs['Vector']); L(nt, geo.outputs['Position'], med.inputs['Vector'])
    h = math_node(nt, 'ADD', math_node(nt, 'MULTIPLY', fine.outputs['Fac'], 0.5), math_node(nt, 'MULTIPLY', med.outputs['Fac'], 1.0))
    bump = N(nt, 'ShaderNodeBump'); bump.inputs['Strength'].default_value = 0.35; bump.inputs['Distance'].default_value = 0.0008
    L(nt, h, bump.inputs['Height']); L(nt, bump.outputs['Normal'], b.inputs['Normal'])
    return m

def make_placeholder():
    import numpy as np
    w, h = 1280, 800
    im = bpy.data.images.new("placeholder_screen", w, h)
    a = np.zeros((h, w, 4), dtype=np.float32); a[..., :3] = (0.96, 0.95, 0.93); a[..., 3] = 1
    def rect(x0, y0, x1, y1, c): a[h-y1:h-y0, x0:x1, :3] = c
    rect(0, 0, w, 70, (0.88, 0.87, 0.85))
    for i in range(7):
        y = 130 + i * 90
        rect(80, y, 130, y + 40, (0.95, 0.4, 0.35) if i == 1 else (0.75, 0.75, 0.75))
        rect(170, y + 4, 170 + 380 + (i * 53) % 260, y + 36, (0.2, 0.2, 0.22))
    rect(820, 130, 1220, 700, (0.9, 0.9, 0.88))
    im.pixels.foreach_set(a.ravel()); im.update(); im.pack(); return im

# ----------------------------------------------------------------- assign materials / hide internals
KNOB_C = (0.1585, 0.0047)
m_char, m_oak, m_alu, m_glass = mat_pla_charcoal(), mat_oak(), mat_aluminium(*KNOB_C), mat_black_glass()
KEEP_VISIBLE_REF = {"Oak insert (reference)", "Tablet (reference)"}
for name, o in meshes.items():
    if "(reference)" in name and name not in KEEP_VISIBLE_REF:
        o.hide_render = True; o.hide_set(True); continue
    mats = [mm.name if mm else "" for mm in o.data.materials]
    if name == "Oak insert (reference)": new = m_oak
    elif name == "Knob": new = m_alu
    elif name == "Tablet (reference)": new = m_glass
    elif "Charcoal" in mats: new = m_char
    else: continue
    o.data.materials.clear(); o.data.materials.append(new)

# screen plane exactly over the display area (taken from the "Screen (reference)" block)
if "Screen (reference)" in meshes:
    smn, smx = wbox(meshes["Screen (reference)"])
else:
    smn, smx = Vector((-0.0862, -0.0539, 0)), Vector((0.0862, 0.0539, 0))
tablet_top = wbox(meshes["Tablet (reference)"])[1].z if "Tablet (reference)" in meshes else 0.0
bpy.ops.mesh.primitive_plane_add(size=1, location=((smn.x+smx.x)/2, (smn.y+smx.y)/2, tablet_top + 0.00005))
sp = bpy.context.object; sp.name = "Screen image plane"
sp.scale = (smx.x - smn.x, smx.y - smn.y, 1)   # default plane UV: u -> +x, v -> +y (image top = +y, reads correctly from +z)
sp.data.materials.append(mat_screen(SCREEN, opt('screen_strength', 1.1)))

# ----------------------------------------------------------------- wall
bpy.ops.mesh.primitive_plane_add(size=1, location=(0.04, 0.0, -0.0258 - 0.00001))
wall = bpy.context.object; wall.name = "Wall"; wall.scale = (6, 4, 1)
wall.data.materials.append(mat_wall())
bpy.ops.object.shade_smooth()

# ----------------------------------------------------------------- camera
TARGET = Vector((opt('tx', 58) * MM, opt('ty', 6) * MM, opt('tz', 2) * MM))
az, el, dist = math.radians(opt('az', 30)), math.radians(opt('el', 13)), opt('dist', 1.05)
cpos = TARGET + dist * Vector((math.sin(az) * math.cos(el), math.sin(el), math.cos(az) * math.cos(el)))
cam_d = bpy.data.cameras.new("Cam"); cam = bpy.data.objects.new("Cam", cam_d); scene.collection.objects.link(cam)
cam.location = cpos; cam.rotation_euler = look_q(TARGET - cpos).to_euler()
cam_d.lens = opt('lens', 85); cam_d.sensor_width = 36; cam_d.sensor_fit = 'HORIZONTAL'
cam_d.dof.use_dof = True
FOCUS = Vector((KNOB_C[0], KNOB_C[1], 0.0275))
cam_d.dof.focus_distance = (FOCUS - cpos).length
cam_d.dof.aperture_fstop = opt('fstop', 11.0)
scene.camera = cam

# ----------------------------------------------------------------- lights
def aim(obj, frm, to):
    obj.location = frm; obj.rotation_euler = look_q(to - frm).to_euler()

# sun through a hidden window-shaped gobo -> soft window patch, mullion shadows on the wall
D = Vector((0.80, -0.28, -0.60)).normalized()
sun_d = bpy.data.lights.new("Sun", 'SUN'); sun_d.energy = opt('sun', 3.4); sun_d.angle = math.radians(0.9); sun_d.color = (1.0, 0.92, 0.80)
sun = bpy.data.objects.new("Sun", sun_d); scene.collection.objects.link(sun)
q = look_q(D); sun.rotation_euler = q.to_euler()
P0 = TARGET - D * 1.0
ex, ey = q @ Vector((1, 0, 0)), q @ Vector((0, 1, 0))
def gobo_box(xa, xb, ya, yb):
    bpy.ops.mesh.primitive_cube_add(size=1)
    c = bpy.context.object; c.scale = (xb - xa, yb - ya, 0.02)
    c.location = P0 + ex * (xa + xb) / 2 + ey * (ya + yb) / 2; c.rotation_euler = q.to_euler()
    c.visible_camera = False; c.hide_render = False; c.display_type = 'WIRE'
    return c
wx0, wx1, wy0, wy1 = opt('win_x0', -0.50), opt('win_x1', 0.62), opt('win_y0', -0.42), opt('win_y1', 0.50)
BIG = 3.0
gobo_box(-BIG, wx0, -BIG, BIG); gobo_box(wx1, BIG, -BIG, BIG)
gobo_box(wx0, wx1, -BIG, wy0); gobo_box(wx0, wx1, wy1, BIG)
mxv, myv, mw = opt('mull_x', -0.36), opt('mull_y', 0.40), 0.035
gobo_box(mxv - mw/2, mxv + mw/2, wy0, wy1); gobo_box(wx0, wx1, myv - mw/2, myv + mw/2)
# a few leaves of a plant on the sill casting dappled shadow
rnd = random.Random(7)
for i in range(8):
    ang = math.radians(-18 + i * 7 + rnd.uniform(-3, 3)); r0 = 0.14 + i * 0.05 + rnd.uniform(0, 0.02)
    cxl = wx0 + opt('leaf_x', 0.06) + math.sin(ang) * r0 * 1.2; cyl = wy0 + opt('leaf_y', 0.0) + math.cos(ang) * r0 * 0.9
    bpy.ops.mesh.primitive_uv_sphere_add(radius=1, segments=16, ring_count=8)
    lf = bpy.context.object; lf.scale = (0.03, 0.085, 0.004); lf.rotation_euler = q.to_euler()
    lf.rotation_mode = 'QUATERNION'; lf.rotation_quaternion = q @ __import__('mathutils').Euler((0, 0, ang + rnd.uniform(-0.3, 0.3))).to_quaternion()
    lf.location = P0 + ex * cxl + ey * cyl + D * 0.1; lf.visible_camera = False

key_d = bpy.data.lights.new("WindowKey", 'AREA'); key_d.shape = 'RECTANGLE'; key_d.size = 0.7; key_d.size_y = 1.1
key_d.energy = opt('key', 20); key_d.color = (1.0, 0.95, 0.88)
key = bpy.data.objects.new("WindowKey", key_d); scene.collection.objects.link(key); aim(key, Vector((-1.0, 0.45, 0.55)), TARGET)
fill_d = bpy.data.lights.new("Fill", 'AREA'); fill_d.shape = 'RECTANGLE'; fill_d.size = 1.2; fill_d.size_y = 0.8
fill_d.energy = opt('fill', 6); fill_d.color = (0.85, 0.9, 1.0)
fill = bpy.data.objects.new("Fill", fill_d); scene.collection.objects.link(fill); aim(fill, Vector((1.2, -0.05, 1.1)), TARGET)
for lo in (key, fill): lo.visible_camera = False
# warm top bounce so frame top edge reads
rim_d = bpy.data.lights.new("Rim", 'AREA'); rim_d.shape = 'RECTANGLE'; rim_d.size = 0.6; rim_d.size_y = 0.3; rim_d.energy = opt('rim', 6); rim_d.color = (1.0, 0.94, 0.86)
rim = bpy.data.objects.new("Rim", rim_d); scene.collection.objects.link(rim); aim(rim, Vector((0.25, 0.9, 0.8)), TARGET); rim.visible_camera = False

world = bpy.data.worlds.new("World"); scene.world = world; world.use_nodes = True
bg = world.node_tree.nodes['Background']; bg.inputs['Color'].default_value = (0.85, 0.80, 0.73, 1); bg.inputs['Strength'].default_value = opt('ambient', 0.10)

# ----------------------------------------------------------------- render settings
scene.render.engine = 'CYCLES'; cy = scene.cycles
final = QUALITY.lower() == 'final'
W, H = 2560, 1440
pct = opt('res_pct', 100 if final else 50)
scene.render.resolution_x, scene.render.resolution_y, scene.render.resolution_percentage = W, H, int(pct)
cy.samples = int(opt('samples', 512 if final else 64)); cy.use_adaptive_sampling = True; cy.adaptive_threshold = 0.008 if final else 0.03
cy.use_denoising = True; cy.denoiser = 'OPENIMAGEDENOISE'
cy.max_bounces = 10; cy.diffuse_bounces = 5; cy.glossy_bounces = 6; cy.transmission_bounces = 4
cy.sample_clamp_indirect = 8.0; cy.caustics_reflective = False; cy.caustics_refractive = False
scene.render.filter_size = 1.2; cy.seed = int(opt('seed', 3))
vs = scene.view_settings
for vt in ('AgX', 'Filmic'):
    try: vs.view_transform = vt; break
    except TypeError: pass
for look in ('AgX - Medium High Contrast', 'Medium High Contrast', 'None'):
    try: vs.look = look; break
    except TypeError: pass
vs.exposure = opt('exposure', 0.3)
scene.render.image_settings.file_format = 'PNG'; scene.render.image_settings.color_mode = 'RGB'; scene.render.image_settings.color_depth = '8'
scene.render.filepath = os.path.abspath(OUT)

dev = 'CPU'
try:
    prefs = bpy.context.preferences.addons['cycles'].preferences
    for t in ('OPTIX', 'CUDA', 'HIP', 'ONEAPI'):
        try:
            prefs.compute_device_type = t; prefs.get_devices_for_type(t)
            gpus = [d for d in prefs.devices if d.type != 'CPU']
            if gpus:
                for d in prefs.devices: d.use = (d.type != 'CPU')
                dev = 'GPU'; break
        except Exception: pass
except Exception as e: print("device probe failed", e)
cy.device = dev
print("RENDER device=%s view=%s look=%s samples=%d res=%dx%d" % (dev, vs.view_transform, vs.look, cy.samples, W * pct / 100, H * pct / 100))
os.makedirs(os.path.dirname(os.path.abspath(OUT)), exist_ok=True)
bpy.ops.render.render(write_still=True)
print("DONE in %.1f s -> %s" % (time.time() - t0, OUT))
