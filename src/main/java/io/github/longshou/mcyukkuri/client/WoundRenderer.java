package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.client.capture.DrawEvidence;

import com.mojang.blaze3d.vertex.*;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.body.*;
import io.github.longshou.mcyukkuri.body.SurfaceMark.NormalKey;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.family.LiveBirthGeometry;
import io.github.longshou.mcyukkuri.mind.ExcitedLeak;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import java.util.*;
import java.util.stream.Stream;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Existing injury deformation with the selected authored materials clipped to posed skin triangles. */
final class WoundRenderer {
    record Contact(Vector3f point,Vector3f normal) {}
    private static final int MAX_FACE_VARIANTS=8;
    private static final int MAX_TOPOLOGIES=64;
    private static final int CHAR_MATERIAL=44;
    private static final int SQUEEZE_MATERIAL_INDEX=1;
    private static final int SQUEEZE_R=255,SQUEEZE_G=92,SQUEEZE_B=96;
    private record SqueezeDraw(SurfaceMark mark,int alpha) {}
    private static final ResourceLocation WOUNDS=MCYukkuri.id("textures/props/body_wounds.png");
    private static final ResourceLocation MARKS=MCYukkuri.id("textures/props/body_marks.png");
    private static final ResourceLocation CAVITY=MCYukkuri.id("textures/props/body_cavity_white.png");
    private static final ResourceLocation[] MATERIALS=Stream.concat(Stream.of(
            "scratch","dent","tear","scorch","scar","dirt_1","dirt_2","dirt_3",
            "mold_1","mold_2","mold_3","mold_4","char")
            .map(name->"textures/props/body_wounds/"+name+".png"), Stream.of(SurfaceMark.LEAK_WET_TEXTURE))
            .map(MCYukkuri::id).toArray(ResourceLocation[]::new);
    private static final DrawnBodyCache<Object,Geometry> CACHE=new DrawnBodyCache<>(DrawnBodyCache.MAX_BODIES);
    private static final Map<TopologyKey,Topology> TOPOLOGIES=new BoundedRenderCache<>(MAX_TOPOLOGIES);
    static void clearLevel(){CACHE.clear();SIGNS.clear();TOPOLOGIES.clear();}
    static void clear(){clearLevel();CavityRenderer.clear();}
    static void warmTextures(TextureManager textures){
        textures.getTexture(WOUNDS);
        textures.getTexture(MARKS);
        textures.getTexture(CAVITY);
        for(var material:MATERIALS)textures.getTexture(material);
    }
    private record Face(int triangle,float[] a,float[] b,float[] c,float minX,float minY,float maxX,float maxY,float det) {
        WoundSurface.Hit hit(float[] p){float x=p[0]-a[0],y=p[1]-a[1];float u=Math.clamp((x*(c[1]-a[1])-y*(c[0]-a[0]))/det,0,1),v=
                Math.clamp(((b[0]-a[0])*y-(b[1]-a[1])*x)/det,0,1);float sum=Math.max(1,u+v);return new WoundSurface.Hit(triangle,u/sum,v/sum,0);}
    }
    private record TopologyKey(WoundSurface mesh,Object restSet) {}
    private record TransformKey(int x,int y,int z,float[] weights) {
        @Override public boolean equals(Object other){return other instanceof TransformKey key&&x==key.x&&y==key.y&&z==key.z&&Arrays.equals(weights,key.weights);}
        @Override public int hashCode(){int hash=31*(31*(31*x+y)+z)+Arrays.hashCode(weights);return hash;}
    }
    /** Immutable mesh/expression data. It is shared by all entities using that selected runtime body. */
    private static final class Topology {
        final Vector3f[] original;
        final int[] normalGroups,transformGroups;
        final int normalGroupCount,transformGroupCount;
        private WoundSurface.Hit[] faceAnchors;
        Topology(WoundSurface mesh,String expression){
            int count=mesh.weights.length;original=new Vector3f[count];
            for(int i=0;i<count;i++)original[i]=mesh.rest(i,expression);
            normalGroups=new int[count];var groups=new HashMap<NormalKey,Integer>();
            for(int i=0;i<mesh.skinCount;i+=3){var normal=mesh.normal(i);for(int j=0;j<3;j++)normalGroups[i+j]=normalGroup(groups,original[i+j],normal);}
            var faceNormal=new Vector3f(0,0,-1);
            for(int i=mesh.skinCount;i<count;i++)normalGroups[i]=normalGroup(groups,original[i],faceNormal);
            normalGroupCount=groups.size();
            transformGroups=new int[count];var transforms=new HashMap<TransformKey,Integer>();
            for(int i=0;i<count;i++){
                var point=original[i];var key=new TransformKey(Float.floatToIntBits(point.x),Float.floatToIntBits(point.y),Float.floatToIntBits(point.z),mesh.weights[i]);
                var group=transforms.get(key);if(group==null){group=transforms.size();transforms.put(key,group);}transformGroups[i]=group;
            }
            transformGroupCount=transforms.size();
        }
        private static int normalGroup(Map<NormalKey,Integer> groups,Vector3f point,Vector3f normal){
            var key=NormalKey.of(point,normal);var group=groups.get(key);if(group==null){group=groups.size();groups.put(key,group);}return group;
        }
        WoundSurface.Hit[] faceAnchors(WoundSurface mesh){
            if(faceAnchors!=null)return faceAnchors;var result=new WoundSurface.Hit[original.length];
            if(!mesh.faceParts.isEmpty()){var checked=new boolean[transformGroupCount];var anchors=new WoundSurface.Hit[transformGroupCount];
                for(int i=mesh.skinCount;i<result.length;i++){int group=transformGroups[i];if(!checked[group]){
                    checked[group]=true;var point=original[i];var hit=mesh.ray(new Vector3f(point).add(0,0,-.2f),new Vector3f(0,0,1),null,List.of());
                    if(hit!=null&&Math.abs(restPoint(mesh,hit).z-point.z)<.2f)anchors[group]=hit;
                }result[i]=anchors[group];}
            }
            return faceAnchors=result;
        }
    }
    private static Topology topology(WoundSurface mesh,String expression){return TOPOLOGIES.computeIfAbsent(new TopologyKey(mesh,mesh.restSet(expression)),key->new Topology(mesh,expression));}
    private static final class Geometry {
        final List<BodyWound> wounds;
        final List<SkinDecal> signs;
        final List<SqueezeMarks.Mark> squeezeMarks;
        final WoundSurface mesh;
        final Object restSet;
        final boolean drawBody;
        final BodyWound.Site contact;
        final CavityRenderer cavity;
        final Topology topology;
        final int[] activeVertices,normalTriangles,normalSlots,uniqueVertices,copiedVertices;
        final BitSet wantedGroups;
        final boolean faceFree;
        private final Map<Object,Boolean> accepted=new BoundedRenderCache<>(MAX_FACE_VARIANTS);
        final Vector3f temp=new Vector3f(), edge=new Vector3f(), normal=new Vector3f();
        final Vector3f a=new Vector3f(),b=new Vector3f(),c=new Vector3f();
        final Vector3f na=new Vector3f(),nb=new Vector3f(),nc=new Vector3f();
        final Matrix4f relative=new Matrix4f(),parentInverse=new Matrix4f();
        final boolean woundMarks,toneMarks,texturedMarks;
        final Vector3f[] rest;
        final Vector3f[] posed;
        final Vector3f[] smoothNormals;
        final List<SurfaceMark> marks=new ArrayList<>();
        final List<SqueezeDraw> squeezeDraws=new ArrayList<>();
        List<Face> patchFaces=List.of();
        private final boolean wet, supineWet;
        Geometry(WoundSurface mesh,List<BodyWound> wounds,List<SkinDecal> signs,List<SqueezeMarks.Mark> squeezeMarks,String expression,boolean wet,boolean supineWet,BodyWound.Site contact){
            this.mesh=mesh;this.wounds=List.copyOf(wounds);this.signs=List.copyOf(signs);this.squeezeMarks=List.copyOf(squeezeMarks);restSet=mesh.restSet(expression);
            this.contact=contact;
            this.wet=wet;this.supineWet=supineWet;
            drawBody=false;topology=topology(mesh,expression);int count=mesh.weights.length;
            var coreSign=signs.stream().filter(s->s.kind()==WoundKind.CORE).findFirst().orElse(null);
            var coreWound=coreSign==null?null:wounds.stream().filter(w->BodySigns.deep(w)&&w.triangle()==coreSign.triangle()
                    &&w.u()==coreSign.u()&&w.v()==coreSign.v()).findFirst().orElse(null);
            var opening=coreWound==null?null:BodyCavity.opening(mesh,coreWound);
            cavity=opening==null?null:new CavityRenderer(mesh,opening,topology.original,wounds,coreSign.severity()>=3);
            rest=new Vector3f[count];posed=new Vector3f[count];
            for(var w:wounds)if(mesh.valid(w)&&(w.kind()==WoundKind.DIRT||w.kind()==WoundKind.MOLD))author(SkinDecal.of(w,mesh.displaySite(w)));
            for(var sign:signs)if(mesh.valid(sign))author(sign);
            for(var squeeze:SqueezeMarks.visibleWithoutWounds(mesh,squeezeMarks,wounds))authorSqueeze(squeeze);
            if(supineWet)SurfaceMark.supineWetness(mesh,marks);
            else if(wet)SurfaceMark.soleTexture(mesh,SurfaceMark.LEAK_WET_MATERIAL,marks);
            if(cavity!=null)clipMarks();
            boolean ink=false,tone=false,textured=false;for(var mark:marks)if(mark.material()<16)ink=true;else if(mark.material()<32)tone=true;else textured=true;
            woundMarks=ink;toneMarks=tone;texturedMarks=textured;
            var used=new BitSet(count);
            if(contact!=null)used.set(contact.triangle(),contact.triangle()+3);
            for(var wound:wounds)if(wound.kind()==WoundKind.TEAR&&BodySigns.open(wound)&&mesh.valid(wound))used.set(wound.triangle(),wound.triangle()+3);
            if(drawBody)used.set(0,count);
            else{
                for(var mark:marks)for(var hit:List.of(mark.a(),mark.b(),mark.c()))used.set(hit.triangle(),hit.triangle()+3);
                for(var draw:squeezeDraws)for(var hit:List.of(draw.mark().a(),draw.mark().b(),draw.mark().c()))used.set(hit.triangle(),hit.triangle()+3);
            }
            wantedGroups=new BitSet(topology.normalGroupCount);
            for(int i=used.nextSetBit(0);i>=0;i=used.nextSetBit(i+1))wantedGroups.set(topology.normalGroups[i]);
            var triangles=new BitSet(count/3);
            for(int i=0;i<count;i+=3)if(wantedGroups.get(topology.normalGroups[i])||wantedGroups.get(topology.normalGroups[i+1])||wantedGroups.get(topology.normalGroups[i+2])){
                triangles.set(i/3);used.set(i,i+3);
            }
            activeVertices=used.stream().toArray();faceFree=activeVertices.length==0||activeVertices[activeVertices.length-1]<mesh.skinCount;normalTriangles=triangles.stream().map(i->i*3).toArray();
            normalSlots=new int[count];Arrays.fill(normalSlots,-1);var groupSlots=new int[topology.normalGroupCount];Arrays.fill(groupSlots,-1);
            smoothNormals=new Vector3f[wantedGroups.cardinality()];int slot=0;
            for(int group=wantedGroups.nextSetBit(0);group>=0;group=wantedGroups.nextSetBit(group+1)){groupSlots[group]=slot;smoothNormals[slot++]=new Vector3f();}
            for(int i:activeVertices)normalSlots[i]=groupSlots[topology.normalGroups[i]];
            var source=new int[topology.transformGroupCount];Arrays.fill(source,-1);int[] unique=new int[activeVertices.length],copies=new int[activeVertices.length*2];int uniqueCount=0,copyCount=0;
            var deformer=mesh.deformer(wounds);
            // Temporary squeeze marks stay flush on the skin at offset 0.036 (under face cards at 0.04+) rather than
            // dipping dense decal vertices behind the coarse body chords; real DENT/BLUNT bruises own mesh depression via HairWoundRenderer.
            for(int i:activeVertices){int group=topology.transformGroups[i],first=source[group];posed[i]=new Vector3f();if(first<0){source[group]=i;unique[uniqueCount++]=i;
                    rest[i]=deformer.apply(new Vector3f(topology.original[i]));}else{copies[copyCount++]=i;copies[copyCount++]=first;}}
            uniqueVertices=Arrays.copyOf(unique,uniqueCount);copiedVertices=Arrays.copyOf(copies,copyCount);
        }
        /**
         * Expressions only move face vertices (index >= skinCount). When none of this geometry's vertices lies on a face triangle,
         * and none of the new expression's face vertices falls into a wanted normal group, the build would come out identical.
         */
        boolean accepts(String next){
            Object nextRest=mesh.restSet(next);
            if(restSet==nextRest||accepted.get(nextRest)!=null)return true;
            if(!faceFree)return false;
            var other=topology(mesh,next);
            for(int i=mesh.skinCount;i<other.normalGroups.length;i++)if(wantedGroups.get(other.normalGroups[i]))return false;
            accepted.put(nextRest,true);return true;
        }
        boolean same(List<BodyWound> other,List<SkinDecal> otherSigns,List<SqueezeMarks.Mark> otherSqueeze){
            if(other.size()!=wounds.size()||otherSigns.size()!=signs.size()||SqueezeMarks.visualChanged(squeezeMarks,otherSqueeze))return false;
            for(int i=0;i<other.size();i++){var a=wounds.get(i);var b=other.get(i);if(!a.id().equals(b.id())||a.kind()!=b.kind()||a.shape()!=b.shape()||
                    a.severity()!=b.severity()||a.size()!=b.size()||a.triangle()!=b.triangle()||a.u()!=b.u()||a.v()!=b.v())return false;}
            // Use the same field comparisons as the former combined list (including float signed zeros).
            for(int i=0;i<otherSigns.size();i++){var a=signs.get(i);var b=otherSigns.get(i);if(!a.id().equals(b.id())||a.kind()!=b.kind()||
                    a.severity()!=b.severity()||a.size()!=b.size()||a.triangle()!=b.triangle()||a.u()!=b.u()||a.v()!=b.v())return false;}
            return true;
        }
        void authorSqueeze(SqueezeMarks.Mark m){
            int alpha=Math.round(255f*m.visibleAlpha());
            if(alpha<=0||!mesh.valid(m.site()))return;
            // Body dent texture keeps its soft oval smudge inside the central ~55%, so 1.65x covers the shallow dough dent cleanly.
            float r=1.65f*m.radius();
            patchFaces=faces(m.triangle(),m.u(),m.v(),r*1.2f);
            float[] a={-r,-r},b={r,-r},c={r,r},d={-r,r};
            projectTriangle(a,b,c,32+SQUEEZE_MATERIAL_INDEX,r,0.036f,mark->squeezeDraws.add(new SqueezeDraw(mark,alpha)));
            projectTriangle(a,c,d,32+SQUEEZE_MATERIAL_INDEX,r,0.036f,mark->squeezeDraws.add(new SqueezeDraw(mark,alpha)));
        }
        void author(SkinDecal w){float s=w.size()*(.6f+w.severity()*.16f);patchFaces=faces(w,s*2*(w.kind()==WoundKind.DIRT||w.kind()==WoundKind.SCAR||
                w.kind()==WoundKind.MOLD||w.kind()==WoundKind.CHAR?3.4f:1));
            switch(w.kind()){
                case SCRATCH->texture(w,s,32);
                case DENT->{texture(w,s,33);if(w.severity()>=3)texture(w,s*.72f,34);}
                case TEAR->texture(w,s,34);
                case SCORCH->{texture(w,s,35);if(w.severity()>=3)texture(w,s*.72f,34);}
                // Status marks use body_marks.png: material numbers from 16 select its swatches (see art/props/body-marks).
                // The dirtier, the thicker it lies in the middle of a patch.
                case DIRT->{for(int layer=0;layer<Math.clamp(w.severity(),1,3);layer++)texture(w,s*(1-.16f*layer),36+Math.clamp(w.severity(),1,3),.006f*layer);}
                case SCAR->texture(w,s,36);
                // Lasting body signs (body.BodySigns), swatches 5-14 of body_marks.png.
                case MOLD->texture(w,s,39+Math.clamp(w.severity(),1,4));
                case CHAR->SurfaceMark.soleTexture(mesh,CHAR_MATERIAL,marks);
                case PASTE,CORE->{ /* Filling and core belong to the actual recessed cavity, never surface dots. */ }
            }
        }
        void clipMarks(){
            var clipped=new ArrayList<SurfaceMark>();
            for(var mark:marks)clipOne(mark,clipped::add);
            marks.clear();marks.addAll(clipped);
            if(!squeezeDraws.isEmpty()){
                var kept=new ArrayList<SqueezeDraw>();
                for(var draw:squeezeDraws)clipOne(draw.mark(),m->kept.add(new SqueezeDraw(m,draw.alpha())));
                squeezeDraws.clear();squeezeDraws.addAll(kept);
            }
        }
        private void clipOne(SurfaceMark mark,java.util.function.Consumer<SurfaceMark> out){
            var pieces=cavity.outside(restPoint(mesh,mark.a()),restPoint(mesh,mark.b()),restPoint(mesh,mark.c()));
            if(pieces==null){out.accept(mark);return;}
            for(var weights:pieces){float[] uv=mark.uv()==null?null:new float[6];
                if(uv!=null)for(int j=0;j<3;j++)for(int k=0;k<2;k++)uv[j*2+k]=mark.uv()[k]*weights[j*3]+mark.uv()[2+k]*weights[j*3+1]+mark.uv()[4+k]*weights[j*3+2];
                out.accept(new SurfaceMark(interpolate(mark,weights,0),interpolate(mark,weights,3),interpolate(mark,weights,6),mark.material(),mark.offset(),uv));}
        }
        private static WoundSurface.Hit interpolate(SurfaceMark mark,float[] weights,int start){
            return new WoundSurface.Hit(mark.a().triangle(),mark.a().u()*weights[start]+mark.b().u()*weights[start+1]+mark.c().u()*weights[start+2],
                    mark.a().v()*weights[start]+mark.b().v()*weights[start+1]+mark.c().v()*weights[start+2],0);
        }
        List<Face> faces(SkinDecal w,float range){return faces(w.triangle(),w.u(),w.v(),range);}
        List<Face> faces(int triangle,float bu,float bv,float range){var result=new ArrayList<Face>();var n=mesh.normal(triangle);var u=WoundSurface.tangent(n);
                var v=new Vector3f(n).cross(u);var anchor=mesh.anchor(triangle,bu,bv);
            for(int i=0;i<mesh.skinCount;i+=3){if(mesh.normal(i).dot(n)<.5)continue;float[][] p=new float[3][2];boolean near=false;for(int j=0;j<3;
                    j++){var d=mesh.rest(i+j).sub(anchor);near|=Math.abs(d.dot(n))<1.6;p[j][0]=d.dot(u);p[j][1]=d.dot(v);}if(!near)continue;
                float minX=Math.min(p[0][0],Math.min(p[1][0],p[2][0])),minY=Math.min(p[0][1],Math.min(p[1][1],p[2][1])),maxX=Math.max(p[0][0],
                        Math.max(p[1][0],p[2][0])),maxY=Math.max(p[0][1],Math.max(p[1][1],p[2][1]));
                if(minX>range||maxX<-range||minY>range||maxY<-range)continue;float det=
                        (p[1][0]-p[0][0])*(p[2][1]-p[0][1])-(p[1][1]-p[0][1])*(p[2][0]-p[0][0]);if(Math.abs(det)>1e-9)result.add(new Face(i,p[0],p[1],p[2],minX,minY,maxX,maxY,det));
            }return result;
        }
        WoundSurface.Hit project(SkinDecal w,float x,float y){var n=mesh.normal(w.triangle());var u=WoundSurface.tangent(n);var v=new Vector3f(n).cross(u);var anchor=mesh.anchor(w);
            var hit=mesh.ray(new Vector3f(anchor).fma(x,u).fma(y,v).fma(4,n),new Vector3f(n).negate(),null,List.of());
            if(hit==null||mesh.normal(hit.triangle()).dot(n)<.5)return null;var p=mesh.anchor(hit);return Math.abs(p.sub(anchor).dot(n))>1.6?null:hit;
        }
        void texture(SkinDecal w,float scale,int material){texture(w,scale,material,0);}
        /** {@code over}: how much farther off the skin than one layer of it lies. */
        void texture(SkinDecal w,float scale,int material,float over){
            float r=2*scale;var a=new float[]{-r,-r};var b=new float[]{r,-r};var c=new float[]{r,r};var d=new float[]{-r,r};
            mark(w,a,b,c,material,r,over);mark(w,a,c,d,material,r,over);
        }
        void mark(SkinDecal w,float[] a,float[] b,float[] c,int material){mark(w,a,b,c,material,0,0);}
        void mark(SkinDecal w,float[] a,float[] b,float[] c,int material,float textureRadius,float over){
            float lift=textureRadius>0?(material==34?.04f:.035f):material==3||material==14?.035f:material==16?.03f:material==17?.024f:material==18?.018f:material==19?.022f:material==20?.026f:offset(material);
            projectTriangle(a,b,c,material,textureRadius,lift+over,marks::add);
        }
        private void projectTriangle(float[] a,float[] b,float[] c,int material,float textureRadius,float lift,java.util.function.Consumer<SurfaceMark> out){
            float minX=Math.min(a[0],Math.min(b[0],c[0])),minY=Math.min(a[1],Math.min(b[1],c[1])),maxX=Math.max(a[0],Math.max(b[0],c[0])),maxY=Math.max(a[1],Math.max(b[1],c[1]));
            for(var face:patchFaces){if(minX>face.maxX||maxX<face.minX||minY>face.maxY||maxY<face.minY)continue;
                List<float[]> polygon=new ArrayList<>(List.of(a,b,c));float[][] edge={face.a,face.b,face.c};float sign=Math.signum(face.det);
                for(int k=0;k<3&&!polygon.isEmpty();k++){var from=edge[k];var to=edge[(k+1)%3];var clipped=new ArrayList<float[]>();var previous=
                        polygon.getLast();float prev=side(from,to,previous)*sign;
                    for(var current:polygon){float next=side(from,to,current)*sign;if((prev>=0)!=(next>=0)){float t=Math.clamp(prev/(prev-next),0,1);
                            clipped.add(new float[]{previous[0]+(current[0]-previous[0])*t,previous[1]+(current[1]-previous[1])*t});}
                            if(next>=0)clipped.add(current);previous=current;prev=next;}polygon=clipped;
                }
                for(int j=1;j+1<polygon.size();j++){
                    var p=polygon.getFirst();var q=polygon.get(j);var r=polygon.get(j+1);
                    float[] uv=textureRadius>0?new float[]{.5f+p[0]/(2*textureRadius),.5f-p[1]/(2*textureRadius),
                            .5f+q[0]/(2*textureRadius),.5f-q[1]/(2*textureRadius),.5f+r[0]/(2*textureRadius),.5f-r[1]/(2*textureRadius)}:null;
                    out.accept(new SurfaceMark(face.hit(p),face.hit(q),face.hit(r),material,lift,uv));
                }
            }
        }
        /** Sign layers stack outward: mould base, fuzz, spores; char rim, char; filling, its gloss; core, gloss, crack. Paste sits above the tear rings. */
        private static float offset(int material){return switch(material){case 21->.02f;case 22->.026f;case 23->.032f;case 24->.045f;case 25->.05f;
                case 26->.055f;case 27->.06f;case 28->.065f;case 29->.026f;case 30->.02f;default->.02f;};}
        private static float side(float[] a,float[] b,float[] p){return (b[0]-a[0])*(p[1]-a[1])-(b[1]-a[1])*(p[0]-a[0]);}
        void line(SkinDecal w,float ax,float ay,float bx,float by,float width,int mat){float len=(float)Math.hypot(bx-ax,by-ay),nx=
                -(by-ay)/len*width/2,ny=(bx-ax)/len*width/2;int steps=Math.max(1,(int)Math.ceil(len/.12));
            for(int i=0;i<steps;i++){float x=ax+(bx-ax)*i/steps,y=ay+(by-ay)*i/steps,xx=ax+(bx-ax)*(i+1)/steps,yy=ay+(by-ay)*(i+1)/steps;mark(w,
                    new float[]{x-nx,y-ny},new float[]{xx-nx,yy-ny},new float[]{xx+nx,yy+ny},mat);mark(w,new float[]{x-nx,y-ny},new float[]{xx+nx,yy+ny},new float[]{x+nx,y+ny},mat);}
        }
    }
    private static List<BodyWound> visibleMarks(YukkuriView entity){
        var marks=PetTouchClient.marks(entity,entity.visibleMarks());
        return entity.profile().houseBody()?without(marks,WoundKind.SCAR):marks;
    }
    /** The same list when nothing is dropped, so the common frame allocates nothing. */
    private static List<BodyWound> without(List<BodyWound> list,WoundKind kind){
        int i=0;while(i<list.size()&&list.get(i).kind()!=kind)i++;
        if(i==list.size())return list;
        var result=new ArrayList<BodyWound>(list.size());
        for(var wound:list)if(wound.kind()!=kind)result.add(wound);
        return result;
    }
    private static List<BodyWound> scorchOnly(List<BodyWound> list){
        boolean all=true;for(var wound:list)if(wound.kind()!=WoundKind.SCORCH){all=false;break;}
        if(all)return list;
        var result=new ArrayList<BodyWound>(list.size());
        for(var wound:list)if(wound.kind()==WoundKind.SCORCH)result.add(wound);
        return result;
    }
    private static boolean drawnSign(SkinDecal sign){return sign.kind()!=WoundKind.CORE&&sign.kind()!=WoundKind.CHAR&&sign.kind()!=WoundKind.PASTE;}
    private static List<SkinDecal> drawnSigns(List<SkinDecal> signs){
        int i=0;while(i<signs.size()&&drawnSign(signs.get(i)))i++;
        if(i==signs.size())return signs;
        var result=new ArrayList<SkinDecal>(signs.size());
        for(var sign:signs)if(drawnSign(sign))result.add(sign);
        return result;
    }
    static boolean active(YukkuriView e){
        return (!e.profile().houseBody()&&(!e.visibleWounds().isEmpty()||!e.visibleSqueezeMarks().isEmpty()))
                ||!visibleMarks(e).isEmpty()
                ||(e.visibleSigns()&(BodySigns.MOLD_MASK|BodySigns.FOOT_BURNED))!=0;
    }
    /** Of the wet edge at the foot, there from the moment the stream reaches it. */
    static int leakOpacity(YukkuriView e) {
        long over = e.leakTraceAt(), now = e.level().getGameTime();
        return over < 0 || now < e.leakFlowAt() ? 0 : ExcitedLeak.opacity(now - over);
    }
    static boolean deforms(List<BodyWound> wounds){
        for(var wound:wounds)if(wound.kind()==WoundKind.TEAR||wound.kind()==WoundKind.DENT||BodySigns.deep(wound))return true;
        return false;
    }
    static boolean deforms(YukkuriView entity){return !entity.profile().houseBody()&&(deforms(entity.visibleWounds())||deforms(visibleMarks(entity)));}
    /**
     * BodySigns.of reads health only through the weak threshold and wounds only through their site, kind, shape, severity and
     * size, so leak clocks and the raw health fraction never invalidate a cached result.
     */
    private record SignKey(UUID seed,int packed,boolean weak,List<HairWoundRenderer.VisibleWound> wounds,String asset){
        boolean same(UUID seed,int packed,boolean weak,List<BodyWound> list,String asset){
            if(!this.seed.equals(seed)||this.packed!=packed||this.weak!=weak||wounds.size()!=list.size()||!this.asset.equals(asset))return false;
            for(int i=0;i<list.size();i++)if(!wounds.get(i).same(list.get(i)))return false;
            return true;
        }
    }
    private static final DrawnBodyCache<Object,Map.Entry<SignKey,List<SkinDecal>>> SIGNS=new DrawnBodyCache<>(DrawnBodyCache.MAX_BODIES);
    /** Derived body signs, recomputed only when the synced states change. */
    static List<SkinDecal> signs(Object key,UUID seed,String asset,int packed,float healthFraction,List<BodyWound> wounds){
        long frame=PoseNeighbors.frame;
        boolean weak=healthFraction<=BodyLife.WEAK_HEALTH_RATIO;var cached=SIGNS.get(key,frame);
        if(cached!=null&&cached.getKey().same(seed,packed,weak,wounds,asset))return cached.getValue();
        var id=new SignKey(seed,packed,weak,wounds.stream().map(HairWoundRenderer.VisibleWound::new).toList(),asset);
        var result=List.copyOf(BodySigns.of(WoundSurface.get(asset),seed,packed,wounds,healthFraction));SIGNS.put(key,Map.entry(id,result),frame);return result;
    }
    static Contact render(YukkuriView e,String expression,int leakOpacity,Matrix4f[] world,PoseStack stack,VertexConsumer body,MultiBufferSource buffers,int light,int overlay,DrawEvidence evidence){
        return render(e,expression,leakOpacity,world,stack,body,buffers,light,overlay,evidence,SqueezeDeform.State.NONE,null,false,false);
    }
    static Contact render(YukkuriView e,String expression,int leakOpacity,Matrix4f[] world,PoseStack stack,VertexConsumer body,MultiBufferSource buffers,int light,int overlay,DrawEvidence evidence,
                          SqueezeDeform.State squeezeState,SqueezeDeform.Frame squeezeFrame,boolean squeezeCollapsed,boolean collapseGrounded){
        float health=e.getMaxHealth()<=0?1:Math.clamp(e.getHealth()/e.getMaxHealth(),0,1);
        boolean house=e.profile().houseBody();var wounds=house?scorchOnly(e.visibleWounds()):e.visibleWounds();var signs=signs(e,e.getUUID(),e.assetId(),e.visibleSigns(),health,wounds);
        // House bodies keep independent mould and baked-sole signs, but omit wounds and old wound scars.
        var marks=visibleMarks(e);
        List<BodyWound> all=wounds;
        if(!marks.isEmpty()){all=new ArrayList<>(wounds.size()+marks.size());all.addAll(wounds);all.addAll(marks);}
        BodyWound.Site contact=null;
        var contactId=e.contactWound();
        if(contactId!=null){
            var mesh=WoundSurface.get(e.assetId());
            for(var wound:e.visibleWounds()){
                if(!contactId.equals(wound.id()))continue;
                var site=mesh.displaySite(wound);
                if(mesh.valid(site))contact=site;
                break;
            }
        }
        boolean supine=e.contactPose().equals("FIXED")||e.contactPose().equals("SUPINE");
        var squeezeMarks=house?List.<SqueezeMarks.Mark>of():e.visibleSqueezeMarks();
        return render(e,e.assetId(),expression,all,signs,squeezeMarks,LiveBirthGeometry.drawnBelly(e,0),LiveBirthRenderer.contraction(e,0),health,e.profile().houseBody(),leakOpacity,supine,world,stack,body,buffers,light,overlay,evidence,contact,squeezeState,squeezeFrame,squeezeCollapsed,collapseGrounded);
    }
    static void render(Object key,String asset,String expression,List<BodyWound> wounds,List<SkinDecal> signs,float pregnancy,float healthFraction,boolean house,
                       Matrix4f[] world,PoseStack stack,VertexConsumer body,MultiBufferSource buffers,int light,int overlay){
        render(key,asset,expression,wounds,signs,List.of(),pregnancy,0,healthFraction,house,0,false,world,stack,body,buffers,light,overlay,null,null,SqueezeDeform.State.NONE,null,false,false);
    }
    static void render(Object key,String asset,String expression,List<BodyWound> wounds,List<SkinDecal> signs,float pregnancy,float healthFraction,boolean house,
                       Matrix4f[] world,PoseStack stack,VertexConsumer body,MultiBufferSource buffers,int light,int overlay,
                       SqueezeDeform.State squeezeState,SqueezeDeform.Frame squeezeFrame,boolean squeezeCollapsed,boolean collapseGrounded){
        render(key,asset,expression,wounds,signs,List.of(),pregnancy,0,healthFraction,house,0,false,world,stack,body,buffers,light,overlay,null,null,squeezeState,squeezeFrame,squeezeCollapsed,collapseGrounded);
    }
    private static Contact render(Object key,String asset,String expression,List<BodyWound> wounds,List<SkinDecal> signs,List<SqueezeMarks.Mark> squeezeMarks,float pregnancy,float contraction,float healthFraction,boolean house,
                       int leakOpacity,boolean supine,Matrix4f[] world,PoseStack stack,VertexConsumer body,MultiBufferSource buffers,int light,int overlay,DrawEvidence evidence,BodyWound.Site contact,
                       SqueezeDeform.State squeezeState,SqueezeDeform.Frame squeezeFrame,boolean squeezeCollapsed,boolean collapseGrounded){
        var propBuffers=evidence==null?buffers:evidence.buffers("prop",buffers);
        if(evidence!=null){body=evidence.buffer("body",body);buffers=evidence.buffers("body",buffers);}
        // Mechanical wounds, scars and heat now share the authored hair/skin renderer.
        // The old stable dirt/mould projection remains responsible for its own status marks.
        wounds=without(wounds,WoundKind.SCAR);
        signs=drawnSigns(signs);
        boolean wet=leakOpacity>0,supineWet=wet&&supine;
        if(!wet&&signs.isEmpty()&&squeezeMarks.isEmpty()&&contact==null&&!projectsSurface(wounds)){CACHE.remove(key);return null;}
        long frame=PoseNeighbors.frame;
        var mesh=WoundSurface.get(asset);var geometry=CACHE.get(key,frame);
        String faceExpression=deforms(wounds)?YukkuriModel.get(asset).geometryExpression(expression):"";
        if(geometry==null||geometry.mesh!=mesh||geometry.wet!=wet||geometry.supineWet!=supineWet||!Objects.equals(geometry.contact,contact)||!geometry.same(wounds,signs,squeezeMarks)||!geometry.accepts(faceExpression)){
            geometry=new Geometry(mesh,wounds,signs,squeezeMarks,faceExpression,wet,supineWet,contact);CACHE.put(key,geometry,frame);}
        // The puff morph is off while wound geometry is drawn, so the wounded skin keeps its rest shape.
        var temp=geometry.temp;for(int i:geometry.uniqueVertices){var dest=geometry.posed[i].zero();var w=mesh.weights[i];for(int k=0;
                k<w.length;k+=2){world[(int)w[k]].transformPosition(geometry.rest[i],temp);dest.fma(w[k+1],temp);}}
        for(int i=0;i<geometry.copiedVertices.length;i+=2)geometry.posed[geometry.copiedVertices[i]].set(geometry.posed[geometry.copiedVertices[i+1]]);
        // Face wafers use the same deformed triangles as the skin; independent sampling produces rim z-fighting.
        if(geometry.drawBody){var faceAnchors=geometry.topology.faceAnchors(mesh);for(int i=mesh.skinCount;i<geometry.rest.length;i++){var h=faceAnchors[i];if(h==null)continue;
            var delta=geometry.edge.set(geometry.topology.original[i]).sub(restPoint(mesh,h));var dest=
                    geometry.posed[i].set(geometry.posed[h.triangle()]).mul(1-h.u()-h.v()).fma(h.u(),geometry.posed[h.triangle()+1]).fma(h.v(),geometry.posed[h.triangle()+2]);
            var weights=mesh.weights[i];for(int k=0;k<weights.length;k+=2){world[(int)weights[k]].transformDirection(delta,temp);dest.fma(weights[k+1],temp);}}}
        // Shared skin weights keep face decals attached; retain the original local face animation on top.
        if(geometry.drawBody)for(var part:mesh.faceParts){var relative=geometry.relative.set(world[part.bone()]);if(part.parent()>=0)relative.mul(geometry.parentInverse.set(world[part.parent()]).invert());
            for(int i=part.start();i<part.start()+part.count();i++)relative.transformPosition(geometry.posed[i]);}
        var unroot=mesh.unroot(world,pregnancy);
        var bow=YukkuriModel.get(asset).bowing();
        if(unroot!=null)for(int i:geometry.activeVertices)mesh.swell(geometry.posed[i],geometry.rest[i],world,unroot,pregnancy,contraction,bow);
        boolean sqWarp=squeezeState!=null&&squeezeState.active()&&squeezeFrame!=null;
        boolean sqActive=squeezeFrame!=null&&(sqWarp||squeezeCollapsed);
        // Keep unwarped positions while subdividing projected marks so decals hug the curved squeezed skin without chords clipping through.
        SurfaceMark.smoothNormals(geometry.posed,geometry.normalTriangles,geometry.normalSlots,geometry.smoothNormals,geometry.normal,geometry.edge);
        if(geometry.drawBody){
            if(sqActive)for(int i:geometry.activeVertices){
                if(sqWarp)squeezeState.warp(squeezeFrame,geometry.posed[i]);
                if(squeezeCollapsed)SqueezeDeform.applyCollapse(squeezeFrame,geometry.posed[i],collapseGrounded);
            }
            if(sqActive)SurfaceMark.smoothNormals(geometry.posed,geometry.normalTriangles,geometry.normalSlots,geometry.smoothNormals,geometry.normal,geometry.edge);
            for(int i=0;i<geometry.posed.length;i+=3){
            if(geometry.cavity!=null&&geometry.cavity.skin(i,mesh,geometry.posed,geometry.smoothNormals,geometry.normalSlots,stack,body,light,overlay))continue;
            emit(stack,body,light,overlay,geometry.posed[i],geometry.posed[i+1],geometry.posed[i+2],
                mesh.points[i*5+3],mesh.points[i*5+4],mesh.points[(i+1)*5+3],mesh.points[(i+1)*5+4],mesh.points[(i+2)*5+3],mesh.points[(i+2)*5+4],
                geometry.smoothNormals[geometry.normalSlots[i]],geometry.smoothNormals[geometry.normalSlots[i+1]],geometry.smoothNormals[geometry.normalSlots[i+2]],255,geometry.temp);}
        }
        if(geometry.cavity!=null)geometry.cavity.render(world,geometry.posed,pregnancy,bow,stack,buffers,light,overlay);
        var sqMarkState=sqActive&&!geometry.drawBody?squeezeState:null;var sqMarkFrame=sqActive&&!geometry.drawBody?squeezeFrame:null;
        boolean sqMarkCollapsed=squeezeCollapsed&&!geometry.drawBody;
        if(geometry.woundMarks){var ink=buffers.getBuffer(RenderType.entityCutoutNoCullZOffset(WOUNDS));
            for(int i=0;i<geometry.marks.size();i++){var mark=geometry.marks.get(i);if(mark.material()<16)drawMark(geometry,mark,stack,ink,light,overlay,mark.material(),255,255,255,255,sqMarkState,sqMarkFrame,sqMarkCollapsed,collapseGrounded);}}
        if(geometry.toneMarks){
            var tone=buffers.getBuffer(RenderType.entityCutoutNoCullZOffset(MARKS));
            for(int i=0;i<geometry.marks.size();i++){var mark=geometry.marks.get(i);if(mark.material()>=16&&mark.material()<32)drawMark(geometry,mark,stack,tone,light,overlay,mark.material()-16,255,255,255,255,sqMarkState,sqMarkFrame,sqMarkCollapsed,collapseGrounded);}
        }
        // Authored transparency preserves the subtle bruise and skin lip; geometry and UVs are cached with the injury.
        if(geometry.texturedMarks)for(int material=0;material<MATERIALS.length;material++){
            VertexConsumer texture=null;
            for(var mark:geometry.marks)if(mark.material()==32+material){
                if(texture==null)texture=buffers.getBuffer(RenderType.entityTranslucent(MATERIALS[material]));
                drawMark(geometry,mark,stack,texture,light,overlay,0,255,255,255,mark.material()==SurfaceMark.LEAK_WET_MATERIAL?leakOpacity:255,sqMarkState,sqMarkFrame,sqMarkCollapsed,collapseGrounded);
            }
        }
        // Temporary squeeze marks reuse the soft body dent texture tinted slightly reddish, fading over minutes.
        if(!geometry.squeezeDraws.isEmpty()){
            var texture=buffers.getBuffer(RenderType.entityTranslucent(MATERIALS[SQUEEZE_MATERIAL_INDEX]));
            for(var draw:geometry.squeezeDraws)drawMark(geometry,draw.mark(),stack,texture,light,overlay,0,SQUEEZE_R,SQUEEZE_G,SQUEEZE_B,draw.alpha(),sqMarkState,sqMarkFrame,sqMarkCollapsed,collapseGrounded);
        }
        if(sqActive&&!geometry.drawBody){
            for(int i:geometry.activeVertices){
                if(sqWarp)squeezeState.warp(squeezeFrame,geometry.posed[i]);
                if(squeezeCollapsed)SqueezeDeform.applyCollapse(squeezeFrame,geometry.posed[i],collapseGrounded);
            }
            SurfaceMark.smoothNormals(geometry.posed,geometry.normalTriangles,geometry.normalSlots,geometry.smoothNormals,geometry.normal,geometry.edge);
        }
        // Wet filling remains at an open outlet; a crack from squeezing has its own drawn on the skin (HairWoundRenderer).
        if(healthFraction>0)for(int i=0;i<wounds.size();i++){var w=wounds.get(i);if(w.kind()==WoundKind.TEAR&&!w.squeezeCrack()&&BodySigns.open(w)&&mesh.valid(w)
                &&(geometry.cavity==null||!geometry.cavity.opening.contains(mesh.anchor(w)))){
            var hit=mesh.displaySite(w).hit();pointNormal(geometry,hit,geometry.na);point(geometry,hit,.09f,geometry.na,geometry.a);stack.pushPose();stack.translate(geometry.a.x/16,geometry.a.y/16,geometry.a.z/16);float s=house?.035f:.10f;
                    stack.scale(s,s,s);PropModels.renderAs("core_filling",HairWoundAssets.lumpLook(asset),stack,propBuffers,light,overlay);stack.popPose();
        }}
        if(contact==null)return null;
        var point=new Vector3f();
        var normal=new Vector3f();
        pointNormal(geometry,contact.hit(),normal);
        point(geometry,contact.hit(),0,normal,point);
        return new Contact(point.div(16),normal);
    }
    /** Mechanical ink has its own renderer. This pass needs geometry for stains and open tear outlets. */
    private static boolean projectsSurface(List<BodyWound> wounds){
        for(int i=0;i<wounds.size();i++){
            var wound=wounds.get(i);
            var kind=wound.kind();
            if(kind==WoundKind.DIRT||kind==WoundKind.MOLD||kind==WoundKind.TEAR&&BodySigns.open(wound))return true;
        }
        return false;
    }
    private static Vector3f restPoint(WoundSurface mesh,WoundSurface.Hit h){return mesh.anchor(h,WoundSurface.AnchorMath.FMA);}
    private static void drawMark(Geometry g,SurfaceMark mark,PoseStack stack,VertexConsumer buffer,int light,int overlay,int material,int r,int gr,int b,int alpha,
                                 SqueezeDeform.State sqState,SqueezeDeform.Frame sqFrame,boolean sqCollapsed,boolean sqGrounded){
        pointNormal(g,mark.a(),g.na);pointNormal(g,mark.b(),g.nb);pointNormal(g,mark.c(),g.nc);
        point(g,mark.a(),mark.offset(),g.na,g.a);point(g,mark.b(),mark.offset(),g.nb,g.b);point(g,mark.c(),mark.offset(),g.nc,g.c);
        float u=(material+.5f)/16;
        float[] uv=mark.uv();
        float ua=uv!=null?uv[0]:u,va=uv!=null?uv[1]:.5f,ub=uv!=null?uv[2]:u,vb=uv!=null?uv[3]:.5f,uc=uv!=null?uv[4]:u,vc=uv!=null?uv[5]:.5f;
        boolean sqWarp=sqState!=null&&sqState.active();
        if(sqFrame!=null&&(sqWarp||sqCollapsed)){
            var uaPt=new Vector3f(g.a);var ubPt=new Vector3f(g.b);var ucPt=new Vector3f(g.c);
            var na0=new Vector3f(g.na);var nb0=new Vector3f(g.nb);var nc0=new Vector3f(g.nc);
            float maxEdge=SqueezeDeform.skinSubdivEdge(sqFrame);
            if(uaPt.distanceSquared(ubPt)>maxEdge*maxEdge||ubPt.distanceSquared(ucPt)>maxEdge*maxEdge||ucPt.distanceSquared(uaPt)>maxEdge*maxEdge){
                SqueezeDeform.subdivideByEdge(uaPt,ubPt,ucPt,maxEdge,SqueezeDeform.SUBDIV_MAX_DEPTH,
                        (a0,a1,a2,b0,b1,b2,c0,c1,c2)->{
                            g.a.set(uaPt.x*a0+ubPt.x*a1+ucPt.x*a2,uaPt.y*a0+ubPt.y*a1+ucPt.y*a2,uaPt.z*a0+ubPt.z*a1+ucPt.z*a2);
                            g.b.set(uaPt.x*b0+ubPt.x*b1+ucPt.x*b2,uaPt.y*b0+ubPt.y*b1+ucPt.y*b2,uaPt.z*b0+ubPt.z*b1+ucPt.z*b2);
                            g.c.set(uaPt.x*c0+ubPt.x*c1+ucPt.x*c2,uaPt.y*c0+ubPt.y*c1+ucPt.y*c2,uaPt.z*c0+ubPt.z*c1+ucPt.z*c2);
                            if(sqWarp){sqState.warp(sqFrame,g.a);sqState.warp(sqFrame,g.b);sqState.warp(sqFrame,g.c);}
                            if(sqCollapsed){SqueezeDeform.applyCollapse(sqFrame,g.a,sqGrounded);SqueezeDeform.applyCollapse(sqFrame,g.b,sqGrounded);SqueezeDeform.applyCollapse(sqFrame,g.c,sqGrounded);}
                            g.na.set(na0).mul(a0).fma(a1,nb0).fma(a2,nc0);if(g.na.lengthSquared()>1e-12f)g.na.normalize();
                            g.nb.set(na0).mul(b0).fma(b1,nb0).fma(b2,nc0);if(g.nb.lengthSquared()>1e-12f)g.nb.normalize();
                            g.nc.set(na0).mul(c0).fma(c1,nb0).fma(c2,nc0);if(g.nc.lengthSquared()>1e-12f)g.nc.normalize();
                            emit(stack,buffer,light,overlay,g.a,g.b,g.c,
                                    ua*a0+ub*a1+uc*a2,va*a0+vb*a1+vc*a2,
                                    ua*b0+ub*b1+uc*b2,va*b0+vb*b1+vc*b2,
                                    ua*c0+ub*c1+uc*c2,va*c0+vb*c1+vc*c2,
                                    g.na,g.nb,g.nc,r,gr,b,alpha,g.temp);
                        });
                return;
            }
            if(sqWarp){sqState.warp(sqFrame,g.a);sqState.warp(sqFrame,g.b);sqState.warp(sqFrame,g.c);}
            if(sqCollapsed){SqueezeDeform.applyCollapse(sqFrame,g.a,sqGrounded);SqueezeDeform.applyCollapse(sqFrame,g.b,sqGrounded);SqueezeDeform.applyCollapse(sqFrame,g.c,sqGrounded);}
        }
        emit(stack,buffer,light,overlay,g.a,g.b,g.c,ua,va,ub,vb,uc,vc,g.na,g.nb,g.nc,r,gr,b,alpha,g.temp);
    }
    private static void point(Geometry g,WoundSurface.Hit h,float offset,Vector3f normal,Vector3f out){
        SurfaceMark.point(g.posed,h,offset,normal,out);
    }
    private static void pointNormal(Geometry g,WoundSurface.Hit h,Vector3f out){
        SurfaceMark.pointNormal(g.smoothNormals,g.normalSlots,h,out);
    }
    static void emit(PoseStack stack,VertexConsumer buffer,int light,int overlay,Vector3f a,Vector3f b,Vector3f c,
            float ua,float va,float ub,float vb,float uc,float vc,Vector3f na,Vector3f nb,Vector3f nc,int alpha,Vector3f scratch){
        emit(stack,buffer,light,overlay,a,b,c,ua,va,ub,vb,uc,vc,na,nb,nc,255,255,255,alpha,scratch);
    }
    static void emit(PoseStack stack,VertexConsumer buffer,int light,int overlay,Vector3f a,Vector3f b,Vector3f c,
            float ua,float va,float ub,float vb,float uc,float vc,Vector3f na,Vector3f nb,Vector3f nc,int r,int g,int bCol,int alpha,Vector3f scratch){
        float abx=b.x-a.x,aby=b.y-a.y,abz=b.z-a.z,acx=c.x-a.x,acy=c.y-a.y,acz=c.z-a.z;
        float nx=aby*acz-abz*acy,ny=abz*acx-abx*acz,nz=abx*acy-aby*acx;
        if(nx*nx+ny*ny+nz*nz<1e-12)return;var transform=stack.last();
        for(int j=0;j<4;j++){int i=Math.min(j,2);var p=i==0?a:i==1?b:c;var n=i==0?na:i==1?nb:nc;
            transform.pose().transformPosition(p.x/16,p.y/16,p.z/16,scratch);
            var vertex=buffer.addVertex(scratch.x,scratch.y,scratch.z).setColor(r,g,bCol,alpha).setUv(i==0?ua:i==1?ub:uc,i==0?va:i==1?vb:vc)
                    .setOverlay(overlay).setLight(light);
            transform.transformNormal(n.x,n.y,n.z,scratch);
            vertex.setNormal(scratch.x,scratch.y,scratch.z);}
    }
    private WoundRenderer(){}
}
