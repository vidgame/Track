import sys,os; sys.path.insert(0,os.path.dirname(os.path.abspath(__file__))); from lib import *
which=sys.argv[sys.argv.index('--')+1]; q=int(sys.argv[sys.argv.index('--')+2])

def room(wall_y,floor_z,wall='#1b1d21'):
    fl=mat('floor','#08090b',.36,0,.4,22,wear=.12); wl=mat('wall',wall,.75,0,.5,7,wear=.15)
    if floor_z is not None:
        bpy.ops.mesh.primitive_plane_add(size=60,location=(0,0,floor_z)); bpy.context.object.data.materials.append(fl)
    bpy.ops.mesh.primitive_plane_add(size=60,location=(0,wall_y,0),rotation=(math.radians(90),0,0)); bpy.context.object.data.materials.append(wl)
def wash(x,wy,z,p,color,size=1.6,d=2.2):
    o=area((x,wy-d,z),(x,wy,z),size,p,color); o.visible_glossy=False; o.visible_camera=False
def pcam(d,target,h,dirv=(0,-1,.06)):
    v=Vector(dirv).normalized()*d; t=Vector(target); return cam(tuple(t+v),target,36*d/h)
W,H=1296,2064
if which=='bar':     # bout de barre chargé, disque or devant
    reset(W,H,q,alpha=False); room(4.2,-1.)
    gold=mat('gold','#f0ac00',.34,0,.3,240,coat=.45,wear=.14); blk=mat('rub','#141518',.6,0,.35,200,wear=.12); st=mat('steel','#c9ced6',.2,1,.03,30,wear=.1,aniso=.4); dk=mat('dst','#d5dae2',.16,1,.04,90)
    plate(gold,0,loc=(0,0,0),hole=.13)
    for i,(m,r) in enumerate([(gold,1.),(blk,1.),(blk,1.),(blk,.8)]): plate(m,0,r=r,t=.2,loc=(0,.2+i*.215,0),hole=.13)
    lathe('ring',[(.12,-.095),(.27,-.095),(.29,-.08),(.29,-.03),(.12,-.03),(.12,-.095)],st)
    # manchon, embout et collier de serrage
    lathe('sleeve',[(0,-.62),(.085,-.62),(.105,-.6),(.112,-.585),(.112,2.2),(0,2.2)],st)
    lathe('cap',[(0,-.628),(.05,-.628),(.056,-.622),(.056,-.6),(0,-.6)],dk)
    lathe('collar',[(.112,-.34),(.2,-.34),(.215,-.325),(.215,-.13),(.2,-.115),(.112,-.115),(.112,-.34)],dk)
    lathe('bar',[(0,.9),(.055,.9),(.055,9),(0,9)],st)
    lathe('flange',[(.05,.95),(.19,.95),(.19,1.08),(.05,1.08),(.05,.95)],st)
    area((-3.4,-2.2,3.),(0,0,0),1.3,300,'#fff1d8'); area((3.2,-2.4,.4),(0,0,0),.5,90,'#ffd9a0',3.4); area((-.6,-3.5,3.6),(0,0,0),.6,70,'#ffffff',2); area((-1.2,2.8,2.4),(0,.3,0),1.6,260,'#ffcf70'); area((0,-4,-3),(0,0,0),3,28,'#8fa8ff')
    pcam(6.6,(.02,.1,-.34),4.35,(-3.1,-5.6,.95)); wash(2.6,4.2,1.7,260,'#ffb020')
    print('QUAD',project([(-1,-.05,1),(1,-.05,1),(1,-.05,-1),(-1,-.05,-1)]))
    render('s-bar')
