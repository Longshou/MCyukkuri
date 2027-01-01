package io.github.longshou.mcyukkuri.client;

import static io.github.longshou.mcyukkuri.body.WoundInk.A;
import static io.github.longshou.mcyukkuri.body.WoundInk.B;
import static io.github.longshou.mcyukkuri.body.WoundInk.C;
import static io.github.longshou.mcyukkuri.body.WoundInk.clip;
import static io.github.longshou.mcyukkuri.body.WoundInk.fan;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.body.BodyCavity;
import io.github.longshou.mcyukkuri.body.BodyLife;
import io.github.longshou.mcyukkuri.body.BodySigns;
import io.github.longshou.mcyukkuri.body.BodyWound;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.body.SkinInk;
import io.github.longshou.mcyukkuri.body.WoundInk;
import io.github.longshou.mcyukkuri.body.WoundInk.Bary;
import io.github.longshou.mcyukkuri.body.WoundInk.Piece;
import io.github.longshou.mcyukkuri.body.WoundKind;
import io.github.longshou.mcyukkuri.body.WoundProfiles;
import io.github.longshou.mcyukkuri.body.WoundShape;
import io.github.longshou.mcyukkuri.body.WoundSurface;
import io.github.longshou.mcyukkuri.headwear.Headwear;
import io.github.longshou.mcyukkuri.pose.BellySkin;
import io.github.longshou.mcyukkuri.pose.BellySurface;
import io.github.longshou.mcyukkuri.pose.ChenTailTint;
import io.github.longshou.mcyukkuri.pose.Skin;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Authored profiles reprojected onto real skin, hair and face triangles at one authoritative site. */
final class HairWoundRenderer {
    record VisibleWound(UUID id,WoundKind kind,WoundShape shape,int triangle,float u,float v,int severity,float size,float crackAngle) {
        VisibleWound(BodyWound wound){this(wound.id(),wound.kind(),wound.shape(),wound.triangle(),wound.u(),wound.v(),wound.severity(),wound.size(),wound.crackAngle());}
        /** Same comparison as record equality (float bits), without building a record. */
        boolean same(BodyWound wound){return id.equals(wound.id())&&kind==wound.kind()&&shape==wound.shape()&&triangle==wound.triangle()
                &&Float.compare(u,wound.u())==0&&Float.compare(v,wound.v())==0&&severity==wound.severity()&&Float.compare(size,wound.size())==0
                &&Float.compare(crackAngle,wound.crackAngle())==0;}
    }
    /** Everything that selects the topology of a prepared body except the face expression. */
    private record Key(String asset,List<VisibleWound> wounds,int signs,int hairLoss,
                       boolean accessory,int headwear,boolean stained,boolean exposed) {
        boolean same(String asset,List<BodyWound> list,int signs,int hairLoss,boolean accessory,int headwear,boolean stained){
            if(!this.asset.equals(asset)||this.signs!=signs||this.hairLoss!=hairLoss||this.accessory!=accessory||this.headwear!=headwear||this.stained!=stained
                    ||wounds.size()!=list.size())return false;
            for(int i=0;i<list.size();i++)if(!wounds.get(i).same(list.get(i)))return false;
            return true;
        }
    }
    /**
     * One owner's prepared body. Expression patches only move face parts, so every variant shares the expensive
     * expression independent work (cuts, cavity, hair and body decals, wall rings) of the first one.
     */
    private static final class Slot {
        final Prepared shared;
        final Map<Object,Prepared> variants=new BoundedRenderCache<>(MAX_VARIANTS);
        Slot(Prepared shared,Object expression){this.shared=shared;variants.put(expression,shared);}
    }
    /** Full and simple detail are cached side by side so walking away and back never rebuilds the other one. */
    private static final class Entry {
        final Key key;
        Slot full,simple;
        boolean weak;
        Entry(Key key,boolean weak){this.key=key;this.weak=weak;}
        Slot slot(boolean wantFull){return wantFull?full:simple;}
    }
    private static final int MAX_VARIANTS=8,MAX_DENT_STEPS=3;
    private static final Map<Object,Entry> CACHE=new BoundedRenderCache<>(BoundedRenderCache.MAX_BODIES);
    static void clear(){CACHE.clear();WoundLod.clearOwners();}
    static Prepared prepare(Object owner,YukkuriModel model,String asset,String expression,List<BodyWound> wounds,
                            int signs,float health,int hairLoss,boolean accessory,int headwear,boolean stained,float distanceSquared){
        // Leakage clocks and hat regrowth percentages do not change topology.
        // The current fit and bone pose still apply every rendered frame.
        int level=Headwear.visualLevel(headwear);
        boolean weak=health<=BodyLife.WEAK_HEALTH_RATIO;
        var geometry=model.woundExpressionKey(expression);
        boolean wantFull=WoundLod.wantsFull(owner,distanceSquared);
        var old=CACHE.get(owner);
        boolean same=old!=null&&old.key.same(asset,wounds,signs,hairLoss,accessory,level,stained);
        // Common frame: nothing but possibly the expression changed, so no key, core opening or list is built.
        if(same&&old.weak==weak){
            var hit=lookup(old,wantFull,geometry);if(hit!=null)return hit;
        }
        var mesh=WoundSurface.get(asset);
        var core=BodySigns.coreWound(mesh,wounds,(signs&BodySigns.CORE_HURT)!=0,health);
        if(same&&old.key.exposed==(core!=null)){
            old.weak=weak;var hit=lookup(old,wantFull,geometry);if(hit!=null)return hit;
            return build(old,wantFull&&WoundLod.takeFullBuild(),model,asset,wounds,signs,hairLoss,accessory,stained,core,geometry);
        }
        var key=new Key(asset,wounds.stream().map(VisibleWound::new).toList(),signs,hairLoss,accessory,level,stained,core!=null);
        var entry=new Entry(key,weak);CACHE.put(owner,entry);
        return build(entry,wantFull&&WoundLod.takeFullBuild(),model,asset,wounds,signs,hairLoss,accessory,stained,core,geometry);
    }
    /** The wanted detail when already built; a full request that is not built yet falls through to the budgeted build. */
    private static Prepared lookup(Entry entry,boolean wantFull,Object geometry){
        var slot=entry.slot(wantFull);
        if(slot!=null){var hit=slot.variants.get(geometry);if(hit!=null)return hit;}
        return null;
    }
    private static Prepared build(Entry entry,boolean full,YukkuriModel model,String asset,List<BodyWound> wounds,int signs,int hairLoss,
                                  boolean accessory,boolean stained,BodyWound core,Object geometry){
        var slot=entry.slot(full);
        if(slot!=null){var hit=slot.variants.get(geometry);if(hit!=null)return hit;}
        long start=WoundLod.start();
        var result=new Prepared(model,asset,wounds,signs,hairLoss,accessory,stained,core,slot==null?null:slot.shared,!full);
        WoundLod.built(full,start);
        if(slot==null){slot=new Slot(result,geometry);if(full)entry.full=slot;else entry.simple=slot;}
        else slot.variants.put(geometry,result);
        return result;
    }
    /** Triangles one part contributed, kept per part so a new expression only redoes the parts it moves. */
    private static final class PartOut {
        final Int2ObjectOpenHashMap<List<Triangle>> patches=new Int2ObjectOpenHashMap<>();
        final Map<ResourceLocation,List<Triangle>> layers=new LinkedHashMap<>();
        final List<Triangle> lids=new ArrayList<>();
    }
    /** Shared part indices of the rest mesh. Expression patches keep the same triangle ranges. */
    static final class Topology {
        final Map<String,YukkuriModel.Part> parts=new HashMap<>();
        final Int2ObjectOpenHashMap<String> triangleParts=new Int2ObjectOpenHashMap<>();
        Topology(List<YukkuriModel.Part> modelParts){
            triangleParts.defaultReturnValue("");
            for(var part:modelParts){
                parts.put(part.name(),part);
                for(int first=part.start();first<part.start()+part.count();first+=3)triangleParts.put(first,part.name());
            }
        }
    }
    private static final class Corner {
        final int triangle;
        final Bary bary;
        final Vector3f rest;
        final float u,v,alpha;
        Sample skinBinding;
        float skinWeight;
        /** Blend toward the rigid tissue pose (core walls reach it at the apex). */
        float deep;
        int[] quad;
        float quadU,quadV;
        /** Where its place on the skin lies on a pregnant body, laid there once. */
        BellySkin.Laid onBelly;
        Corner(int triangle,Bary bary,Vector3f rest,float u,float v,float alpha){
            this.triangle=triangle;this.bary=bary;this.rest=rest;this.u=u;this.v=v;this.alpha=alpha;
        }
    }
    /** {@code skin}: it lies on the skin of the body, on the one model triangle its corners name. {@code from}: the share of what {@code shows} it at which it is out. */
    private record Triangle(Corner a,Corner b,Corner c,float red,float green,float blue,float inset,boolean skin,SkinInk.Shows shows,float from) {
        Triangle(Corner a,Corner b,Corner c,float red,float green,float blue){this(a,b,c,red,green,blue,0,false,SkinInk.Shows.ALWAYS,0);}
        /** Filling runs down strip by strip; as it goes ({@code goes}) it loosens bit by bit all over. */
        boolean out(float stain,boolean goes,float pool){return switch(shows){case ALWAYS->true;case POOL->pool>=from;
            case STAIN->goes?BodyEffectsRenderer.holds(0,Float.hashCode(a.rest.x+b.rest.x+c.rest.x)*31+Float.hashCode(a.rest.y+b.rest.y+c.rest.y))<stain:stain>=from;};}
        Corner corner(int i){return i==0?a:i==1?b:c;}
    }
    /** A triangle of a wound as it lies on the skin of a pregnant body, and how far each of its corners is pressed in there. */
    private record OnBelly(BellySkin.Laid laid,float[] pressed) {}
    private record Sample(int triangle,Bary bary,Vector3f point) {}
    /** One edge of a kept body piece that lies on outline segment j of a hole cut; the hole wall hangs from it. */
    private record RimEdge(Cut cut,int first,Bary a,Bary b,int j) {}
    private static final class Cut extends WoundInk.Plane {
        final BodyWound wound;
        final HairWoundAssets.Model info;
        final HairWoundAssets.Profile profile;
        final float cutU,cutV,depth,channel;
        final float[][] skin,hair;
        final BodyCavity.Opening core;
        Cut(BodyWound wound,WoundSurface mesh,HairWoundAssets.Model model,HairWoundAssets.Profile profile,BodyCavity.Opening core){
            super(mesh,wound,model.scale,model.offset,profile.radiusU(),profile.radiusV(),
                    core==null?null:new float[]{core.radiusU,core.radiusV});
            this.wound=wound;this.info=model;this.core=core;this.profile=profile;
            float size=WoundInk.decalSize(wound);
            cutU=core==null?profile.cutU()*size*model.span(u):core.radiusU;
            cutV=core==null?profile.cutV()*size*model.span(v)*vertical:core.radiusV;
            depth=profile.depth()*size*scale;
            // How far behind the skin hair still belongs to this hole: the ordinary profile depth, or the real core channel.
            channel=core==null?depth:core.projectionDepth;
            skin=core==null?scaled(profile.outline(),cutU,cutV):core.polygon;
            hair=core==null?scaled(profile.hairOutline(),cutU,cutV):core.hairPolygon;
        }
        /** Skin depth (along n, from the anchor) on a grid over the opening; NaN where no skin lies there. Open ordinary and core cuts. */
        float[] skinZ;
        int gridU,gridV;
        float cell,extentU,extentV;
        boolean fitsOrdinary(){return core==null&&open();}
        float skinDepthAt(float x,float y){
            if(skinZ==null)return Float.NaN;
            int i=Math.round((x+extentU)/cell),j=Math.round((y+extentV)/cell);
            if(i<0||j<0||i>=gridU||j>=gridV)return Float.NaN;
            return skinZ[j*gridU+i];
        }
        /** True when hair at this point lies outside the opening channel and so must stay uncut. */
        boolean hairKept(float px,float py,float pz){
            float skinDepth=skinDepthAt(px,py);
            return skinZ!=null&&(Float.isNaN(skinDepth)||pz<skinDepth-channel-.02f*scale);
        }
        boolean hairKept(Vector3f point){
            if(skinZ==null)return false;
            var d=new Vector3f(point).sub(anchor);
            return hairKept(d.dot(u),d.dot(v),d.dot(n));
        }
        /** A core tunnel inner layer lies inside the channel by design, so the beside/behind test never applies to it. */
        boolean hairKept(Vector3f point,String part){return !(core!=null&&info.coreTunnel.contains(part))&&hairKept(point);}
        boolean near(Vector3f point){return front(point)&&Math.abs(new Vector3f(point).sub(anchor).dot(n))<2.5f*scale;}
        boolean near(Vector3f point,String part){return core!=null&&info.coreTunnel.contains(part)||near(point);}
        boolean open(){return wound.kind()!=WoundKind.SCAR&&profile.open();}

