# The dream behind VAPOR: a flooded hall that goes on, arches onto a dusk sky, stairs to a lit door.
import bpy, math, sys
MOON=(.613,.95,.150)
W,H,SPP,PHASE,OUT=int(sys.argv[1]),int(sys.argv[2]),int(sys.argv[3]),float(sys.argv[4]),sys.argv[5]
bpy.ops.wm.read_factory_settings(use_empty=True)
S=bpy.context.scene; S.render.engine='CYCLES'; S.cycles.device='CPU'; S.cycles.samples=SPP; S.cycles.use_denoising=True
S.cycles.max_bounces=6; S.render.resolution_x,S.render.resolution_y=W,H; S.render.threads=4
S.view_settings.view_transform='AgX'; S.render.filepath=OUT; S.render.image_settings.file_format='PNG'
def lin(h): 
    f=lambda c:(c/12.92 if c<=.04045 else ((c+.055)/1.055)**2.4); h=h.lstrip('#'); return tuple(f(int(h[i:i+2],16)/255) for i in(0,2,4))+(1,)
def mat(name): 
    m=bpy.data.materials.new(name); m.use_nodes=True; n=m.node_tree; return m,n,n.nodes['Principled BSDF']
# tiles
def tiles(name,a,b,grout,size):
    m,n,p=mat(name); g=n.nodes.new('ShaderNodeNewGeometry'); 
    # box mapping by normal: choose plane coordinates
    sep=n.nodes.new('ShaderNodeSeparateXYZ'); n.links.new(g.outputs['Position'],sep.inputs[0])
    sn=n.nodes.new('ShaderNodeSeparateXYZ'); n.links.new(g.outputs['Normal'],sn.inputs[0])
    ab=n.nodes.new('ShaderNodeMath'); ab.operation='ABSOLUTE'; n.links.new(sn.outputs[0],ab.inputs[0])
    gx=n.nodes.new('ShaderNodeMath'); gx.operation='GREATER_THAN'; gx.inputs[1].default_value=.6; n.links.new(ab.outputs[0],gx.inputs[0])
    az=n.nodes.new('ShaderNodeMath'); az.operation='ABSOLUTE'; n.links.new(sn.outputs[2],az.inputs[0])
    gz=n.nodes.new('ShaderNodeMath'); gz.operation='GREATER_THAN'; gz.inputs[1].default_value=.6; n.links.new(az.outputs[0],gz.inputs[0])
    mu=n.nodes.new('ShaderNodeMix'); n.links.new(gx.outputs[0],mu.inputs[0]); n.links.new(sep.outputs[0],mu.inputs[2]); n.links.new(sep.outputs[1],mu.inputs[3])
    mv=n.nodes.new('ShaderNodeMix'); n.links.new(gz.outputs[0],mv.inputs[0]); n.links.new(sep.outputs[2],mv.inputs[2]); n.links.new(sep.outputs[1],mv.inputs[3])
    c=n.nodes.new('ShaderNodeCombineXYZ'); n.links.new(mu.outputs[0],c.inputs[0]); n.links.new(mv.outputs[0],c.inputs[1])
    t=n.nodes.new('ShaderNodeTexBrick'); t.offset=0; t.inputs['Scale'].default_value=1; t.inputs['Brick Width'].default_value=size; t.inputs['Row Height'].default_value=size
    t.inputs['Mortar Size'].default_value=size*.045; t.inputs['Color1'].default_value=lin(a); t.inputs['Color2'].default_value=lin(b); t.inputs['Mortar'].default_value=lin(grout)
    n.links.new(c.outputs[0],t.inputs['Vector']); n.links.new(t.outputs['Color'],p.inputs['Base Color']); p.inputs['Roughness'].default_value=.25
    bu=n.nodes.new('ShaderNodeBump'); bu.inputs['Strength'].default_value=.25; bu.invert=True; n.links.new(t.outputs['Fac'],bu.inputs['Height']); n.links.new(bu.outputs[0],p.inputs['Normal']); return m
wall=tiles('wall','#D6B4E6','#CDACE2','#B697D2',.28); stairm=tiles('stair','#F2D6E6','#EACBE2','#CBA9D2',.28)
risem=tiles('rise','#8E6FB4','#8668AE','#7A5EA0',.28)
def add(verts,faces,m):
    me=bpy.data.meshes.new('m'); me.from_pydata(verts,[],faces); me.validate(); me.update(); o=bpy.data.objects.new('o',me); S.collection.objects.link(o); me.materials.append(m); return o
def box(a,b,m):
    (x,y,z),(X,Y,Z)=a,b; return add([(x,y,z),(X,y,z),(X,Y,z),(x,Y,z),(x,y,Z),(X,y,Z),(X,Y,Z),(x,Y,Z)],[(0,3,2,1),(4,5,6,7),(0,1,5,4),(1,2,6,5),(2,3,7,6),(3,0,4,7)],m)
