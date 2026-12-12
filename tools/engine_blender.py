import bpy, math, json, sys, os
from mathutils import Vector, Matrix
from bpy_extras.object_utils import world_to_camera_view

OUT = sys.argv[sys.argv.index('--')+1] if '--' in sys.argv else '/tmp/bl/out'
NF = int(sys.argv[sys.argv.index('--')+2]) if '--' in sys.argv else 30
ONLY = int(sys.argv[sys.argv.index('--')+3]) if '--' in sys.argv and len(sys.argv) > sys.argv.index('--')+3 else -1
os.makedirs(OUT, exist_ok=True)
bpy.ops.wm.read_factory_settings(use_empty=True)
sc = bpy.context.scene

def mat(name, col, metal, rough, emit=None):
    m = bpy.data.materials.new(name); m.use_nodes = True
    b = m.node_tree.nodes['Principled BSDF']
    b.inputs['Base Color'].default_value = (*col, 1)
    b.inputs['Metallic'].default_value = metal
    b.inputs['Roughness'].default_value = rough
    return m
STEEL = mat('steel', (0.62, 0.63, 0.66), 1.0, 0.28)
DSTEEL = mat('dsteel', (0.35, 0.36, 0.39), 1.0, 0.38)
ALU = mat('alu', (0.72, 0.73, 0.75), 0.7, 0.45)
PIST = mat('pist', (0.8, 0.8, 0.82), 0.9, 0.3)
RING = mat('ring', (0.12, 0.12, 0.13), 1.0, 0.35)
CUT = mat('cut', (0.045, 0.047, 0.052), 0.35, 0.55)
HEAD = mat('head', (0.5, 0.52, 0.55), 0.8, 0.4)
CER = mat('cer', (0.92, 0.92, 0.88), 0.0, 0.3)
PAN = mat('pan', (0.18, 0.19, 0.21), 0.6, 0.5)
COVER = mat('cover', (0.08, 0.08, 0.09), 0.3, 0.35)

def cyl(name, r, depth, loc, rot=(0,0,0), m=STEEL, verts=48):
    bpy.ops.mesh.primitive_cylinder_add(vertices=verts, radius=r, depth=depth, location=loc, rotation=rot)
    o = bpy.context.object; o.name = name; o.data.materials.append(m)
    bpy.ops.object.shade_smooth(); return o
def box(name, size, loc, m):
    bpy.ops.mesh.primitive_cube_add(size=1, location=loc)
    o = bpy.context.object; o.name = name; o.scale = size; o.data.materials.append(m)
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True); return o
def bevel(o, w=0.02, seg=3):
    md = o.modifiers.new('bv', 'BEVEL'); md.width = w; md.segments = seg; md.limit_method = 'ANGLE'
def cutfront(o, zcut=0.0):
    c = box('cutter', (10, 10, 4), (0, 0, zcut + 2), CUT)
    md = o.modifiers.new('cut', 'BOOLEAN'); md.operation = 'DIFFERENCE'; md.object = c
    md.solver = 'EXACT'; md.material_mode = 'TRANSFER'
    c.hide_render = True; c.hide_viewport = True
    return c
def sub(o, cutter):
    md = o.modifiers.new('b', 'BOOLEAN'); md.operation = 'DIFFERENCE'; md.object = cutter; md.solver = 'EXACT'
    cutter.hide_render = True; cutter.hide_viewport = True

XS = [-1.5, -0.5, 0.5, 1.5]; OFF = [0, math.pi, math.pi, 0]
CR, ROD, BORE = 0.28, 0.85, 0.36
X90 = (0, math.pi/2, 0)  # cylinder along X

# ---- block (cut front half) ----
blk = box('block', (4.3, 1.3, 1.1), (0, 0.9, 0), ALU); bevel(blk, 0.03)
for x in XS:
    sub(blk, cyl('bore', BORE + 0.015, 2, (x, 1.0, 0), m=ALU))
