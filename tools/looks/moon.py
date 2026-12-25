# The dream behind VAPOR: a flooded colonnade, and a door that stands alone in the sea before a moon far too large.
import bpy, math, sys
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
wall=tiles('wall','#BE96DA','#B48CD4','#9873C0',.28); stairm=tiles('stair','#F2D6E6','#EACBE2','#CBA9D2',.28)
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
MODE=sys.argv[6] if len(sys.argv)>6 else 'hall'
D=21; HW=6.6; HT=5.9
side=[(1.0+i*3.9,2.6,.0,4.6) for i in range(6)]
def L(o): o.rotation_euler=(math.pi/2,0,math.pi/2); o.location=(-HW,0,0)
def R(o): o.rotation_euler=(math.pi/2,0,math.pi/2); o.location=(HW,0,0)
if MODE=='hall':
    arches(D+1.6,HT,side,.8,wall,L); arches(D+1.6,HT,side,.8,wall,R)
    # a cornice along both walls
    for x in(-HW,HW): box((x-.55,-1,HT-.0),(x+.55,D+1.7,HT+.28),stairm)
    # stairs out of the sea, up to a door that stands alone
    n=9; Y=33
    for i in range(n): z=1.55*(i+1)/n; y=Y-(n-i)*.55; box((-2.0+.0*i,y,-1),(2.0-.0*i,Y+2.4,z-.045),risem); box((-2.06,y-.05,z-.045),(2.06,Y+2.4,z),stairm)
    fr=tiles('frame','#8E6FB4','#8668AE','#7A5EA0',.28); z0=1.55
    for x in(-1.05,.83): box((x,Y+.9,z0),(x+.22,Y+1.2,z0+3.5),fr)
    box((-1.05,Y+.9,z0+3.28),(1.05,Y+1.2,z0+3.5),fr)
    # the door, ajar
    import bmesh
    dm,dn,dp=mat('door'); dp.inputs['Base Color'].default_value=lin('#7A4F9E'); o=box((0,0,0),(1.62,.09,3.24),dm); o.location=(-.81,Y+1.0,z0); o.rotation_euler=(0,0,math.radians(62))
def emit(name,c,s): m,nn,p=mat(name); p.inputs['Emission Color'].default_value=lin(c); p.inputs['Emission Strength'].default_value=s; p.inputs['Base Color'].default_value=(0,0,0,1); return m
if MODE=='hall': add([(-.82,33+1.12,1.55),(.82,33+1.12,1.55),(.82,33+1.12,4.8),(-.82,33+1.12,4.8)],[(0,1,2,3)],emit('door','#FFE2B8',3.2))
# water
m,nn,p=mat('water'); p.inputs['Base Color'].default_value=lin('#14607F'); p.inputs['Roughness'].default_value=.04; p.inputs['IOR'].default_value=1.33; p.inputs['Specular IOR Level'].default_value=.9
tc=nn.nodes.new('ShaderNodeNewGeometry'); mp=nn.nodes.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value=(1.1,.55,1); nn.links.new(tc.outputs['Position'],mp.inputs[0])
no=nn.nodes.new('ShaderNodeTexNoise'); no.noise_dimensions='4D'; no.inputs['W'].default_value=PHASE; no.inputs['Scale'].default_value=1.0; no.inputs['Detail'].default_value=2; nn.links.new(mp.outputs[0],no.inputs['Vector'])
bu=nn.nodes.new('ShaderNodeBump'); bu.inputs['Strength'].default_value=.10; bu.inputs['Distance'].default_value=.6; nn.links.new(no.outputs[0],bu.inputs['Height']); nn.links.new(bu.outputs[0],p.inputs['Normal'])
MODE=='hall' and add([(-900,-10,0),(900,-10,0),(900,1500,0),(-900,1500,0)],[(0,1,2,3)],m)
if MODE=='hall':
    # a ring someone left
    bpy.ops.mesh.primitive_torus_add(location=(3.2,6.4,.10),major_radius=.35,minor_radius=.135,major_segments=64,minor_segments=24,rotation=(.05,-.04,0)); o=bpy.context.object; bpy.ops.object.shade_smooth()
    m,nn,p=mat('ring'); p.inputs['Roughness'].default_value=.18; g=nn.nodes.new('ShaderNodeTexCoord'); gr=nn.nodes.new('ShaderNodeTexGradient'); gr.gradient_type='RADIAL'; nn.links.new(g.outputs['Object'],gr.inputs[0])
    ma=nn.nodes.new('ShaderNodeMath'); ma.operation='MULTIPLY'; ma.inputs[1].default_value=6; nn.links.new(gr.outputs[0],ma.inputs[0]); fr=nn.nodes.new('ShaderNodeMath'); fr.operation='FRACT'; nn.links.new(ma.outputs[0],fr.inputs[0]); gt=nn.nodes.new('ShaderNodeMath'); gt.operation='GREATER_THAN'; gt.inputs[1].default_value=.5; nn.links.new(fr.outputs[0],gt.inputs[0])
    mx=nn.nodes.new('ShaderNodeMix'); mx.data_type='RGBA'; mx.inputs[6].default_value=lin('#FF7FBF'); mx.inputs[7].default_value=lin('#FFF0F4'); nn.links.new(gt.outputs[0],mx.inputs[0]); nn.links.new(mx.outputs[2],p.inputs['Base Color']); o.data.materials.append(m)