if which=='kettle':
    reset(W,H,q,alpha=False); room(3.4,-.825)
    iron=mat('ki','#202227',.5,.35,.5,140,coat=.12,wear=.14); band=mat('band','#8b3dff',.35,0,.1,200,coat=.4); st=mat('steel','#c9ced6',.22,1,.05,60)
    bpy.ops.mesh.primitive_uv_sphere_add(segments=160,ring_count=96,radius=1); o=bpy.context.object
    for v in o.data.vertices:
        if v.co.z<-.8: v.co.z=-.8+(v.co.z+.8)*.12
        # deux faces plates, comme une vraie fonte de compétition
        if abs(v.co.y)>.8: v.co.y=math.copysign(.8+(abs(v.co.y)-.8)*.22,v.co.y)
    o.data.materials.append(iron); bpy.ops.object.shade_smooth()
    def tube(pts,rads,m):
        c=bpy.data.curves.new('h','CURVE'); c.dimensions='3D'; c.bevel_depth=1; c.bevel_resolution=12; c.resolution_u=24; c.use_fill_caps=True
        s=c.splines.new('NURBS'); s.points.add(len(pts)-1); s.use_endpoint_u=True; s.order_u=4
        for p,co,r in zip(s.points,pts,rads): p.co=(*co,1); p.radius=r
        ob=bpy.data.objects.new('h',c); bpy.context.collection.objects.link(ob); c.materials.append(m); return ob
    tube([(-.42,0,.72),(-.56,0,.98),(-.74,0,1.3),(-.72,0,1.72),(-.36,0,1.93),(0,0,1.95),(.36,0,1.93),(.72,0,1.72),(.74,0,1.3),(.56,0,.98),(.42,0,.72)],[.27,.2,.165,.16,.16,.16,.16,.16,.165,.2,.27],iron)
    for sx in (-1,1): tube([(sx*.575,0,1.0),(sx*.6,0,1.05),(sx*.63,0,1.1),(sx*.66,0,1.15)],[.212,.207,.2,.194],band)
    area((-3,-3.4,3.6),(0,0,.3),2.4,430,'#efe6ff'); area((3.3,.6,1.6),(0,0,.4),1.,190,'#a45cff',3).data.spread=math.radians(60); area((-2.6,1.6,3.6),(0,0,.8),1.6,240,'#c9a0ff').data.spread=math.radians(50); area((0,-4,-2.4),(0,0,0),3,30,'#8fa8ff')
    pcam(9,(0,0,.4),5.5,(0,-1,.1)); wash(-1.1,3.4,2.1,190,'#7a35ff')
    print('FACE',project([(0,-.84,0),(.6,-.84,0),(0,0,-.83)]))
    render('s-kettle')
if which=='chrono':
    reset(W,H,q,alpha=False); room(.55,None)
    st=mat('steel','#d2d7df',.2,1,.02,120); dk=mat('dst','#3a3d44',.34,1,.15,120,wear=.1); dial=mat('dial','#0b0c0e',.45,0,.12,300); orr=mat('or','#ff7a22',.35,0,.05,100,coat=.3)
    lathe('case',[(0,.16),(.9,.16),(.99,.1),(1.02,.02),(1.02,-.06),(.985,-.13),(.93,-.165),(.86,-.165),(.835,-.14),(.825,-.05),(.82,-.02),(0,-.02)],st)
    lathe('dial',[(0,-.03),(.822,-.03),(.822,-.024),(0,-.024)],dial)
    lathe('rehaut',[(.822,-.03),(.79,-.03),(.822,-.075),(.822,-.03)],dk)
    def barrel(cx,cz,ang,r,h0,h1,m,knurl=0):
        import bmesh
        me=bpy.data.meshes.new('b'); bm=bmesh.new(); n=96
        rows=[(r*.93,h0),(r,h0+.02),(r,h1-.03),(r*.9,h1),(0,h1)]
        prev=None
        for rr,h in rows:
            ring=[]
            for i in range(n):
                a=2*math.pi*i/n; k=rr*(1-(knurl if i%4 in(0,1) and rr>.0 else 0)); ring.append(bm.verts.new((k*math.cos(a),k*math.sin(a),h)))
            if prev: [bm.faces.new((prev[i],prev[(i+1)%n],ring[(i+1)%n],ring[i])) for i in range(n)]
            prev=ring
        bm.to_mesh(me); o=bpy.data.objects.new('b',me); bpy.context.collection.objects.link(o); me.materials.append(m); o.rotation_euler=(0,ang,0); o.location=(cx,0,cz)
        b=o.modifiers.new('b','BEVEL'); b.width=.006; b.segments=3; return o
    barrel(0,0,0,.075,.98,1.16,st); barrel(0,0,0,.15,1.14,1.36,st,.07)
    for a in (-38,38): barrel(0,0,math.radians(a),.055,.98,1.1,st); barrel(0,0,math.radians(a),.095,1.08,1.2,orr if a>0 else st)
    bpy.ops.mesh.primitive_torus_add(major_radius=.2,minor_radius=.032,major_segments=128,minor_segments=32,location=(0,0,1.5),rotation=(math.radians(90),0,0)); bpy.context.object.data.materials.append(st); bpy.ops.object.shade_smooth()
    area((-2.8,-3,3.2),(0,0,.2),2.4,330,'#fff4ea'); area((3.2,-.8,.4),(0,0,0),.8,150,'#ff8a3c',3); area((-.6,2.6,3),(0,0,.4),1.6,200,'#ffd0b0'); area((0,-4,-3.2),(0,0,0),3,40,'#9fb4ff')
    pcam(9,(0,0,.06),5.2,(0,-1,0)); wash(-.9,.55,1.5,70,'#ff6a10',1.2,1.6)
    cord=mat('cord','#ff6a10',.7,0,.6,160)
    for sx in (-1,1):
        cu=bpy.data.curves.new('h','CURVE'); cu.dimensions='3D'; cu.bevel_depth=.035; cu.bevel_resolution=8; sp=cu.splines.new('BEZIER'); sp.bezier_points.add(1)
        for p,co in zip(sp.bezier_points,((sx*.02,-.02,1.66),(sx*.62,.1,4.2))): p.co=co; p.handle_left_type=p.handle_right_type='AUTO'
        ob=bpy.data.objects.new('h',cu); bpy.context.collection.objects.link(ob); cu.materials.append(cord)
    print('DIAL',project([(0,-.03,0),(.822,-.03,0),(0,-.03,.822)]))
    render('s-chrono')