# a wall with arches as a filled curve, extruded
def arches(L,HT,holes,thick,m,place):
    cu=bpy.data.curves.new('w','CURVE'); cu.dimensions='2D'; cu.fill_mode='BOTH'; cu.extrude=thick/2
    def spl(p):
        s=cu.splines.new('POLY'); s.points.add(len(p)-1); s.use_cyclic_u=True
        for q,(x,y) in zip(s.points,p): q.co=(x,y,0,1)
    spl([(0,-1),(L,-1),(L,HT),(0,HT)])
    for (x,w,z0,h) in holes: r=w/2; spl([(x-r,z0),(x+r,z0)]+[(x+r*math.cos(a*math.pi/28),z0+h-r+r*math.sin(a*math.pi/28)) for a in range(29)])
    o=bpy.data.objects.new('w',cu); S.collection.objects.link(o); cu.materials.append(m); place(o); return o
D=30; HW=5.6; HT=7.2
side=[(2.4+i*3.9,2.5,.0,5.1) for i in range(7)]
def L(o): o.rotation_euler=(math.pi/2,0,math.pi/2); o.location=(-HW,0,0)
def R(o): o.rotation_euler=(math.pi/2,0,math.pi/2); o.location=(HW,0,0)
def F(o): o.rotation_euler=(math.pi/2,0,0); o.location=(-HW,D,0)
arches(D,HT,side,.7,wall,L); arches(D,HT,side,.7,wall,R)
arches(2*HW,HT+9,[(HW,2.3,2.9,3.9)],.7,wall,F)
# ribs where a ceiling would be: it is open to the sky
for i in range(7): box((-HW,.25+i*3.9+.0,HT-.55),(HW,.25+i*3.9+.42,HT),wall)
# stairs out of the water, up to the door
n=12
for i in range(n): z=2.9*(i+1)/n; y=D-.4-(n-i)*.62; box((-1.7,y,-1),(1.7,D-.35,z-.045),risem); box((-1.76,y-.05,z-.045),(1.76,D-.35,z),stairm)
# light behind the door
def emit(name,c,s): m,nn,p=mat(name); p.inputs['Emission Color'].default_value=lin(c); p.inputs['Emission Strength'].default_value=s; p.inputs['Base Color'].default_value=(0,0,0,1); return m
add([(-3,D+1.5,1),(3,D+1.5,1),(3,D+1.5,9),(-3,D+1.5,9)],[(0,1,2,3)],emit('door','#FFC9A0',2.6))
# water
m,nn,p=mat('water'); p.inputs['Base Color'].default_value=lin('#1C6E86'); p.inputs['Roughness'].default_value=.04; p.inputs['IOR'].default_value=1.33; p.inputs['Specular IOR Level'].default_value=.9
tc=nn.nodes.new('ShaderNodeNewGeometry'); mp=nn.nodes.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value=(1.1,.55,1); nn.links.new(tc.outputs['Position'],mp.inputs[0])
no=nn.nodes.new('ShaderNodeTexNoise'); no.noise_dimensions='4D'; no.inputs['W'].default_value=PHASE; no.inputs['Scale'].default_value=1.0; no.inputs['Detail'].default_value=2; nn.links.new(mp.outputs[0],no.inputs['Vector'])
bu=nn.nodes.new('ShaderNodeBump'); bu.inputs['Strength'].default_value=.10; bu.inputs['Distance'].default_value=.6; nn.links.new(no.outputs[0],bu.inputs['Height']); nn.links.new(bu.outputs[0],p.inputs['Normal'])
add([(-60,-10,0),(60,-10,0),(60,90,0),(-60,90,0)],[(0,1,2,3)],m)
# a ring someone left
bpy.ops.mesh.primitive_torus_add(location=(3.35,8.6,.10),major_radius=.35,minor_radius=.135,major_segments=64,minor_segments=24,rotation=(.05,-.04,0)); o=bpy.context.object; bpy.ops.object.shade_smooth()
m,nn,p=mat('ring'); p.inputs['Roughness'].default_value=.18; g=nn.nodes.new('ShaderNodeTexCoord'); gr=nn.nodes.new('ShaderNodeTexGradient'); gr.gradient_type='RADIAL'; nn.links.new(g.outputs['Object'],gr.inputs[0])
ma=nn.nodes.new('ShaderNodeMath'); ma.operation='MULTIPLY'; ma.inputs[1].default_value=6; nn.links.new(gr.outputs[0],ma.inputs[0]); fr=nn.nodes.new('ShaderNodeMath'); fr.operation='FRACT'; nn.links.new(ma.outputs[0],fr.inputs[0]); gt=nn.nodes.new('ShaderNodeMath'); gt.operation='GREATER_THAN'; gt.inputs[1].default_value=.5; nn.links.new(fr.outputs[0],gt.inputs[0])
mx=nn.nodes.new('ShaderNodeMix'); mx.data_type='RGBA'; mx.inputs[6].default_value=lin('#FF7FBF'); mx.inputs[7].default_value=lin('#FFF0F4'); nn.links.new(gt.outputs[0],mx.inputs[0]); nn.links.new(mx.outputs[2],p.inputs['Base Color']); o.data.materials.append(m)
# sky
w=bpy.data.worlds.new('w'); S.world=w; w.use_nodes=True; nn=w.node_tree; bg=nn.nodes['Background']
tc=nn.nodes.new('ShaderNodeTexCoord'); sp=nn.nodes.new('ShaderNodeSeparateXYZ'); nn.links.new(tc.outputs['Generated'],sp.inputs[0])
cr=nn.nodes.new('ShaderNodeValToRGB'); e=cr.color_ramp.elements; e[0].position=0; e[0].color=lin('#FF9A66'); e[1].position=1; e[1].color=lin('#2B2F86')
for pos,c in((.12,'#F0808A'),(.34,'#B06FC0'),(.6,'#5560BE')): x=e.new(pos); x.color=lin(c)
nn.links.new(sp.outputs[2],cr.inputs[0])
mp=nn.nodes.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value=(1,1,2.6); nn.links.new(tc.outputs['Generated'],mp.inputs[0])
cl=nn.nodes.new('ShaderNodeTexNoise'); cl.inputs['Scale'].default_value=2.7; cl.inputs['Detail'].default_value=7; cl.inputs['Roughness'].default_value=.55; nn.links.new(mp.outputs[0],cl.inputs['Vector'])
r2=nn.nodes.new('ShaderNodeValToRGB'); r2.color_ramp.elements[0].position=.5; r2.color_ramp.elements[1].position=.66; nn.links.new(cl.outputs[0],r2.inputs[0])
mx=nn.nodes.new('ShaderNodeMix'); mx.data_type='RGBA'; mx.inputs[7].default_value=lin('#FFD3DC'); nn.links.new(cr.outputs[0],mx.inputs[6]); nn.links.new(r2.outputs[0],mx.inputs[0]); 
# dusk outside the arches on the left, night outside those on the right
nr=nn.nodes.new('ShaderNodeValToRGB'); e=nr.color_ramp.elements; e[0].position=0; e[0].color=lin('#6B5AB0'); e[1].position=1; e[1].color=lin('#10143F'); x=e.new(.25); x.color=lin('#2F3580'); nn.links.new(sp.outputs[2],nr.inputs[0])
st=nn.nodes.new('ShaderNodeTexVoronoi'); st.inputs['Scale'].default_value=90; nn.links.new(tc.outputs['Generated'],st.inputs['Vector'])
lt=nn.nodes.new('ShaderNodeMapRange'); lt.inputs[1].default_value=.10; lt.inputs[2].default_value=.04; lt.inputs[3].default_value=0; lt.inputs[4].default_value=1; nn.links.new(st.outputs['Distance'],lt.inputs[0])
sm=nn.nodes.new('ShaderNodeMix'); sm.data_type='RGBA'; sm.inputs[7].default_value=(1.6,1.5,1.7,1); nn.links.new(nr.outputs[0],sm.inputs[6]); nn.links.new(lt.outputs[0],sm.inputs[0])
mo=nn.nodes.new('ShaderNodeVectorMath'); mo.operation='DOT_PRODUCT'; v=(MOON[0],MOON[1],MOON[2]); k=math.sqrt(sum(a*a for a in v)); mo.inputs[1].default_value=[a/k for a in v]; nn.links.new(tc.outputs['Generated'],mo.inputs[0])
mg=nn.nodes.new('ShaderNodeMapRange'); mg.inputs[1].default_value=math.cos(math.radians(.92)); mg.inputs[2].default_value=math.cos(math.radians(.84)); nn.links.new(mo.outputs['Value'],mg.inputs[0])
mm=nn.nodes.new('ShaderNodeMix'); mm.data_type='RGBA'; mm.inputs[7].default_value=lin('#FFE9E0'); nn.links.new(sm.outputs[2],mm.inputs[6]); nn.links.new(mg.outputs[0],mm.inputs[0])
si=nn.nodes.new('ShaderNodeMapRange'); si.inputs[1].default_value=-.12; si.inputs[2].default_value=.22; nn.links.new(sp.outputs[0],si.inputs[0])
al=nn.nodes.new('ShaderNodeMix'); al.data_type='RGBA'; nn.links.new(si.outputs[0],al.inputs[0]); nn.links.new(mx.outputs[2],al.inputs[6]); nn.links.new(mm.outputs[2],al.inputs[7]); nn.links.new(al.outputs[2],bg.inputs[0]); bg.inputs[1].default_value=.8
su=bpy.data.lights.new('s','SUN'); su.energy=1.7; su.angle=.02; su.color=(1,.50,.36); o=bpy.data.objects.new('s',su); S.collection.objects.link(o); o.rotation_euler=(math.radians(52),0,math.radians(-68))
# haze by distance comes from the mist pass
S.view_layers[0].use_pass_mist=True; w.mist_settings.start=6; w.mist_settings.depth=42
c=bpy.data.cameras.new('c'); c.lens=23; c.shift_y=-.115; o=bpy.data.objects.new('c',c); S.collection.objects.link(o); S.camera=o; o.location=(-.25,-2.6,2.5); o.rotation_euler=(math.radians(87),0,math.radians(-1))
bpy.ops.render.render(write_still=True)