# sky: rose at the horizon, violet, then night with stars; clouds low down; a moon far too large
w=bpy.data.worlds.new('w'); S.world=w; w.use_nodes=True; nn=w.node_tree; bg=nn.nodes['Background']; N=nn.nodes.new; K=nn.links.new
def mth(op,a,b=None,cl=False):
    m=N('ShaderNodeMath'); m.operation=op; m.use_clamp=cl
    for i,v in enumerate((a,b)):
        if v is None: continue
        if isinstance(v,(int,float)): m.inputs[i].default_value=v
        else: K(v,m.inputs[i])
    return m.outputs[0]
def rng(v,a,b,c=0,d=1,smooth=True):
    m=N('ShaderNodeMapRange'); m.interpolation_type='SMOOTHSTEP' if smooth else 'LINEAR'; K(v,m.inputs[0])
    for i,x in zip((1,2,3,4),(a,b,c,d)): m.inputs[i].default_value=x
    return m.outputs[0]
def mix(f,a,b):
    m=N('ShaderNodeMix'); m.data_type='RGBA'; K(f,m.inputs[0]) if not isinstance(f,(int,float)) else setattr(m.inputs[0],'default_value',f)
    for i,v in((6,a),(7,b)):
        if isinstance(v,tuple): m.inputs[i].default_value=v
        else: K(v,m.inputs[i])
    return m.outputs[2]
tc=N('ShaderNodeTexCoord'); G=tc.outputs['Generated']; sp=N('ShaderNodeSeparateXYZ'); K(G,sp.inputs[0]); X,Yy,Z=sp.outputs
def ramp(v,cs):
    r=N('ShaderNodeValToRGB'); e=r.color_ramp.elements; e[0].position,e[0].color=cs[0][0],lin(cs[0][1]); e[1].position,e[1].color=cs[-1][0],lin(cs[-1][1])
    for p,c in cs[1:-1]: q=e.new(p); q.color=lin(c)
    K(v,r.inputs[0]); return r.outputs[0]
dusk=ramp(Z,[(0,'#FF9E7A'),(.07,'#F27C9A'),(.2,'#A85FC0'),(.42,'#4B49AE'),(1,'#1A1C5E')])
night=ramp(Z,[(0,'#C06AB8'),(.08,'#7D5AC2'),(.22,'#3F47A8'),(.45,'#1C2470'),(1,'#0C1040')])
col=mix(rng(X,-.45,.45),dusk,night)
st=N('ShaderNodeTexVoronoi'); st.inputs['Scale'].default_value=70; K(G,st.inputs['Vector'])
col=mix(mth('MULTIPLY',rng(st.outputs['Distance'],.10,.03),rng(Z,.12,.4)),col,(1.7,1.6,1.8,1))
# moon
MC=(0.0,1.0,.115); k=math.sqrt(sum(a*a for a in MC)); MC=[a/k for a in MC]; RAD=math.radians(12.2)
sb=N('ShaderNodeVectorMath'); sb.operation='SUBTRACT'; K(G,sb.inputs[0]); sb.inputs[1].default_value=MC
ln=N('ShaderNodeVectorMath'); ln.operation='LENGTH'; K(sb.outputs[0],ln.inputs[0]); r=mth('DIVIDE',ln.outputs['Value'],2*math.sin(RAD/2))
halo=mth('POWER',rng(r,3.0,.95,0,1,False),2.2); col=mix(mth('MULTIPLY',halo,.22),col,lin('#FFA6C4'))
ma=N('ShaderNodeTexNoise'); ma.inputs['Scale'].default_value=6.5; ma.inputs['Detail'].default_value=5; ma.inputs['Roughness'].default_value=.5; K(G,ma.inputs['Vector'])
col=mix(.42,col,lin('#3A2A78'))
face=mix(rng(ma.outputs[0],.44,.56),lin('#FFD9D6'),lin('#D982B4'))
face=mix(rng(Z,.30,-.02),face,lin('#FF8FA0'))
col=mix(rng(r,1.0,.988),col,face)
# clouds, long and low, in front of the moon's foot
mp=N('ShaderNodeMapping'); mp.inputs['Scale'].default_value=(1,1,4.2); mp.inputs['Location'].default_value=(.4,0,.3); K(G,mp.inputs[0])
cl=N('ShaderNodeTexNoise'); cl.inputs['Scale'].default_value=3.4; cl.inputs['Detail'].default_value=8; cl.inputs['Roughness'].default_value=.55; K(mp.outputs[0],cl.inputs['Vector'])
den=mth('MULTIPLY',rng(cl.outputs[0],.50,.66),rng(Z,.22,.05)); cc=mix(rng(Z,0,.2),lin('#FFB59E'),lin('#C98AD8'))
col=mix(mth('MULTIPLY',den,.85),col,cc)
K(col,bg.inputs[0]); bg.inputs[1].default_value=.9
su=bpy.data.lights.new('s','SUN'); su.energy=2.3; su.angle=.05; su.color=(1,.62,.62); o=bpy.data.objects.new('s',su); S.collection.objects.link(o); o.rotation_euler=(math.radians(78),0,math.radians(180-24))
su=bpy.data.lights.new('f','SUN'); su.energy=.7; su.angle=.6; su.color=(.55,.6,1); o=bpy.data.objects.new('f',su); S.collection.objects.link(o); o.rotation_euler=(math.radians(50),0,math.radians(30))
S.render.film_transparent=MODE=='hall'; S.render.image_settings.color_mode='RGBA'
c=bpy.data.cameras.new('c'); c.lens=23; c.shift_y=-.10; o=bpy.data.objects.new('c',c); S.collection.objects.link(o); S.camera=o; o.location=(0,-2.6,2.3); o.rotation_euler=(math.radians(88),0,0)
bpy.ops.render.render(write_still=True)
