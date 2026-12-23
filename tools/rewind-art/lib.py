import bpy, math, sys, os
from mathutils import Vector
OUT=os.path.join(os.path.dirname(os.path.abspath(__file__)),'out').replace('\\','/')
def reset(w,h,samples=160,alpha=True):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    s=bpy.context.scene; s.render.engine='CYCLES'
    p=bpy.context.preferences.addons['cycles'].preferences
    for kind in ('OPTIX','CUDA'):
        try:
            p.compute_device_type=kind; p.get_devices()
            if any(d.type==kind for d in p.devices):
                for d in p.devices: d.use=d.type==kind
                break
        except Exception as e: print('gpu',kind,e)
    s.cycles.device='GPU'; s.cycles.samples=samples; s.cycles.use_denoising=True; s.cycles.max_bounces=6
    s.render.resolution_x=w; s.render.resolution_y=h; s.render.film_transparent=alpha
    s.render.image_settings.file_format='PNG'; s.render.image_settings.color_mode='RGBA'
    s.view_settings.view_transform='AgX' if 'AgX' in [i.identifier for i in s.view_settings.bl_rna.properties['view_transform'].enum_items] or True else 'Filmic'
    try: s.view_settings.look='AgX - Medium High Contrast'
    except Exception: pass
    w_=bpy.data.worlds.new('w'); s.world=w_; w_.use_nodes=True
    w_.node_tree.nodes['Background'].inputs[0].default_value=(.02,.022,.028,1); w_.node_tree.nodes['Background'].inputs[1].default_value=.6
    return s
def col(h,a=1):
    h=h.lstrip('#'); f=lambda c:(c/12.92 if c<=.04045 else ((c+.055)/1.055)**2.4)
    return tuple(f(int(h[i:i+2],16)/255) for i in (0,2,4))+(a,)
def mat(name,color,rough,metal=0,bump=0,scale=60,coat=0,wear=0,aniso=0):
    m=bpy.data.materials.new(name); m.use_nodes=True; n=m.node_tree; b=n.nodes['Principled BSDF']
    b.inputs['Base Color'].default_value=col(color); b.inputs['Roughness'].default_value=rough; b.inputs['Metallic'].default_value=metal
    for k in ('Coat Weight','Clearcoat'):
        if k in b.inputs: b.inputs[k].default_value=coat; break
    if 'Anisotropic' in b.inputs: b.inputs['Anisotropic'].default_value=aniso
    tc=n.nodes.new('ShaderNodeTexCoord')
    if bump:
        t=n.nodes.new('ShaderNodeTexNoise'); t.inputs['Scale'].default_value=scale; t.inputs['Detail'].default_value=6; n.links.new(tc.outputs['Object'],t.inputs['Vector'])
        bp=n.nodes.new('ShaderNodeBump'); bp.inputs['Strength'].default_value=bump; bp.inputs['Distance'].default_value=.01
        n.links.new(t.outputs['Fac' if 'Fac' in t.outputs else 0],bp.inputs['Height']); n.links.new(bp.outputs[0],b.inputs['Normal'])
    if wear:
        t=n.nodes.new('ShaderNodeTexNoise'); t.inputs['Scale'].default_value=5; t.inputs['Detail'].default_value=9; n.links.new(tc.outputs['Object'],t.inputs['Vector'])
        r=n.nodes.new('ShaderNodeMapRange'); r.inputs[1].default_value=.35; r.inputs[2].default_value=.7; r.inputs[3].default_value=max(.05,rough-wear); r.inputs[4].default_value=min(1,rough+wear)
        n.links.new(t.outputs[0],r.inputs[0]); n.links.new(r.outputs[0],b.inputs['Roughness'])
    return m
def lathe(name,profile,m,axis='Y',seg=256,smooth=35,loc=(0,0,0)):
    """profil [(rayon, position sur l'axe)] tourné autour de l'axe."""
    v=[];f=[]
    for i in range(seg):
        a=2*math.pi*i/seg
        for r,h in profile:
            x,z=r*math.cos(a),r*math.sin(a); v.append((x,h,z) if axis=='Y' else (h,x,z) if axis=='X' else (x,z,h))
    k=len(profile)
    for i in range(seg):
        j=(i+1)%seg
        for q in range(k-1): f.append((i*k+q,i*k+q+1,j*k+q+1,j*k+q))
    me=bpy.data.meshes.new(name); me.from_pydata(v,[],f); me.update(); o=bpy.data.objects.new(name,me); bpy.context.collection.objects.link(o)
    me.materials.append(m); o.location=loc
    bpy.context.view_layer.objects.active=o; o.select_set(True)
    bpy.ops.object.mode_set(mode='EDIT'); bpy.ops.mesh.select_all(action='SELECT'); bpy.ops.mesh.remove_doubles(threshold=1e-5); bpy.ops.mesh.normals_make_consistent(inside=False); bpy.ops.object.mode_set(mode='OBJECT')
    for p in me.polygons: p.use_smooth=True
    b=o.modifiers.new('b','BEVEL'); b.width=.012; b.segments=4; b.limit_method='ANGLE'; b.angle_limit=math.radians(smooth)
    w=o.modifiers.new('w','WEIGHTED_NORMAL'); w.keep_sharp=True
    o.select_set(False); return o
def area(loc,target,size,power,color='#ffffff',sy=None):
    l=bpy.data.lights.new('a','AREA'); l.energy=power; l.color=col(color)[:3]; l.size=size
    if sy: l.shape='RECTANGLE'; l.size_y=sy
    o=bpy.data.objects.new('a',l); bpy.context.collection.objects.link(o); o.location=loc
    o.rotation_euler=(Vector(target)-Vector(loc)).to_track_quat('-Z','Y').to_euler(); return o
def cam(loc,target,lens=70,ortho=None):
    c=bpy.data.cameras.new('c'); o=bpy.data.objects.new('c',c); bpy.context.collection.objects.link(o); o.location=loc
    o.rotation_euler=(Vector(target)-Vector(loc)).to_track_quat('-Z','Y').to_euler(); c.lens=lens
    if ortho: c.type='ORTHO'; c.ortho_scale=ortho
    bpy.context.scene.camera=o; return o
def project(points):
    from bpy_extras.object_utils import world_to_camera_view as w
    s=bpy.context.scene; bpy.context.view_layer.update()
    return [(round(w(s,s.camera,Vector(p)).x,5),round(1-w(s,s.camera,Vector(p)).y,5)) for p in points]
def render(name): bpy.context.scene.render.filepath=f'{OUT}/{name}.png'; bpy.ops.render.render(write_still=True); print('OK',name)
def plate(m,x0,r=1.,t=.16,axis='Y',loc=(0,0,0),hub=None,hole=.12):
    """disque bumper : lèvre, creux, moyeu ; la face avant regarde -axe."""
    h=t/2
    p=[(hole,-h*.86),(.2*r,-h*.86),(.215*r,-h*.62),(.3*r,-h*.55),(.77*r,-h*.55),(.8*r,-h*.95),(.955*r,-h),(r,-h*.72),(r,h*.72),(.955*r,h),(.8*r,h*.95),(.77*r,h*.55),(.3*r,h*.55),(.215*r,h*.62),(.2*r,h*.86),(hole,h*.86),(hole,-h*.86)]
    return lathe('plate',p,m,axis,loc=loc)