        boolean dent(){return wound.kind()!=WoundKind.SCAR&&wound.shape()==WoundShape.BLUNT;}
        /** Whether the triangle's projected area reaches the dent ellipse (the only place its deformation is non-zero). */
        boolean dentTouches(Vector3f a,Vector3f b,Vector3f c){
            float ax=x(a)/radiusU,ay=y(a)/radiusV,bx=x(b)/radiusU,by=y(b)/radiusV,cx=x(c)/radiusU,cy=y(c)/radiusV;
            float d1=ax*by-ay*bx,d2=bx*cy-by*cx,d3=cx*ay-cy*ax; // origin on the same side of all edges
            if((d1>=0&&d2>=0&&d3>=0)||(d1<=0&&d2<=0&&d3<=0))return true;
            float limit=1.05f;
            return segment(ax,ay,bx,by)<=limit||segment(bx,by,cx,cy)<=limit||segment(cx,cy,ax,ay)<=limit;
        }
        private static float segment(float ax,float ay,float bx,float by){
            float dx=bx-ax,dy=by-ay,length=dx*dx+dy*dy;
            float t=length<1e-12f?0:Math.clamp(-(ax*dx+ay*dy)/length,0,1);
            return (float)Math.hypot(ax+t*dx,ay+t*dy);
        }
        boolean bounds(Vector3f a,Vector3f b,Vector3f c,float extra,String part){
            return bounds(a,b,c,extra,core!=null&&info.coreTunnel.contains(part));
        }
    }
    static final class Prepared {
        private static final List<Bary[]> ORIGINAL_TRIANGLE=List.<Bary[]>of(new Bary[]{A,B,C});
        final HairWoundAssets.Model info;
        final List<Cut> cuts;
        /** Pixel pictures of filling on the skin and the face, never on hair: they open no hole. */
        private final List<SkinInk.Decal> ink;
        final Int2ObjectOpenHashMap<List<Triangle>> patches=new Int2ObjectOpenHashMap<>();
        final Map<ResourceLocation,List<Triangle>> layers=new LinkedHashMap<>();
        /** Removed skin pieces, reversed and back-face culled: invisible from outside, solid to anything leaving through the hole. */
        final List<Triangle> lids=new ArrayList<>();
        final Map<String,Float> rigidOffsets;
        final Map<String,YukkuriModel.Part> parts;
        final Int2ObjectOpenHashMap<String> triangleParts;
        final YukkuriModel model;
        final WoundSurface mesh;
        /** The model's live vertices, read only while the constructor runs. */
        private float[] source;
        /** What each part (by start, and TAIL for the cavity walls) drew; shared by the variants of one body. */
        private final Map<Integer,PartOut> outputs;
        private PartOut current;
        private static final int TAIL=-1;
        /** Only face parts move with the expression, so a variant may reuse what was drawn on every other part. */
        private final boolean reusable;
        /** Cheap far/crowd detail: flat ink on the original triangles; only a core opening is still cut. */
        final boolean simple;
        final Vector3f[] display;
        /** Vertices whose wound display point differs from the live model point; every other one may use the skinning cache. */
        private final boolean[] moved;
        final List<BodyWound> wounds;
        final int whole,sole;
        private final Map<String,Integer> tints=new HashMap<>();
        final CavityRenderer cavity;
        private final int tissue;
        private final List<RimEdge> rimEdges=new ArrayList<>();
        private Matrix4f[] world;private Matrix4f unroot;
        private float pregnancyAmount;
        private final Map<Triangle,OnBelly> onBelly=new IdentityHashMap<>();
        private final Vector3f tissuePoint=new Vector3f();
        final Vector3f a=new Vector3f(),b=new Vector3f(),c=new Vector3f(),normal=new Vector3f(),edge=new Vector3f(),smoothVertex=new Vector3f();
        private final Vector3f transformedNormal=new Vector3f();
        final Vector3f[] smooth={new Vector3f(),new Vector3f(),new Vector3f()};
        final Vector3f skinPoint=new Vector3f();
        /** The display deformation of this body's wounds; allocation free per vertex, used only while the constructor runs. */
        private final WoundSurface.Deformer deformer;
        final Vector3f[] posedTriangle={a,b,c},straight={new Vector3f(),new Vector3f(),new Vector3f()};
        private final Vector3f[] edgePlace={new Vector3f(),new Vector3f(),new Vector3f()},edgeLight={new Vector3f(),new Vector3f(),new Vector3f()};
        final float[] triangleUv=new float[6],alpha=new float[3];
        Prepared(YukkuriModel model,String asset,List<BodyWound> wounds,int signs,int hairLoss,boolean accessory,
                 boolean stained,BodyWound coreWound,Prepared donor,boolean simple){
            this.model=model;this.simple=simple;mesh=WoundSurface.get(asset);tissue=mesh.tissueBone();info=HairWoundAssets.model(asset);deformer=mesh.deformer(wounds);
            // The expression is already applied to the live vertices and the constructor never changes them.
            source=model.woundVertices();
            display=new Vector3f[source.length/8];
            parts=model.woundTopology().parts;
            triangleParts=model.woundTopology().triangleParts;
            boolean isolated=true;
            for(var part:model.woundParts())if(model.woundExpressionPart(part)&&!(part.name().startsWith("face_")&&!info.hair.contains(part.name())
                    &&!part.name().equals(info.body)&&!info.thermalHair.contains(part.name())&&!info.rigid.containsKey(part.name())))isolated=false;
            reusable=isolated;
            if(donor!=null&&!(donor.reusable&&isolated))donor=null;
            if(donor!=null){
                this.wounds=donor.wounds;whole=donor.whole;sole=donor.sole;
                cuts=donor.cuts;ink=donor.ink;rigidOffsets=donor.rigidOffsets;outputs=donor.outputs;
                cavity=donor.cavity;
            }else{
                this.wounds=List.copyOf(wounds);whole=HairWoundAssets.wholeBurn(wounds,info.house);
                int foot=(signs&BodySigns.FOOT_BURNED)!=0?3:0;
                for(var wound:wounds)if(wound.kind()==WoundKind.SCORCH&&wound.shape()==WoundShape.SOLE_BURN)foot=Math.max(foot,info.house?3:wound.severity());
                sole=foot;
                cuts=new ArrayList<>();ink=new ArrayList<>();rigidOffsets=new HashMap<>();outputs=new HashMap<>();
                BodyCavity.Opening opening=null;
                if(stained&&!info.house)ink.addAll(SkinInk.mouth(mesh,MouthPlacement.anchor(asset)));
                for(var wound:wounds)if(!info.house&&mesh.valid(wound)){
                    if(wound.squeezeCrack()){ink.add(SkinInk.crack(mesh,wound));continue;}
                    var profile=HairWoundAssets.profile(wound);
                    if(profile==null)continue;
                    var core=wound==coreWound?BodyCavity.opening(mesh,wound):null;if(core!=null)opening=core;
                    cuts.add(new Cut(wound,mesh,info,profile,core));
                }
                // Only the full detail cuts ordinary holes; fit the opening to the real facing surface once per body (variants share it).
                if(!simple)for(var cut:cuts)if(cut.fitsOrdinary())fit(cut);
                // Ordinary cuts and core cuts both get the skin depth field, so hair beside or behind the opening channel stays uncut.
                for(var cut:cuts)if(cut.open()&&(cut.core!=null||!simple))depthField(cut);
                // The core mesh alone; the hole walls are built from the real skin edge in the tail.
                cavity=opening==null?null:new CavityRenderer(mesh,opening,new Vector3f[0],wounds,(signs&BodySigns.CORE_HURT)!=0,false,false);
                if(whole>0)rigidOffsets();
            }
            // Vertices no expression moves keep the donor's already deformed display point.
            moved=new boolean[display.length];
            for(int i=0;i<display.length;i++){
                int offset=i*8;
                float x=source[offset],y=source[offset+1],z=source[offset+2];
                var point=donor!=null&&!model.woundExpressionVertex(i)?donor.display[i]
                        :deformRest(triangleParts.get(i/3*3),new Vector3f(x,y,z));
                display[i]=point;moved[i]=point.x!=x||point.y!=y||point.z!=z;
            }
            for(var part:model.woundParts()){
                if(donor!=null&&!model.woundExpressionPart(part)){merge(donor.outputs.get(part.start()));continue;}
                current=new PartOut();
                buildPart(part,hairLoss,accessory);
                if(donor==null)outputs.put(part.start(),current);
                merge(current);
            }
            if(donor==null){
                current=new PartOut();
                walls();
                if(!simple)for(var cut:cuts)if(cut.open())hairEdge(cut,hairLoss,accessory);
                outputs.put(TAIL,current);
            }
            merge(outputs.get(TAIL));
            current=null;source=null;candidates.clear();rimEdges.clear();
        }
        private boolean cutsHole(Cut cut){return cut.open()&&(!simple||cut.core!=null);}
        private void merge(PartOut out){
            if(out==null)return;
            patches.putAll(out.patches);
            for(var entry:out.layers.entrySet())layers.computeIfAbsent(entry.getKey(),ignored->new ArrayList<>()).addAll(entry.getValue());
            lids.addAll(out.lids);
        }
        private void buildPart(YukkuriModel.Part part,int hairLoss,boolean accessory){
            if(!model.woundVisible(part,hairLoss,accessory)||!part.anatomy().isEmpty()||part.name().contains("puff"))return;
            if(whole>0&&model.woundDamagedHat(part))return;
            boolean receiver=!cuts.isEmpty()&&receives(part.name());
            boolean face=part.name().startsWith("face_"),inked=!ink.isEmpty()&&(face||part.name().equals(info.body));
            if(!receiver&&!inked&&sole<=whole)return;
            for(int first=part.start();first<part.start()+part.count();first+=3){
                if(face&&source[first*8+7]>=-.15f)continue;
                List<Bary[]> triangles=ORIGINAL_TRIANGLE;boolean changed=false;
                if(receiver){
                    var pa=A.point(source,first,a);var pb=B.point(source,first,b);var pc=C.point(source,first,c);
                    // A dent cell must carry the same crossing vertices from both sides of every edge, so it never keeps the original triangle when a hole cuts it.
                    boolean conform=false;
                    for(var cut:cuts)if(cut.dent()&&cut.bounds(pa,pb,pc,1.2f,part.name())&&cut.dentTouches(pa,pb,pc)){
                        conform=true;
                        if(!simple){
                            // Match YukkuriModel's adaptive power-of-two subdivision so squeezed neighbours never crack at dent seams.
                            float maxEdge=bodySurfacePart(part.name())||part.name().startsWith("face_")
                                    ?SqueezeDeform.skinSubdivEdge(model.squeezeFrame()):SqueezeDeform.otherSubdivEdge(model.squeezeFrame());
                            if(pa.distanceSquared(pb)>maxEdge*maxEdge||pb.distanceSquared(pc)>maxEdge*maxEdge||pc.distanceSquared(pa)>maxEdge*maxEdge){
                                var split=new ArrayList<Bary[]>();
                                SqueezeDeform.subdivideByEdge(pa,pb,pc,maxEdge,SqueezeDeform.SUBDIV_MAX_DEPTH,
                                        (a0,a1,a2,b0,b1,b2,c0,c1,c2)->split.add(new Bary[]{new Bary(a0,a1,a2),new Bary(b0,b1,b2),new Bary(c0,c1,c2)}));
                                triangles=split;changed=true;
                            }
                        }
                        break;
                    }
                    boolean holed=false;
                    for(var cut:cuts)if(cutsHole(cut)&&cut.bounds(pa,pb,pc,1.5f,part.name())){
                        holed=true;
                        var outside=new ArrayList<Bary[]>();
                        boolean hairPart=info.hair.contains(part.name());
                        // Hair outside the opening channel (beside or far behind the skin) is not part of this hole.
                        if(hairPart&&cut.skinZ!=null&&cut.hairKept(new Vector3f(pa).add(pb).add(pc).div(3),part.name()))continue;
                        var removed=part.name().equals(info.body)?new ArrayList<Bary[]>():null;
                        for(var tri:triangles){
                            if(removed!=null)removed.clear();
                            var pieces=outside(cut,hairPart?cut.hair:cut.skin,first,tri,removed);
                            // A triangle the opening does not touch stays the original triangle and is not re-emitted as a patch.
                            if(!conform&&whole<=0&&untouched(cut,first,tri,pieces))outside.add(tri);else{outside.addAll(pieces);changed=true;if(removed!=null)for(var gone:removed)lid(cut,first,gone);}
                        }
                        triangles=outside;
                    }
                    if(changed){var base=new ArrayList<Triangle>();for(var tri:triangles)base.add(triangle(first,tri,null,1));current.patches.put(first,base);}
                    if(holed&&part.name().equals(info.body))collectRims(first,triangles,pa,pb,pc,part.name());
                    for(var cut:cuts)if(cut.bounds(pa,pb,pc,1.25f,part.name())){
                        String texture=WoundInk.material(cut.wound);
                        var layer=layer(HairWoundAssets.material(texture));
                        // Only the outward facing layer receives ink. Original depth testing
                        // resolves actual hair coverage and keeps detached accessories opaque.
                        if(!cut.facing(pa,pb,pc))continue;
                        for(var tri:triangles){
                            for(var fragment:cut.ink(polygon(cut,first,tri))){var ink=triangle(first,fragment,cut,1);layer.add(ink);
                                // Grade-1 dent and scratch art is faint; draw its ink twice so it reads at distance and in the simple LOD.
                                if(simple&&cut.wound.severity()==1&&cut.wound.kind()!=WoundKind.SCAR&&(cut.wound.shape()==WoundShape.BLUNT||cut.wound.shape()==WoundShape.ABRASION))layer.add(ink);}
                        }
                    }
                }
                if(inked)lay(first,face,triangles);
                if(sole>whole)thermal(first,part.name(),triangles,sole,true);
            }
        }
        /** The pictures of filling over one triangle, cut to the pieces the squeezed skin is drawn in so that they bend exactly as it does. */
        private void lay(int first,boolean face,List<Bary[]> triangles){
            Vector3f pa=A.point(source,first),pb=B.point(source,first),pc=C.point(source,first);
            var skin=parts.get(info.body);
            List<Bary[]> pieces=null;
            for(var decal:ink){
                var plane=decal.plane();
                if(!plane.bounds(pa,pb,pc,1,false)||!plane.facing(pa,pb,pc)||face&&!(SkinInk.onSkin(source,skin.start(),skin.count(),pa)
                        &&SkinInk.onSkin(source,skin.start(),skin.count(),pb)&&SkinInk.onSkin(source,skin.start(),skin.count(),pc)))continue;
                if(pieces==null)pieces=simple?triangles:bent(first,triangles);
                var layer=layer(HairWoundAssets.filling(mesh.assetId,decal.picture()));
                for(var tri:pieces){
                    var polygon=polygon(plane,first,tri);
                    for(int band=0;band<decal.bands();band++)for(var piece:plane.ink(polygon,band,decal.bands()))
                        layer.add(new Triangle(corner(first,piece[0],plane,1),corner(first,piece[1],plane,1),corner(first,piece[2],plane,1),
                                255,255,255,decal.lift(),!face,decal.shows(),decal.from(band)));
                }
            }
        }
        /** These pieces of a triangle, split as finely as the squeeze splits the skin. */
        private List<Bary[]> bent(int first,List<Bary[]> triangles){
            float maxEdge=SqueezeDeform.skinSubdivEdge(model.squeezeFrame());
            var split=new ArrayList<Bary[]>();
            for(var tri:triangles){
                Vector3f a=point(first,tri[0]),b=point(first,tri[1]),c=point(first,tri[2]);
                SqueezeDeform.subdivideByEdge(a,b,c,maxEdge,SqueezeDeform.SUBDIV_MAX_DEPTH,(a0,a1,a2,b0,b1,b2,c0,c1,c2)->
                        split.add(new Bary[]{blend(tri,a0,a1,a2),blend(tri,b0,b1,b2),blend(tri,c0,c1,c2)}));
            }
            return split;
        }
        private static Bary blend(Bary[] tri,float x,float y,float z){
            return new Bary(tri[0].a()*x+tri[1].a()*y+tri[2].a()*z,tri[0].b()*x+tri[1].b()*y+tri[2].b()*z,tri[0].c()*x+tri[1].c()*y+tri[2].c()*z);
        }
        private void lid(Cut cut,int first,Bary[] tri){
            float[] palette=cut.core!=null?HairWoundAssets.coreColoursFor(mesh.assetId,1):HairWoundAssets.cavityColoursFor(mesh.assetId,1);
            current.lids.add(new Triangle(lidCorner(first,tri[0]),lidCorner(first,tri[2]),lidCorner(first,tri[1]),palette[0],palette[1],palette[2]));
        }
        private Corner lidCorner(int first,Bary bary){
            return new Corner(first,bary,deformRest(triangleParts.get(first),point(first,bary)),.5f,.5f,1);
        }
        private List<Triangle> layer(ResourceLocation texture){return current.layers.computeIfAbsent(texture,ignored->new ArrayList<>());}
        private Vector3f point(int first,Bary bary){return bary.point(source,first);}
        private float uv(int first,Bary bary,int coordinate){return source[first*8+coordinate]*bary.a()+source[(first+1)*8+coordinate]*bary.b()+source[(first+2)*8+coordinate]*bary.c();}
        private Corner corner(int first,Bary bary,WoundInk.Plane decal,float alpha){
            var point=point(first,bary);
            var corner=new Corner(first,bary,point,decal==null?uv(first,bary,3):decal.u(point),
                    decal==null?uv(first,bary,4):decal.v(point),alpha);
            bindHair(corner);
            corner.rest.set(deformRest(triangleParts.get(first),new Vector3f(corner.rest)));
            return corner;
        }
        private void bindHair(Corner corner){
            var point=corner.rest;
            if(info.hair.contains(triangleParts.get(corner.triangle)))for(var cut:cuts)if(cutsHole(cut)&&cut.near(point,triangleParts.get(corner.triangle))){
                float distance=distance(cut.hair,cut.x(point),cut.y(point));
                float weight=1-Math.clamp(distance/(.25f*cut.scale),0,1);
                if(weight<=corner.skinWeight)continue;
                var binding=sample(cut,cut.x(point),cut.y(point),false,0,true);
                if(binding!=null){corner.skinBinding=binding;corner.skinWeight=weight;}
            }
        }
        private Triangle triangle(int first,Bary[] bary,Cut decal,float alpha){
            String part=triangleParts.get(first);int tint=tint(part);
            if (decal == null) tint = ChenTailTint.apply(part, tint);
            return new Triangle(corner(first,bary[0],decal,alpha),corner(first,bary[1],decal,alpha),corner(first,bary[2],decal,alpha),
                    tint>>16&255,tint>>8&255,tint&255,0,bodySurfacePart(part),SkinInk.Shows.ALWAYS,0);
        }
        /** Packed RGB multiplied into this part's base draw: whole-body burn darkens the surface instead of overlaying texture. */
        int tint(String part){
            if(whole<=0)return 0xFFFFFF;
            Integer cached=tints.get(part);
            if(cached!=null)return cached;
            float coverage=info.accessories.containsKey(part)?(info.accessories.get(part).equals("char")?1:.55f)
                    :info.heated(part)?(part.startsWith("face_")?.35f:1):0;
            int[] target=HairWoundAssets.WHOLE_TINT[whole-1];int packed=0;
            for(int channel=0;channel<3;channel++)packed=packed<<8|Math.round(255+(target[channel]-255)*coverage);
            tints.put(part,packed);return packed;
        }
        boolean moved(int index){return moved[index];}
        Vector3f deform(int index,Vector3f point){return point.set(display[index]);}
        /** Skin the wound art replaces (body, face, hair and the rump mark) is clipped by the opening and follows the dent. */
        private boolean receives(String part){return info.surface(part)||mesh.replaced.contains(part);}
        private Vector3f deformRest(String part,Vector3f point){
            // This exact shared field is also used by actual server hit tests.
            // It is evaluated only while rebuilding a changed cached surface.
            if(receives(part))deformer.apply(point);
            else if(whole>0){if(info.heated(part))WoundProfiles.thermalPoint(mesh.assetId,point,whole);
                else point.x+=rigidOffsets.getOrDefault(part,0f);}
            return point;
        }
        private float width(float modelY){float y=(modelY-info.offset.y)/info.scale.y,fall=(y-HairWoundAssets.cheekHeight)/HairWoundAssets.cheekFalloff;
            return 1-HairWoundAssets.widthLoss[whole-1]*(HairWoundAssets.minimumInset+(1-HairWoundAssets.minimumInset)*(float)Math.exp(-fall*fall));}
        private void rigidOffsets(){
            var groups=new HashMap<String,List<YukkuriModel.Part>>();
            for(var part:parts.values())if(!info.heated(part.name()))groups.computeIfAbsent(info.rigid.getOrDefault(part.name(),part.name()),ignored->new ArrayList<>()).add(part);
            for(var group:groups.values()){float x=0,y=0;int count=0;for(var part:group)for(int i=part.start();i<part.start()+part.count();i++){x+=source[i*8];y+=source[i*8+1];count++;}
                float offset=x/count*(width(y/count)-1);for(var part:group)rigidOffsets.put(part.name(),offset);}
        }
        /** Foot-band burn only; whole-body burn is a per-part vertex tint (tint). */
        private void thermal(int first,String part,List<Bary[]> triangles,int grade,boolean soleScope){
            if(!info.heated(part)&&!info.accessories.containsKey(part))return;
            for(var tri:triangles){
                var pa=point(first,tri[0]);var pb=point(first,tri[1]);var pc=point(first,tri[2]);
                var normal=new Vector3f(pb).sub(pa).cross(new Vector3f(pc).sub(pa));if(normal.lengthSquared()<1e-12)continue;
                normal.mul(info.scale).normalize();float[] weights={(float)Math.pow(Math.abs(normal.x),4),(float)Math.pow(Math.abs(normal.y),4),(float)Math.pow(Math.abs(normal.z),4)};
                float sum=weights[0]+weights[1]+weights[2];
                var layer=layer(HairWoundAssets.material("thermal-"+grade));
                for(int axis=0;axis<3;axis++)if(weights[axis]/sum>.002f){var corners=new Corner[3];
                    for(int j=0;j<3;j++){
                        var p=point(first,tri[j]);var canonical=info.canonical(p);float coverage;
                        if(!soleScope)coverage=info.accessories.containsKey(part)?(info.accessories.get(part).equals("char")?1:.55f):part.startsWith("face_")?.35f:1;
                        else {float t=Math.clamp((canonical.y-HairWoundAssets.soleLow)/(HairWoundAssets.soleHigh-HairWoundAssets.soleLow),0,1);
                            coverage=part.equals(info.body)?1-t*t*(3-2*t):0;}
                        // UVs remain unwrapped within a triangle; the selected texture repeats.
                        float u=(axis==0?canonical.z:canonical.x)/HairWoundAssets.textureScale;
                        float v=(axis==1?canonical.z:canonical.y)/HairWoundAssets.textureScale;
                        corners[j]=new Corner(first,tri[j],p,u,v,coverage*weights[axis]/sum);
                        bindHair(corners[j]);
                        p.set(deformRest(part,new Vector3f(p)));
                    }if(corners[0].alpha>0||corners[1].alpha>0||corners[2].alpha>0)layer.add(new Triangle(corners[0],corners[1],corners[2],255,255,255,0,bodySurfacePart(part),SkinInk.Shows.ALWAYS,0));
                }
            }
        }
        private List<Piece> polygon(WoundInk.Plane cut,int first,Bary[] tri){var out=new ArrayList<Piece>();for(var bary:tri){var p=point(first,bary);out.add(new Piece(cut.x(p),cut.y(p),bary));}return out;}
        private List<Bary[]> outside(Cut cut,float[][] outline,int first,Bary[] tri,List<Bary[]> removed){
            var polygon=polygon(cut,first,tri);var result=new ArrayList<Bary[]>();float[] zero={0,0};
            for(int i=0;i<outline.length;i++){
                var p=outline[i];var q=outline[(i+1)%outline.length];
                var sector=clip(clip(polygon,zero,p,true),q,zero,true);
                result.addAll(fan(clip(sector,p,q,false)));
                if(removed!=null)removed.addAll(fan(clip(sector,p,q,true)));
            }return result;
        }
        /** True when clipping removed nothing: the pieces cover exactly the projected area of the triangle. */
        private boolean untouched(Cut cut,int first,Bary[] tri,List<Bary[]> pieces){
            float whole=area(cut,first,tri);if(whole<1e-6f*cut.scale*cut.scale)return false;
            float sum=0;for(var piece:pieces)sum+=area(cut,first,piece);
            return Math.abs(sum-whole)<=1e-4f*whole;
        }
        private float area(Cut cut,int first,Bary[] tri){
            var p=point(first,tri[0]);var q=point(first,tri[1]);var r=point(first,tri[2]);
            float ax=cut.x(p),ay=cut.y(p);
            return Math.abs((cut.x(q)-ax)*(cut.y(r)-ay)-(cut.y(q)-ay)*(cut.x(r)-ax))*.5f;
        }
        private record CandKey(Cut cut,boolean hair,int loss,boolean accessory) {}
        /** Triangles that can answer a sample inside one cut's region, with their projected corners; built once per cut and kind. */
        private static final class Cands {
            float baseU,baseV;int count;
            int[] first=new int[16];float[] xy=new float[96];boolean[] tunnel=new boolean[16];
            void add(int triangle,float ax,float ay,float bx,float by,float cx,float cy,boolean tunnelPart){
                if(count==first.length){first=Arrays.copyOf(first,count*2);xy=Arrays.copyOf(xy,count*12);tunnel=Arrays.copyOf(tunnel,count*2);}
                first[count]=triangle;tunnel[count]=tunnelPart;int o=count*6;
                xy[o]=ax;xy[o+1]=ay;xy[o+2]=bx;xy[o+3]=by;xy[o+4]=cx;xy[o+5]=cy;count++;
            }
        }
        private final Map<CandKey,Cands> candidates=new HashMap<>();
        private Cands candidates(Cut cut,boolean hair,int loss,boolean accessory){
            return candidates.computeIfAbsent(new CandKey(cut,hair,loss,accessory),key->{
                var out=new Cands();float margin=.05f*cut.scale,slack=1e-3f*cut.scale;
                float mu=0,mv=0;
                for(var p:cut.skin){mu=Math.max(mu,Math.abs(p[0]));mv=Math.max(mv,Math.abs(p[1]));}
                for(var p:cut.hair){mu=Math.max(mu,Math.abs(p[0]));mv=Math.max(mv,Math.abs(p[1]));}
                out.baseU=Math.max(mu,1.5f*cut.radiusU+.25f*cut.scale);out.baseV=Math.max(mv,1.5f*cut.radiusV+.25f*cut.scale);
                float limitU=out.baseU+margin,limitV=out.baseV+margin;
                for(var part:parts.values()){
                    if(hair?!info.hair.contains(part.name()):!part.name().equals(info.body))continue;
                    if(!model.woundVisible(part,loss,accessory))continue;
                    boolean tunnel=cut.core!=null&&info.coreTunnel.contains(part.name());
                    for(int first=part.start();first<part.start()+part.count();first+=3){
                        var a=point(first,A);var b=point(first,B);var c=point(first,C);
                        float ax=cut.x(a),ay=cut.y(a),bx=cut.x(b),by=cut.y(b),cx=cut.x(c),cy=cut.y(c);
                        if(Math.min(ax,Math.min(bx,cx))>limitU||Math.max(ax,Math.max(bx,cx))<-limitU
                                ||Math.min(ay,Math.min(by,cy))>limitV||Math.max(ay,Math.max(by,cy))<-limitV)continue;
                        if(!tunnel){
                            var d=new Vector3f();
                            float fa=d.set(a).sub(cut.center).dot(cut.n),fb=d.set(b).sub(cut.center).dot(cut.n),fc=d.set(c).sub(cut.center).dot(cut.n);
                            if(Math.max(fa,Math.max(fb,fc))<=.15f*cut.scale-slack)continue;
                            float za=d.set(a).sub(cut.anchor).dot(cut.n),zb=d.set(b).sub(cut.anchor).dot(cut.n),zc=d.set(c).sub(cut.anchor).dot(cut.n);
                            float far=2.5f*cut.scale+slack;
                            if(Math.min(za,Math.min(zb,zc))>=far||Math.max(za,Math.max(zb,zc))<=-far)continue;
                        }
                        out.add(first,ax,ay,bx,by,cx,cy,tunnel);
                    }
                }
                return out;
            });
        }
        private Sample sample(Cut cut,float x,float y,boolean hair,int loss,boolean accessory){
            var cands=candidates(cut,hair,loss,accessory);
            if(Math.abs(x)>cands.baseU||Math.abs(y)>cands.baseV)return sampleAll(cut,x,y,hair,loss,accessory);
            Sample result=null;float depth=-Float.MAX_VALUE;
            for(int i=0;i<cands.count;i++){
                int o=i*6,first=cands.first[i];
                float ax=cands.xy[o],ay=cands.xy[o+1],bx=cands.xy[o+2],by=cands.xy[o+3],cx=cands.xy[o+4],cy=cands.xy[o+5];
                float det=(bx-ax)*(cy-ay)-(by-ay)*(cx-ax);if(Math.abs(det)<1e-9)continue;
                float u=((x-ax)*(cy-ay)-(y-ay)*(cx-ax))/det,v=((bx-ax)*(y-ay)-(by-ay)*(x-ax))/det;
                if(u<-.0001f||v<-.0001f||u+v>1.0001f)continue;
                var bary=new Bary(1-u-v,u,v);var point=point(first,bary);if(!cands.tunnel[i]&&!cut.near(point))continue;
                if(hair&&!cands.tunnel[i]&&cut.hairKept(point))continue;
                float z=new Vector3f(point).sub(cut.anchor).dot(cut.n);if(z>depth){result=new Sample(first,bary,point);depth=z;}
            }return result;
        }
        /** Full scan; only for a query outside the candidate region. */
        private Sample sampleAll(Cut cut,float x,float y,boolean hair,int loss,boolean accessory){
            Sample result=null;float depth=-Float.MAX_VALUE;
            for(var part:parts.values()){
                if(hair?!info.hair.contains(part.name()):!part.name().equals(info.body))continue;
                if(!model.woundVisible(part,loss,accessory))continue;
                for(int first=part.start();first<part.start()+part.count();first+=3){
                    var a=point(first,A);var b=point(first,B);var c=point(first,C);
                    float ax=cut.x(a),ay=cut.y(a),bx=cut.x(b),by=cut.y(b),cx=cut.x(c),cy=cut.y(c);
                    float det=(bx-ax)*(cy-ay)-(by-ay)*(cx-ax);if(Math.abs(det)<1e-9)continue;
                    float u=((x-ax)*(cy-ay)-(y-ay)*(cx-ax))/det,v=((bx-ax)*(y-ay)-(by-ay)*(x-ax))/det;
                    if(u<-.0001f||v<-.0001f||u+v>1.0001f)continue;
                    var bary=new Bary(1-u-v,u,v);var point=point(first,bary);if(!cut.near(point,part.name()))continue;
                    if(hair&&cut.hairKept(point,part.name()))continue;
                    float z=new Vector3f(point).sub(cut.anchor).dot(cut.n);if(z>depth){result=new Sample(first,bary,point);depth=z;}
                }
            }return result;
        }
        /** Whether the body triangle under this sample faces the cut direction well enough to hold the opening rim. */
        private boolean facing(Cut cut,Sample sample){
            var pa=point(sample.triangle,A);var pb=point(sample.triangle,B);var pc=point(sample.triangle,C);
            var face=new Vector3f(pb).sub(pa).cross(new Vector3f(pc).sub(pa));
            return face.lengthSquared()>=1e-12&&face.normalize().dot(cut.n)>=.3f;
        }
        private boolean rimFits(Cut cut,int j,float f){
            var hit=sample(cut,f*cut.skin[j][0],f*cut.skin[j][1],false,0,true);
            return hit!=null&&facing(cut,hit);
        }
        /** Shrinks each outline vertex radially to the largest factor whose rim still lands on a surface facing the cut. */
        private void fit(Cut cut){
            for(int j=0;j<cut.skin.length;j++){
                float f=1;
                if(!rimFits(cut,j,1)){
                    float low=0,high=1;
                    for(int step=0;step<7;step++){float mid=(low+high)/2;if(rimFits(cut,j,mid))low=mid;else high=mid;}
                    f=Math.max(low,.05f);
                }
                f*=.97f;
                cut.skin[j][0]*=f;cut.skin[j][1]*=f;
                if(j<cut.hair.length){cut.hair[j][0]*=f;cut.hair[j][1]*=f;}
            }
        }
        /** Skin depth under the opening, sampled once so hair cutting can tell the channel from hair beside or behind it. */
        private void depthField(Cut cut){
            cut.cell=.25f*cut.scale;cut.extentU=1.5f*cut.radiusU;cut.extentV=1.5f*cut.radiusV;
            cut.gridU=(int)Math.ceil(2*cut.extentU/cut.cell)+1;cut.gridV=(int)Math.ceil(2*cut.extentV/cut.cell)+1;
            var field=new float[cut.gridU*cut.gridV];
            for(int j=0;j<cut.gridV;j++)for(int i=0;i<cut.gridU;i++){
                var hit=sample(cut,i*cut.cell-cut.extentU,j*cut.cell-cut.extentV,false,0,true);
                field[j*cut.gridU+i]=hit==null?Float.NaN:new Vector3f(hit.point).sub(cut.anchor).dot(cut.n);
            }
            cut.skinZ=field;
        }
        private Corner derived(Sample sample,Vector3f point){return new Corner(sample.triangle,sample.bary,
                deformRest(triangleParts.get(sample.triangle),new Vector3f(point)),.5f,.5f,1);}
        private Corner hairDerived(Cut cut,Sample sample,Vector3f point){
            var corner=derived(sample,point);corner.skinBinding=sample(cut,cut.x(sample.point),cut.y(sample.point),false,0,true);
            if(corner.skinBinding!=null)corner.skinWeight=1;return corner;
        }
        private void colored(List<Triangle> layer,Corner a,Corner b,Corner c,float[] color){layer.add(new Triangle(a,b,c,color[0],color[1],color[2]));}
        /** Edges of the kept pieces that run along an outline segment of a hole cut: the real skin edge the wall must meet. */
        private void collectRims(int first,List<Bary[]> triangles,Vector3f pa,Vector3f pb,Vector3f pc,String part){
            for(var cut:cuts)if(cutsHole(cut)&&cut.bounds(pa,pb,pc,1.5f,part))
                for(var tri:triangles)for(int e=0;e<3;e++){
                    int j=outlineSegment(cut,first,tri[e],tri[(e+1)%3]);
                    if(j>=0)rimEdges.add(new RimEdge(cut,first,tri[e],tri[(e+1)%3],j));
                }
        }
        private int outlineSegment(Cut cut,int first,Bary p,Bary q){
            var pp=point(first,p);var qq=point(first,q);
            float px=cut.x(pp),py=cut.y(pp),qx=cut.x(qq),qy=cut.y(qq),tolerance=1e-4f*cut.scale;
            if(Math.hypot(qx-px,qy-py)<tolerance)return -1;
            var outline=cut.skin;
            for(int j=0;j<outline.length;j++){
                var s=outline[j];var t=outline[(j+1)%outline.length];
                float dx=t[0]-s[0],dy=t[1]-s[1],length=(float)Math.hypot(dx,dy);if(length<1e-9f)continue;
                if(Math.abs((dx*(py-s[1])-dy*(px-s[0]))/length)>tolerance||Math.abs((dx*(qy-s[1])-dy*(qx-s[0]))/length)>tolerance)continue;
                float tp=((px-s[0])*dx+(py-s[1])*dy)/(length*length),tq=((qx-s[0])*dx+(qy-s[1])*dy)/(length*length),slack=tolerance/length;
                if(tp<-slack||tp>1+slack||tq<-slack||tq>1+slack)continue;
                return j;
            }
            return -1;
        }
        /** Quad strips from the exact skin edge down through the authored rings to a single apex, for every rim edge. */
        private void walls(){
            if(rimEdges.isEmpty())return;
            var layer=layer(MCYukkuri.id("textures/props/body_cavity_white.png"));
            var apexes=new HashMap<Cut,Vector3f>();
            for(var edge:rimEdges){
                var cut=edge.cut;boolean core=cut.core!=null;
                float[][] levels=core?BodyCavity.profile().levels():HairWoundAssets.cavityControls;
                int rings=levels.length-1;
                var apexRest=apexes.computeIfAbsent(cut,c->apexPoint(c,c.core!=null?null:sample(c,0,0,false,0,true),levels[rings]));
                var apexLocal=core?new Vector3f(apexRest):deformRest(triangleParts.get(edge.first),apexRest);
                var ra=new Corner[rings+1];var rb=new Corner[rings+1];
                ra[0]=skinCorner(edge.first,edge.a);rb[0]=skinCorner(edge.first,edge.b);
                for(int k=0;k<rings;k++){float t=fraction(levels,k);ra[k+1]=ring(cut,edge.first,edge.a,t,apexLocal);rb[k+1]=ring(cut,edge.first,edge.b,t,apexLocal);}
                var apex=apex(cut,edge,apexLocal);
                float y=cut.skin[edge.j][1]/cut.cutV;
                for(int i=0;i<=rings;i++){
                    int r=Math.max(i-1,0);var level=levels[r];
                    float[] palette=core?HairWoundAssets.coreColoursFor(mesh.assetId,r):HairWoundAssets.cavityColoursFor(mesh.assetId,r);
                    float tone=HairWoundAssets.wallTone(r,edge.j,y,level[0]);
                    float[] color={palette[0]*tone,palette[1]*tone,palette[2]*tone};
                    if(i==rings)colored(layer,ra[i],rb[i],apex,color);
                    else{colored(layer,ra[i],rb[i],rb[i+1],color);colored(layer,ra[i],rb[i+1],ra[i+1],color);}
                }
            }
        }
        private Corner skinCorner(int first,Bary bary){
            return new Corner(first,bary,deformRest(triangleParts.get(first),point(first,bary)),.5f,.5f,1);
        }
        /** Ring on the straight segment from the exact skin rim point to the apex, so it can never leave the body. */
        private Corner ring(Cut cut,int first,Bary bary,float t,Vector3f apex){
            var rim=deformRest(triangleParts.get(first),point(first,bary));
            var corner=new Corner(first,bary,rim.lerp(apex,t),.5f,.5f,1);
            if(cut.core!=null)corner.deep=t;
            return corner;
        }
        /** Level depth fraction along the wall; the last authored ring stays short of the apex. */
        private static float fraction(float[][] levels,int k){
            return Math.min(.9f,.9f*levels[k][1]/Math.max(1e-6f,levels[levels.length-2][1]));
        }
        /** Undeformed point inside the body (below the anchor plane) that every wall of this cut converges on. */
        private Vector3f apexPoint(Cut cut,Sample centre,float[] level){
            if(cut.core!=null)return new Vector3f(cut.core.center);
            var fallback=new Vector3f(cut.anchor).fma(-cut.depth,cut.n);
            if(centre==null)return fallback;
            float centreDepth=new Vector3f(centre.point).sub(cut.anchor).dot(cut.n);
            return new Vector3f(cut.anchor).fma(Math.min(centreDepth-level[1]*cut.depth,0),cut.n);
        }
        private Corner apex(Cut cut,RimEdge edge,Vector3f point){
            var corner=new Corner(edge.first,edge.a,point,.5f,.5f,1);
            if(cut.core!=null)corner.deep=1;
            return corner;
        }
        private Sample planeSample(Cut cut,Sample[] ring,float[] xy,int index){
            for(int d=1;d<=ring.length/2;d++)for(int side=-1;side<=1;side+=2){
                var near=ring[Math.floorMod(index+side*d,ring.length)];
                if(near!=null)return new Sample(near.triangle,near.bary,new Vector3f(cut.anchor).fma(xy[0],cut.u).fma(xy[1],cut.v));
            }
            return null;
        }
        private void hairEdge(Cut cut,int loss,boolean accessory){
            var layer=layer(MCYukkuri.id("textures/props/body_cavity_white.png"));
            int count=cut.hair.length;Sample[] samples=new Sample[count],floor=new Sample[count];
            for(int i=0;i<count;i++){
                samples[i]=sample(cut,cut.hair[i][0],cut.hair[i][1],true,loss,accessory);
                floor[i]=sample(cut,cut.skin[i][0],cut.skin[i][1],false,0,true);
            }
            // A missing sample takes the cut-plane point of its outline vertex, bound to the nearest sampled neighbour.
            var hairPlane=Arrays.copyOf(samples,count);var skinPlane=Arrays.copyOf(floor,count);
            for(int i=0;i<count;i++){
                if(samples[i]==null)hairPlane[i]=planeSample(cut,samples,cut.hair[i],i);
                if(floor[i]==null)skinPlane[i]=planeSample(cut,floor,cut.skin[i],i);
            }
            samples=hairPlane;floor=skinPlane;
            for(int j=0;j<count;j++){
                int k=(j+1)%count;var pa=samples[j];var pb=samples[k];var sa=floor[j];var sb=floor[k];
                if(pa==null||pb==null||sa==null||sb==null)continue;
                // The wall runs from the hair opening down to the skin opening so no hair layer edge or shell interior shows.
                float ha=new Vector3f(pa.point).sub(sa.point).dot(cut.n),hb=new Vector3f(pb.point).sub(sb.point).dot(cut.n);
                if(ha<-.15f*cut.scale||hb<-.15f*cut.scale||ha>4f*cut.scale||hb>4f*cut.scale)continue;
                float amount=.18f+.08f*(float)Math.sin(j*1.7);
                var color=new Vector3f(info.hairEdge).lerp(info.hairHighlight,amount);float[] rgb={color.x,color.y,color.z};
                var a=hairDerived(cut,pa,new Vector3f(pa.point).fma(.012f*cut.scale,cut.n));
                var b=hairDerived(cut,pb,new Vector3f(pb.point).fma(.012f*cut.scale,cut.n));
                var c=derived(sb,new Vector3f(sb.point).fma(-.012f*cut.scale,cut.n));
                var d=derived(sa,new Vector3f(sa.point).fma(-.012f*cut.scale,cut.n));
                colored(layer,a,c,b,rgb);colored(layer,a,d,c,rgb);
                boolean strand=cut.wound.shape()==WoundShape.BITE?(j==(int)(count*.14f)||j==(int)(count*.28f)||j==(int)(count*.39f)
                        ||j==(int)(count*.61f)||j==(int)(count*.75f)||j==(int)(count*.89f)):j%(cut.dent()?6:4)==0;
                if(strand&&(cut.wound.shape()!=WoundShape.CUT||Math.abs(Math.sin(j*2*Math.PI/count))>.45)){
                    float length=cut.wound.shape()==WoundShape.BITE?.12f:cut.dent()?.24f:.25f;
                    var tip=new Vector3f(pa.point).fma(-cut.x(pa.point)*length,cut.u).fma(-cut.y(pa.point)*length,cut.v).fma((cut.dent()?-.32f:-.08f)*cut.scale,cut.n);
                    colored(layer,a,hairDerived(cut,pa,tip),b,rgb);
                }
            }
        }
        /** Whether an injury patch replaces this skin triangle (the remains overlay leaves it to the wound art). */
        boolean replaced(int first){return patches.containsKey(first);}
        boolean triangle(int first,PoseStack stack,VertexConsumer buffer,int light,int overlay){
            var triangles=patches.get(first);if(triangles==null)return false;
            for(int i=0;i<triangles.size();i++)emit(triangles.get(i),stack,buffer,light,overlay,false,false);return true;
        }
        void pregnancySurface(int first,BellySurface surface){
            var triangles=patches.get(first);if(triangles==null)return;
            var belly=model.woundBelly();
            for(var tri:triangles){
                if(belly==null){pose(tri.a,a);pose(tri.b,b);pose(tri.c,c);var flat=new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a)).normalize();surface.add(posedTriangle,new Vector3f[]{flat,flat,flat});continue;}
                var on=onBelly(tri,belly);
                for(int piece=0;piece<on.laid.on().length;piece++){piece(on,belly,piece);surface.add(posedTriangle,straight,smooth);}
            }
        }
        /** Where this triangle lies on her drawn skin; it is laid there once. */
        private OnBelly onBelly(Triangle tri,BellySkin belly){
            return onBelly.computeIfAbsent(tri,ignored->{
                int first=tri.a.triangle;
                Vector3f p=belly.on(first,1,0,0),out=belly.on(first,0,1,0).sub(p).cross(belly.on(first,0,0,1).sub(p)).normalize();
                var pressed=new float[3];var shares=new float[3][];
                for(int i=0;i<3;i++){
                    var corner=tri.corner(i);var at=corner.bary;shares[i]=new float[]{at.a(),at.b(),at.c()};
                    pressed[i]=new Vector3f(corner.rest).sub(belly.on(first,shares[i])).dot(out);
                }
                return new OnBelly(belly.lay(first,shares[0],shares[1],shares[2]),pressed);
            });
        }
        /** One piece of it, posed into a, b and c with its light in smooth. */
        private void piece(OnBelly on,BellySkin belly,int piece){
            belly.piece(on.laid,piece,posedTriangle,smooth,straight);
            for(int i=0;i<3;i++)posedTriangle[i].fma(share(on,piece,i,on.pressed[0],on.pressed[1],on.pressed[2]),smooth[i]);
        }
        private static float share(OnBelly on,int piece,int corner,float x,float y,float z){
            int at=(piece*3+corner)*3;var own=on.laid.own();return own[at]*x+own[at+1]*y+own[at+2]*z;
        }
        /** {@code stain}, {@code pool}: how much of the filling at the mouth and in it is out, 0..1; {@code goes}: what is at it comes off again. */
        void render(Matrix4f[] world,float pregnancy,float stain,boolean goes,float pool,PoseStack stack,MultiBufferSource buffers,int light,int overlay){
            this.world=world;pregnancyAmount=pregnancy;unroot=mesh.unroot(world,pregnancy);
            if(cavity!=null)cavity.render(world,null,pregnancy,model.bowing(),stack,model.evidenceBuffers("body",buffers),light,overlay);
            for(var entry:layers.entrySet()){
                var buffer=buffers.getBuffer(RenderType.entityTranslucent(entry.getKey()));
                // The face of a pregnant body rises further than its skin; the marks are drawn on the skin under it.
                for(var tri:entry.getValue())if(tri.out(stain,goes,pool)&&!model.woundPregnancyFace(triangleParts.get(tri.a.triangle)))emit(tri,stack,buffer,light,overlay,true,true);
            }
            if(!lids.isEmpty()){
                var buffer=buffers.getBuffer(RenderType.entityCutout(MCYukkuri.id("textures/props/body_cavity_white.png")));
                for(var tri:lids)emit(tri,stack,buffer,light,overlay,false,true);
            }
        }
        private void pose(Corner corner,Vector3f out){
            pose(corner,out,true);
        }
        private void pose(Corner corner,Vector3f out,boolean applySqueeze){
            if(corner.quad!=null){model.woundHatQuad(corner.quad,corner.quadU,corner.quadV,out);return;}
            var point=corner.rest;
            if(applySqueeze)model.woundSkin(corner.triangle,corner.bary.a(),corner.bary.b(),corner.bary.c(),point,out);
            else model.woundSkinUnwarped(corner.triangle,corner.bary.a(),corner.bary.b(),corner.bary.c(),point,out);
            if(corner.skinBinding!=null){var binding=corner.skinBinding;
                if(applySqueeze)model.woundSkin(binding.triangle,binding.bary.a(),binding.bary.b(),binding.bary.c(),point,skinPoint);
                else model.woundSkinUnwarped(binding.triangle,binding.bary.a(),binding.bary.b(),binding.bary.c(),point,skinPoint);
                out.lerp(skinPoint,corner.skinWeight);}
            else if(bodySurfacePart(triangleParts.get(corner.triangle))){
                // The drawn skin of a pregnant body is flat between its corners: the edge of a hole goes with it.
                var belly=model.woundBelly();
                if(belly!=null){
                    var at=corner.bary;var place=belly.on(corner.triangle,at.a(),at.b(),at.c());
                    if(corner.onBelly==null)corner.onBelly=belly.lay(place);
                    belly.piece(corner.onBelly,0,edgePlace,edgeLight);
                    model.woundSkin(corner.triangle,at.a(),at.b(),at.c(),place,skinPoint);
                    out.add(edgePlace[0].sub(skinPoint));
                }
            }
            if(corner.deep>0&&world!=null){
                world[tissue].transformPosition(point,tissuePoint);
                mesh.swell(tissuePoint,point,world,unroot,pregnancyAmount,0,model.bowing());
                out.lerp(tissuePoint,corner.deep);
            }
        }
        private static boolean bodySurfacePart(String name){return name.startsWith("soft_head_slice_")||name.endsWith("_body_surface");}
        /**
         * Shade skin-bound corners like the surrounding skin: each corner takes the barycentric blend of the smooth normals of its
         * source skin triangle (per vertex, so thin slivers never band). Returns false when any corner lacks one.
         */
        private boolean smoothNormals(Triangle tri){
            for(int i=0;i<3;i++){
                var corner=i==0?tri.a:i==1?tri.b:tri.c;
                if(corner.quad!=null)return false;
                var blend=smooth[i].zero();
                for(int k=0;k<3;k++){
                    if(!model.woundVertexNormal(corner.triangle+k,smoothVertex))return false;
                    blend.fma(k==0?corner.bary.a():k==1?corner.bary.b():corner.bary.c(),smoothVertex);
                }
                if(blend.lengthSquared()<1e-12)return false;
                blend.normalize();
            }
            return true;
        }
        private void emit(Triangle tri,PoseStack stack,VertexConsumer buffer,int light,int overlay,boolean offset,boolean layer){
            if(WoundLod.measuring())WoundLod.triangle(layer);
            String part=triangleParts.get(tri.a.triangle);
            buffer=model.evidenceBuffer(part,buffer);
            var belly=tri.skin?model.woundBelly():null;
            if(belly!=null){
                var on=onBelly(tri,belly);
                for(int i=0;i<on.laid.on().length;i++){
                    piece(on,belly,i);
                    normal.set(smooth[0]).add(smooth[1]).add(smooth[2]).normalize();
                    WoundInk.lift(a,b,c,normal,offset,tri.a.u,tri.inset);
                    for(int k=0;k<3;k++){
                        triangleUv[k*2]=share(on,i,k,tri.a.u,tri.b.u,tri.c.u);triangleUv[k*2+1]=share(on,i,k,tri.a.v,tri.b.v,tri.c.v);
                        alpha[k]=share(on,i,k,tri.a.alpha,tri.b.alpha,tri.c.alpha);
                    }
                    draw(tri,part,true,stack,buffer,light,overlay);
                }
                return;
            }
            var sqState=model.squeezeState();
            boolean sqCollapsed=model.squeezeCollapsed();
            var sqFrame=(sqState.active()||sqCollapsed)?model.squeezeFrame():null;
            if(sqFrame!=null&&tri.a.quad==null&&tri.b.quad==null&&tri.c.quad==null){
                pose(tri.a,a,false);pose(tri.b,b,false);pose(tri.c,c,false);
                float maxEdge=bodySurfacePart(part)||part.startsWith("face_")?SqueezeDeform.skinSubdivEdge(sqFrame):SqueezeDeform.otherSubdivEdge(sqFrame);
                float maxEdgeSq=maxEdge*maxEdge;
                if(a.distanceSquared(b)>maxEdgeSq||b.distanceSquared(c)>maxEdgeSq||c.distanceSquared(a)>maxEdgeSq){
                    var ua=new Vector3f(a);var ub=new Vector3f(b);var uc=new Vector3f(c);
                    var card=model.woundCardNormal(part);
                    boolean perVertex=card==null&&bodySurfacePart(part)&&smoothNormals(tri);
                    var baseN0=new Vector3f(smooth[0]);var baseN1=new Vector3f(smooth[1]);var baseN2=new Vector3f(smooth[2]);
                    float u0=tri.a.u,v0=tri.a.v,u1=tri.b.u,v1=tri.b.v,u2=tri.c.u,v2=tri.c.v;
                    float al0=tri.a.alpha,al1=tri.b.alpha,al2=tri.c.alpha;
                    float slotLift=card==null?Skin.faceLayerLift(part):0;
                    var parentDir=new Vector3f();
                    boolean hasSlotDir=false;
                    if(card==null&&slotLift>0){
                        var wp0=new Vector3f(ua);model.applyWarpAndCollapse(sqFrame,wp0);
                        var wp1=new Vector3f(ub);model.applyWarpAndCollapse(sqFrame,wp1);
                        var wp2=new Vector3f(uc);model.applyWarpAndCollapse(sqFrame,wp2);
                        parentDir.set(wp1).sub(wp0).cross(edge.set(wp2).sub(wp0));
                        if(parentDir.lengthSquared()>1e-12f){parentDir.normalize(slotLift);hasSlotDir=true;}
                    }
                    final boolean applySlot=hasSlotDir;
                    final var outBuf=buffer;
                    int triId=tri.a.triangle;
                    SqueezeDeform.subdivideByEdge(ua,ub,uc,maxEdge,SqueezeDeform.SUBDIV_MAX_DEPTH,
                            (a0,a1,a2,b0,b1,b2,c0,c1,c2)->{
                                a.set(ua.x*a0+ub.x*a1+uc.x*a2,ua.y*a0+ub.y*a1+uc.y*a2,ua.z*a0+ub.z*a1+uc.z*a2);
                                b.set(ua.x*b0+ub.x*b1+uc.x*b2,ua.y*b0+ub.y*b1+uc.y*b2,ua.z*b0+ub.z*b1+uc.z*b2);
                                c.set(ua.x*c0+ub.x*c1+uc.x*c2,ua.y*c0+ub.y*c1+uc.y*c2,ua.z*c0+ub.z*c1+uc.z*c2);
                                model.applyWarpAndCollapse(sqFrame,a);model.applyWarpAndCollapse(sqFrame,b);model.applyWarpAndCollapse(sqFrame,c);
                                model.woundFinishSkin(triId,a);model.woundFinishSkin(triId,b);model.woundFinishSkin(triId,c);
                                normal.set(b).sub(a).cross(edge.set(c).sub(a));if(normal.lengthSquared()<1e-12)return;normal.normalize();
                                WoundInk.lift(a,b,c,normal,offset,tri.a.u,tri.inset);
                                if(card!=null){float lift=Skin.faceCardLift(part);normal.set(card);a.fma(lift,card);b.fma(lift,card);c.fma(lift,card);}
                                else if(applySlot){a.add(parentDir);b.add(parentDir);c.add(parentDir);}
                                if(perVertex){
                                    smooth[0].set(baseN0).mul(a0).fma(a1,baseN1).fma(a2,baseN2);if(smooth[0].lengthSquared()>1e-12)smooth[0].normalize();else smooth[0].set(normal);
                                    smooth[1].set(baseN0).mul(b0).fma(b1,baseN1).fma(b2,baseN2);if(smooth[1].lengthSquared()>1e-12)smooth[1].normalize();else smooth[1].set(normal);
                                    smooth[2].set(baseN0).mul(c0).fma(c1,baseN1).fma(c2,baseN2);if(smooth[2].lengthSquared()>1e-12)smooth[2].normalize();else smooth[2].set(normal);
                                    normal.set(smooth[0]).add(smooth[1]).add(smooth[2]).normalize();
                                }
                                triangleUv[0]=u0*a0+u1*a1+u2*a2;triangleUv[1]=v0*a0+v1*a1+v2*a2;
                                triangleUv[2]=u0*b0+u1*b1+u2*b2;triangleUv[3]=v0*b0+v1*b1+v2*b2;
                                triangleUv[4]=u0*c0+u1*c1+u2*c2;triangleUv[5]=v0*c0+v1*c1+v2*c2;
                                alpha[0]=al0*a0+al1*a1+al2*a2;alpha[1]=al0*b0+al1*b1+al2*b2;alpha[2]=al0*c0+al1*c1+al2*c2;
                                draw(tri,part,perVertex,stack,outBuf,light,overlay);
                            });
                    return;
                }
                model.applyWarpAndCollapse(sqFrame,a);model.applyWarpAndCollapse(sqFrame,b);model.applyWarpAndCollapse(sqFrame,c);
                model.woundFinishSkin(tri.a.triangle,a);model.woundFinishSkin(tri.b.triangle,b);model.woundFinishSkin(tri.c.triangle,c);
            }else{
                pose(tri.a,a);pose(tri.b,b);pose(tri.c,c);
            }
            normal.set(b).sub(a).cross(edge.set(c).sub(a));if(normal.lengthSquared()<1e-12)return;normal.normalize();
            // Only actual projected overlays use a microscopic normal lift; solid
            // wound edges and wall vertices retain their authored recess/depth.
            WoundInk.lift(a,b,c,normal,offset,tri.a.u,tri.inset);
            var card=model.woundCardNormal(part);
            if(card!=null){float lift=Skin.faceCardLift(part);normal.set(card);a.fma(lift,card);b.fma(lift,card);c.fma(lift,card);}
            else{float slotLift=Skin.faceLayerLift(part);if(slotLift>0){a.fma(slotLift,normal);b.fma(slotLift,normal);c.fma(slotLift,normal);}}
            boolean perVertex=card==null&&bodySurfacePart(part)&&smoothNormals(tri);
            if(perVertex)normal.set(smooth[0]).add(smooth[1]).add(smooth[2]).normalize();
            triangleUv[0]=tri.a.u;triangleUv[1]=tri.a.v;triangleUv[2]=tri.b.u;triangleUv[3]=tri.b.v;triangleUv[4]=tri.c.u;triangleUv[5]=tri.c.v;
            alpha[0]=tri.a.alpha;alpha[1]=tri.b.alpha;alpha[2]=tri.c.alpha;
            draw(tri,part,perVertex,stack,buffer,light,overlay);
        }
        /** The triangle now posed in a, b and c, with its texture and opacity. */
        private void draw(Triangle tri,String part,boolean perVertex,PoseStack stack,VertexConsumer buffer,int light,int overlay){
            if(model.woundPatch(part,posedTriangle,perVertex?smooth:null,triangleUv,stack,buffer,light,overlay,
                    Math.round(tri.red),Math.round(tri.green),Math.round(tri.blue),alpha[0],alpha[1],alpha[2]))return;
            var transform=stack.last();
            if(!perVertex)transform.transformNormal(normal.x,normal.y,normal.z,transformedNormal);
            for(int i=0;i<4;i++){
                int at=Math.min(i,2);var point=posedTriangle[at];
                if(perVertex&&i<3){
                    var shade=smooth[i];
                    transform.transformNormal(shade.x,shade.y,shade.z,transformedNormal);
                }
                transform.pose().transformPosition(point.x/16,point.y/16,point.z/16,edge);
                buffer.addVertex(edge.x,edge.y,edge.z)
                        .setColor(Math.round(tri.red),Math.round(tri.green),Math.round(tri.blue),Math.round(Math.clamp(alpha[at],0,1)*255))
                        .setUv(triangleUv[at*2],triangleUv[at*2+1]).setOverlay(overlay).setLight(light)
                        .setNormal(transformedNormal.x,transformedNormal.y,transformedNormal.z);
            }
        }
    }
    private static float[][] scaled(float[][] source,float u,float v){float[][] out=new float[source.length][2];for(int i=0;i<out.length;i++){out[i][0]=source[i][0]*u;out[i][1]=source[i][1]*v;}return out;}
    private static float distance(float[][] polygon,float x,float y){float best=Float.MAX_VALUE;for(int i=0;i<polygon.length;i++){
        var a=polygon[i];var b=polygon[(i+1)%polygon.length];float dx=b[0]-a[0],dy=b[1]-a[1],length=dx*dx+dy*dy;
        float t=length<1e-12?0:Math.clamp(((x-a[0])*dx+(y-a[1])*dy)/length,0,1);
        best=Math.min(best,(float)Math.hypot(x-a[0]-t*dx,y-a[1]-t*dy));
    }return best;}
    private static List<Bary[]> subdivide(Vector3f a,Vector3f b,Vector3f c,int steps){
        var result=new ArrayList<Bary[]>();for(int x=0;x<steps;x++)for(int y=0;y<steps-x;y++){
            result.add(new Bary[]{bary(x,y,steps),bary(x+1,y,steps),bary(x,y+1,steps)});
            if(x+y<steps-1)result.add(new Bary[]{bary(x+1,y,steps),bary(x+1,y+1,steps),bary(x,y+1,steps)});
        }return result;
    }
    private static Bary bary(int x,int y,int steps){return new Bary(1-(float)x/steps-(float)y/steps,(float)x/steps,(float)y/steps);}
    private HairWoundRenderer(){}
}