sub(blk, box('crankcase', (4.0, 0.9, 0.9), (0, 0.0, 0), ALU))
cutfront(blk)
# liners visible as darker rim? skip
pan = box('pan', (4.2, 0.55, 1.0), (0, -0.45, 0), PAN); bevel(pan, 0.06)
sub(pan, box('panin', (4.0, 0.6, 0.86), (0, -0.38, 0), PAN)); cutfront(pan)
head = box('head', (4.3, 0.34, 1.1), (0, 1.72, 0), HEAD); bevel(head, 0.03)
for x in XS:
    sub(head, cyl('ch', BORE, 0.2, (x, 1.56, 0), m=HEAD))
cutfront(head)
cov = box('cover', (4.1, 0.28, 1.0), (0, 2.03, 0), COVER); bevel(cov, 0.08, 4)
cutfront(cov, 0.0)
# camshafts in cover
cams = []
for zc in (-0.22, 0.22):
    cm = cyl('cam', 0.06, 4.0, (0, 2.0, zc), X90, STEEL); cams.append(cm)
    for x in XS:
        for dx in (-0.12, 0.12):
            lobe = cyl('lobe', 0.09, 0.07, (x+dx, 2.0, zc), X90, STEEL)
            lobe.scale = (1, 1.35, 1); lobe.parent = cm; lobe.matrix_parent_inverse = cm.matrix_world.inverted()
# spark plugs
plugs = []
for x in XS:
    cyl('plug_c', 0.055, 0.22, (x, 2.28, 0), m=CER)
    cyl('plug_h', 0.08, 0.08, (x, 2.18, 0), m=STEEL, verts=6)
    plugs.append(Vector((x, 1.62, 0)))

# ---- crankshaft ----
crank = bpy.data.objects.new('crank', None); sc.collection.objects.link(crank)
def ck(o):
    o.parent = crank
for xj in [-2.0, -1.0, 0.0, 1.0, 2.0]:
    ck(cyl('main', 0.11, 0.34, (xj, 0, 0), X90, STEEL))
for i, x in enumerate(XS):
    ang = OFF[i]
    py, pz = CR*math.cos(ang), CR*math.sin(ang)
    ck(cyl('pin', 0.1, 0.36, (x, py, pz), X90, STEEL))
    for dx in (-0.22, 0.22):
        w = box('web', (0.08, 0.62, 0.3), (x+dx, 0, 0), DSTEEL); bevel(w, 0.03)
        # web points toward pin; counterweight opposite
        w.rotation_euler = (ang, 0, 0)
        w.location = (x+dx, 0.06*math.cos(ang), 0.06*math.sin(ang))
        ck(w)
        cw = cyl('cw', 0.3, 0.08, (x+dx, -0.18*math.cos(ang), -0.18*math.sin(ang)), X90, DSTEEL)
        ck(cw)
fly = cyl('flywheel', 0.75, 0.1, (2.45, 0, 0), X90, DSTEEL, 96); ck(fly)
for k in range(8):
    a = k*math.pi/4
    ck(cyl('hole', 0.06, 0.12, (2.45, 0.45*math.cos(a), 0.45*math.sin(a)), X90, RING, 16))
pul = cyl('pulley', 0.28, 0.14, (-2.35, 0, 0), X90, STEEL); ck(pul)

# ---- pistons + rods ----
pist, rods = [], []
for i, x in enumerate(XS):
    p = bpy.data.objects.new('P%d' % i, None); sc.collection.objects.link(p)
    body = cyl('pbody', BORE-0.005, 0.38, (0, 0.04, 0), (math.pi/2, 0, 0), PIST); body.parent = p
    for k, yy in enumerate((0.17, 0.12, 0.07)):
        rg = cyl('ring', BORE-0.002, 0.018, (0, yy, 0), (math.pi/2, 0, 0), RING); rg.parent = p
    wp = cyl('wpin', 0.06, 0.5, (0, 0, 0), X90, STEEL); wp.parent = p
    pist.append(p)
    r = bpy.data.objects.new('R%d' % i, None); sc.collection.objects.link(r)
    beam = box('beam', (0.08, ROD, 0.12), (0, ROD/2, 0), STEEL); bevel(beam, 0.02); beam.parent = r
    be = cyl('bigend', 0.15, 0.12, (0, 0, 0), X90, STEEL); be.parent = r
    se = cyl('smallend', 0.09, 0.1, (0, ROD, 0), X90, STEEL); se.parent = r
    rods.append(r)