if which=='wall':
    reset(W,H,q,alpha=False); room(.5,None)
    # panneau d'acier perforé : le mur de rangement d'une salle
    import bmesh
    me=bpy.data.meshes.new('p'); bm=bmesh.new(); st=.2; n=16; hr=.036
    for ix in range(-9,9):
        for iz in range(-16,16):
            cx,cz=(ix+.5)*st,(iz+.5)*st
            sq=[]
            for k in range(n):
                a=2*math.pi*k/n; u,v=math.cos(a),math.sin(a); f=st/2/max(abs(u),abs(v)); sq.append((bm.verts.new((cx+u*f,0,cz+v*f)),bm.verts.new((cx+u*hr,0,cz+v*hr)),bm.verts.new((cx+u*hr,.03,cz+v*hr))))
            for k in range(n):
                A,B=sq[k],sq[(k+1)%n]; bm.faces.new((A[0],B[0],B[1],A[1])); bm.faces.new((A[1],B[1],B[2],A[2]))
    bm.to_mesh(me); o=bpy.data.objects.new('p',me); bpy.context.collection.objects.link(o); me.materials.append(mat('pan','#24282a',.42,.6,.18,40,wear=.14))
    area((2.3,-1.7,2.6),(.3,0,.6),1.2,250,'#12e48a',2); area((-2.6,-2.6,3.2),(-.4,0,1),1.6,90,'#eafff5'); area((-2.2,-1.2,-2.8),(0,0,-1.6),1.,40,'#12e48a',2)
    pcam(9,(0,0,0),5.2,(0,-1,0)); render('s-wall')
if which=='disc':    # petit disque du calendrier et broche vide, face à nous
    reset(420,420,q)
    iron=mat('i','#4a4d56',.42,.6,.35,60,wear=.1); g=mat('g','#1fd68f',.34,0,.15,90,coat=.35)
    lathe('rim',[(.76,-.12),(.8,-.17),(.95,-.17),(1,-.12),(1,.12),(.76,.12),(.76,-.12)],g); lathe('face',[(0,-.07),(.7,-.07),(.76,-.1),(.78,-.1),(.78,.1),(0,.1)],iron)
    area((-2.8,-3,3.2),(0,0,0),2.,260,'#f0fff8'); area((3,-1,-.4),(0,0,0),1,90,'#58ffc0',3); area((0,-4,-3),(0,0,0),3,30,'#9fb4ff')
    cam((0,-9,0),(0,0,0),ortho=2.16); render('disc')
    reset(420,420,q); st=mat('steel','#d2d7df',.3,1,.03,60); dk=mat('d','#4a4d55',.5,.5,.2,60)
    lathe('fl',[(0,0),(.46,0),(.5,.03),(.5,.1),(0,.1)],dk); lathe('peg',[(0,-.62),(.17,-.62),(.2,-.59),(.2,.02),(0,.02)],st)
    area((-2.8,-3,3.2),(0,0,0),2.,240,'#f0fff8'); area((3,-1,-.4),(0,0,0),1,80,'#58ffc0',3); area((0,-4,-3),(0,0,0),3,30,'#9fb4ff')
    cam((0,-9,0),(0,0,0),ortho=2.16); render('peg')
