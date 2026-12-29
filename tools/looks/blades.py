# A crown of black blades with fire behind it. usage: blades.py out light(-1,0,1|heat) [w h spp seed]
import bpy, bmesh, math, sys, random
from mathutils import Vector
OUT,MODE=sys.argv[1],sys.argv[2]; W,H,SPP=(int(v) for v in (sys.argv[3:6] or (720,515,48))); SEED=int(sys.argv[6]) if len(sys.argv)>6 else 3
R=random.Random(SEED)
bpy.ops.wm.read_factory_settings(use_empty=True)
S=bpy.context.scene; S.render.engine='CYCLES'; S.cycles.samples=SPP; S.cycles.use_denoising=True; S.cycles.max_bounces=5
S.render.resolution_x,S.render.resolution_y=W,H; S.render.threads=4; S.view_settings.view_transform='Standard'; S.render.filepath=OUT
def material(name,rough,base,grain=.10):
    m=bpy.data.materials.new(name); m.use_nodes=True; n=m.node_tree; p=n.nodes['Principled BSDF']; p.inputs['Base Color'].default_value=base; p.inputs['Roughness'].default_value=rough; p.inputs['Metallic'].default_value=.9
    g=n.nodes.new('ShaderNodeTexCoord'); mp=n.nodes.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value=(.9,.03,.9); n.links.new(g.outputs['Object'],mp.inputs[0])
    t=n.nodes.new('ShaderNodeTexNoise'); t.inputs['Scale'].default_value=1; t.inputs['Detail'].default_value=4; n.links.new(mp.outputs[0],t.inputs['Vector'])
    b=n.nodes.new('ShaderNodeBump'); b.inputs['Strength'].default_value=grain; b.inputs['Distance'].default_value=1; n.links.new(t.outputs['Fac'],b.inputs['Height']); n.links.new(b.outputs[0],p.inputs['Normal']); return m
steel=material('steel',.36,(.045,.042,.044,1)); edge=material('edge',.22,(.30,.28,.28,1),0)
CX,CY=237.5,-(50+340+230)
def blade(ang,length,w,z,tilt=0):
    # drawn along +y, then turned: a long face each side of a ridge, a ground edge, and a notch near the foot
    hw=w/2; s=length*R.uniform(.60,.70); bm=bmesh.new(); V=lambda x,y,zz: bm.verts.new((x,y,zz))
    ridge=w*.20
    base=V(0,0,ridge); sh=V(0,s,ridge*.95); tip=V(0,length,0)
    for sg in(-1,1):
        a=V(sg*hw*.62,0,0); b=V(sg*hw,s,0); i1=V(sg*(hw*.62-1.5),0,ridge*.16); i2=V(sg*(hw-2.2),s-1,ridge*.16); it=V(sg*.01,length-7,ridge*.10)
        for f,mi in(((base,i1,i2,sh),0),((sh,i2,it),0),((i1,a,b,i2),1),((i2,b,tip,it),1)):
            q=bm.faces.new(f if sg<0 else f[::-1]); q.material_index=mi
    bm.normal_update()
    me=bpy.data.meshes.new('b'); bm.to_mesh(me); me.materials.append(steel); me.materials.append(edge)
    o=bpy.data.objects.new('b',me); o.location=(CX,CY,z); o.rotation_euler=(0,math.radians(tilt),-math.radians(ang)); S.collection.objects.link(o)
def fan(n,spread,length,w,z,jit,phase=0):
    for i in range(n):
        u=(i+phase-(n-1)/2)/((n-1)/2); a=math.copysign(abs(u)**1.0,u)*spread
        blade(a,length*(1-.06*abs(u)**1.5)*R.uniform(1-jit,1+jit)*(1+.085*(i%2)),w,z+(1-abs(u))*6+(i%2)*3,tilt=u*10)
fan(13,37,560,58,0,.05)
fan(10,34,474,60,18,.05)
fan(9,33,392,56,38,.05)
fan(8,33,318,50,56,.03)
hot=bpy.data.materials.new('hot'); hot.use_nodes=True; n=hot.node_tree; n.nodes.clear(); out=n.nodes.new('ShaderNodeOutputMaterial'); em=n.nodes.new('ShaderNodeEmission'); n.links.new(em.outputs[0],out.inputs[0])
g=n.nodes.new('ShaderNodeNewGeometry'); t=n.nodes.new('ShaderNodeTexNoise'); t.inputs['Scale'].default_value=.012; t.inputs['Detail'].default_value=6; n.links.new(g.outputs['Position'],t.inputs['Vector'])
gr=n.nodes.new('ShaderNodeTexGradient'); gr.gradient_type='SPHERICAL'; mp=n.nodes.new('ShaderNodeMapping'); mp.vector_type='TEXTURE'; mp.inputs['Location'].default_value=(237,-250,0); mp.inputs['Scale'].default_value=(340,260,400); n.links.new(g.outputs['Position'],mp.inputs[0]); n.links.new(mp.outputs[0],gr.inputs[0])
mu=n.nodes.new('ShaderNodeMath'); mu.operation='MULTIPLY'; n.links.new(t.outputs['Fac'],mu.inputs[0]); n.links.new(gr.outputs['Fac'],mu.inputs[1])
r=n.nodes.new('ShaderNodeValToRGB'); e=r.color_ramp.elements; e[0].position=.0; e[0].color=(.012,0,0,1); e[1].position=.45; e[1].color=(1,.10,.02,1); x=e.new(.2); x.color=(.42,.006,.006,1)
n.links.new(mu.outputs[0],r.inputs[0]); n.links.new(r.outputs[0],em.inputs[0]); em.inputs[1].default_value=4 if MODE=='heat' else 0
bpy.ops.mesh.primitive_plane_add(size=1400,location=(237,-220,-24)); bpy.context.object.data.materials.append(hot)
w=bpy.data.worlds.new('w'); S.world=w; w.use_nodes=True; w.node_tree.nodes['Background'].inputs[0].default_value=(0,0,0,1)
def area(loc,size,power,color,at=(237,-200,20)):
    d=bpy.data.lights.new('l','AREA'); d.size=size; d.energy=power; d.color=color; o=bpy.data.objects.new('l',d); o.location=loc; S.collection.objects.link(o)
    o.rotation_euler=(Vector(at)-Vector(loc)).to_track_quat('-Z','Y').to_euler()
if MODE!='heat':
    k=float(MODE)
    for q in((-1,1) if k==0 else (k,)): area((237+q*380,120,210),130,(1.3e6 if k==0 else 2.2e6),(1,.06,.05))
    area((237-k*200,-60,460),90,.5e6,(1,.5,.46)); area((237+k*150,260,60),160,1.5e6,(1,.12,.07),(237,-120,10)); area((237-k*330,-330,330),100,.7e6,(1,.10,.08),(237,-300,20))
cam=bpy.data.cameras.new('c'); cam.type='ORTHO'; cam.ortho_scale=475; co=bpy.data.objects.new('c',cam); co.location=(237.5,-220,600); S.collection.objects.link(co); S.camera=co; cam.clip_end=2000
bpy.ops.render.render(write_still=True)
