import sys,os; sys.path.insert(0,os.path.dirname(os.path.abspath(__file__))); from lib import *
a=sys.argv[sys.argv.index('--')+1:]; q=int(a[0]); months=[int(x) for x in a[1].split(',')]; load=int(a[2]); size=int(a[3])
SK={1:('#0c1430','#33508f','#a9c4ea','#eef4ff',.72,.80,.32),2:('#231c46','#8a4f8f','#ffa9a0','#ffe3d2',.36,.40,.5),3:('#2c4a72','#7da0bb','#f0ddb8','#fff6df',.66,.50,.46),4:('#2b6ea0','#8fcbd6','#ffdca0','#fff3cf',.34,.46,.5),5:('#1d7a6c','#7cc58a','#f2e88e','#fffbd0',.66,.58,.46),6:('#0e76a0','#5cc4c4','#dff3b8','#ffffe6',.34,.70,.42),7:('#0a5fa8','#36a5dc','#b4ecf0','#ffffff',.66,.76,.42),8:('#0c5b74','#48b3a4','#ffd977','#fff0b4',.34,.52,.52),9:('#39456b','#c98672','#ffcb84','#ffedc4',.66,.46,.54),10:('#331446','#b5343f','#ff9a3d','#ffe3a0',.36,.42,.6),11:('#1a2136','#4d5d7c','#a7b4c8','#e3eaf5',.64,.56,.4),12:('#080c28','#2d2f73','#8a6cc0','#f3ecff',.34,.80,.32)}
s=reset(size,size,q,alpha=False)
blk=mat('rub','#17181c',.42,0,.25,120,coat=.25,wear=.1); st=mat('steel','#d2d7df',.18,1,.02,60); fl=mat('floor','#08090b',.3,0,.25,9,wear=.1)
bpy.ops.mesh.primitive_plane_add(size=80); bpy.context.object.data.materials.append(fl)
T=[(blk,1.,.24),(blk,1.,.24),(blk,.82,.2),(blk,.64,.16),(blk,.5,.14)][:load]
BZ=1.0 if load else .19
for sd in (-1,1):
    x=2.75
    for m,r,t in T:
        x+=t/2; plate(m,0,r=r,t=t,axis='X',loc=(sd*x,0,1.0),hole=.12); x+=t/2+.015
    lathe('c',[(.11,sd*x),(.2,sd*x),(.2,sd*(x+.14)),(.11,sd*(x+.14)),(.11,sd*x)],st,'X',loc=(0,0,BZ))
    lathe('s',[(.1,sd*2.6),(.1,sd*4.15),(.085,sd*4.18),(0,sd*4.18)],st,'X',loc=(0,0,BZ)); lathe('f',[(.05,sd*2.56),(.19,sd*2.56),(.19,sd*2.72),(.05,sd*2.72)],st,'X',loc=(0,0,BZ))
lathe('b',[(.058,-2.7),(.058,2.7)],st,'X',loc=(0,0,BZ))
C=cam((8.3,-5.4,1.25),(1.35,.0,1.28),58)
bpy.context.view_layer.update(); M=C.matrix_world
def at(u,v,d):   # point à la distance d, en coordonnées d'image 0..1
    f=C.data.view_frame(scene=s); w=f[0].x-f[2].x if False else 2*abs(f[0].x); h=2*abs(f[0].y); z=abs(f[0].z)
    return M@Vector(((u-.5)*w*d/z,(v-.5)*h*d/z,-d))
def emis(name): m=bpy.data.materials.new(name); m.use_nodes=True; n=m.node_tree; n.nodes.clear(); e=n.nodes.new('ShaderNodeEmission'); o=n.nodes.new('ShaderNodeOutputMaterial'); n.links.new(e.outputs[0],o.inputs[0]); return m,n,e
bpy.ops.mesh.primitive_plane_add(size=1); sky=bpy.context.object; sky.rotation_euler=C.rotation_euler; sky.location=at(.5,.62,30); sky.scale=(60,26,1)
m,n,e=emis('sky'); tc=n.nodes.new('ShaderNodeTexCoord'); sep=n.nodes.new('ShaderNodeSeparateXYZ'); ramp=n.nodes.new('ShaderNodeValToRGB'); n.links.new(tc.outputs['Generated'],sep.inputs[0]); n.links.new(sep.outputs[1],ramp.inputs[0]); n.links.new(ramp.outputs[0],e.inputs[0]); sky.data.materials.append(m); ramp.color_ramp.elements.new(.5)
bpy.ops.mesh.primitive_circle_add(vertices=128,radius=1,fill_type='NGON'); sun=bpy.context.object; sun.rotation_euler=C.rotation_euler; m2,n2,e2=emis('sun'); sun.data.materials.append(m2)
key=area(at(.5,.75,16),(0,0,1),5,1,'#ffffff'); fill=area((5,-9,4),(2.5,0,1),4,420,'#dfe6ff'); side=area((10,1.5,4.5),(3,0,1),1.6,420,'#ffffff')
for l in (key,fill): l.visible_glossy=False
fl.node_tree.nodes['Principled BSDF'].inputs['Specular IOR Level'].default_value=.35
s.view_settings.look='None'; s.view_settings.view_transform='Standard'
for k in months:
    top,mid,low,li,sx,sy,r=SK[k]; sx=.36; r=.5; E=ramp.color_ramp.elements
    E[0].position=.26; E[0].color=col(low); E[1].position=.5; E[1].color=col(mid); E[2].position=.86; E[2].color=col(top)
    e.inputs[1].default_value=1.
    sun.location=at(sx,sy,28); sun.scale=(r*6.2,)*3; e2.inputs[0].default_value=col(li); e2.inputs[1].default_value=1.
    key.location=at(sx,sy+.05,15); key.rotation_euler=(Vector((0,0,1))-key.location).to_track_quat('-Z','Y').to_euler(); key.data.color=col(li)[:3]; key.data.energy=2600
    side.data.color=col(li)[:3]
    render(f'm{k:02d}-{load}')