# fix: rotate cylinder bodies: primitive cylinder axis is Z; we rotated by +90 about X -> axis Y. ok.

# ---- camera, lights, world ----
cam = bpy.data.cameras.new('cam'); cam.lens = 50
co = bpy.data.objects.new('cam', cam); sc.collection.objects.link(co)
sc.camera = co
target = Vector((0.1, 0.75, 0))
co.location = target + Vector((-4.2, 3.6, 8.6)) * 0.8
def look(o, tgt):
    f = (tgt - o.location).normalized(); up = Vector((0, 1, 0))
    rt = f.cross(up).normalized(); u = rt.cross(f)
    o.rotation_euler = Matrix((rt, u, -f)).transposed().to_euler()
look(co, target)
def light(name, typ, loc, energy, size=3, col=(1,1,1)):
    l = bpy.data.lights.new(name, typ); l.energy = energy; l.color = col
    if typ == 'AREA': l.size = size
    o = bpy.data.objects.new(name, l); sc.collection.objects.link(o); o.location = loc
    look(o, target)
light('key', 'AREA', (-5, 7, 6), 1400, 4)
light('fill', 'AREA', (6, 3, 6), 500, 5, (0.85, 0.9, 1))
light('rim', 'AREA', (2, 5, -6), 900, 4)
light('low', 'AREA', (-3, -3, 5), 250, 3, (1, 0.95, 0.9))
w = bpy.data.worlds.new('w'); sc.world = w; w.use_nodes = True
w.node_tree.nodes['Background'].inputs['Color'].default_value = (0.35, 0.37, 0.4, 1)
w.node_tree.nodes['Background'].inputs['Strength'].default_value = 0.6

sc.render.engine = 'CYCLES'; sc.cycles.device = 'CPU'
sc.cycles.samples = 64; sc.cycles.use_denoising = True
sc.render.film_transparent = True
RW, RH = 300, 214
sc.render.resolution_x = RW; sc.render.resolution_y = RH; sc.render.resolution_percentage = 100
sc.render.image_settings.file_format = 'PNG'; sc.render.image_settings.color_mode = 'RGBA'
sc.view_settings.view_transform = 'AgX'; sc.view_settings.look = 'AgX - Medium High Contrast'

meta = {'w': RW, 'h': RH, 'frames': NF, 'chambers': [], 'plugs': []}
def proj(v):
    p = world_to_camera_view(sc, co, v); return [round(p.x*RW, 1), round((1-p.y)*RH, 1)]
for fr in range(NF):
    th = 2*math.pi*fr/NF
    crank.rotation_euler = (th, 0, 0)
    for cm in cams: cm.rotation_mode = 'ZYX'; cm.rotation_euler = (0, math.pi/2, th/2)
    ch = []
    for i, x in enumerate(XS):
        ph = th + OFF[i]
        py, pz = CR*math.cos(ph), CR*math.sin(ph)
        s = CR*math.sin(ph)
        yp = CR*math.cos(ph) + math.sqrt(ROD*ROD - s*s)
        pist[i].location = (x, yp, 0)
        r = rods[i]; r.location = (x, py, pz)
        r.rotation_euler = (math.atan2(-pz, yp - py), 0, 0)
        ch.append(proj(Vector((x, (yp + 0.23 + 1.55) / 2, 0))) + [round(abs(proj(Vector((x+BORE, (yp+0.23+1.55)/2, 0)))[0]-proj(Vector((x, (yp+0.23+1.55)/2, 0)))[0]), 1)])
    meta['chambers'].append(ch)
    if ONLY < 0 or fr == ONLY:
        sc.render.filepath = os.path.join(OUT, 'e%02d.png' % fr)
        bpy.ops.render.render(write_still=True)
meta['plugs'] = [proj(Vector((x, 2.38, 0))) for x in XS]
json.dump(meta, open(os.path.join(OUT, 'meta.json'), 'w'))
print('DONE')
