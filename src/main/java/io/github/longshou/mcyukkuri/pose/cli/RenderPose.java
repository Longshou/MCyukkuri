package io.github.longshou.mcyukkuri.pose.cli;

import com.google.gson.*;
import io.github.longshou.mcyukkuri.body.SqueezeMarks;
import io.github.longshou.mcyukkuri.body.SurfaceMark;
import io.github.longshou.mcyukkuri.body.WoundSurface;
import io.github.longshou.mcyukkuri.family.PregnancyAttachments;
import io.github.longshou.mcyukkuri.mind.ExcitedLeak;
import io.github.longshou.mcyukkuri.motor.geom.BodyShape;
import io.github.longshou.mcyukkuri.motor.geom.SideProfile;
import io.github.longshou.mcyukkuri.pose.*;
import java.util.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.zip.*;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Preview transport: core splice, clips, composition, care and skin; triangle normals for the software rasterizer. */
final class RenderPose implements Overlays.Contact {
    private static final Map<String,RenderPose> MODELS=new LinkedHashMap<>(4,.75f,true);
    private static final Map<String,byte[]> SOURCES=new HashMap<>();
    private static int serial;
    final JsonObject data;
    final Rig.Bone[] bones;
    final float[][] pose,defaults;
    final Matrix4f[] world;
    final Compose composer;
    final float[] rest,offsets;
    float[] source;
    final Skin.Binding[] bindings;
    final int[] features;
    final Matrix4f[] featureTransforms;
    private final Matrix4f featureInverse=new Matrix4f();
    final Map<String,Clips.Clip> clips=new HashMap<>();
    final int root;
    private int hat = -1;
    private float hatScale = 1;
    private Vector3f hatAnchor;
    final Vector3f scratch=new Vector3f();
    Vector3f anchor;
    float puff,retention;
    private float bowReach,bowAhead;
    private final TrunkBow.Ease bowEase=new TrunkBow.Ease();
    private Vector3f bowMouth;
    private TrunkBow bowing;
    private SkinLight skinLight;
    /** The request's pregnant body ("belly": amount and contraction), drawn as the game draws it. */
    private float belly,contraction;
    /** A birth under way in the request ("birth": the way, the frame of the labour clip or on from the birth, how far the mark is out, the child and its scale). */
    private JsonObject birth;private BirthCourse course;private SoftSkin.Press press;private SoftSkin soft;
    private boolean[] hatGroup;private Belly.Layer[] layers;
    private float hatShare;
    private final Matrix4f rootInverse=new Matrix4f();
    private final BellySurface bellySurface=new BellySurface();
    private BellySkin bellySkin;
    private final Belly shape;private final BellyHold hold;
    /** Rest body frame of the swaddle retention swelling (Skin.retentionFrame); the request's "retention" is its amount, 0..1. */
    final Skin.RetentionFrame body;
    private final BitSet overSkin=new BitSet();
    private final Skin.Deform retain;
    private final SqueezeDeform.Frame squeezeFrame;
    private SqueezeDeform.State squeezeState=SqueezeDeform.State.NONE;
    private List<SqueezeMarks.Mark> squeezeMarks=List.of();
    /** The squeeze and the full cheeks as one, for the body and the ink on it. */
    private ReviewMarks.Bend bend;
    /** Limbs that give way to the request's "wall" (faces around the body axis in blocks, after its yaw), built on first use. */
    private WallYield wallYield;
    private boolean wallYieldBuilt;
    /** The brim, what a neighbour's brim meets of this head (hair, ornament, hat), and how the hat gives way to the actors "beside". */
    private final BrimTip brim;
    private final float[][] crowns;
    private final int[] hatBones;
    private final BrimTip.Push push=new BrimTip.Push();
    private final List<RenderPose> besides=new ArrayList<>();
    private double pushed;
    private boolean posed,embracing;
    /** The head and the hat as last drawn, rest to posed model units. */
    private final Matrix4f headFrame=new Matrix4f(),hatFrame=new Matrix4f();
    private final int headBone,hatBone;
    private LeashRing leashRing;
    private final IceShell iceShell = new IceShell();
    private RaincoatShell raincoat;
    private RaincoatShell.Swing hem;
    private float hemClock;
    private final Matrix4f hemFrame = new Matrix4f();
    private ReviewMarks.Wet wet;
    private ReviewMarks.Scratch scratchMark;
    private JsonObject reviewActor;
    /** The game's hair simulation replayed behind each frame, or null when the form has none. */
    private final HairReplay hair;
    private final float[] blendFrom;
    private final ClipBlend clipBlend;
    /** The hard things this form wears or lives in, or null; placed for the frame being drawn, and whether the ones on the head are on it. */
    private final RigidParts rigid;
    private boolean rigidPosed,rigidWorn;
    RenderPose(JsonObject request) {
        data=request.getAsJsonObject("model");
        if(request.has("fit")&&!request.get("fit").isJsonNull())Splice.fit(data,request.getAsJsonObject("fit"),hash->true);
        if(request.has("revision")&&!request.get("revision").isJsonNull()&&!Splice.revision(data,request.getAsJsonObject("revision")))
            throw new IllegalArgumentException("Revision skeleton mismatch");
        bones=Rig.bones(data.getAsJsonArray("bones"));pose=Rig.values(bones.length);defaults=Rig.values(bones.length);
        featureTransforms=new Matrix4f[bones.length];
        world=Rig.matrices(bones.length);composer=new Compose(bones);
        int found=-1;for(int i=0;i<bones.length;i++)if(bones[i].name.equals("root"))found=i;
        if(found<0)throw new IllegalArgumentException("Missing root");root=found;
        rest=Rig.floats(data.getAsJsonArray("vertices"));source=rest;offsets=new float[rest.length/8*3];
        bindings=new Skin.Binding[rest.length/8];features=new int[bindings.length];Arrays.fill(features,-1);
        var weights=data.getAsJsonArray("weights");for(int i=0;i<bindings.length;i++){var w=Rig.floats(weights.get(i).getAsJsonArray());bindings[i]=new Skin.Binding((int)w[0],(int)w[1],w[2]);}
        for(var raw:data.getAsJsonArray("parts")){var p=raw.getAsJsonObject();if(p.has("feature_bone")){
            int b=p.get("feature_bone").getAsInt();Arrays.fill(features,start(p),start(p)+count(p),b);featureTransforms[b]=new Matrix4f();}}
        if(data.has("puff_surface"))offsets(data.getAsJsonObject("puff_surface"));
        if(data.has("puff_attachments"))for(var raw:data.getAsJsonArray("puff_attachments"))offsets(raw.getAsJsonObject());
        if(data.has("puff_offsets"))for(var raw:data.getAsJsonArray("puff_offsets")){
            var p=raw.getAsJsonObject();var part=data.getAsJsonArray("parts").get(p.get("part_index").getAsInt()).getAsJsonObject();
            System.arraycopy(Rig.floats(p.getAsJsonArray("offsets")),0,offsets,start(part)*3,count(part)*3);}
        data.getAsJsonObject("clips").entrySet().forEach(e->clips.put(e.getKey(),Clips.read(e.getValue().getAsJsonObject(),bones.length)));
        if(data.has("behavior_clips"))data.getAsJsonObject("behavior_clips").entrySet().forEach(e->clips.put(e.getKey(),Clips.read(e.getValue().getAsJsonObject(),bones.length)));
        clips.get("idle").sample(0,defaults);
        var ranges=new ArrayList<Integer>();
        for(var raw:data.getAsJsonArray("parts")){
            var p=raw.getAsJsonObject();String name=p.get("name").getAsString(),group=OfflineModel.group(name);
            if(group.equals("body")){ranges.add(start(p));ranges.add(count(p));}
            if(group.equals("hair")||group.equals("braid")||name.contains("back_lock"))overSkin.set(start(p),start(p)+count(p));
        }
        body=Skin.retentionFrame(rest,ranges.stream().mapToInt(Integer::intValue).toArray());
        float sMinX=Float.POSITIVE_INFINITY,sMaxX=Float.NEGATIVE_INFINITY,sMaxY=Float.NEGATIVE_INFINITY;
        for(int r=0;r<ranges.size();r+=2)for(int v=ranges.get(r);v<ranges.get(r)+ranges.get(r+1);v++){
            sMinX=Math.min(sMinX,rest[v*8]);sMaxX=Math.max(sMaxX,rest[v*8]);sMaxY=Math.max(sMaxY,rest[v*8+1]);
        }
        squeezeFrame=Float.isFinite(sMaxY)?new SqueezeDeform.Frame(Math.max(Math.abs(sMinX),Math.abs(sMaxX)),sMaxY*0.5f):SqueezeDeform.Frame.STANDARD;
        var partList=data.getAsJsonArray("parts");int partCount=partList.size();
        var partNames=new String[partCount];var partStarts=new int[partCount];var partCounts=new int[partCount];
        for(int i=0;i<partCount;i++){var p=partList.get(i).getAsJsonObject();partNames[i]=p.get("name").getAsString();partStarts[i]=start(p);partCounts[i]=count(p);}
        int head=-1,follow=-1;
        for(int i=0;i<bones.length;i++){if(bones[i].name.equals("features_squash"))head=i;if(bones[i].name.equals("hat_follow"))follow=i;}
        headBone=head;hatBone=follow;
        hatBones=java.util.stream.IntStream.range(0,bones.length).filter(bone->hatBone>=0&&Rig.descends(bones,bone,hatBone)).toArray();
        brim=BrimTip.of(rest,ranges((name,bone)->name.startsWith("brim_")));
        crowns=new float[][]{
            BrimTip.crown(rest,ranges((name,bone)->OfflineModel.group(name).equals("body")||WallYield.loose(name)&&!ornament(name)&&!WallYield.swings(bones,bone))),
            BrimTip.crown(rest,ranges((name,bone)->ornament(name)&&(hatBone<0||!Rig.descends(bones,bone,hatBone)))),
            BrimTip.crown(rest,ranges((name,bone)->ornament(name)&&hatBone>=0&&Rig.descends(bones,bone,hatBone)))};
        hair=HairReplay.of(data.get("id").getAsString(),bones,rest,bindings,partNames,partStarts,partCounts);
        rigid=RigidParts.of(data.get("id").getAsString(),partNames,partStarts,partCounts,bindings,rest,bones);
        shape=Belly.of(data.get("id").getAsString());hold=BellyHold.of(data.get("id").getAsString(),bones,defaults);
        blendFrom=new float[bones.length*9];
        clipBlend=new ClipBlend(bones,bindings,partList);
        retain=(index,point)->Skin.deformRetention(point,retention,body,overSkin.get(index));
    }
    private static boolean ornament(String name){return OfflineModel.group(name).equals("hat");}
    private int[] ranges(BiPredicate<String,Integer> chosen){
        var out=new ArrayList<Integer>();
        for(var raw:data.getAsJsonArray("parts")){var p=raw.getAsJsonObject();
            if((!p.has("anatomy")||p.get("anatomy").getAsString().isEmpty())&&chosen.test(p.get("name").getAsString(),bindings[start(p)].first())){out.add(start(p));out.add(count(p));}}
        return out.stream().mapToInt(Integer::intValue).toArray();
    }
    /**
     * In an embrace, push the hat off the actors "beside" this one that are in it too, each at its offset in model units and turned by its yaw against the shared
     * ground, as last drawn. "step" is the seconds since the frame before; without it the hat stands settled.
     */
    private void pushHat(JsonObject request) {
        embracing=BrimTip.embrace(request.get("action").getAsString());
        if(brim==null||!embracing)return;
        float scale=request.get("scale").getAsFloat();
        var hatOf=new Matrix4f().rotateY(yaw(request)).scale(scale).mul(world[hatBone]);
        var toHat=new Matrix4f(hatOf).invert();
        float share=brim.free(world[headBone],world[hatBone],hatOf.transformDirection(new Vector3f(0,1,0)).normalize().y);
        push.begin(share==1);
        if(share>0)for(int i=0;i<besides.size();i++){
            var peer=besides.get(i);if(!peer.posed||!peer.embracing)continue;
            var beside=request.getAsJsonArray("beside").get(i).getAsJsonObject();
            var at=Rig.floats(beside.getAsJsonArray("offset"));float size=beside.get("scale").getAsFloat();
            var from=new Matrix4f(toHat).translate(at[0],at[1],at[2]).rotateY(yaw(beside)).scale(size);
            var head=new Matrix4f(from).mul(peer.headFrame);
            boolean over=!peer.push.free()||BrimTip.over(scale,Integer.parseInt(request.get("id").getAsString()),size,Integer.parseInt(beside.get("id").getAsString()));
            brim.meet(new float[][]{peer.crowns[0],peer.crowns[1],over?peer.crowns[2]:null},new Matrix4f[]{head,head,from.mul(peer.hatFrame)},null,push);
        }
        pushed+=request.has("step")?request.get("step").getAsDouble()*20:100;
        push.follow(pushed);
        brim.apply(world,hatBone,hatBones,share,push);updateFeatures();
    }
    private static float yaw(JsonObject actor){return actor.has("yaw")?(float)Math.toRadians(actor.get("yaw").getAsFloat()):0;}
    private static int start(JsonObject p){return p.get("start").getAsInt();}
    private static int count(JsonObject p){return p.get("count").getAsInt();}
    private int bone(String name) {
        for (int i = 0; i < bones.length; i++) if (bones[i].name.equals(name)) return i;
        throw new IllegalArgumentException("Unknown attachment bone: " + name);
    }
    private Matrix4f mouthAttachment(String mouthBone, boolean closed) {
        var grip = new LipGrip(world[bone(mouthBone)]);
        for (var raw : data.getAsJsonArray("parts")) {
            var part = raw.getAsJsonObject();
            if (part.get("name").getAsString().equals("face_mouth"))
                for (int i = start(part); i < start(part) + count(part); i++) grip.include(skin(i));
        }
        return new Matrix4f().translationRotate(grip.point(), grip.rotation()).scale(closed ? grip.fit() : 1);
    }
    private Clips.Track itemTrack(JsonObject clip) {
        var item = clip.getAsJsonObject("props").getAsJsonObject("item");
        var keys = item.getAsJsonArray("keys");
        var samples = new float[keys.size()][];
        for (int i = 0; i < samples.length; i++) samples[i] = Rig.floats(keys.get(i).getAsJsonArray());
        return new Clips.Track(bone(item.get("bone").getAsString()), 0, samples);
    }
    private void offsets(JsonObject p){var v=Rig.floats(p.getAsJsonArray("offsets"));System.arraycopy(v,0,offsets,start(p)*3,v.length);}
    public void compose(){composer.world(pose,world,hat,hatScale,hatAnchor);updateFeatures();}
    private void updateFeatures(){Compose.features(bones,world,featureTransforms,featureInverse);}
    /** The skinned vertex on the pregnant body. */
    private Vector3f grown(int i){var p=skin(i);swell(i,p);return p;}
    private void swell(int i,Vector3f p){shape.swell(p,new Vector3f(rest[i*8],rest[i*8+1],rest[i*8+2]),world[root],rootInverse,hatGroup[i]?belly*hatShare:belly,contraction,layers[i],bowing);if(soft!=null)soft.posed(p);}
    private void readBelly(JsonObject request){
        var spec=request.has("belly")&&!request.get("belly").isJsonNull()?request.getAsJsonObject("belly"):null;
        belly=spec==null?0:spec.get("amount").getAsFloat();contraction=spec==null?0:spec.get("contraction").getAsFloat();
        birth=belly>0&&request.has("birth")&&!request.get("birth").isJsonNull()?request.getAsJsonObject("birth"):null;press=null;course=null;
        var way=birth==null?null:BirthWay.byId(birth.get("way").getAsString());
        if(way==BirthWay.SQUEEZED){
            float frame=birth.get("frame").getAsFloat();String action=request.get("action").getAsString();var child=unborn();
            course=BirthCourse.of(way,data.get("id").getAsString(),BirthWay.labour(action)?action:way.clip("labor"),birth.get("scale").getAsFloat()/request.get("scale").getAsFloat(),height(child),0,1);
            press=frame<100?course.press(frame):BirthCourse.press(way,frame);
        }
    }
    /** The start and count pairs of the chosen parts, for {@link BirthOpening}. */
    private int[] ranges(Predicate<JsonObject> chosen){
        var out=new ArrayList<Integer>();
        for(var raw:data.getAsJsonArray("parts")){var part=raw.getAsJsonObject();if(chosen.test(part)){out.add(start(part));out.add(count(part));}}
        return out.stream().mapToInt(Integer::intValue).toArray();
    }
    private static String organ(JsonObject part){return part.has("anatomy")?part.get("anatomy").getAsString():"";}
    /**
     * The pregnant body as the game draws it (YukkuriModel, PregnancyFaces): the skin in small triangles and the face laid on it come
     * apart from the model's own ("skin", on her face atlas), which draw nothing. In a birth they open round the child, which comes in its
     * own texture, as the mark of the opening does (LiveBirthRenderer).
     */
    private void pregnant(JsonObject out,float[] output,float scale,Matrix4f turn,boolean packed){
        var opening=birth==null?null:opening(scale);
        var hers=new ArrayList<Float>();
        var uv=new float[6];
        bellySkin.draw(first->false,(points,normals,at)->{
            if(opening!=null&&normals[0].z<0&&opening.cut(points,normals,at,1,1,1,piece->fan(piece,scale,turn,hers)))return;
            for(int j=0;j<3;j++)vertex(points[j],at[j*2],at[j*2+1],new Vector3f(normals[j]),scale,turn,hers);
        });
        var marks=new ArrayList<Float>();
        bellySkin.paint(first->false,(points,normals,at)->{
            if(opening!=null&&opening.cutPaint(points,normals,at,1,piece->fan(piece,scale,turn,marks)))return;
            for(int j=0;j<3;j++)vertex(points[j],at[j*2],at[j*2+1],new Vector3f(normals[j]),scale,turn,marks);
        });
        out.add("belly_paint",vertexData(floatsOf(marks),packed));
        for(var raw:data.getAsJsonArray("parts")){
            var part=raw.getAsJsonObject();String kind=part.get("name").getAsString();
            boolean face=kind.startsWith("face_");if(!face&&!OfflineModel.group(kind).equals("body"))continue;
            for(int i=start(part);i<start(part)+count(part);i+=3){
                Arrays.fill(output,i*8,i*8+24,0);
                if(face&&source[i*8+7]<-.15f){
                    int first=i*8;
                    bellySurface.lay(new Vector3f[]{grown(i),grown(i+1),grown(i+2)},Skin.faceLayerLift(kind),(pane,light,shares)->{
                        Arrays.fill(uv,0);
                        for(int j=0;j<3;j++)for(int k=0;k<3;k++){uv[j*2]+=shares[j*3+k]*source[first+k*8+3];uv[j*2+1]+=shares[j*3+k]*source[first+k*8+4];}
                        if(opening!=null&&opening.cut(pane,light,uv,1,1,1,cut->fan(cut,scale,turn,hers)))return;
                        for(int j=0;j<3;j++)vertex(pane[j],uv[j*2],uv[j*2+1],new Vector3f(light[j]),scale,turn,hers);
                    });
                }
            }
        }
        if(opening!=null){
            var ring=new ArrayList<Float>();opening.mark(piece->fan(piece,scale,turn,ring));out.add("birth_mark",vertexData(floatsOf(ring),packed));
            var its=new ArrayList<Float>();opening.child((points,normals,at)->{for(int j=0;j<3;j++)vertex(points[j],at[j*2],at[j*2+1],new Vector3f(normals[j]),scale,turn,its);});out.add("birth_child",vertexData(floatsOf(its),packed));
        }
        out.add("skin",vertexData(floatsOf(hers),packed));
    }
    private RenderPose unborn(){try{return registered(birth.get("child").getAsString());}catch(IOException e){throw new UncheckedIOException(e);}}
    private static float height(RenderPose child){return (float)BodyShape.of(child.data.get("id").getAsString()).height();}
    private final Map<String,BirthOpening.Unborn> unbornMeshes=new HashMap<>();
    /** The unborn child of this model as it is drawn on its way out. */
    private BirthOpening.Unborn unbornMesh(BirthWay way){
        return unbornMeshes.computeIfAbsent(way.id,key->BirthOpening.unborn(way,rest,ranges(part->organ(part).isEmpty()&&OfflineModel.group(part.get("name").getAsString()).equals("body")&&!part.get("name").getAsString().contains("puff")),
                ranges(part->organ(part).isEmpty()&&!OfflineModel.group(part.get("name").getAsString()).equals("body")&&!part.get("name").getAsString().contains("puff")),height(this)));
    }
    private BirthOpening opening(float scale){
        var way=BirthWay.byId(birth.get("way").getAsString());var peer=unborn();float ratio=birth.get("scale").getAsFloat()/scale,frame=birth.get("frame").getAsFloat(),half=(float)BodyShape.of(data.get("id").getAsString()).halfWidth();
        var mesh=peer.unbornMesh(way);float height=height(peer),top=height*BirthOpening.CROWN,floor=.24f/scale;for(int i=1;i<mesh.vertices().length;i+=8)top=Math.max(top,mesh.vertices()[i]);
        var child=frame<BirthWay.BORN?new BirthOpening.Child(mesh,height,ratio,Math.max(floor,shape.edge(belly,0)-top*ratio),-(half+shape.reach(belly)+2.4f/scale),floor,course):null;
        return new BirthOpening(way,shape,bellySurface,world[root],belly,contraction,frame,press,child,birth.get("shown").getAsFloat());
    }
    private static void vertex(Vector3f point,float u,float v,Vector3f normal,float scale,Matrix4f turn,List<Float> out){
        var p=new Vector3f(point).mul(scale);if(turn!=null){turn.transformPosition(p);turn.transformDirection(normal);}
        for(float f:new float[]{p.x,p.y,p.z,u,v,normal.x,normal.y,normal.z})out.add(f);
    }
    private static void fan(List<BirthOpening.Vertex> piece,float scale,Matrix4f turn,List<Float> out){
        for(int i=1;i+1<piece.size();i++){
            BirthOpening.Vertex[] corners={piece.getFirst(),piece.get(i),piece.get(i+1)};
            var normal=new Vector3f(corners[1].point()).sub(corners[0].point()).cross(new Vector3f(corners[2].point()).sub(corners[0].point()));
            if(normal.lengthSquared()<1e-12f)continue;normal.normalize();
            for(var v:corners)vertex(v.point(),v.u(),v.v(),new Vector3f(v.light()==null?normal:v.light()),scale,turn,out);
        }
    }
    /** This frame's root and skin front for {@link #grown}. */
    private void rideBelly(){
        if(belly<=0)return;
        if(layers==null){
            layers=new Belly.Layer[bindings.length];hatGroup=new boolean[bindings.length];
            for(var raw:data.getAsJsonArray("parts")){
                var p=raw.getAsJsonObject();String name=p.get("name").getAsString();
                boolean skin=OfflineModel.group(name).equals("body")||p.has("anatomy")&&!p.get("anatomy").getAsString().isEmpty();
                Arrays.fill(layers,start(p),start(p)+count(p),skin?Belly.Layer.SKIN:Belly.rearMark(name)?Belly.Layer.MARK:name.startsWith("face_")?Belly.Layer.FACE:Belly.Layer.WORN);
                Arrays.fill(hatGroup,start(p),start(p)+count(p),hatBone>=0&&Rig.descends(bones,bindings[start(p)].first(),hatBone));
            }
        }
        rootInverse.set(world[root]).invert();soft=press==null?null:new SoftSkin(shape,press).on(world[root]);
        hatShare=PregnancyAttachments.hatShare(hatBone>=0?pose[hatBone]:null);
        if(bellySkin==null)bellySkin=new BellySkin(rest,ranges(part->OfflineModel.group(part.get("name").getAsString()).equals("body")),shape);
        bellySkin.pose(belly,(i,p)->p.set(skin(i)),(point,at,first)->shape.swell(point,at,world[root],rootInverse,belly,contraction,Belly.Layer.SKIN,bowing),
                (point,at,first)->shape.swell(rootInverse.transformPosition(point),at,belly,contraction,Belly.Layer.SKIN),(i,p)->p.set(skinLight.normal(i)));
        bellySkin.press(soft);bellySurface.begin(world[root]);
        bellySkin.lie(first->false,bellySurface);
    }
    private Vector3f skin(int i){return skin(i,world);}
    private Vector3f skin(int i,Matrix4f[] bones){var p=new Vector3f();Skin.base(i,p,scratch,source,bindings,bones,retention>0?retain:null,puff,offsets,features,featureTransforms);return p;}
    private Vector3f deformed(int i){
        if(held(i)){var p=new Vector3f();rigid.placed(i,p);return p;}
        var p=belly>0?grown(i):skin(i);bend.apply(p);
        if(rigidPosed&&rigidWorn)rigid.keep(belongs(i),WallYield.strand(bones,bindings[i].first()),p);
        return p;
    }
    private boolean held(int i){return rigidPosed&&rigid.holds(i);}
    /** Where a soft vertex belongs before any squeeze: a swinging strand where its bones put it, everything else at rest. */
    private Vector3f belongs(int i){return WallYield.strand(bones,bindings[i].first())?skin(i):new Vector3f(rest[i*8],rest[i*8+1],rest[i*8+2]);}
    private void carry(int vertex,Vector3f point){
        Skin.blend(point,scratch,bindings[vertex],world);
        if(features[vertex]>=0)featureTransforms[features[vertex]].transformPosition(point);
        if(belly>0)shape.swell(point,new Vector3f(rest[vertex*8],rest[vertex*8+1],rest[vertex*8+2]),world[root],rootInverse,hatGroup[vertex]?belly*hatShare:belly,contraction,layers[vertex],bowing);
        bend.apply(point);
    }
    /** The three corners of the drawn triangle that starts at vertex {@code first}, before or after the squeeze. */
    Vector3f[] corners(int first,boolean squeezed){return squeezed?new Vector3f[]{deformed(first),deformed(first+1),deformed(first+2)}
            :new Vector3f[]{skin(first),skin(first+1),skin(first+2)};}
    public float minimumY(){float min=Float.POSITIVE_INFINITY;for(var raw:data.getAsJsonArray("parts")){
        var p=raw.getAsJsonObject();if(OfflineModel.group(p.get("name").getAsString()).equals("body"))for(int i=start(p);i<start(p)+count(p);i++)min=Math.min(min,skin(i).y);
    }return min;}
    public Vector3f mouth(){return world[root].transformPosition(new Vector3f(anchor));}
    /** This body's skin and all of it a face can meet, built when the first one comes near it. */
    private SkinGap.Body gapBody;
    private SkinGap.Body gapBody(){
        if(gapBody==null)gapBody=SkinGap.body(rest,ranges(part->part.get("name").getAsString().contains("body_surface")),
                ranges(part->organ(part).isEmpty()&&!part.get("name").getAsString().startsWith("face_")&&!part.get("name").getAsString().startsWith("puff_")));
        return gapBody;
    }
    /** Brings this body to the registered one it does something to: its clip, clock ({@code later} seconds on) and scale, its offset (model units) and yaw as this one sees it. */
    private void approach(JsonObject spec,Clips.Clip clip,float seconds,float later,float part,float scale){
        RenderPose peer;try{peer=registered(spec.get("id").getAsString());}catch(IOException e){throw new UncheckedIOException(e);}
        var at=Rig.floats(spec.getAsJsonArray("offset"));float ratio=spec.get("scale").getAsFloat()/scale;
        var to=new Vector3f(at[0],at[1],at[2]).div(scale);
        var theirs=new Matrix4f().translate(to).rotateY((float)Math.toRadians(spec.get("yaw").getAsFloat())).scale(ratio)
                .mul(SkinGap.root(peer.clips,peer.clips.get(spec.get("action").getAsString()),spec.get("time").getAsFloat()+later,
                        SkinGap.part(ratio),peer.bones,peer.root,peer.defaults[peer.root]));
        SkinGap.approach(pose[root],clips,clip,seconds,part,gapBody(),world[root],peer.gapBody(),theirs,to);
        compose();
    }
    record Drawn(JsonObject data,float[] vertices,boolean packed) {
        JsonObject encode() {
            data.add("vertices",vertexData(vertices,packed));
            return data;
        }
    }
    /** The bones of the requested body {@code seconds} into its clip, its locks as authored; the hair feels the frames before the drawn one ({@link HairReplay.Body}). */
    private Matrix4f[] pose(JsonObject request,ReviewPair.Anatomy anatomy,float seconds){
        String action=request.get("action").getAsString();var clip=clips.get(action);
        float t=clip.loop?(seconds%clip.duration+clip.duration)%clip.duration:seconds;
        for(int i=0;i<pose.length;i++)System.arraycopy(defaults[i],0,pose[i],0,9);
        float share=request.has("size")?SkinGap.part(request.get("size").getAsFloat()):1;
        SkinGap.sample(clips,clip,t,share,defaults,pose);
        if(request.has("blend")&&!request.get("blend").isJsonNull()){
            var b=request.getAsJsonObject("blend");
            for(int i=0;i<pose.length;i++)System.arraycopy(defaults[i],0,pose[i],0,9);
            clips.get(b.get("action").getAsString()).sample(b.get("time").getAsFloat(),pose);
            for(int i=0;i<pose.length;i++)System.arraycopy(pose[i],0,blendFrom,i*9,9);
            for(int i=0;i<pose.length;i++)System.arraycopy(defaults[i],0,pose[i],0,9);
            SkinGap.sample(clips,clip,t,share,defaults,pose);
            clipBlend.applyAll(pose,blendFrom,Clips.smooth(b.get("weight").getAsFloat()));
        }
        if(request.has("intensity")&&!request.get("intensity").isJsonNull()){
            float q=request.get("intensity").getAsFloat();for(int b=0;b<pose.length;b++)for(int c=0;c<9;c++)if(c!=3&&c!=5)pose[b][c]=defaults[b][c]+(pose[b][c]-defaults[b][c])*q;
            float tilt=Math.abs(pose[root][3])+Math.abs(pose[root][5]);if(tilt>12){pose[root][3]*=12/tilt;pose[root][5]*=12/tilt;}
        }
        if(request.has("adjustment")&&!request.get("adjustment").isJsonNull()){
            var a=request.getAsJsonObject("adjustment");if(a.has("translation")){var v=Rig.floats(a.getAsJsonArray("translation"));for(int i=0;i<3;i++)pose[root][i]+=v[i];}
            if(a.has("pitch"))pose[root][3]+=a.get("pitch").getAsFloat();
        }
        if(anatomy!=null)Overlays.extendAnatomy(bones,pose,clips.get("anatomy_"+anatomy.part()+"_extend"),anatomy.amount());
        if(request.has("held")&&request.getAsJsonObject("held").has("closed"))pose[bone(request.getAsJsonObject("held").get("mouthBone").getAsString())][7]*=LipGrip.HELD_HEIGHT;
        if(hold!=null)hold.pose(pose,belly,0);
        compose();
        if(request.has("approach")&&!request.get("approach").isJsonNull())
            approach(request.getAsJsonObject("approach"),clip,t,seconds-request.get("time").getAsFloat(),share,request.get("scale").getAsFloat());
        return world;
    }
    Drawn draw(JsonObject request, ReviewPair.Anatomy anatomy){
        String action=request.get("action").getAsString();float t=request.get("time").getAsFloat();
        // World motion: the clock is seconds since the video started; the hair feels the motion, the drawing keeps the turn.
        var motion=request.has("motion")?new PreviewMotion(request.get("motion").getAsString()):null;
        Float clock=request.has("clock")?request.get("clock").getAsFloat():null;
        var clip=data.getAsJsonObject("clips").getAsJsonObject(action);
        if(data.has("behavior_clips")&&data.getAsJsonObject("behavior_clips").has(action))clip=data.getAsJsonObject("behavior_clips").getAsJsonObject(action);
        boolean braidWorks=clip.has("braid_use")&&clip.get("braid_use").getAsBoolean();
        puff=clip.has("puff_envelope")?Clips.puffEnvelope(Rig.floats(clip.getAsJsonArray("puff_envelope")),clips.get(action).time(t)):0;
        if(request.has("scratch"))puff=0;
        retention=request.has("retention")?request.get("retention").getAsFloat():0;
        squeezeState=SqueezeDeform.State.NONE;squeezeMarks=List.of();
        if(request.has("squeeze")&&!request.get("squeeze").isJsonNull()){
            var sq=request.getAsJsonObject("squeeze");
            var mode=sq.has("mode")?SqueezeDeform.Mode.valueOf(sq.get("mode").getAsString()):SqueezeDeform.Mode.GRIP;
            float pressure=sq.has("pressure")?sq.get("pressure").getAsFloat():0f;
            float kg=sq.has("keptGrip")?sq.get("keptGrip").getAsFloat():0f;
            float kc=sq.has("keptClamp")?sq.get("keptClamp").getAsFloat():0f;
            squeezeState=new SqueezeDeform.State(mode,pressure,kg,kc,sq.has("heave")?sq.get("heave").getAsFloat():0f);
            if(sq.has("wring")){var by=Rig.floats(sq.getAsJsonArray("wring"));squeezeState=squeezeState.wrung(new SqueezeDeform.Wring(by[0],by[1],by[2]));}
        }
        bend=new ReviewMarks.Bend(squeezeState,squeezeFrame,request.has("cheekFill")?request.get("cheekFill").getAsFloat():0);
        if(request.has("squeezeMarks")&&request.get("squeezeMarks").isJsonArray()){
            var parsed=new ArrayList<SqueezeMarks.Mark>();
            for(var raw:request.getAsJsonArray("squeezeMarks")){
                var m=raw.getAsJsonObject();
                float prog=m.has("progress")?m.get("progress").getAsFloat():1f;
                parsed.add(new SqueezeMarks.Mark(null,m.get("triangle").getAsInt(),m.get("u").getAsFloat(),m.get("v").getAsFloat(),
                        m.get("intensity").getAsFloat(),Math.round(prog*1000f),1000,0f));
            }
            if(!parsed.isEmpty()){
                squeezeMarks=parsed;
            }
        }
        source=rest.clone();String expression=request.get("expression").getAsString();
        var patches=data.getAsJsonObject("expression_patches");
        if(patches!=null&&!patches.has(expression)&&data.has("patch_source")&&data.getAsJsonObject("patch_source").has(expression))expression=data.getAsJsonObject("patch_source").get(expression).getAsString();
        if(patches!=null&&patches.has(expression))for(var raw:patches.getAsJsonArray(expression)){
            var patch=raw.getAsJsonObject();var part=data.getAsJsonArray("parts").get(patch.get("index").getAsInt()).getAsJsonObject();
            var values=Rig.floats(patch.getAsJsonArray("vertices"));System.arraycopy(values,0,source,start(part)*8,values.length);
        }
        var worn = request.getAsJsonObject("hat");
        if (worn != null) {
            hat = bone("hat_follow");
            hatScale = worn.get("scale").getAsFloat();
            hatAnchor = new Vector3f(Rig.floats(worn.getAsJsonArray("anchor")));
        } else {
            hatScale = 1;
        }
        readBelly(request);
        if(hair!=null){hair.body(request.get("scale").getAsFloat(),shape,belly,contraction);hair.advance(clips.get(action),t,clock,motion,seconds->pose(request,anatomy,seconds));}
        pose(request,anatomy,t);
        if(hatScale!=1)Overlays.basinHat(action,pose[root][3],world[bones[hat].parent],world[hat],hatScale,hatAnchor);
        if(hair!=null){hair.apply(world,motion,clock==null?0:clock);updateFeatures();}
        var rear=anatomy!=null&&anatomy.rear()!=null?anatomy.rear().transform(world[root]):null;
        TrunkBow trunkLight=null;bowing=null;
        if(request.has("bow")){
            // The bow of a tall body, or over a belly: to the height "y" or by a round body's "nod" (degrees); there at once, or as the game eases it to the tick "now".
            var bow=request.getAsJsonObject("bow");var mouth=new Vector3f(Rig.floats(bow.getAsJsonArray("anchor")));
            var trunk=trunkLight=bowing=belly>0?TrunkBow.of(shape,belly,mouth):TrunkBow.of(BodyShape.of(data.get("id").getAsString()),mouth.y);
            if(belly>0)shape.swell(mouth,belly,0,Belly.Layer.FACE);
            if(trunk!=null){
                var toward=TrunkBow.Toward.valueOf(bow.get("toward").getAsString());
                bowReach=bow.has("nod")?trunk.nod(mouth,bow.get("nod").getAsFloat()):Overlays.bowReach(this,trunk,pose,world,root,mouth,bow.get("y").getAsFloat(),toward);
                if(bow.has("under"))bowAhead=trunk.ahead(bowReach,bow.get("under").getAsFloat());
                var held=TrunkBow.Held.at(toward,bowReach);
                if(bow.has("now"))held=bowEase.next(held,bow.get("now").getAsDouble());
                Overlays.bow(this,trunk,bones,pose,world,root,held);updateFeatures();
                bowMouth=trunk.face(world[root],mouth.y).transformPosition(new Vector3f(mouth));
            }
        }
        if(worn==null)pushHat(request);
        // A body that can bow is lit by the game's rule: by the plain facets its bend would show stripes the game does not draw.
        if(trunkLight!=null||belly>0){
            if(skinLight==null){
                var skins=new ArrayList<int[]>();
                for(var raw:data.getAsJsonArray("parts")){var p=raw.getAsJsonObject();if(SkinLight.lights(p.get("name").getAsString(),true))skins.add(new int[]{start(p),count(p)});}
                skinLight=new SkinLight(rest,skins,true);
            }
            var straight=trunkLight==null?null:trunkLight.upright();
            skinLight.update((i,point)->point.set(skin(i,straight==null?world:straight)),straight==null?null:trunkLight);
        }
        rideBelly();
        rigidPosed=false;
        posed=true;headFrame.set(world[headBone]);hatFrame.set(world[hatBone<0?headBone:hatBone]);
        float scale=request.get("scale").getAsFloat();float[] output=new float[rest.length];
        // A wall beside the body: the entity's yaw turns the output, and with "yield" the loose parts give way as in the game.
        var wall=request.has("wall")&&!request.get("wall").isJsonNull()?request.getAsJsonObject("wall"):null;
        var faces=new ArrayList<WallYield.Face>();Matrix4f turn=null;boolean yield=false;
        if(wall!=null){
            turn=new Matrix4f().rotateY((float)Math.toRadians(wall.get("yaw").getAsFloat()));yield=wall.get("yield").getAsBoolean();
            for(var raw:wall.getAsJsonArray("faces")){var f=Rig.floats(raw.getAsJsonArray());faces.add(new WallYield.Face(f[0],f[1],f[2],f[3],f[4]));}
        }
        if(turn==null&&motion!=null)turn=motion.drawn(clock==null?t:clock);
        if(wall!=null){
            if(!wallYieldBuilt){wallYieldBuilt=true;var parts=data.getAsJsonArray("parts");int n=parts.size();
                var names=new String[n];var starts=new int[n];var counts=new int[n];
                for(int i=0;i<n;i++){var p=parts.get(i).getAsJsonObject();names[i]=p.get("name").getAsString();starts[i]=start(p);counts[i]=count(p);}
                wallYield=WallYield.of(data.get("id").getAsString(),bones,bindings,rest,names,starts,counts);}
            var wallFrame=turn==null?new Matrix4f():new Matrix4f(turn);
            if(wallYield!=null){if(yield)wallYield.solve((i,target)->target.set(skin(i)),world,wallFrame.scale(scale/16),faces,kind->kind.equals("lock")&&braidWorks);else wallYield.clear();}
        }
        boolean wantPaper=request.has("paperCover")&&request.get("paperCover").isJsonArray();
        List<String> accPrefixes=new ArrayList<>();
        if(wantPaper)for(var raw:request.getAsJsonArray("paperCover"))accPrefixes.add(raw.getAsString());
        var replaced = new ArrayList<String>();
        if (worn != null) for (var item : worn.getAsJsonArray("accessories")) replaced.add(item.getAsString());
        List<Float> pBody=wantPaper?new ArrayList<>():null,pMesh=wantPaper?new ArrayList<>():null,pHat=wantPaper?new ArrayList<>():null;
        Matrix4f localToWall=turn!=null?new Matrix4f(turn).scale(1/16f):new Matrix4f().scale(1/16f);
        Matrix4f wallToLocal=new Matrix4f(localToWall).invert();
        boolean coated=request.has("raincoat")&&!request.get("raincoat").isJsonNull()&&raincoat(request.getAsJsonObject("raincoat"));
        boolean packed = request.has("vertexFormat") && request.get("vertexFormat").getAsString().equals("float32le");
        if(rigid!=null){rigidWorn=worn==null;rigid.pose(this::carry,null);rigidPosed=true;}
        JsonObject squeezeParts=bend.active()?new JsonObject():null;
        for(int pi=0;pi<data.getAsJsonArray("parts").size();pi++){
            var part=data.getAsJsonArray("parts").get(pi).getAsJsonObject();
            String organ=part.has("anatomy")?part.get("anatomy").getAsString():"";
            boolean layered=anatomy!=null&&organ.equals(anatomy.part())&&anatomy.amount()>.001f;
            if(!organ.isEmpty()&&!layered&&!action.startsWith("anatomy_"+organ+"_"))continue;
            boolean smooth=false;
            if(puff>0){if(data.has("puff_surface")&&data.getAsJsonObject("puff_surface").get("part_index").getAsInt()==pi){part=data.getAsJsonObject("puff_surface");smooth=true;}
                if(data.has("puff_attachments"))for(var raw:data.getAsJsonArray("puff_attachments"))if(raw.getAsJsonObject().get("part_index").getAsInt()==pi)part=raw.getAsJsonObject();}
            int start=start(part),end=start+count(part);
            String origName=data.getAsJsonArray("parts").get(pi).getAsJsonObject().get("name").getAsString();
            boolean loose=yield&&WallYield.loose(origName);
            boolean isBody=OfflineModel.group(origName).equals("body")||Belly.rearMark(origName);
            boolean isAcc=wantPaper&&accPrefixes.stream().anyMatch(origName::startsWith);
            boolean skipTent=origName.startsWith("face_")||origName.contains("puff");
            if (worn != null && replaced.stream().anyMatch(origName::startsWith)) continue;
            // The wall itself hides what the game cuts off a rigid hat (client/WallCut).
            boolean pressed=loose&&!OfflineModel.group(origName).equals("hat")&&!held(start);
            for(int i=start;i<end;i++){var p=deformed(i);if(coated&&!held(i))raincoat.clear(i,p);if(yield&&wallYield!=null)wallYield.apply(i,p);
                if(layered&&rear!=null)rear.transformPosition(p);
                p.mul(scale);
                if(wantPaper&&!skipTent){
                    var tp=new Vector3f(p);
                    if(loose)PaperTent.pressPoint(tp,localToWall,wallToLocal,faces,0f);
                    if(isBody){pBody.add(tp.x);pBody.add(tp.y);pBody.add(tp.z);}
                    if(isAcc){pHat.add(tp.x);pHat.add(tp.y);pHat.add(tp.z);}
                    else{pMesh.add(tp.x);pMesh.add(tp.y);pMesh.add(tp.z);}
                }
                if(turn!=null)turn.transformPosition(p);
                if(pressed){float keep=WallYield.press(faces,p.x/16,p.y/16,p.z/16);if(wallYield!=null)keep+=(1-keep)*wallYield.whole(origName);p.x*=keep;p.z*=keep;}
                int k=i*8;output[k]=p.x;output[k+1]=p.y;output[k+2]=p.z;output[k+3]=source[k+3];output[k+4]=source[k+4];}
            float layer=Skin.faceLayerLift(origName)*scale;
            if(layer>0){
                // The game's per-slot face layer (Skin.faceLayerLift) along the card normal, so overlapping slots never z-fight here either.
                var card=new Vector3f();
                for(int i=start;i<end;i+=3)if(source[i*8+7]<-.15f)card.add(new Vector3f(output[i*8+8]-output[i*8],output[i*8+9]-output[i*8+1],output[i*8+10]-output[i*8+2])
                        .cross(output[i*8+16]-output[i*8],output[i*8+17]-output[i*8+1],output[i*8+18]-output[i*8+2]));
                if(card.lengthSquared()>1e-16f){card.normalize(layer);
                    for(int i=start;i<end;i++){output[i*8]+=card.x;output[i*8+1]+=card.y;output[i*8+2]+=card.z;}}
            }
            for(int i=start;i<end;i+=3){int k=i*8;
                String name=origName;
                if(data.has("house")&&data.get("house").getAsBoolean()&&name.startsWith("face_")&&source[k+7]>=-.15){Arrays.fill(output,k,k+24,0);continue;}
                var a=new Vector3f(output[k+8]-output[k],output[k+9]-output[k+1],output[k+10]-output[k+2]);
                var b=new Vector3f(output[k+16]-output[k],output[k+17]-output[k+1],output[k+18]-output[k+2]);a.cross(b);
                if(trunkLight!=null&&skinLight.has(i))for(int j=0;j<3;j++){
                    var lit=new Vector3f(skinLight.normal(i+j));if(turn!=null)turn.transformDirection(lit);
                    output[k+j*8+5]=lit.x;output[k+j*8+6]=lit.y;output[k+j*8+7]=lit.z;
                }else if(a.length()>1e-8f){a.normalize();for(int j=0;j<3;j++){output[k+j*8+5]=a.x;output[k+j*8+6]=a.y;output[k+j*8+7]=a.z;}}
            }
            if(smooth)smooth(output,start,end,puff);
            if(squeezeParts!=null&&!loose&&(!coated)&&!held(start)){
                float maxEdge=LeashRing.bodySurface(origName)||origName.startsWith("face_")?SqueezeDeform.skinSubdivEdge(squeezeFrame)
                        :SqueezeDeform.otherSubdivEdge(squeezeFrame);
                float maxEdgeSq=maxEdge*maxEdge;
                boolean anySplit=false;
                float layerLift=Skin.faceLayerLift(origName);
                var sub=new ArrayList<Float>();
                var cardDir=new Vector3f();
                if(layerLift>0){
                    for(int i=start;i<end;i+=3)if(source[i*8+7]<-.15f){
                        var p0=deformed(i);var p1=deformed(i+1);var p2=deformed(i+2);
                        cardDir.add(new Vector3f(p1).sub(p0).cross(new Vector3f(p2).sub(p0)));
                    }
                    if(cardDir.lengthSquared()>1e-16f)cardDir.normalize(layerLift);
                }
                for(int i=start;i<end;i+=3){
                    if(data.has("house")&&data.get("house").getAsBoolean()&&origName.startsWith("face_")&&source[i*8+7]>=-.15)continue;
                    var p0=belly>0?grown(i):skin(i);var p1=belly>0?grown(i+1):skin(i+1);var p2=belly>0?grown(i+2):skin(i+2);
                    if(p0.distanceSquared(p1)>maxEdgeSq||p1.distanceSquared(p2)>maxEdgeSq||p2.distanceSquared(p0)>maxEdgeSq)anySplit=true;
                    int k0=i*8,k1=(i+1)*8,k2=(i+2)*8;
                    float u0=source[k0+3],v0=source[k0+4],u1=source[k1+3],v1=source[k1+4],u2=source[k2+3],v2=source[k2+4];
                    final var sqTurn=turn;
                    final boolean applyLayer=layerLift>0;
                    var sa=new Vector3f();var sb=new Vector3f();var sc=new Vector3f();var nrm=new Vector3f();var eTmp=new Vector3f();
                    final boolean keeps=rigidPosed&&rigidWorn,strand=keeps&&WallYield.strand(bones,bindings[i].first());
                    final Vector3f[] from=keeps?new Vector3f[]{belongs(i),belongs(i+1),belongs(i+2)}:null;
                    var at=new Vector3f();
                    SqueezeDeform.subdivideByEdge(p0,p1,p2,maxEdge,SqueezeDeform.SUBDIV_MAX_DEPTH,
                            (a0,a1,a2,b0,b1,b2,c0,c1,c2)->{
                                sa.set(p0.x*a0+p1.x*a1+p2.x*a2,p0.y*a0+p1.y*a1+p2.y*a2,p0.z*a0+p1.z*a1+p2.z*a2);
                                sb.set(p0.x*b0+p1.x*b1+p2.x*b2,p0.y*b0+p1.y*b1+p2.y*b2,p0.z*b0+p1.z*b1+p2.z*b2);
                                sc.set(p0.x*c0+p1.x*c1+p2.x*c2,p0.y*c0+p1.y*c1+p2.y*c2,p0.z*c0+p1.z*c1+p2.z*c2);
                                bend.apply(sa);
                                bend.apply(sb);
                                bend.apply(sc);
                                if(keeps){
                                    rigid.keep(at.set(from[0]).mul(a0).fma(a1,from[1]).fma(a2,from[2]),strand,sa);
                                    rigid.keep(at.set(from[0]).mul(b0).fma(b1,from[1]).fma(b2,from[2]),strand,sb);
                                    rigid.keep(at.set(from[0]).mul(c0).fma(c1,from[1]).fma(c2,from[2]),strand,sc);
                                }
                                if(applyLayer){sa.add(cardDir);sb.add(cardDir);sc.add(cardDir);}
                                sa.mul(scale);sb.mul(scale);sc.mul(scale);
                                if(sqTurn!=null){sqTurn.transformPosition(sa);sqTurn.transformPosition(sb);sqTurn.transformPosition(sc);}
                                nrm.set(sb).sub(sa).cross(eTmp.set(sc).sub(sa));
                                if(nrm.lengthSquared()<1e-12f)return;
                                nrm.normalize();
                                sub.add(sa.x);sub.add(sa.y);sub.add(sa.z);sub.add(u0*a0+u1*a1+u2*a2);sub.add(v0*a0+v1*a1+v2*a2);sub.add(nrm.x);sub.add(nrm.y);sub.add(nrm.z);
                                sub.add(sb.x);sub.add(sb.y);sub.add(sb.z);sub.add(u0*b0+u1*b1+u2*b2);sub.add(v0*b0+v1*b1+v2*b2);sub.add(nrm.x);sub.add(nrm.y);sub.add(nrm.z);
                                sub.add(sc.x);sub.add(sc.y);sub.add(sc.z);sub.add(u0*c0+u1*c1+u2*c2);sub.add(v0*c0+v1*c1+v2*c2);sub.add(nrm.x);sub.add(nrm.y);sub.add(nrm.z);
                            });
                }
                if(anySplit&&!sub.isEmpty()){
                    float[] arr=new float[sub.size()];for(int j=0;j<arr.length;j++)arr[j]=sub.get(j);
                    squeezeParts.add(origName,vertexData(arr,packed));
                }
            }
        }
        var out=new JsonObject();
        if(squeezeParts!=null&&!squeezeParts.isEmpty())out.add("squeeze_parts",squeezeParts);
        if(belly>0)pregnant(out,output,scale,turn,packed);
        if (request.has("emote")) {
            var cue = request.getAsJsonObject("emote");
            out.addProperty("emote", EmoteCue.select(cue.get("sweat").getAsBoolean(),
                    cue.get("elapsed").getAsFloat(), cue.get("duration").getAsFloat(),
                    () -> new EmoteCue.Step(cue.get("stepSeconds").getAsFloat(), cue.get("symbol").getAsString())));
        }
        if (request.has("leakStream") && request.get("leakStream").getAsBoolean())
            out.add("leak_stream", vertexData(leakStream(output, scale), packed));
        if (request.has("scratch")) {
            var spec = request.getAsJsonObject("scratch");
            if (scratchMark == null || !spec.equals(scratchMark.spec))
                scratchMark = new ReviewMarks.Scratch(data.get("id").getAsString(), spec);
            addMark(out, scratchMark.draw(this, expression, scale), scratchMark.texture, 255, packed);
        } else if (request.has("leakAge")) {
            int age = request.get("leakAge").getAsInt();
            int alpha = ExcitedLeak.soleOpacity(ExcitedLeak.opacity(age), puff, false);
            if (alpha > 0) {
                if (wet == null) wet = new ReviewMarks.Wet(data.get("id").getAsString());
                addMark(out, wet.draw(world, scale), SurfaceMark.LEAK_WET_TEXTURE, alpha, packed);
            }
        }
        if (request.has("bow")) { out.addProperty("bow_reach", bowReach); out.addProperty("bow_ahead", bowAhead); if (bowMouth != null) out.add("bow_mouth", OfflineModel.array(new float[]{bowMouth.x, bowMouth.y, bowMouth.z})); }
        if (request.has("outlet")) {
            var point = world[root].transformPosition(new Vector3f(Rig.floats(request.getAsJsonArray("outlet")))).mul(scale);
            out.add("outlet", OfflineModel.array(new float[]{point.x, point.y, point.z}));
        }
        if (request.has("held")) {
            var held = request.getAsJsonObject("held");
            Matrix4f matrix = switch (held.get("joint").getAsString()) {
                case "mouth" -> mouthAttachment(held.get("mouthBone").getAsString(), held.has("closed"));
                case "item" -> new Matrix4f().scale(16).mul(Overlays.item(bones, world, itemTrack(clip),
                        null, clips.get(action).time(t), 0)).scale(1 / 16f);
                default -> throw new IllegalArgumentException("Unknown held prop joint");
            };
            out.add("held", Authoring.rows(new Matrix4f().scale(scale).mul(matrix)));
        }
        if (worn != null) out.add("hat", Authoring.rows(new Matrix4f().scale(scale).mul(world[hat])));
        if(wantPaper){
            if (worn != null) {
                var outline = Rig.floats(worn.getAsJsonArray("outline"));
                var point = new Vector3f();
                for (int i = 0; i < outline.length; i += 3) {
                    world[hat].transformPosition(point.set(outline[i], outline[i + 1], outline[i + 2])).mul(scale);
                    pHat.add(point.x); pHat.add(point.y); pHat.add(point.z);
                }
            }
            var grid=PaperTent.build(floatsOf(pBody),pBody.size(),floatsOf(pMesh),pMesh.size(),floatsOf(pHat),pHat.size(),
                    yield?faces:List.of(),yield&&!faces.isEmpty()?localToWall:null,Double.POSITIVE_INFINITY);
            if(grid!=null){
                out.add("paper_top", vertexData(sheetTris(grid.top(),grid.rows(),grid.cols(),false,turn), packed));
                out.add("paper_under", vertexData(sheetTris(grid.under(),grid.rows(),grid.cols(),true,turn), packed));
            }
        }
        if (request.has("leashLoop") && request.get("leashLoop").getAsBoolean()) {
            if (leashRing == null) leashRing = fitLeashRing();
            leashRing.build((vertex, point) -> point.set(output[vertex * 8], output[vertex * 8 + 1], output[vertex * 8 + 2]), scale, false);
            out.add("leash_loop", vertexData(Arrays.copyOf(leashRing.vertices(), leashRing.length()), packed));
        }
        if (coated) {
            var mesh = Arrays.copyOf(raincoat.vertices(), raincoat.length());
            var at = new Vector3f();
            for (int i = 0; i < mesh.length; i += 8) {
                at.set(mesh[i], mesh[i + 1], mesh[i + 2]).mul(scale);
                if (turn != null) turn.transformPosition(at);
                mesh[i] = at.x; mesh[i + 1] = at.y; mesh[i + 2] = at.z;
                if (turn == null) continue;
                turn.transformDirection(at.set(mesh[i + 5], mesh[i + 6], mesh[i + 7]));
                mesh[i + 5] = at.x; mesh[i + 6] = at.y; mesh[i + 7] = at.z;
            }
            out.add("raincoat", vertexData(mesh, packed));
            if (request.getAsJsonObject("raincoat").has("measure")) out.add("raincoat_fit", raincoatFit(request.getAsJsonObject("raincoat")));
        }
        if (request.has("iceShell") && !request.get("iceShell").isJsonNull()) {
            var spec = request.getAsJsonObject("iceShell");
            float growth = spec.has("growth") ? spec.get("growth").getAsFloat() : 1f;
            int crack = spec.has("crack") ? spec.get("crack").getAsInt() : 0;
            if (buildIceShell(output, scale, growth, crack))
                out.add("ice_shell", vertexData(Arrays.copyOf(iceShell.vertices(), iceShell.length()), packed));
        }
        if(!squeezeMarks.isEmpty()){
            var mesh=WoundSurface.get(data.get("id").getAsString());
            var arr=new JsonArray();
            for(var m:squeezeMarks){
                var mark=new JsonObject();
                mark.add("vertices",vertexData(ReviewMarks.Squeeze.draw(mesh,m,world,squeezeState,squeezeFrame,scale,turn),packed));
                mark.addProperty("texture",ReviewMarks.Squeeze.TEXTURE);
                mark.addProperty("opacity",Math.round(255f*m.visibleAlpha()));
                var tint=new JsonArray();tint.add(255);tint.add(92);tint.add(96);mark.add("tint",tint);
                arr.add(mark);
            }
            out.add("squeezeMarks",arr);
        }
        if (request.has("filling")) {
            var arr = new JsonArray();
            for (var laid : ReviewMarks.filling(this, request.getAsJsonObject("filling"), bend, scale, turn)) {
                var row = new JsonObject();
                row.addProperty("picture", laid.picture());
                row.add("vertices", vertexData(laid.vertices(), packed));
                arr.add(row);
            }
            out.add("filling", arr);
        }
        if (packed) return new Drawn(out,output,true);
        var matrices=new JsonArray();for(var m:world){var flat=new JsonArray();for(var row:Authoring.rows(m))for(var x:row.getAsJsonArray())flat.add(x);matrices.add(flat);}out.add("world",matrices);
        out.add("root_pose",OfflineModel.array(pose[root]));return new Drawn(out,output,false);
    }
    private static JsonElement vertexData(float[] vertices, boolean packed) {
        if (!packed) return OfflineModel.array(vertices);
        var bytes = ByteBuffer.allocate(vertices.length * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        bytes.asFloatBuffer().put(vertices);
        return new JsonPrimitive(Base64.getEncoder().encodeToString(bytes.array()));
    }

    /** The raincoat round this frame's body: "accessories" the worn headwear's part prefixes, "bare" without any of it. */
    private boolean raincoat(JsonObject spec) {
        if (raincoat == null) {
            var parts = new ArrayList<RaincoatShell.Part>();
            for (var raw : data.getAsJsonArray("parts")) {
                var part = raw.getAsJsonObject(); String name = part.get("name").getAsString();
                parts.add(new RaincoatShell.Part(name, start(part), count(part), accessory(spec, name), !organ(part).isEmpty()));
            }
            raincoat = new RaincoatShell(rest, 8, parts, bindings);
        }
        raincoat.pregnant(shape, belly, contraction);
        raincoat.bones(world);
        if (spec.has("clock")) {
            // the game's hem goes on from frame to frame; "travel" is how far the body has come and "yaw" how far it has turned (degrees) by this clock
            float clock = spec.get("clock").getAsFloat();
            var frame = new Matrix4f();
            if (spec.has("travel")) frame.translate(new Vector3f(Rig.floats(spec.getAsJsonArray("travel"))));
            if (spec.has("yaw")) frame.rotateY((float) Math.toRadians(spec.get("yaw").getAsFloat()));
            if (hem == null || clock < hemClock) hem = new RaincoatShell.Swing();
            float drawScale = spec.has("drawScale") ? spec.get("drawScale").getAsFloat() : 1f;
            raincoat.swing(hem, new Matrix4f(frame).invert().mul(hemFrame), clock - hemClock, spec.has("hangs") && spec.get("hangs").getAsBoolean(), drawScale);
            hemClock = clock; hemFrame.set(frame);
        }
        return raincoat.build((vertex, out) -> out.set(deformed(vertex)), world[root], raincoatShown(spec), false);
    }
    private java.util.function.IntPredicate raincoatShown(JsonObject spec) {
        boolean bare = spec.has("bare") && spec.get("bare").getAsBoolean();
        return index -> !bare || !accessory(spec, data.getAsJsonArray("parts").get(index).getAsJsonObject().get("name").getAsString());
    }
    private static boolean accessory(JsonObject spec, String name) {
        for (var prefix : spec.getAsJsonArray("accessories")) if (name.startsWith(prefix.getAsString())) return true;
        return false;
    }
    /** How far the farthest skin or hair point comes out of the cloth, and how deep hair that hangs over the coat sinks into it (standard units). */
    private JsonObject raincoatFit(JsonObject spec) {
        float[] worst = {-Float.MAX_VALUE, 0}, place = new float[3]; String[] where = {"", ""};
        raincoat.covered(raincoatShown(spec), (part, vertex) -> {
            float out = raincoat.outside(deformed(vertex));
            if (out > worst[0]) { var at = deformed(vertex); place[0] = at.x; place[1] = at.y; place[2] = at.z; worst[0] = out; where[0] = data.getAsJsonArray("parts").get(part).getAsJsonObject().get("name").getAsString(); }
        });
        for (var raw : data.getAsJsonArray("parts")) {
            var part = raw.getAsJsonObject();
            for (int i = start(part); i < start(part) + count(part) && i < rest.length / 8; i += 5) if (raincoat.hanging(i)) {
                var point = deformed(i); boolean above = raincoat.offSkin(point); raincoat.clear(i, point);
                float out = above ? raincoat.outside(point) : Float.NaN;
                if (out < worst[1]) { worst[1] = out; where[1] = part.get("name").getAsString(); }
            }
        }
        // the belly as it is drawn, rounder than the model's own panes
        if (belly > 0) for (int i = 0; i < bellySkin.cornerCount(); i++) {
            var at = new Vector3f(); bellySkin.corner(i, at);
            float out = raincoat.outside(at);
            if (out > worst[0]) { place[0] = at.x; place[1] = at.y; place[2] = at.z; worst[0] = out; where[0] = "belly"; }
        }
        var fit = new JsonObject();
        fit.addProperty("openings", raincoat.openings()); fit.addProperty("pockets", raincoat.pockets());
        fit.addProperty("strays", raincoat.strays((vertex, out) -> out.set(deformed(vertex)), raincoatShown(spec)));
        fit.addProperty("out", worst[0]); fit.add("out_at", OfflineModel.array(place)); fit.addProperty("out_part", where[0]); fit.addProperty("sunk", worst[1]); fit.addProperty("sunk_part", where[1]);
        return fit;
    }

    private boolean buildIceShell(float[] output, float scale, float growth, int crack) {
        var pts = new ArrayList<Float>();
        float bodyMinY = Float.MAX_VALUE, bodyMaxY = -Float.MAX_VALUE;
        for (var raw : data.getAsJsonArray("parts")) {
            var p = raw.getAsJsonObject();
            String name = p.get("name").getAsString();
            String anatomy = p.has("anatomy") ? p.get("anatomy").getAsString() : "";
            if (!anatomy.isEmpty() || name.startsWith("face_") || name.contains("puff")) continue;
            boolean isBody = LeashRing.bodySurface(name);
            int s = start(p), c = count(p);
            for (int v = s; v < s + c; v++) {
                float x = output[v * 8], y = output[v * 8 + 1], z = output[v * 8 + 2];
                pts.add(x); pts.add(y); pts.add(z);
                if (isBody) {
                    if (y < bodyMinY) bodyMinY = y;
                    if (y > bodyMaxY) bodyMaxY = y;
                }
            }
        }
        float[] arr = new float[pts.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = pts.get(i);
        float bodyH = bodyMaxY > bodyMinY ? bodyMaxY - bodyMinY : 9.6f * scale;
        var fit = IceShell.fit(arr, arr.length, bodyH, scale);
        if (fit == null) return false;
        iceShell.build(fit, growth, crack);
        return true;
    }

    private static void addMark(JsonObject out, float[] vertices, String texture, int opacity, boolean packed) {
        var mark = new JsonObject();
        mark.add("vertices", vertexData(vertices, packed));
        mark.addProperty("texture", texture);
        mark.addProperty("opacity", opacity);
        out.add("surfaceMark", mark);
    }

    private static final float STREAM_LIFT = .01f;
    private float[] leakStream(float[] posed, float scale) {
        var parts = data.getAsJsonArray("parts");
        for (int index = 0; index < parts.size(); index++) {
            var part = parts.get(index).getAsJsonObject();
            if (!part.get("name").getAsString().equals("face_effect_mouth")) continue;
            if (puff > 0 && data.has("puff_attachments")) {
                for (var raw : data.getAsJsonArray("puff_attachments")) {
                    var attachment = raw.getAsJsonObject();
                    if (attachment.get("part_index").getAsInt() == index) part = attachment;
                }
            }
            String name = part.get("name").getAsString();
            int first = start(part) * 8, end = first + count(part) * 8;
            var card = new Vector3f();
            for (int i = first; i < end; i += 24)
                if (source[i + 7] < -.15f) card.add(triangleNormal(posed, i));
            boolean lifted = !data.get("id").getAsString().startsWith("house_") && card.lengthSquared() > 1e-16f;
            if (lifted) card.normalize();
            var output = new float[end - first];
            int at = 0;
            for (int i = first; i < end; i += 24) {
                if (source[i + 7] >= -.15f) continue;
                var normal = triangleNormal(posed, i);
                if (normal.lengthSquared() < 1e-16f) continue;
                var lift = lifted ? card : normal.normalize();
                // The card as the body draws it, a hair further out: the browser's rounding would let the two fight.
                float amount = (STREAM_LIFT + (lifted ? Skin.faceCardLift(name) : Skin.faceLayerLift(name))) * scale;
                for (int vertex = i; vertex < i + 24; vertex += 8) {
                    var point = new Vector3f(posed[vertex], posed[vertex + 1], posed[vertex + 2]).fma(amount, lift);
                    at = emitVert(output, at, point, posed[vertex + 3], posed[vertex + 4], lift);
                }
            }
            return Arrays.copyOf(output, at);
        }
        // The game skips the overlay on rigs without an authored mouth-effect card.
        return new float[0];
    }

    private static Vector3f triangleNormal(float[] v, int i) {
        return new Vector3f(v[i+8]-v[i], v[i+9]-v[i+1], v[i+10]-v[i+2])
                .cross(v[i+16]-v[i], v[i+17]-v[i+1], v[i+18]-v[i+2]);
    }
    /** The leash rope fitted to this model's rest mesh: its body skin, and the hair the rope passes under. */
    private LeashRing fitLeashRing() {
        var body = new ArrayList<Integer>();
        var hair = new ArrayList<Integer>();
        for (var raw : data.getAsJsonArray("parts")) {
            var part = raw.getAsJsonObject();
            String name = part.get("name").getAsString();
            var into = LeashRing.bodySurface(name) ? body : LeashRing.hair(name, part.has("anatomy") && !part.get("anatomy").getAsString().isEmpty()) ? hair : null;
            if (into != null) { into.add(start(part)); into.add(count(part)); }
        }
        return LeashRing.fit(rest, 8, body.stream().mapToInt(Integer::intValue).toArray(), hair.stream().mapToInt(Integer::intValue).toArray());
    }
    private static float[] floatsOf(List<Float> list){float[] r=new float[list.size()];for(int i=0;i<r.length;i++)r[i]=list.get(i);return r;}
    private static float[] sheetTris(float[][][] pts,int rows,int cols,boolean inward,Matrix4f turn){
        float[] out=new float[rows*cols*6*8];int at=0;
        Vector3f pa=new Vector3f(),pb=new Vector3f(),pc=new Vector3f(),pd=new Vector3f(),n=new Vector3f();
        for(int r=0;r<rows;r++){
            float v0=rows==8&&r>6?.75f-.20f*(r-6):.25f+.50f*r/Math.min(6,rows);
            float v1=rows==8&&r+1>6?.75f-.20f*(r+1-6):.25f+.50f*(r+1)/Math.min(6,rows);
            for(int c=0;c<cols;c++){
                float u0=.1875f+.625f*c/cols,u1=.1875f+.625f*(c+1)/cols;
                pa.set(pts[r][c]);pb.set(pts[r+1][c]);pc.set(pts[r+1][c+1]);pd.set(pts[r][c+1]);
                if(turn!=null){turn.transformPosition(pa);turn.transformPosition(pb);turn.transformPosition(pc);turn.transformPosition(pd);}
                n.set(pb).sub(pa).cross(new Vector3f(pd).sub(pa));
                if(inward)n.negate();
                if(n.length()>1e-8f)n.normalize();
                if(!inward){
                    at=emitVert(out,at,pa,u0,v0,n);at=emitVert(out,at,pb,u0,v1,n);at=emitVert(out,at,pc,u1,v1,n);
                    at=emitVert(out,at,pa,u0,v0,n);at=emitVert(out,at,pc,u1,v1,n);at=emitVert(out,at,pd,u1,v0,n);
                }else{
                    at=emitVert(out,at,pa,u0,v0,n);at=emitVert(out,at,pd,u1,v0,n);at=emitVert(out,at,pc,u1,v1,n);
                    at=emitVert(out,at,pa,u0,v0,n);at=emitVert(out,at,pc,u1,v1,n);at=emitVert(out,at,pb,u0,v1,n);
                }
            }
        }
        return out;
    }
    static int emitVert(float[] out,int at,Vector3f p,float u,float v,Vector3f n){
        out[at]=p.x;out[at+1]=p.y;out[at+2]=p.z;out[at+3]=u;out[at+4]=v;out[at+5]=n.x;out[at+6]=n.y;out[at+7]=n.z;return at+8;
    }
    private void smooth(float[] output,int start,int end,float amount){
        var groups=new HashMap<String,Vector3f>();
        for(int i=start;i<end;i+=3){int k=i*8;var n=new Vector3f(output[k+8]-output[k],output[k+9]-output[k+1],output[k+10]-output[k+2]).cross(new Vector3f(output[k+16]-output[k],output[k+17]-output[k+1],output[k+18]-output[k+2]));
            for(int j=i;j<i+3;j++)groups.computeIfAbsent(key(j),s->new Vector3f()).add(n);}
        for(int i=start;i<end;i++){var n=new Vector3f(groups.get(key(i)));if(n.length()>1e-8f){n.normalize();int k=i*8;var blended=new Vector3f(output[k+5],output[k+6],output[k+7]).lerp(n,amount);if(blended.length()>1e-8f){blended.normalize();output[k+5]=blended.x;output[k+6]=blended.y;output[k+7]=blended.z;}}}
    }
    private String key(int i){return Math.round(rest[i*8]*1e5)+","+Math.round(rest[i*8+1]*1e5)+","+Math.round(rest[i*8+2]*1e5);}

    JsonObject actor(Path assets) throws IOException {
        if(reviewActor==null)reviewActor=ReviewActor.describe(assets,data.get("id").getAsString(),1);
        return reviewActor;
    }

    /** Single-actor draw returning raw vertex floats and live world matrices without JSON vertex expansion. */
    static DrawnFrame drawFrame(Path assets, JsonObject request) throws IOException {
        String id = request.get("id").getAsString();
        var model = registered(id);
        model.besides.clear();
        if (request.has("beside")) for (var raw : request.getAsJsonArray("beside")) model.besides.add(registered(raw.getAsJsonObject().get("id").getAsString()));
        var drawn = model.draw(request, null);
        return new DrawnFrame(drawn.vertices(), model.world);
    }
    record DrawnFrame(float[] vertices, Matrix4f[] world) {}

    static JsonObject run(Path assets,JsonObject request) throws IOException {
        if(request.get("op").getAsString().equals("register")){
            String id=Integer.toString(++serial);
            var bytes=new ByteArrayOutputStream();try(var zip=new GZIPOutputStream(bytes)){zip.write(request.toString().getBytes(StandardCharsets.UTF_8));}
            SOURCES.put(id,bytes.toByteArray());var model=new RenderPose(request);cache(id,model);
            var out=new JsonObject();out.addProperty("id",id);out.add("model",model.data);return out;
        }
        String id=request.get("id").getAsString();
        if(request.get("op").getAsString().equals("release")){MODELS.remove(id);SOURCES.remove(id);return new JsonObject();}
        var model = registered(id);
        var partner = request.getAsJsonObject("partner");
        model.besides.clear();
        if(request.has("beside"))for(var raw:request.getAsJsonArray("beside"))model.besides.add(registered(raw.getAsJsonObject().get("id").getAsString()));
        if (partner == null) return model.draw(request, null).encode();
        if (request.has("vertexFormat")) partner.add("vertexFormat", request.get("vertexFormat"));
        var peer = registered(partner.get("id").getAsString());
        var stage = request.getAsJsonObject("pairStage");
        if (stage != null && !stage.get("kind").getAsString().equals("rub"))
            return ReviewPair.render(assets, model, peer, request, partner, stage);
        return nuzzle(model, peer, request, partner, stage != null);
    }

    /** Two in the game's nuzzle, the second at the first one's left: their clips keep them from entering each other. */
    private static JsonObject nuzzle(RenderPose model, RenderPose peer, JsonObject request, JsonObject partner, boolean worldSpace) {
        float spacing = (float) cheeks(model, request, peer, partner);
        var first = model.draw(request, null);
        var second = peer.draw(partner, null);
        if (worldSpace) ReviewPair.place(first.vertices(), new Matrix4f().translate(spacing * 16, 0, 0));
        return ReviewPair.combine(first, second, worldSpace ? 0 : spacing * 16);
    }

    /** The centre distance of the nuzzle (blocks). */
    static double cheeks(RenderPose still, JsonObject request, RenderPose mover, JsonObject partner) {
        return SideProfile.nuzzle(still.beside(request), mover.beside(partner), 0).across();
    }
    private SideProfile.Body beside(JsonObject request) {
        return new SideProfile.Body(data.get("id").getAsString(), request.get("scale").getAsFloat() / 16d,
                request.has("belly") ? request.getAsJsonObject("belly").get("amount").getAsFloat() : 0);
    }
    private static RenderPose registered(String id) throws IOException {
        if(!SOURCES.containsKey(id))throw new IllegalArgumentException("Unknown registered pose: "+id);
        var model=MODELS.get(id);
        if(model==null){try(var zip=new GZIPInputStream(new ByteArrayInputStream(SOURCES.get(id)))){
            model=new RenderPose(JsonParser.parseReader(new InputStreamReader(zip,StandardCharsets.UTF_8)).getAsJsonObject());cache(id,model);
        }}
        return model;
    }
    private static void cache(String id,RenderPose model){
        // Two active actors cover ordinary strips; compressed inputs retain larger scenes without retaining every parsed rig.
        if(MODELS.size()==2)MODELS.remove(MODELS.keySet().iterator().next());MODELS.put(id,model);
    }
}
