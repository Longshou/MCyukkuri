package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.client.capture.PoseTap;
import io.github.longshou.mcyukkuri.client.capture.DrawEvidence;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.pose.check.PoseGeometry;

import io.github.longshou.mcyukkuri.motor.geom.BodyShape;
import io.github.longshou.mcyukkuri.pose.Belly;
import io.github.longshou.mcyukkuri.pose.BellyHold;
import io.github.longshou.mcyukkuri.pose.BellySkin;
import io.github.longshou.mcyukkuri.pose.BellySurface;
import io.github.longshou.mcyukkuri.pose.BirthOpening;
import io.github.longshou.mcyukkuri.pose.BirthWay;
import io.github.longshou.mcyukkuri.pose.SoftSkin;
import io.github.longshou.mcyukkuri.pose.Clips;
import io.github.longshou.mcyukkuri.pose.Clips.Clip;
import io.github.longshou.mcyukkuri.pose.Clips.Track;
import io.github.longshou.mcyukkuri.pose.Compose;
import io.github.longshou.mcyukkuri.pose.DishFit;
import io.github.longshou.mcyukkuri.pose.HairLod;
import io.github.longshou.mcyukkuri.pose.HairSim;
import io.github.longshou.mcyukkuri.pose.HandTouch;
import io.github.longshou.mcyukkuri.pose.IceShell;
import io.github.longshou.mcyukkuri.pose.LeashRing;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.geom.BodyRollMath;
import io.github.longshou.mcyukkuri.pose.Intensity;
import io.github.longshou.mcyukkuri.pose.ClipBlend;
import io.github.longshou.mcyukkuri.pose.BraidClearance;
import io.github.longshou.mcyukkuri.pose.BrimTip;
import io.github.longshou.mcyukkuri.pose.ContactBounds;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationFit;
import io.github.longshou.mcyukkuri.pose.Overlays;
import io.github.longshou.mcyukkuri.pose.PaperTent;
import io.github.longshou.mcyukkuri.pose.RaincoatShell;
import io.github.longshou.mcyukkuri.pose.LipGrip;
import io.github.longshou.mcyukkuri.pose.ReproductionPose;
import io.github.longshou.mcyukkuri.pose.Rig;
import io.github.longshou.mcyukkuri.pose.Rig.Bone;
import io.github.longshou.mcyukkuri.body.SqueezeMarks;
import io.github.longshou.mcyukkuri.body.SqueezeMarksTags;
import io.github.longshou.mcyukkuri.body.WoundShape;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import io.github.longshou.mcyukkuri.pose.SqueezeStruggle;
import io.github.longshou.mcyukkuri.pose.HangingCloth;
import io.github.longshou.mcyukkuri.pose.StruggleLimbs;
import io.github.longshou.mcyukkuri.pose.RigidParts;
import io.github.longshou.mcyukkuri.pose.Skin;
import io.github.longshou.mcyukkuri.pose.SkinGap;
import io.github.longshou.mcyukkuri.pose.SkinLight;
import io.github.longshou.mcyukkuri.pose.Skin.Binding;
import io.github.longshou.mcyukkuri.pose.Skin.Patch;
import io.github.longshou.mcyukkuri.pose.TrunkBow;
import io.github.longshou.mcyukkuri.pose.WallYield;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.longshou.mcyukkuri.body.BodySigns;
import io.github.longshou.mcyukkuri.body.BodyWound;
import io.github.longshou.mcyukkuri.body.WoundTags;
import io.github.longshou.mcyukkuri.body.CorpseFood;
import io.github.longshou.mcyukkuri.body.HairParts;
import io.github.longshou.mcyukkuri.body.ModelFingerprint;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.body.RemainsRot;
import io.github.longshou.mcyukkuri.body.WoundMigration;
import io.github.longshou.mcyukkuri.body.WoundKind;
import io.github.longshou.mcyukkuri.body.WoundSurface;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.family.FamilyGeometry;
import io.github.longshou.mcyukkuri.family.PregnancyAttachments;
import io.github.longshou.mcyukkuri.headwear.HatGeometry;
import io.github.longshou.mcyukkuri.headwear.HatScale;
import io.github.longshou.mcyukkuri.headwear.Headwear;
import io.github.longshou.mcyukkuri.headwear.JunkHeadwear;
import io.github.longshou.mcyukkuri.headwear.WornHatGeometry;
import io.github.longshou.mcyukkuri.mind.ExcitedLeak;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import io.github.longshou.mcyukkuri.social.CharacterWords;
import io.github.longshou.mcyukkuri.status.Marks;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import net.minecraft.client.renderer.LightTexture;
import org.slf4j.LoggerFactory;

/**
 * Numeric authoring rig with triangle geometry and two-bone skinning. Client only.
 *
 * <p>MAP (sections in file order; list them with {@code grep -n '// ==== '}):
 * <pre>
 * loading and state   - install, model ids/hashes, pose sampling, wall and hair state, pose evidence
 * geometry and anatomy - mesh buffers, skinning and wound caches, hat/belly/drain state, delivery vertices
 * attachments         - grip points, dish fit, boarding pose, hat transfer, carry and care poses
 * clips and expressions - clip table, expression patches, puff morph, clip props and markers
 * normals and skin state - Part/HouseNormals/SkinLight, angle normals, wear/wrap/retention
 * contact             - root and moment frames, mouth attachment, ContactReach, posed wear, leash ring
 * paper tent and ice  - crown matrix, tent and ice builders, detached badge
 * construction and render - constructor, puff part, render, bounds
 * hair and mouth point - simulateHair, world compose, body floor, mouthPoint, leak stream
 * remains             - RemainsInputs, remains skin and hats
 * skin and wounds     - setExpression, visibility, lifts, skinning, wound overlay
 * </pre>
 */
public final class YukkuriModel {
    // ==== loading and state ====
    public static final ResourceManagerReloadListener RELOAD = YukkuriModelLoader::reload;
    private static Map<String, YukkuriModel> models = Map.of();
    private static YukkuriModel[] loadedModels = new YukkuriModel[0];
    private static Map<String, BadgeDraw.DetachedMount> detachedBadges = Map.of();
    /** Null preserves that table, retaining the original staged reload publication points. */
    static void install(Map<String,YukkuriModel> loaded,Map<String,BadgeDraw.DetachedMount> badges) {
        if(loaded!=null){
            models=loaded;
            loadedModels=loaded.values().toArray(YukkuriModel[]::new);
        }
        if(badges!=null)detachedBadges=badges;
    }
    void hatSampler(HatDamageFaces.Sampler sampler){hatDamageDraw.sampler(sampler);}
    boolean installBadgeMount(JsonObject mount){
        int first=mount.get("triangle").getAsInt();
        boolean belongs=parts.stream().anyMatch(p->p.name.equals(mount.get("part").getAsString())&&first>=p.start&&first+3<=p.start+p.count);
        if(sourceHash.matches(mount.get("model_sha256").getAsString())&&belongs){badgeMount=BadgeDraw.Mount.parse(mount);return true;}
        return false;
    }
    static final float DEGREES = Compose.DEGREES;
    private final float[] vertices;
    private final float[] restVertices;
    private final int[] featureBones;
    private final Matrix4f[] featureTransforms;
    private final Map<String,List<Patch>> expressionPatches=new HashMap<>();
    private List<Patch> activePatches=List.of();
    private final String id;
    private final ModelFingerprint sourceHash;
    private String poseFingerprint;
    private final Map<String, JsonObject> poseClips = new HashMap<>();
    private String sampledClip;
    private float sampledTime;
    private float bridgeWeight;
    private String bridgeFrom;
    private final float[] heldPose = new float[9];
    private DrawEvidence drawEvidence;
    private WallClearance wallClearance;
    /** Limbs that turn away from nearby walls; {@code wallTurns} is set while this frame's turns apply to the skin. */
    private WallYield wallYield,wallTurns;
    private boolean wallYieldChecked;
    private final Matrix4f wallFrame=new Matrix4f();
    /** Ears and tails by feeling (ChenBodyLanguage) for the Chens; one motion per drawn entity. */
    private ChenBodyLanguage bodyLanguage;
    private boolean bodyLanguageChecked;
    private final Map<String,Boolean> clipsWithTails=new HashMap<>();
    private static final WeakHashMap<YukkuriView,ChenBodyLanguage.Motion> bodyMotions=new WeakHashMap<>();
    /** Follow-through (HairSim) of the hand-like lock chains, or of a Chen's tails, ears and ring; one state each per drawn entity. */
    private HairSim[] hairSims;
    private HairTrack hairDrawn;
    private static final WeakHashMap<YukkuriView,HairTrack> hairTracks=new WeakHashMap<>();
    /** Which drawn entities simulate their locks this frame, and how finely (camera distance and the nearest-entities cap). */
    private static final HairLod hairLod=new HairLod();
    private static final class HairTrack{HairSim[] sims;HairSim.State[] states;double time=Double.NaN;final Matrix4f frame=new Matrix4f(),now=new Matrix4f(),delta=new Matrix4f();}
    private float[] looseBounds;
    /** Farthest horizontal reach from the body axis and greatest height of the loose parts at rest (model units). */
    float[] restLooseBounds(){
        if(looseBounds==null){
            float reach=0,top=0;
            for(var part:parts)if(WallYield.loose(part.name))for(int v=part.start;v<part.start+part.count;v++){
                reach=Math.max(reach,(float)Math.hypot(restVertices[v*8],restVertices[v*8+2]));top=Math.max(top,restVertices[v*8+1]);}
            looseBounds=new float[]{reach,top};
        }
        return looseBounds;
    }

    private BrimTip brim;
    private boolean brimChecked;
    /** The worn hat's wide brim, null for a head without one. */
    BrimTip brim(){
        if(!brimChecked){brimChecked=true;brim=BrimTip.of(restVertices,ranges(part->part.name.startsWith("brim_")));}
        return brim;
    }
    /** What a neighbour's brim must clear: the body with its hair, an ornament in the hair, and a hat on its own bone. */
    enum Crown{HAIR,ORNAMENT,HAT}
    private final float[][] crowns=new float[Crown.values().length][];
    float[] crown(Crown shape){
        int k=shape.ordinal();
        if(crowns[k]==null){
            int hat=hatFollowBone();
            crowns[k]=BrimTip.crown(restVertices,ranges(part->part.anatomy.isEmpty()&&switch(shape){
                case HAIR->bodySurface(part.name)||WallYield.loose(part.name)&&!accessoryPart(part)&&!WallYield.swings(bones,bindings[part.start].first());
                case ORNAMENT->accessoryPart(part)&&(hat<0||!descends(bindings[part.start].first(),hat));
                case HAT->accessoryPart(part)&&hat>=0&&descends(bindings[part.start].first(),hat);
            }));
        }
        return crowns[k];
    }
    /** The posed head and hat as drawn, for the brims of neighbours; {@code drawn} takes posed model units to their frame. */
    void headFrames(Matrix4f drawn,Matrix4f head,Matrix4f hat){
        if(pregnancyBelly>.001f)drawn.mul(crown);
        drawn.mul(world[featuresBone()],head);
        drawn.mul(world[hatFollowBone()<0?featuresBone():hatFollowBone()],hat);
    }
    private int[] hatBones;
    /** The worn hat gives way, as the clip has posed it, to the one it lies against. */
    private void pushHat(PoseStack stack){
        int hat=hatFollowBone();
        if(wallClearance==null||hat<0)return;
        if(hatBones==null)hatBones=IntStream.range(0,bones.length).filter(bone->descends(bone,hat)).toArray();
        wallClearance.pushHat(stack.last().pose(),world,featuresBone(),hat,hatBones,pregnancyBelly>.001f?crown:NO_BELLY);
    }
    private static final Matrix4f NO_BELLY=new Matrix4f();
    private int[] ranges(Predicate<Part> chosen){
        return parts.stream().filter(chosen).flatMapToInt(part->IntStream.of(part.start,part.count)).toArray();
    }

    VertexConsumer evidenceBuffer(String part, VertexConsumer buffer) {
        if(drawEvidence==null&&wallClearance==null)return buffer;
        buffer=WallClearance.source(buffer);
        if(drawEvidence!=null){
            String group=evidenceGroup(part);
            buffer=part.equals("braid_lock_root")||part.equals("braid_lock_root_outer")
                ? drawEvidence.buffer(group,buffer,"root_ring") : drawEvidence.buffer(group,buffer);
        }
        return wallClearance!=null&&WallYield.loose(part)
                ? (evidenceGroup(part).equals("hat")?wallClearance.cutAtWalls(buffer):wallClearance.tuck(buffer,wallTurns==null?0:wallTurns.whole(part))):buffer;
    }
    private String evidenceGroup(String part) {
        for(var p:parts)if(p.name.equals(part)&&accessoryPart(p))return "hat";
        return PoseGeometry.group(part);
    }
    MultiBufferSource evidenceBuffers(String group, MultiBufferSource buffers) {
        var observed=drawEvidence==null?buffers:drawEvidence.buffers(group,buffers);
        var clearance=wallClearance;
        return clearance!=null&&group.equals("hat")?type->clearance.cutAtWalls(observed.getBuffer(type)):observed;
    }

    void poseFingerprint(String value) { poseFingerprint = value; }
    String sampledClip() { return sampledClip == null ? "" : sampledClip; }
    float sampledTime() { return sampledTime; }
    float sampledDuration() { var clip = sampledClip == null ? null : clips.get(sampledClip); return clip == null ? 0f : clip.duration; }
    boolean sampledLoop() { var clip = sampledClip == null ? null : clips.get(sampledClip); return clip != null && clip.loop; }

    /** Snapshot before renderLiving clears its transient inputs; no animation is sampled here. */
    public JsonObject capturePose(boolean accessory, int hairLoss) {
        var out = new JsonObject();
        out.addProperty("fp", poseFingerprint);
        out.addProperty("clip", sampledClip); out.addProperty("ct", sampledTime);
        var clip = poseClips.get(sampledClip);
        out.add("parameters", clip.has("parameters") ? clip.get("parameters") : new JsonObject());
        out.add("clip_markers", clip.has("markers") ? clip.get("markers") : new JsonObject());
        out.add("root", PoseTap.matrix(rootPose()));
        var matrices = new JsonObject();
        for (int i = 0; i < bones.length; i++) matrices.add(bones[i].name(), PoseTap.matrix(world[i]));
        out.add("bones", matrices);
        var meshes = drawEvidence.meshes;
        if(meshes.has("body"))meshes.getAsJsonObject("body").addProperty("closed",woundDisplay==null&&delivery==null);
        out.add("meshes",meshes);
        var worn=HatGeometry.worn(id);
        if(worn!=null)out.add("head",PoseTap.matrix(world[worn.getAsJsonObject("head").get("bone").getAsInt()]));
        else for(int i=0;i<bones.length;i++)if(bones[i].name().equals("head"))out.add("head",PoseTap.matrix(world[i]));
        out.add("mouth_anchor",PoseGeometry.point(mouthPoint()));
        var tip=braidPose.drawnTip();
        var parameters=out.getAsJsonObject("parameters");
        boolean itemStroke=parameters.has("stroke")&&parameters.getAsJsonObject("stroke").has("blade_tip");
        if(tip!=null&&!itemStroke)out.add("wet_tip",PoseGeometry.point(tip));
        var skin = new JsonObject();
        skin.addProperty("puff", puffAmount); skin.addProperty("belly", pregnancyBelly);
        skin.addProperty("contraction", pregnancyContraction); skin.addProperty("wear", wear);
        skin.addProperty("wounded", woundDisplay != null); out.add("skin", skin);
        return out;
    }
    // ==== geometry and anatomy ====
    private boolean warnedWoundMismatch;
    private BadgeDraw.Mount badgeMount;
    private final BadgeDraw badgeDraw=new BadgeDraw(this);
    private final Binding[] bindings;
    private final ClipBlend fitted;
    private final BraidClearance braidClearance;
    private final WallYield.Skinner fittedSkin = this::skin;
    private final Bone[] bones;
    private final List<Part> parts = new ArrayList<>();
    private final Map<Part,Integer> staticHairMasks = new IdentityHashMap<>();
    private final HouseNormals houseNormals;
    /** Angle-thresholded smooth skin normals of the body surface and of its puff mesh; null on house models. */
    private SkinLight skinNormals,puffSkinNormals;
    private final SkinningCache skinningCache;
    private final HairWoundRenderer.Topology woundTopology;
    private final int[] bodyFloorVertices;
    private final float bodyFrontDepth, bodyRearDepth;
    private final float[][] defaultPose;
    private final Compose composer;
    private final Skin.Deform woundDeform=(index,point)->this.woundDisplay.deform(index,point);
    private final Overlays.Contact contact=new Overlays.Contact(){
        public void compose(){composeWorld();}
        public float minimumY(){return bodyMinimumY();}
        public Vector3f mouth(){return mouthPoint();}
    };
    private final int[] quadFourth;
    private final byte[] quadRotation;
    private final Vector3f fourthCorner=new Vector3f();
    /** The skin of a pregnant body, of a puffed one too, and its front, which the face lies on. */
    private final BellySkin[] bellySkins=new BellySkin[2];
    private BellyHold bellyHold;
    private boolean bellyHoldChecked;
    private final BellySurface pregnancySurface=new BellySurface();
    private int woundTriangle=-1;
    private boolean drawingWoundedBody, drawingSurfaceMarks;
    private HairWoundRenderer.Prepared woundDisplay;
    private final Vector3f[] woundHatCorners={new Vector3f(),new Vector3f(),new Vector3f(),new Vector3f()};
    private boolean[] woundAccessoryVertices;
    private boolean adultStatePose;
    private float pregnancyBelly,pregnancyContraction;
    private int drain=0xFFFFFF;
    /** The aquatic Marisa's larger hat: the hat bone scaled about its seat on the head. */
    private float hatScale=1;
    private String hatProp;
    private final HatDamageDraw hatDamageDraw=new HatDamageDraw(this);
    private byte[] rigidGroups;
    private int hatFollowBone=-2;
    private boolean kotatsuWrap;
    /** How the pregnant body carries the worn hat: how far it still rides the head, what a braid holding it adds, and both together, posed place to drawn place. */
    private float hatShare;private final Vector3f hatCarry=new Vector3f();private final Matrix4f crown=new Matrix4f();
    private final Matrix4f rootInverse=new Matrix4f();
    private final Vector3f restPoint=new Vector3f();
    private LiveBirthRenderer.Delivery delivery;
    /** What her soft body does in a labour this frame, or null. */
    private SoftSkin softSkin;
    private String reproductiveAnatomy;
    private float reproductiveAmount;
    private ReproductionPose.MamuPlacement mamuPlacement;
    /** An independent visible anatomy layer; it never selects or advances a business action. */
    void setReproductiveAnatomy(ReproductionPresentation.Anatomy anatomy){
        reproductiveAnatomy=anatomy==null?null:anatomy.part();
        reproductiveAmount=anatomy==null?0:anatomy.amount();
        mamuPlacement=anatomy==null?null:anatomy.mamu();
    }
    /** Stem drain dulls the skin surface only; a whole-body burn's own tint takes precedence. */
    private int drainTint(String part){
        var skin=HairWoundAssets.model(id);
        return skin==null||!skin.body.equals(part)?0xFFFFFF:drain;
    }
    public void setPregnancy(float belly,float contraction){softSkin=null;pregnancyBelly=belly;pregnancyContraction=contraction;}
    public void setDelivery(LiveBirthRenderer.Delivery value){delivery=value;}
    /** This one as an unborn child on its way out, in its visible parts and their texture. */
    BirthOpening.Unborn unborn(BirthWay way){
        return BirthOpening.unborn(way,restVertices,ranges(part->part.anatomy.isEmpty()&&bodySurface(part.name)&&!part.name.contains("puff")),
                ranges(part->part.anatomy.isEmpty()&&!bodySurface(part.name)&&!part.name.contains("puff")),(float)BodyShape.of(id).height());
    }
    private BellySkin bellySkin(){
        int puffed=puffAmount>0&&puffSurface!=null?1:0;
        if(bellySkins[puffed]==null)bellySkins[puffed]=new BellySkin(restVertices,
                puffed==1?new int[]{puffSurface.start,puffSurface.count}:ranges(part->bodySurface(part.name)),Belly.of(id));
        return bellySkins[puffed];
    }
    /** Her unposed skin as a pregnant body is drawn. */
    float[] bellyVertices(){return bellySkin().ordinary();}
    // ==== attachments ====
    private int[] gripBones;
    private Vector3f[] gripPoints;
    private boolean gripping,carrying,mouthHolding;
    private final Matrix4f mouthAttachment=new Matrix4f();
    private float mouthFit=1;
    private final DishFit dishFit = new DishFit();
    /** How this body brings its mouth down, null when it is round enough to have it low; how low it is wanted in this draw, for what, and the ticks that takes. */
    private final TrunkBow trunk;
    /** The bow of the body now drawn: over its belly, or that of a tall one. A body in labour keeps upright. */
    private TrunkBow bowing;
    private float bowTo=Float.NaN;
    private int bowTicks;
    private TrunkBow.Toward bowToward=TrunkBow.Toward.GROUND;
    boolean tall(){return trunk!=null;}
    TrunkBow bowing(){return bowing;}
    /** The height (model units) a tall body's mouth is wanted at in the next draw. */
    void setBow(TrunkBow.Toward toward,float y){bowToward=toward;bowTo=y;}
    private Vector3f dishTarget;
    private float dishRimWidth;
    private boolean pressingDish;

    void dishTarget(Vector3f target, float rimWidth) { dishTarget = target; dishRimWidth = rimWidth; }
    /**
     * The other body of a care act: its model, its clip on its own clock, its size against this one, how far it is turned (radians) and where its
     * middle is, in this body's frame (model units). {@code mouth}: its mouth over the rim of a nest, where she cannot step up to it, else null.
     */
    record Care(YukkuriModel other,String clip,float seconds,float ratio,float turn,Vector3f at,Vector3f mouth) {}
    private Care care;
    private SkinGap.Body gapBody;
    private SkinGap.Body gapBody(){
        if(gapBody==null)gapBody=SkinGap.body(restVertices,ranges(part->part.name.contains("body_surface")),
                ranges(part->part.anatomy.isEmpty()&&!part.name.startsWith("face_")&&!part.name.startsWith("puff_")));
        return gapBody;
    }
    /** Mixes the still or the lively way into a clip two bodies share, by their sizes, and brings this body to the other as the clip says. */
    private void takeCare(Clip drawn,float seconds){
        if(care==null)return;
        float part=SkinGap.part(1/care.ratio);
        SkinGap.sample(clips,drawn,seconds,part,defaultPose,pose);
        int root=rootBone();
        if(trunk!=null||care.mouth!=null||!drawn.pair.nears())return;
        var theirs=care.other;
        var posed=new Matrix4f().translate(care.at).rotateY(care.turn).scale(care.ratio).mul(SkinGap.root(theirs.clips,theirs.clips.getOrDefault(care.clip,theirs.clips.get("idle")),
                care.seconds,SkinGap.part(care.ratio),theirs.bones,theirs.rootBone(),theirs.defaultPose[theirs.rootBone()]));
        SkinGap.approach(pose[root],clips,drawn,seconds,part,gapBody(),Compose.local(new Matrix4f(),bones[root],pose[root]),theirs.gapBody(),posed,care.at);
    }
    /** The share of its full size the food at the lips has left in the clip last drawn. */
    float serving(){return clips.get(sampledClip).pair.serving(sampledTime);}
    /** The clip drawn last and where it stood (seconds). */
    String drawnClip(){return sampledClip;}
    float drawnSeconds(){return sampledTime;}
    private final BraidPose braidPose=new BraidPose(this);
    private float boardingPitch=Float.NaN,boardingRoll,boardingSquash=1,boardingYaw;
    /** Bend a Marisa's braid to {@code tip} (model units) with this share of the clip's braid, for this render; null lets it go. */
    void setBraidReach(Vector3f tip,float share){braidPose.reach(tip,share);beatReach=false;}
    /** Bend the braid toward where it hands her held stack over (HeldItemPresentation): unlike a child's reach this keeps the
     *  hold pose under it, so the tuft leaves the hold and comes back to it without a jump. */
    void setBraidBeat(Vector3f tip,float share){braidPose.reach(tip,share);beatReach=tip!=null&&share>0;}
    private boolean beatReach;
    /** The share in which the braid has the hat, for this render (the hat_off / hat_on clips): a belly that lifts the one takes the other along. */
    private float hatInBraid;
    void setHatInBraid(float share){hatInBraid=share;}
    /** Server-owned body angle and squash (1 = none); yawBlend lets the clip's own yaw wriggle show (0..1). */
    void setBoardingPose(float pitch,float roll,float squash,float yawBlend){
        boardingPitch=pitch;boardingRoll=roll;boardingSquash=Float.isFinite(squash)?Math.clamp(squash,.7f,1.3f):1;boardingYaw=Math.clamp(yawBlend,0,1);
    }
    private String hatMotion="";
    private float hatPhase;
    record HatTransfer(float removeTicks,float returnTicks,float rollDegrees,float clearance,float slideBegin,float lowerBegin){}
    private HatTransfer selfHatTransfer;
    HatTransfer selfHatTransfer(){return selfHatTransfer;}
    public void setCarrying(boolean value){carrying=value;}
    /** Her braid holds a real stack (the server's held record says so): the braid's authored hold pose is overlaid on every clip
     *  that leaves her braid alone, seated in a hull or ashore; {@code attach} asks for the tuft's grip of it this render. */
    private boolean holdingItem,holdingAboard,attachItem;
    void setHeldItem(boolean holding,boolean attach,boolean aboard){holdingItem=holding;attachItem=attach;holdingAboard=aboard;}
    /** The authored hold pose the braid takes: seated in a hull it is the stroke's own loop start, so rowing, turning and
     *  sitting share one grip (the paddle neutral). */
    private String heldClip(){return holdingAboard?YukkuriAction.BOAT_PADDLE.id():"braid_item_hold";}
    /** Her braid keeps the held stack in this clip: she holds one, no child's reach poses her braid, and her body has the hold
     *  clip (a body without a braid carries the stack at its mouth, as HeldItemPresentation draws it). A clip with its own
     *  grip keys poses braid and stack itself, unless its braid works (braid_use): then it still hands over with the hold. */
    private boolean braidKeepsStack(String clip){
        return holdingItem&&(!braidPose.active()||beatReach)&&(braidUse.contains(clip)||!clipProps.containsKey(clip))&&clips.containsKey(heldClip());
    }
    /** How much of the hold overlay her braid takes in this clip at its own time (0..1). A cradled child keeps the braid,
     *  and a clip with its own grip keys poses it itself. A clip whose own braid strokes, swims or tends something
     *  (lore recipe braid_use) keeps its braid, the stack still in the tuft (keyed by the clip, as the hat clips lay it along
     *  the brim, else at the hold's own grip on the tuft); a one-shot one hands the braid, and a keyed stack with it, over from
     *  the hold until its braid_busy marker and back to it from its braid_free marker. Every other clip takes the hold. */
    private float braidHoldShare(String clip,float time){
        if(!braidKeepsStack(clip))return 0;
        if(!braidUse.contains(clip))return 1;
        var markers=clipMarkers.getOrDefault(clip,Map.of());Float busy=markers.get("braid_busy"),free=markers.get("braid_free");
        float duration=clips.get(clip).duration;
        if(busy!=null&&time<busy)return 1-smooth(time/busy);
        if(free!=null&&time>free)return smooth((time-free)/Math.max(1e-3f,duration-free));
        return 0;
    }
    public void setMouthHolding(boolean value){mouthHolding=value;}
    /** Parent carry (ParentCarryPresentation): load damps the walk sway, lean bows the body (0..1), curls bend the two tails;
     *  a mouth that takes babies in opens (0..1) and the body fills out with the babies inside (0..1, as the puff clip swells). */
    private float carryLoad,carryLean,carryCurlLeft,carryCurlRight,carryMouth,carryCheeks;
    private CarryTailCurl tailCurl;private boolean tailCurlChecked;
    void setCarryPose(float load,float lean,float curlLeft,float curlRight){
        carryLoad=Math.clamp(load,0,1);carryLean=Math.clamp(lean,0,1);carryCurlLeft=Math.clamp(curlLeft,0,1);carryCurlRight=Math.clamp(curlRight,0,1);
    }
    void setMouthLoad(float open,float cheeks){carryMouth=Math.clamp(open,0,1);carryCheeks=Math.clamp(cheeks,0,1);}
    /** Food stashed in the cheeks (0..1): both cheeks swell like the babies' mouth load, and nothing is drawn between the lips. */
    private float stashCheeks;
    public void setStashCheeks(float value){stashCheeks=Math.clamp(value,0,1);}
    /** The posed hat bone of the last render (model units), or null for a hatless form. */
    Matrix4f hatFollowPose(){int bone=hatFollowBone();return bone<0?null:new Matrix4f(world[bone]);}
    /** One posed bone of the last render (model units). */
    Matrix4f bonePose(int bone){return new Matrix4f(world[bone]);}
    /** The seat on one curled tail in the last render (model units), or null. */
    Matrix4f carryCradle(int side){return tailCurl==null?null:tailCurl.cradle(side);}
    void setCare(Care value){care=value;}
    // ==== clips and expressions ====
    private final Map<String, Clip> clips = new HashMap<>();
    /** The motion clips this model carries, for the menu's clip picker. */
    public Map<String, Clip> clips(){return Collections.unmodifiableMap(clips);}
    private record ExpressionSpan(float start, float end, String expression) {}
    private final Map<String, List<ExpressionSpan>> actionExpressions = new HashMap<>();
    /** Server faces that win over a clip's timeline, such as the injury cry. */
    private final Map<String, Set<String>> expressionYields = new HashMap<>();
    private final Map<String, float[]> puffEnvelopes = new HashMap<>();
    /** Clip-authored prop keys (clip props.<slot>): [t, px, py, pz, rx, ry, rz] in the bone frame at its pivot (aquatic_tools.py). */
    private final Map<String, Map<String, Track>> clipProps = new HashMap<>();
    /** Clips whose own braid grips, carries or strokes something (clip braid_use, lore recipe): never under the hold overlay. */
    private final Set<String> braidUse = new HashSet<>();
    private Matrix4f itemAttachment;
    /** Named clip seconds (clip markers), such as the paddle's power_start and power_end. */
    private final Map<String, Map<String, Float>> clipMarkers = new HashMap<>();
    /** One rest-space morph target: refined skin, blush carriers and swung side locks. */
    private float[] puffOffsets;
    private float puffAmount;
    private Part puffSurface;
    private int puffPartIndex=-1;
    private final Map<Integer,Part> puffAttachments=new HashMap<>();
    private final Map<String,String> patchSources=new HashMap<>();
    private HouseNormals puffNormals;
    /** Model-owned normal slots. Every draw recomputes their values from that body's pose. */
    private final Map<String,Vector3f> cardNormals=new HashMap<>();
    /** The shared normal of an expression card part, or null when the part keeps per-triangle normals. */
    Vector3f woundCardNormal(String part){return cardNormals.get(part);}
    private final Vector3f puffBlendedNormal=new Vector3f();
    private final Vector3f transformedNormal=new Vector3f();
    String geometryExpression(String expression) { return expressionPatches.containsKey(expression) ? expression : patchSources.getOrDefault(expression, expression); }
    /** Vertices any expression patch can move; the wound renderer reuses everything else across expressions. */
    private boolean[] woundExpressionVertices=new boolean[0];
    /** The patch list setExpression would apply: equal keys mean identical vertex data. */
    Object woundExpressionKey(String name){
        if(!expressionPatches.containsKey(name))name=geometryExpression(name);
        return expressionPatches.getOrDefault(name,List.of());
    }
    boolean woundExpressionVertex(int vertex){return woundExpressionVertices[vertex];}
    boolean woundExpressionPart(Part part){
        for(int v=part.start;v<part.start+part.count;v++)if(woundExpressionVertices[v])return true;
        return false;
    }

    private static float smooth(float x){return Clips.smooth(x);}
    static float puffEnvelope(float[] e,float time){return Clips.puffEnvelope(e,time);}

    // Rendering is serial on the render thread; these buffers are not entity state.
    private final Matrix4f[] world;
    // ==== normals and skin state ====
    private final float[][] pose;
    private final Vector3f[] triangle = {new Vector3f(), new Vector3f(), new Vector3f()};
    private final Vector3f second = new Vector3f(), normal = new Vector3f(), edge = new Vector3f();
    private final Vector3f sqA = new Vector3f(), sqB = new Vector3f(), sqC = new Vector3f();
    private final Vector3f sqWP0 = new Vector3f(), sqWP1 = new Vector3f(), sqWP2 = new Vector3f();
    private final Vector3f sqLayerDir = new Vector3f(), sqVNorm = new Vector3f();
    private final Vector3f[] sqCorners = {new Vector3f(), new Vector3f(), new Vector3f()};
    private final Vector3f[] sqCornerNormals = {new Vector3f(), new Vector3f(), new Vector3f()};
    private final Matrix4f featureParentInverse = new Matrix4f();
    private final float[] triangleUv = new float[6];

    record Part(String name, int start, int count, String anatomy, boolean face, String anatomyAction, Vector3f cardNormal) {
        Part(String name,int start,int count,String anatomy,Vector3f cardNormal){
            this(name,start,count,anatomy,name.startsWith("face_"),"anatomy_"+anatomy+"_",cardNormal);
        }
    }
    /** Share light across a deforming skin plane, while preserving authored hard edges. */
    private static final class HouseNormals {
        final int[] groups;
        final List<Integer> triangles=new ArrayList<>();
        final Vector3f[] normals;
        HouseNormals(float[] vertices,List<Part> parts){this(vertices,parts,false);}
        HouseNormals(float[] vertices,List<Part> parts,boolean smooth){
            groups=new int[vertices.length/8];Arrays.fill(groups,-1);
            var ids=new HashMap<String,Integer>();
            for(var part:parts)if(smooth||part.name.equals("house_body_surface")){
                for(int first=part.start;first<part.start+part.count;first+=3)triangles.add(first);
                for(int i=part.start;i<part.start+part.count;i++){
                    int offset=i*8;
                    String key=Math.round(vertices[offset]*100000)+","+Math.round(vertices[offset+1]*100000)+","+Math.round(vertices[offset+2]*100000)+":"+
                            (smooth?"":Math.round(vertices[offset+5]*1000)+","+Math.round(vertices[offset+6]*1000)+","+Math.round(vertices[offset+7]*1000));
                    groups[i]=ids.computeIfAbsent(key,k->ids.size());
                }
            }
            normals=new Vector3f[ids.size()];for(int i=0;i<normals.length;i++)normals[i]=new Vector3f();
        }
    }
    private static final float REMAINS_LIFT=.015f;
    /** From this much of the belly on its paint is whole. */
    private static final float BELLY_PAINT=.3f;
    private static final ResourceLocation BELLY_TEXTURE=MCYukkuri.id("textures/entity/belly.png");
    private void updateSkinLight(SkinLight light){
        if(bowing!=null&&bowing.upright()!=null)light.update((index,point)->skinBase(index,point,bowing.upright()),bowing);
        else light.update(this::skin,null);
    }
    private static boolean bodySurface(String name){return LeashRing.bodySurface(name);}
    private static boolean wornBody(String name){return bodySurface(name)||Belly.rearMark(name);}
    /**
     * Parts that lie over a swaddle (CareWearRenderer.clearHair): every hair, sidelock, braid, tail and accessory part. The body skin,
     * its rump and rear marks (covered by the wrap), the face cards, anatomy and puff meshes are not.
     */
    private static boolean overWear(Part part){String name=part.name;return !bodySurface(name)&&!name.startsWith("face_")&&part.anatomy.isEmpty()
            &&!name.contains("puff")&&!name.contains("rump")&&!name.contains("rear_mark");}
    private float[] wearBuffer = new float[0];
    private int wearBody;
    private float[] tentBodyBuf = new float[0], tentMeshBuf = new float[0], tentHatBuf = new float[0];
    private int tentBodyLen, tentMeshLen, tentHatLen;
    private final PaperFitSamples<YukkuriView> paperFits = new PaperFitSamples<>();
    private final Matrix4f tentToWall = new Matrix4f();
    private PaperTent.Grid paperTentGrid;
    /** Cached cold-stiff ice-shell fit per entity (recomputed only when pose/accessory/hair/wear key changes) and reused 40-tri mesh. */
    private record IceFitCache(long key, IceShell.Fit fit) {}
    private final Map<YukkuriView, IceFitCache> iceFits = new WeakHashMap<>();
    private final IceShell iceShell = new IceShell();
    private IceShell activeIceShell;
    private float[] icePtsBuf = new float[0];
    private int icePtsLen;
    private static final int MAX_COATS = 128;
    private static final int COAT_EXPIRE_FRAMES = 60;
    private static final class CoatEntry {
        YukkuriModel model;
        final RaincoatShell.Snapshot snapshot = new RaincoatShell.Snapshot();
        float[] bones = new float[0];
        int flags, hairLoss, farKey;
        float puffAmount, belly, contraction, hatShare, hatCarryX, hatCarryY, hatCarryZ, retention;
        Object bowing, patches;
        double buildTime = Double.NaN, nextRefresh = Double.NaN, swingTime;
        /** The hem's lag behind this body, and the camera-relative block-space transform + double camera origin from the last draw. */
        final RaincoatShell.Swing swing = new RaincoatShell.Swing();
        final Matrix4f local = new Matrix4f(), delta = new Matrix4f(), deltaScratch = new Matrix4f();
        double camX, camY, camZ;
        boolean hasPlace, hangs;

        /** Whether the body as a whole has travelled or turned since the last draw. */
        boolean moved(Matrix4f nowLocal, double nowCamX, double nowCamY, double nowCamZ) {
            return !hasPlace || RaincoatShell.hasMoved(local, camX, camY, camZ, nowLocal, nowCamX, nowCamY, nowCamZ);
        }
        Matrix4f swingDelta(Matrix4f nowLocal, double nowCamX, double nowCamY, double nowCamZ) {
            if (!hasPlace) return null;
            RaincoatShell.worldDelta(local, camX, camY, camZ, nowLocal, nowCamX, nowCamY, nowCamZ, delta, deltaScratch);
            return delta;
        }
        void storePlace(Matrix4f nowLocal, double nowCamX, double nowCamY, double nowCamZ) {
            local.set(nowLocal); camX = nowCamX; camY = nowCamY; camZ = nowCamZ; hasPlace = true;
        }
        long lastFrame;

        boolean matchesExact(YukkuriModel m, int flags, int hairLoss, float puff, float belly, float contraction,
                             float hatShare, Vector3f hatCarry, float retention, Object bowing, Object patches,
                             int[] bodyBones, Matrix4f[] world, int[] featBones, Matrix4f[] featWorld) {
            if (model != m || this.flags != flags || this.hairLoss != hairLoss || this.puffAmount != puff
                    || this.belly != belly || this.contraction != contraction || this.hatShare != hatShare
                    || this.hatCarryX != hatCarry.x || this.hatCarryY != hatCarry.y || this.hatCarryZ != hatCarry.z
                    || this.retention != retention || (belly > .001f && !Objects.equals(this.bowing, bowing))
                    || this.patches != patches) return false;
            int needed = (bodyBones.length + featBones.length) * 12;
            if (bones.length != needed) return false;
            int at = 0;
            for (int b : bodyBones) { if (!sameAffine(bones, at, world[b])) return false; at += 12; }
            for (int b : featBones) { if (!sameAffine(bones, at, featWorld[b])) return false; at += 12; }
            return true;
        }

        void store(YukkuriModel m, int flags, int hairLoss, int farKey, float puff, float belly, float contraction,
                   float hatShare, Vector3f hatCarry, float retention, Object bowing, Object patches,
                   int[] bodyBones, Matrix4f[] world, int[] featBones, Matrix4f[] featWorld,
                   double now, double nextRefresh, long frame) {
            model = m;
            this.flags = flags;
            this.hairLoss = hairLoss;
            this.farKey = farKey;
            this.puffAmount = puff;
            this.belly = belly;
            this.contraction = contraction;
            this.hatShare = hatShare;
            this.hatCarryX = hatCarry.x;
            this.hatCarryY = hatCarry.y;
            this.hatCarryZ = hatCarry.z;
            this.retention = retention;
            this.bowing = belly > .001f ? bowing : null;
            this.patches = patches;
            this.buildTime = now;
            this.nextRefresh = nextRefresh;
            this.lastFrame = frame;
            int needed = (bodyBones.length + featBones.length) * 12;
            if (bones.length != needed) bones = new float[needed];
            int at = 0;
            for (int b : bodyBones) { storeAffine(bones, at, world[b]); at += 12; }
            for (int b : featBones) { storeAffine(bones, at, featWorld[b]); at += 12; }
        }
    }
    private static boolean sameAffine(float[] buf, int at, Matrix4f m) {
        return buf[at] == m.m00() && buf[at + 1] == m.m01() && buf[at + 2] == m.m02()
                && buf[at + 3] == m.m10() && buf[at + 4] == m.m11() && buf[at + 5] == m.m12()
                && buf[at + 6] == m.m20() && buf[at + 7] == m.m21() && buf[at + 8] == m.m22()
                && buf[at + 9] == m.m30() && buf[at + 10] == m.m31() && buf[at + 11] == m.m32();
    }
    private static void storeAffine(float[] buf, int at, Matrix4f m) {
        buf[at] = m.m00(); buf[at + 1] = m.m01(); buf[at + 2] = m.m02();
        buf[at + 3] = m.m10(); buf[at + 4] = m.m11(); buf[at + 5] = m.m12();
        buf[at + 6] = m.m20(); buf[at + 7] = m.m21(); buf[at + 8] = m.m22();
        buf[at + 9] = m.m30(); buf[at + 10] = m.m31(); buf[at + 11] = m.m32();
    }
    private static final LinkedHashMap<YukkuriView, CoatEntry> raincoatFits = new LinkedHashMap<>(32, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<YukkuriView, CoatEntry> eldest) { return size() > MAX_COATS; }
    };
    static void leave(YukkuriView entity) { raincoatFits.remove(entity); }
    static void clearPaperFits() {
        raincoatFits.clear();
        for(var model:loadedModels){model.paperFits.clear();model.paperTentGrid=null;model.iceFits.clear();model.activeIceShell=null;model.activeCoat=null;}
    }
    static void expirePaperFits(long frame) {
        for(var model:loadedModels)model.paperFits.expireBefore(frame-1);
        if(!raincoatFits.isEmpty()){
            var byLastDraw=raincoatFits.sequencedValues();
            while(!byLastDraw.isEmpty()&&byLastDraw.getFirst().lastFrame<frame-COAT_EXPIRE_FRAMES)byLastDraw.removeFirst();
        }
    }
    PaperTent.Grid takePaperTent() {
        var grid = paperTentGrid;
        paperTentGrid = null;
        return grid;
    }
    IceShell takeIceShell() {
        var shell = activeIceShell;
        activeIceShell = null;
        return shell;
    }
    /** Wear bits (YukkuriView.visibleWear) of the body being drawn, set by the renderer until renderLiving ends. */
    private int wear;
    private SqueezeDeform.State squeezeState = SqueezeDeform.State.NONE;
    private SqueezeDeform.Frame squeezeFrame;
    private boolean squeezeCollapsed;
    private boolean squeezeCollapseGrounded;
    private float squeezeCheekFill;
    /** How far filling stands in the open mouth, 0..1. */
    private float mouthPool;
    private StruggleLimbs struggleLimbs;
    private final HangingCloth[] cloths = new HangingCloth[2];
    private static final Map<YukkuriView,StruggleLimbs.Held> struggles=new WeakHashMap<>();
    private boolean struggling;
    /** The hard things this form wears or lives in (lazy, null when none), and whether the ones worn on the head are on her this frame. */
    private RigidParts rigid;
    private boolean rigidRead,rigidWorn;
    /** What the whole picture is scaled by on top of this model's space, or null. */
    private Matrix3f stretch;
    private boolean[] strandVertices;
    private final Vector3f carriedRest=new Vector3f(),carriedSecond=new Vector3f(),keptFrom=new Vector3f();
    private final Vector3f[] keptCorners={new Vector3f(),new Vector3f(),new Vector3f()};
    void setSqueeze(SqueezeDeform.State state) { squeezeState = state == null ? SqueezeDeform.State.NONE : state; }
    void setSqueeze(SqueezeDeform.Mode mode, float amount) { squeezeState = new SqueezeDeform.State(mode, amount, 0f, 0f); }
    void setSqueezeCollapsed(boolean collapsed) { setSqueezeCollapsed(collapsed, false); }
    void setSqueezeCollapsed(boolean collapsed, boolean grounded) { squeezeCollapsed = collapsed; squeezeCollapseGrounded = collapsed && grounded; }
    void setSqueezeCheekFill(float fill) { squeezeCheekFill = Float.isFinite(fill) ? Math.clamp(fill, 0f, 1f) : 0f; }
    void setMouthPool(float fill) { mouthPool = Math.clamp(fill, 0f, 1f); }
    /** Filling is on its way out of this mouth. */
    boolean gushing() { return mouthPool > 0 || squeezeState.heave() > 0; }
    void clearSqueeze() { squeezeState = SqueezeDeform.State.NONE; squeezeCollapsed = false; squeezeCollapseGrounded = false; squeezeCheekFill = mouthPool = 0f; }
    SqueezeDeform.State squeezeState() { return squeezeState; }
    SqueezeDeform.Frame squeezeFrame() {
        if (squeezeFrame == null) {
            bodyCenterX();
            squeezeFrame = remainsSkinFrame == null ? SqueezeDeform.Frame.STANDARD
                    : new SqueezeDeform.Frame(remainsSkinFrame[2], remainsSkinFrame[5] * 0.5f);
        }
        return squeezeFrame;
    }
    private void applySqueeze(Vector3f target) {
        if (squeezeState.active()) squeezeState.warp(squeezeFrame(), target);
        if (squeezeCheekFill > 0.02f) SqueezeDeform.applyCheekPuff(squeezeFrame(), squeezeCheekFill, target);
        if (squeezeCollapsed) SqueezeDeform.applyCollapse(squeezeFrame(), target, squeezeCollapseGrounded);
    }
    boolean squeezeCollapsed() { return squeezeCollapsed; }
    /** Applies squeeze warp and death collapse without altering the accepted living subdivided cheek-puff silhouette. */
    void applyWarpAndCollapse(SqueezeDeform.Frame frame, Vector3f target) {
        if (squeezeState.active()) squeezeState.warp(frame, target);
        if (squeezeCollapsed) {
            if (squeezeCheekFill > 0.02f) SqueezeDeform.applyCheekPuff(frame, squeezeCheekFill, target);
            SqueezeDeform.applyCollapse(frame, target, squeezeCollapseGrounded);
        }
    }
    /** The posed skin of a worn wrap is prepared: overWear vertices are lifted over it as they are skinned. */
    private boolean wearClear;
    /** The raincoat's cloth, fitted once to this model; active snapshot for the body being drawn; scratch for non-entity bakes. */
    private RaincoatShell raincoat;
    private int[] raincoatBones, raincoatFeatureBones;
    private RaincoatShell.Snapshot activeCoat;
    private final RaincoatShell.Snapshot scratchCoat = new RaincoatShell.Snapshot();
    private final Matrix4f coatCarry = new Matrix4f();
    private boolean coated, junkHat;
    /** Per vertex: lies over a swaddle (overWear), lazy. */
    private boolean[] overWearVertices;
    /** Swaddle retention swelling of the body being drawn (wear bits 9-12, also after the leaf is gone), 0..1; its rest body frame, lazy. */
    private float retention;
    private Skin.RetentionFrame retentionBody;
    private float retentionCrownZ=-1;
    private final Skin.Deform retain=this::retain;
    private final Skin.Deform woundAndRetain=(index,point)->{woundDeform.deform(index,point);retain.deform(index,point);};
    private final Vector3f retainedRest=new Vector3f();
    public void setWear(int bits){wear=bits;retention=(bits>>9&15)/15f;}
    private Skin.RetentionFrame retentionBody(){
        if(retentionBody==null){var ranges=new ArrayList<Integer>();
            for(var part:parts)if(bodySurface(part.name)){ranges.add(part.start);ranges.add(part.count);}
            retentionBody=Skin.retentionFrame(restVertices,ranges.stream().mapToInt(Integer::intValue).toArray());}
        return retentionBody;
    }
    private void retain(int index,Vector3f point){
        if(rigidGroups()[index]==1)point.z+=retention*retentionCrownZ();
        else Skin.deformRetention(point,retention,retentionBody(),overWearVertex(index));
    }
    /** The crown follows the greatest rear displacement at its lower edge as one rigid piece. */
    private float retentionCrownZ(){
        if(retentionCrownZ>=0)return retentionCrownZ;
        retentionCrownZ=0;
        var point=new Vector3f();
        var groups=rigidGroups();
        for(int i=0;i<groups.length;i++)if(groups[i]==1){
            int at=i*8;
            point.set(restVertices[at],restVertices[at+1],restVertices[at+2]);
            Skin.deformRetention(point,1,retentionBody(),true);
            retentionCrownZ=Math.max(retentionCrownZ,point.z-restVertices[at+2]);
        }
        return retentionCrownZ;
    }
    private boolean overWearVertex(int index){
        if(overWearVertices==null){
            var flags=new boolean[bindings.length];
            for(var part:parts)if(overWear(part))Arrays.fill(flags,part.start,part.start+part.count,true);
            // A puffed face swaps some hair parts for their puff copies under the same name.
            for(var part:puffAttachments.values())if(overWear(part))Arrays.fill(flags,part.start,part.start+part.count,true);
            overWearVertices=flags;
        }
        return index>=0&&index<overWearVertices.length&&overWearVertices[index];
    }
    /** True when the model or its motion corrections ship this clip; otherwise rendering falls back to idle. */
    public boolean hasClip(String name) { return clips.containsKey(name); }
    // ==== contact ====
    private Moments.Frame momentFrame;
    private int rootBone = -1;
    private int rootBone() {
        if (rootBone < 0) { rootBone = 0; for (int i = 0; i < bones.length; i++) if (bones[i].name().equals("root")) { rootBone = i; break; } }
        return rootBone;
    }
    /** Root bone transform of the last posed render, in model units (16 per block). Attachments drawn
     *  outside the skinned mesh (held food, stem, delivery) follow it so whole-body motion does not detach them. */
    /** Posed forehead attachment for attached stalks, in model units (16 per block): exact skinned position and forehead rotation basis. */
    record StemFrame(Vector3f anchor, Matrix3f basis) {}
    private final Map<String, Integer> stemForeheadVertices = new HashMap<>();
    private boolean isForeheadAnchorPart(String name) {
        return bodySurface(name) || name.equals("hair_cap") || name.equals("chen_cap") || name.contains("hair_cap");
    }
    StemFrame stemFrame(YukkuriVariant variant) {
        var root = FamilyGeometry.root(variant);
        float rx = (float) root.x * 16f, ry = (float) root.y * 16f, rz = (float) root.z * 16f;
        int v = stemForeheadVertices.computeIfAbsent(variant.assetId(), key -> {
            int best = -1;
            float bestSq = Float.MAX_VALUE;
            for (var part : parts) {
                if (!isForeheadAnchorPart(part.name)) continue;
                for (int i = part.start; i < part.start + part.count; i++) {
                    int o = i * 8;
                    float dx = restVertices[o] - rx, dy = restVertices[o + 1] - ry, dz = restVertices[o + 2] - rz;
                    float sq = dx * dx + dy * dy + dz * dz;
                    if (sq < bestSq) { bestSq = sq; best = i; }
                }
            }
            return best;
        });
        var point = new Vector3f(rx, ry, rz);
        var basis = new Matrix3f();
        if (v < 0) {
            world[rootBone()].transformPosition(point);
            world[rootBone()].get3x3(basis);
            return new StemFrame(point, basis);
        }
        var bind = bindings[v];
        if (puffAmount > 0 && puffOffsets != null && puffOffsets.length >= (v + 1) * 3)
            point.add(puffAmount * puffOffsets[v * 3], puffAmount * puffOffsets[v * 3 + 1], puffAmount * puffOffsets[v * 3 + 2]);
        Skin.blend(point, new Vector3f(), bind, world);
        int feature = featureBones[v];
        if (feature >= 0) featureTransforms[feature].transformPosition(point);
        applySqueeze(point);
        var m0 = world[bind.first()].get3x3(new Matrix3f());
        if (bind.weight() > 0) {
            var m1 = world[bind.second()].get3x3(new Matrix3f());
            basis.set(m0).lerp(m1, bind.weight());
        } else {
            basis.set(m0);
        }
        if (feature >= 0) {
            var fm = featureTransforms[feature].get3x3(new Matrix3f());
            fm.mul(basis, basis);
        }
        return new StemFrame(point, basis);
    }
    public Matrix4f rootPose() { return new Matrix4f(world[rootBone()]); }
    /** The same for what sits on the face, which a tall body carries along as it bows. */
    Matrix4f facePose() { return bowing==null?rootPose():bowing.face(world[rootBone()],LivingPresentation.variants.get(id).y()*16); }
    /** Captured from the rendered lip surface before its expression patch is restored. */
    public Matrix4f mouthAttachmentPose() { return new Matrix4f(mouthAttachment); }
    /** Size of her lips against a standard adult's (LipGrip.fit). */
    float mouthFit() { return mouthFit; }

    /** An eye card of the last pose, in blocks: its upper left corner as the viewer sees it, and one of its pixels to the right and down. */
    record EyeCard(Vector3f corner, Vector3f right, Vector3f down) {}

    private final Map<String, int[]> eyeCorners = new HashMap<>();

    /** The eye card as posed (it bends and swells with the face), or null on a form without one. */
    EyeCard eyeCard(String part) {
        var at = eyeCorners.computeIfAbsent(part, this::eyeCorners);
        if (at.length == 0) return null;
        Vector3f corner = new Vector3f(), right = new Vector3f(), down = new Vector3f();
        skin(at[0], corner);
        skin(at[1], right);
        skin(at[2], down);
        right.sub(corner).div(16 * EYE_COLUMNS);
        down.sub(corner).div(16 * EYE_ROWS);
        return new EyeCard(corner.div(16), right, down);
    }

    /** Pixels of an eye tile (standards/yukkuri-library/tools/face_palette.py SLOT_SIZES). */
    private static final int EYE_COLUMNS = 15, EYE_ROWS = 12;

    /** Vertices at the upper left, upper right and lower left corner of a card's front, told by the texture on it. */
    private int[] eyeCorners(String name) {
        for (var part : parts) if (part.name.equals(name)) {
            int[] best = {-1, -1, -1};
            float[] score = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
            for (int i = part.start; i < part.start + part.count; i++) {
                float u = restVertices[i * 8 + 3], v = restVertices[i * 8 + 4];
                if (restVertices[i * 8 + 7] > -.5f) continue;
                float[] here = {u + v, v - u, u - v};
                for (int k = 0; k < 3; k++) if (here[k] < score[k]) { score[k] = here[k]; best[k] = i; }
            }
            return best[0] < 0 ? new int[0] : best;
        }
        return new int[0];
    }

    Vector3f braidMealTip() {
        var root = java.util.Arrays.stream(bones).filter(bone -> bone.name().equals("hand_right")).findFirst().orElseThrow();
        int tip = -1;
        double distance = -1;
        for (var part : parts) {
            if (!part.name.startsWith("braid_lock_tuft")) continue;
            for (int i = part.start; i < part.start + part.count; i++) {
                double d = new Vector3f(restVertices[i * 8], restVertices[i * 8 + 1], restVertices[i * 8 + 2])
                        .distanceSquared(root.x(), root.y(), root.z());
                if (d > distance) { tip = i; distance = d; }
            }
        }
        var point = new Vector3f();
        skin(tip, point);
        return point.div(16);
    }
    /** The current grip at the posed braid tuft (or clip's own {@code props.item} frame), in blocks. */
    public Matrix4f itemAttachmentPose() { return itemAttachment; }
    /** True when the currently selected clip authors its own {@code props.item} track (e.g. {@code grave_stick}). */
    public boolean hasOwnClipItem() { return ownClipItem; }
    private boolean ownClipItem;
    private void captureMouthAttachment() {
        Vector3f point=new Vector3f();
        int mouthBone=rootBone();boolean found=false;
        for(int i=0;i<bones.length;i++)if(bones[i].name().equals(LivingPresentation.mouthBone)){mouthBone=i;break;}
        var grip=new LipGrip(world[mouthBone]);
        for(var part:parts)if(part.name.equals("face_mouth"))
            for(int i=part.start;i<part.start+part.count;i++){skin(i,point);grip.include(point);found=true;}
        Vector3f center=found?grip.point():mouthPoint();
        if(pregnancyBelly>.001f)pregnancySurface.fit(center);
        center.div(16);
        // A rigid object turns with the mouth, but lip closing must not squash that object.
        mouthAttachment.translationRotate(center,grip.rotation());
        mouthFit=found?grip.fit():1;
    }
    /** Idle face distance from the root, measured from the selected mesh in blocks. */
    public float faceDepth() {
        float depth=0;
        for(var part:parts)if(part.name.equals("face_mouth"))
            for(int vertex=part.start;vertex<part.start+part.count;vertex++)depth=Math.max(depth,-vertices[vertex*8+2]/16f);
        return depth;
    }
    /** Rest skin depth in blocks, excluding hair, accessories and anatomy. */
    float bodyDepth(boolean rear) { return rear ? bodyRearDepth : bodyFrontDepth; }

    record ContactReach(double body,double accessory) {}
    private final Vector3f contactPoint = new Vector3f(), contactSecond = new Vector3f();

    double bodyReach(YukkuriView entity,double now,float partial,double x,double z) {
        float yaw=(Mth.rotLerp(partial,entity.previousBodyYaw(),entity.bodyYaw())-180)*Mth.DEG_TO_RAD;
        double cos=Mth.cos(yaw),sin=Mth.sin(yaw);
        poseContact(entity,now);
        return projectBody(x*cos+z*sin,z*cos-x*sin);
    }

    /** Project the fitted body and worn mesh toward a partner in world space, including the clip's motion. */
    ContactReach contactReach(YukkuriView entity,double now,float partial,float[] cue,Vec3 toward,boolean body,boolean accessory) {
        float yaw=Mth.rotLerp(partial,entity.previousBodyYaw(),entity.bodyYaw());
        var bearing=toward.yRot((yaw-180)*Mth.DEG_TO_RAD);
        poseContact(entity,now);
        if(cue!=null) {
            var outer=Overlays.presentation(cue);
            for(var bone:world)bone.mulLocal(outer);
        }
        double bodyReach=body?projectBody(bearing.x,bearing.z):0,accessoryReach=0;
        if(accessory)for(var part:parts)if(accessoryPart(part))
            for(int index=part.start;index<part.start+part.count;index++)
                accessoryReach=Math.max(accessoryReach,contactProjection(index,bearing.x,bearing.z));
        return new ContactReach(bodyReach,accessoryReach/16);
    }

    private void poseContact(YukkuriView entity,double now) {
        float elapsed=(float)Math.max(0,now-entity.getAnimationStartTick())/20;
        float scale=HatScale.factor(entity.subspeciesFlags());
        // Runs before renderLiving, which initializes this model's pose again before drawing.
        for(int i=0;i<pose.length;i++)System.arraycopy(defaultPose[i],0,pose[i],0,9);
        var frame = entity.bodyFrame(elapsed);
        frame.sample(clips.getOrDefault(frame.action(), clips.get("idle")), pose, rootBone());
        int hat=hatFollowBone();
        composer.world(pose,world,hat,scale,scale!=1&&hat>=0?HatGeometry.anchor():null);
    }

    private double projectBody(double x,double z) {
        double reach=0;
        for(int index:bodyFloorVertices)reach=Math.max(reach,contactProjection(index,x,z));
        return reach/16;
    }

    private double contactProjection(int index,double x,double z) {
        int v=index*8;
        contactPoint.set(restVertices[v],restVertices[v+1],restVertices[v+2]);
        Skin.blend(contactPoint,contactSecond,bindings[index],world);
        return contactPoint.x*x+contactPoint.z*z;
    }
    public static YukkuriModel get(String id) {
        YukkuriModel model = models.get(id);
        if (model == null) throw new IllegalStateException("Yukkuri resources were not loaded: " + id);
        return model;
    }

    public void renderSurfaceProp(String name,int units,float scale,PoseStack target,MultiBufferSource buffers,int light,int overlay) {
        locateSurface();
        if(woundTriangle<0)return;
        for(int i=0;i<3;i++)skin(woundTriangle+i,triangle[i]);
        var origin=new Vector3f(triangle[0]).add(triangle[1]).add(triangle[2]).div(48);
        var normal=new Vector3f(triangle[1]).sub(triangle[0]).cross(new Vector3f(triangle[2]).sub(triangle[0]));
        if(normal.lengthSquared()<1e-10)return;normal.normalize();if(normal.z>0)normal.negate();
        var right=new Vector3f(normal).cross(0,1,0);if(right.lengthSquared()<1e-10)return;right.normalize();
        var up=new Vector3f(right).cross(normal).normalize();
        var basis=new Matrix3f(right,normal,up);var rotation=new Quaternionf().setFromNormalized(basis);
        target.pushPose();target.translate(origin.x+normal.x*.002,origin.y+normal.y*.002,origin.z+normal.z*.002);target.mulPose(rotation);
        float factor=(id.startsWith("house_")?.22f:.65f)*scale;target.scale(factor,factor,factor);
        PropModels.render(name,units,target,buffers,light,overlay);target.popPose();
    }
    private void locateSurface(){
        if(woundTriangle<0){
            float x=id.startsWith("house_")?1.2f:3.6f,y=id.startsWith("house_")?1.4f:2.2f,z=id.startsWith("house_")?-1.65f:-4.8f;
            float best=Float.MAX_VALUE;
            for(var part:parts)if(bodySurface(part.name)){
                for(int first=part.start;first<part.start+part.count;first+=3){
                    float a=0,b=0,c=0;for(int i=0;i<3;i++){int v=(first+i)*8;a+=vertices[v]/3;b+=vertices[v+1]/3;c+=vertices[v+2]/3;}
                    float distance=(a-x)*(a-x)+(b-y)*(b-y)+(c-z)*(c-z);if(distance<best){best=distance;woundTriangle=first;}
                }
            }
        }
    }

    /**
     * Skins the worn-shell surface of the last render pose into one reused buffer (x, y, z in blocks), for attachments derived from the
     * body itself (CareWearRenderer): the body surface with its rump mark (a raised patch that shells must close over); the first
     * {@link #wearBodyLength()} floats are valid. The hair is not part of it: it lies over the wrap. Render thread only.
     */
    float[] posedWear(int bits) { return posedWear(bits, false); }
    /** {@code withBelly} appends the posed {@link BellySkin} corners after rendering so the cloth wraps the drawn pregnant belly. */
    float[] posedWear(int bits, boolean withBelly) {
        float drawn = retention;
        retention = (bits >> 9 & 15) / 15f;
        boolean belly = withBelly && pregnancyBelly > .001f;
        int count = 0;
        for (var part : parts) if (wornBody(part.name)) count += part.count;
        if (belly) count += bellySkin().cornerCount();
        if (wearBuffer.length < count * 3) wearBuffer = new float[count * 3];
        var point = new Vector3f(); int k = 0;
        for (var part : parts) if (wornBody(part.name))
            for (int i = part.start; i < part.start + part.count; i++) { skin(i, point); wearBuffer[k++] = point.x / 16; wearBuffer[k++] = point.y / 16; wearBuffer[k++] = point.z / 16; }
        if (belly) {
            var bs = bellySkin();
            for (int i = 0; i < bs.cornerCount(); i++) { bs.corner(i, point); wearBuffer[k++] = point.x / 16; wearBuffer[k++] = point.y / 16; wearBuffer[k++] = point.z / 16; }
        }
        wearBody = k;
        retention = drawn;
        return wearBuffer;
    }
    int wearBodyLength() { return wearBody; }

    private LeashRing leashRing, bellyRing;
    private final LeashRing.Skin leashSkin = (vertex, out) -> { skin(vertex, out); out.div(16); },
            bellySkinned = (vertex, out) -> { bellySkin().vertex(vertex, out); out.div(16); };
    /**
     * The lead's rope for the last render pose, built from this body's own skinned girth points in blocks. The ring is fitted once
     * per model from the rest mesh (the hair it must pass under included); a frame then only skins its {@link LeashRing#BINS} bins
     * and writes into the ring's own buffers. Render thread only.
     */
    LeashRing leashRing(int bits) {
        boolean pregnant = pregnancyBelly > .001f;
        var fitted = pregnant ? bellyRing : leashRing;
        if (fitted == null) {
            var body = new ArrayList<Integer>();
            var hair = new ArrayList<Integer>();
            for (var part : parts) {
                var into = bodySurface(part.name) ? body : LeashRing.hair(part.name, !part.anatomy.isEmpty()) ? hair : null;
                if (into != null) { into.add(part.start); into.add(part.count); }
            }
            var mesh = vertices;
            int[] skin = body.stream().mapToInt(Integer::intValue).toArray(), over = hair.stream().mapToInt(Integer::intValue).toArray();
            if (pregnant) {
                // The skin of a pregnant body as it is drawn, with the hair after it.
                var drawn = bellyVertices();
                mesh = Arrays.copyOf(drawn, drawn.length + vertices.length);
                System.arraycopy(vertices, 0, mesh, drawn.length, vertices.length);
                skin = new int[]{0, drawn.length / 8};
                for (int i = 0; i < over.length; i += 2) over[i] += drawn.length / 8;
            }
            fitted = LeashRing.fit(mesh, 8, skin, over);
            if (pregnant) bellyRing = fitted; else leashRing = fitted;
        }
        float drawn = retention;
        retention = (bits >> 9 & 15) / 15f;
        fitted.build(pregnant ? bellySkinned : leashSkin, 1 / 16f, CareWearRenderer.wrapOnBody(bits));
        retention = drawn;
        return fitted;
    }

    // ==== paper tent and ice ====
    private Matrix4f crownMatrix(int bone) {
        var m = new Matrix4f();
        m.scale(1 / 16f);
        if (pregnancyBelly > .001f) m.mul(crown);
        m.mul(world[bone]);
        if (retention > 0) m.translate(0, 0, retention * retentionCrownZ());
        return m.scale(16f);
    }

    private void appendTentBody(Vector3f p) {
        if (tentBodyLen + 3 > tentBodyBuf.length) tentBodyBuf = Arrays.copyOf(tentBodyBuf, Math.max(256, tentBodyBuf.length * 2));
        tentBodyBuf[tentBodyLen++] = p.x; tentBodyBuf[tentBodyLen++] = p.y; tentBodyBuf[tentBodyLen++] = p.z;
    }

    private void appendTentMesh(Vector3f p) {
        if (tentMeshLen + 3 > tentMeshBuf.length) tentMeshBuf = Arrays.copyOf(tentMeshBuf, Math.max(1024, tentMeshBuf.length * 2));
        tentMeshBuf[tentMeshLen++] = p.x; tentMeshBuf[tentMeshLen++] = p.y; tentMeshBuf[tentMeshLen++] = p.z;
    }

    private void appendTentHat(Vector3f p) {
        if (tentHatLen + 3 > tentHatBuf.length) tentHatBuf = Arrays.copyOf(tentHatBuf, Math.max(512, tentHatBuf.length * 2));
        tentHatBuf[tentHatLen++] = p.x; tentHatBuf[tentHatLen++] = p.y; tentHatBuf[tentHatLen++] = p.z;
    }

    private void appendIcePt(Vector3f p) {
        if (icePtsLen + 3 > icePtsBuf.length) icePtsBuf = Arrays.copyOf(icePtsBuf, Math.max(1024, icePtsBuf.length * 2));
        icePtsBuf[icePtsLen++] = p.x; icePtsBuf[icePtsLen++] = p.y; icePtsBuf[icePtsLen++] = p.z;
    }

    /**
     * Fits (cached per entity while its frozen pose/headwear key is unchanged) and builds the 40-triangle bevelled ice shell
     * inside the active SkinningCache window so hair and headwear are read from cached skinned vertices with zero reskinning.
     */
    private IceShell prepareIceShell(YukkuriView entity, boolean showHat, int hairLoss, JunkHeadwear junk, float partial) {
        long key = 31L * sampledClip.hashCode() + (showHat ? 1 : 0);
        key = 31 * key + hairLoss;
        key = 31 * key + entity.visibleHeadwear();
        key = 31 * key + entity.subspeciesFlags();
        key = 31 * key + wear;
        key = 31 * key + Math.round(pregnancyBelly * 64);
        var cached = iceFits.get(entity);
        IceShell.Fit fit;
        if (cached != null && cached.key == key) {
            fit = cached.fit;
        } else {
            icePtsLen = 0;
            float bodyMinY = Float.MAX_VALUE, bodyMaxY = -Float.MAX_VALUE;
            var pt = new Vector3f();
            for (int partIndex = 0; partIndex < parts.size(); partIndex++) {
                Part part = parts.get(partIndex);
                if (!part.anatomy.isEmpty() || part.face || part.name.contains("puff") || hairHidden(part, hairLoss)) continue;
                boolean isAcc = accessoryPart(part);
                if (isAcc && (!showHat || hatProp != null)) continue;
                boolean isBody = wornBody(part.name);
                boolean shrinkHat = isAcc && hatDamageDraw.fit() < .999f;
                for (int v = part.start; v < part.start + part.count; v++) {
                    skin(v, pt);
                    if (shrinkHat) pt.sub(hatDamageDraw.seat()).mul(hatDamageDraw.fit()).add(hatDamageDraw.seat());
                    pt.mul(1 / 16f);
                    if (isBody) {
                        if (pt.y < bodyMinY) bodyMinY = pt.y;
                        if (pt.y > bodyMaxY) bodyMaxY = pt.y;
                    }
                    appendIcePt(pt);
                }
            }
            if (showHat && hatProp != null && hatFollowBone() >= 0) {
                var m = crownMatrix(hatFollowBone());
                var seat = HatGeometry.anchor().div(16);
                float hatFit = hatDamageDraw.fit();
                m.translate(seat.x, seat.y, seat.z).scale(hatFit).translate(-seat.x, -seat.y, -seat.z);
                PropModels.collectTriangles(hatProp, 8, m, this::appendIcePt);
            }
            if (junk != null) {
                String prop = "junk_" + junk.id();
                var seat = PropModels.anchor(prop, id);
                if (seat != null) {
                    var m = crownMatrix(featuresBone()).mul(seat.matrix());
                    PropModels.collectTriangles(prop, 0, m, this::appendIcePt);
                }
            }
            float bodyH = bodyMaxY > bodyMinY ? bodyMaxY - bodyMinY : 0.6f;
            fit = IceShell.fit(icePtsBuf, icePtsLen, bodyH, 1 / 16f);
            if (fit == null) return null;
            iceFits.put(entity, new IceFitCache(key, fit));
        }
        long startTick = entity.coldStiffStartTick();
        float elapsedTicks = startTick <= 0 ? IceShell.GROW_TICKS
                : Math.max(0f, (float) (entity.level().getGameTime() - startTick) + partial);
        iceShell.build(fit, IceShell.growth(elapsedTicks), entity.visibleStiffCrack());
        return iceShell;
    }

    private PaperTent.Grid paperTent(YukkuriView entity, PoseStack stack, boolean showHat, int hairLoss, JunkHeadwear junk) {
        // The loose paper settles over a sampled pose while the body shivers under it. Sample the fold at 5 Hz.
        long inputs = 31L * sampledClip.hashCode() + (int)(sampledTime * 5);
        inputs = 31 * inputs + Math.round(bridgeWeight * 8);
        inputs = 31 * inputs + (showHat ? 1 : 0);
        inputs = 31 * inputs + hairLoss;
        inputs = 31 * inputs + entity.visibleHeadwear();
        inputs = 31 * inputs + entity.subspeciesFlags();
        inputs = 31 * inputs + entity.getMomentId().hashCode();
        inputs = 31 * inputs + Math.round(puffAmount * 64);
        inputs = 31 * inputs + Math.round(pregnancyBelly * 64);
        inputs = 31 * inputs + Math.round(pregnancyContraction * 64);
        inputs = 31 * inputs + Math.round(hatPhase * 64);
        Matrix4f toWall = null;
        if (wallClearance != null) {
            toWall = wallClearance.frame(stack.last().pose(), tentToWall).scale(16f);
            inputs = 31 * inputs + wallClearance.faces().hashCode();
            inputs = 31 * inputs + Double.doubleToLongBits(wallClearance.paperCeiling());
            // Camera-relative transforms introduce tiny float noise even when the entity and walls are still.
            for (int column = 0; column < 4; column++) for (int row = 0; row < 3; row++)
                inputs = 31 * inputs + Math.round(toWall.get(column, row) * 4096f);
        }
        long frame = PoseNeighbors.frame;
        var fit = paperFits.get(entity, frame);
        if (fit != null && fit.inputs == inputs) return fit.grid;
        var grid = buildPaperTent(toWall, showHat, hairLoss, junk);
        paperFits.put(entity, inputs, grid, frame);
        return grid;
    }

    private PaperTent.Grid buildPaperTent(Matrix4f toWall, boolean showHat, int hairLoss, JunkHeadwear junk) {
        tentBodyLen = tentMeshLen = tentHatLen = 0;
        boolean hasWall = toWall != null;
        Matrix4f fromWall = hasWall ? new Matrix4f(toWall).invert() : null;
        var pt = new Vector3f();
        for (int partIndex = 0; partIndex < parts.size(); partIndex++) {
            Part part = puffAmount > 0
                    ? (puffPartIndex == partIndex ? puffSurface : puffAttachments.getOrDefault(partIndex, parts.get(partIndex)))
                    : parts.get(partIndex);
            if (!part.anatomy.isEmpty() || part.face || part.name.contains("puff") || hairHidden(part, hairLoss)) continue;
            boolean isAcc = accessoryPart(part);
            if (isAcc && (!showHat || hatProp != null)) continue;
            boolean isBody = wornBody(part.name);
            boolean isLoose = WallYield.loose(part.name);
            boolean shrinkHat = isAcc && hatDamageDraw.fit() < .999f;
            for (int v = part.start; v < part.start + part.count; v++) {
                skin(v, pt);
                if (shrinkHat) pt.sub(hatDamageDraw.seat()).mul(hatDamageDraw.fit()).add(hatDamageDraw.seat());
                pt.mul(1 / 16f);
                if (hasWall && (isLoose || isAcc)) PaperTent.pressPoint(pt, toWall, fromWall, wallClearance.faces(), 0f);
                if (isBody) appendTentBody(pt);
                if (isAcc) appendTentHat(pt);
                else appendTentMesh(pt);
            }
        }
        if (showHat && hatProp != null && hatFollowBone() >= 0) {
            var m = crownMatrix(hatFollowBone());
            var seat = HatGeometry.anchor().div(16);
            float fit = hatDamageDraw.fit();
            m.translate(seat.x, seat.y, seat.z).scale(fit).translate(-seat.x, -seat.y, -seat.z);
            PropModels.collectTriangles(hatProp, 8, m, p -> {
                if (hasWall) PaperTent.pressPoint(p, toWall, fromWall, wallClearance.faces(), 0f);
                appendTentHat(p);
            });
        }
        if (junk != null) {
            String prop = "junk_" + junk.id();
            var seat = PropModels.anchor(prop, id);
            if (seat != null) {
                var m = crownMatrix(featuresBone()).mul(seat.matrix());
                PropModels.collectTriangles(prop, 0, m, p -> {
                    if (hasWall) PaperTent.pressPoint(p, toWall, fromWall, wallClearance.faces(), 0f);
                    appendTentHat(p);
                });
            }
        }
        return PaperTent.build(tentBodyBuf, tentBodyLen, tentMeshBuf, tentMeshLen, tentHatBuf, tentHatLen,
                hasWall ? wallClearance.faces() : null, toWall,
                hasWall ? wallClearance.paperCeiling() : Double.POSITIVE_INFINITY);
    }
    /** Pose the same three accessory vertices used by the authored mount, including body stretch. */
    public void renderBadge(int tier, PoseStack stack, MultiBufferSource buffers, int light, int overlay) { badgeDraw.renderBadge(tier,stack,buffers,light,overlay); }
    public static void renderDetachedBadge(String name,int tier,PoseStack stack,MultiBufferSource buffers,int light,int overlay) {
            BadgeDraw.renderDetachedBadge(name,tier,stack,buffers,light,overlay); }

    /** Splice placement-fit meshes into the base model they were authored on: a part is overwritten
     *  in place (same triangle order) or appended and redirected; flat normals are rebuilt. */
    static void applyFit(String id,JsonObject data,JsonObject fit,ModelFingerprint hash) { YukkuriModelLoader.applyFit(id,data,fit,hash); }

    /** Merge selected motion clips and the puff morph into a base model whose skeleton matches. */
    static void applyRevision(String id,JsonObject data,JsonObject revision) { YukkuriModelLoader.applyRevision(id,data,revision); }

    // ==== construction and render ====
    YukkuriModel(JsonObject data,ModelFingerprint hash) {
        sourceHash=hash;
        if(data.has("patch_source"))data.getAsJsonObject("patch_source").entrySet().forEach(e->patchSources.put(e.getKey(),e.getValue().getAsString()));
        id = data.get("id").getAsString();
        trunk = MouthPlacement.bow(id,0);
        if (data.get("format").getAsInt() != 1 || data.get("units_per_block").getAsInt() != 16)
            throw new IllegalArgumentException("Unsupported Yukkuri model format");
        vertices = floats(data.getAsJsonArray("vertices"));
        restVertices=vertices.clone();featureBones=new int[vertices.length/8];Arrays.fill(featureBones,-1);
        bones=Rig.bones(data.getAsJsonArray("bones"));
        featureTransforms=new Matrix4f[bones.length];
        world=Rig.matrices(bones.length);
        composer=new Compose(bones);
        defaultPose=Rig.values(bones.length);
        pose=new float[bones.length][9];
        JsonArray sourceBindings = data.getAsJsonArray("weights");
        bindings = new Binding[sourceBindings.size()];
        if (vertices.length != bindings.length * 8) throw new IllegalArgumentException("Invalid vertex stride");
        for (int i = 0; i < bindings.length; i++) {
            JsonArray values = sourceBindings.get(i).getAsJsonArray();
            int a = values.get(0).getAsInt(), b = values.get(1).getAsInt();
            float weight = values.get(2).getAsFloat();
            if (a < 0 || a >= bones.length || b < 0 || b >= bones.length || weight < 0 || weight > 1)
                throw new IllegalArgumentException("Invalid vertex binding");
            bindings[i] = new Binding(a, b, weight);
        }
        for (var value : data.getAsJsonArray("parts")) {
            JsonObject part = value.getAsJsonObject();
            int start = part.get("start").getAsInt(), count = part.get("count").getAsInt();
            if (start < 0 || count < 0 || count % 3 != 0 || start + count > bindings.length)
                throw new IllegalArgumentException("Invalid triangle range");
            String name = part.get("name").getAsString(), anatomy = part.get("anatomy").getAsString();
            var card = !id.startsWith("house_") && name.startsWith("face_") && anatomy.isEmpty() ? new Vector3f() : null;
            parts.add(new Part(name, start, count, anatomy, card));
            if(part.has("feature_bone")){
                int bone=part.get("feature_bone").getAsInt();if(bone<0||bone>=bones.length)throw new IllegalArgumentException("Invalid face feature bone");
                Arrays.fill(featureBones,start,start+count,bone);featureTransforms[bone]=new Matrix4f();
            }
        }
        fitted = new ClipBlend(bones, bindings, data.getAsJsonArray("parts"));
        braidClearance = BraidClearance.of(data.getAsJsonArray("parts"));
        if(data.has("puff_surface")) {
            puffOffsets=new float[vertices.length/8*3];
            JsonObject surface=data.getAsJsonObject("puff_surface");puffPartIndex=surface.get("part_index").getAsInt();
            if(puffPartIndex<0||puffPartIndex>=parts.size())throw new IllegalArgumentException("Invalid puff surface");
            puffSurface=puffPart(surface,parts.get(puffPartIndex),bindings.length);
            for(var raw:data.has("puff_attachments")?data.getAsJsonArray("puff_attachments"):new JsonArray()){
                JsonObject attachment=raw.getAsJsonObject();int index=attachment.get("part_index").getAsInt();
                if(index<0||index>=parts.size())throw new IllegalArgumentException("Invalid puff attachment");
                puffAttachments.put(index,puffPart(attachment,parts.get(index),bindings.length));
            }
            // Side locks keep their own triangles; their swing is a rest-space offset per corner.
            for(var raw:data.has("puff_offsets")?data.getAsJsonArray("puff_offsets"):new JsonArray()){
                JsonObject moved=raw.getAsJsonObject();int index=moved.get("part_index").getAsInt();
                if(index<0||index>=parts.size())throw new IllegalArgumentException("Invalid puff offsets");
                Part part=parts.get(index);float[] offsets=floats(moved.getAsJsonArray("offsets"));
                if(offsets.length!=part.count*3)throw new IllegalArgumentException("Puff offsets differ from part topology");
                System.arraycopy(offsets,0,puffOffsets,part.start*3,offsets.length);
            }
        }
        if(data.has("expression_patches"))for(var entry:data.getAsJsonObject("expression_patches").entrySet()){
            var list=new ArrayList<Patch>();for(var raw:entry.getValue().getAsJsonArray()){
                var patch=raw.getAsJsonObject();int index=patch.get("index").getAsInt();if(index<0||index>=parts.size())throw new IllegalArgumentException("Invalid expression part");
                var part=parts.get(index);float[] values=floats(patch.getAsJsonArray("vertices"));if(values.length!=part.count*8)throw new IllegalArgumentException("Expression topology differs");
                list.add(new Patch(part.start*8,values));
            }expressionPatches.put(entry.getKey(),List.copyOf(list));
        }
        // Parsing below only reads clip trees; only the top-level behavior overrides need a copy.
        JsonObject allClips=new JsonObject();
        for(var entry:data.getAsJsonObject("clips").entrySet())allClips.add(entry.getKey(),entry.getValue());
        if(data.has("behavior_clips"))for(var entry:data.getAsJsonObject("behavior_clips").entrySet())allClips.add(entry.getKey(),entry.getValue());
        if(data.has("grip")){
            var grip=data.getAsJsonObject("grip");gripBones=new int[2];gripPoints=new Vector3f[2];
            for(int i=0;i<2;i++){gripBones[i]=grip.getAsJsonArray("bones").get(i).getAsInt();
                float[] point=floats(grip.getAsJsonArray("points").get(i).getAsJsonArray());gripPoints[i]=new Vector3f(point);}
        }
        for (var entry : allClips.entrySet()) {
            JsonObject clip = entry.getValue().getAsJsonObject();
            poseClips.put(entry.getKey(), clip);
            clips.put(entry.getKey(),Clips.read(clip,bones.length));
            if(entry.getKey().equals("water_hat_flip")&&clip.has("hat_transfer")){
                var transfer=clip.getAsJsonObject("hat_transfer");
                selfHatTransfer=new HatTransfer(transfer.get("remove_ticks").getAsFloat(),transfer.get("return_ticks").getAsFloat(),
                        transfer.get("deploy_roll_degrees").getAsFloat(),transfer.get("clearance_model_units").getAsFloat(),
                        transfer.get("slide_begin").getAsFloat(),transfer.get("lower_begin").getAsFloat());
            }
            if (clip.has("puff_envelope")) puffEnvelopes.put(entry.getKey(),floats(clip.getAsJsonArray("puff_envelope")));
            if (clip.has("braid_use") && clip.get("braid_use").getAsBoolean()) braidUse.add(entry.getKey());
            if (clip.has("props")) {
                Map<String, Track> slots = new HashMap<>();
                for (var slot : clip.getAsJsonObject("props").entrySet()) {
                    var prop = slot.getValue().getAsJsonObject();String boneName = prop.get("bone").getAsString();int bone = -1;
                    for (int i = 0; i < bones.length; i++) if (bones[i].name().equals(boneName)) { bone = i; break; }
                    var keys = prop.getAsJsonArray("keys");float[][] samples = new float[keys.size()][];
                    for (int i = 0; i < samples.length; i++) { samples[i] = floats(keys.get(i).getAsJsonArray()); if (samples[i].length != 7) throw new IllegalArgumentException("Invalid prop key"); }
                    if (bone < 0 || samples.length == 0) throw new IllegalArgumentException("Invalid clip prop: " + entry.getKey());
                    slots.put(slot.getKey(), new Track(bone, 0, samples));
                }
                clipProps.put(entry.getKey(), Map.copyOf(slots));
            }
            if (clip.has("markers")) {
                Map<String, Float> markers = new HashMap<>();
                for (var marker : clip.getAsJsonObject("markers").entrySet()) if (marker.getValue().isJsonPrimitive()) markers.put(marker.getKey(), marker.getValue().getAsFloat());
                clipMarkers.put(entry.getKey(), Map.copyOf(markers));
            }
            if (clip.has("expression_spans")) {
                List<ExpressionSpan> spans = new ArrayList<>();
                for (var raw : clip.getAsJsonArray("expression_spans")) {
                    JsonArray span = raw.getAsJsonArray();
                    spans.add(new ExpressionSpan(span.get(0).getAsFloat(),span.get(1).getAsFloat(),span.get(2).getAsString()));
                }
                actionExpressions.put(entry.getKey(),List.copyOf(spans));
            }
            if (clip.has("expression_yield")) {
                var yields = new HashSet<String>();
                for (var raw : clip.getAsJsonArray("expression_yield")) yields.add(raw.getAsString());
                expressionYields.put(entry.getKey(), Set.copyOf(yields));
            }
        }
        if (!clips.containsKey("idle")) throw new IllegalArgumentException("Missing idle defaults");
        clips.get("idle").sample(0,defaultPose);
        houseNormals=id.startsWith("house_")?new HouseNormals(restVertices,parts):null;
        if(puffSurface!=null)puffNormals=new HouseNormals(restVertices,List.of(puffSurface),true);
        if(!id.startsWith("house_")){
            var skin=parts.stream().filter(part->SkinLight.lights(part.name,trunk!=null)).toList();
            if(!skin.isEmpty())skinNormals=new SkinLight(restVertices,skin.stream().map(part->new int[]{part.start,part.count}).toList(),trunk!=null);
            if(puffSurface!=null)puffSkinNormals=new SkinLight(restVertices,List.of(new int[]{puffSurface.start,puffSurface.count}),trunk!=null);
        }
        boolean[] expressionVertices=new boolean[bindings.length];
        for(var patches:expressionPatches.values())for(var patch:patches)
            Arrays.fill(expressionVertices,patch.start()/8,(patch.start()+patch.values().length)/8,true);
        woundExpressionVertices=expressionVertices;
        woundTopology=new HairWoundRenderer.Topology(parts);
        skinningCache=new SkinningCache(bindings.length,index->{
            if(expressionVertices[index])return null;
            int offset=index*8;Binding binding=bindings[index];
            return new SkinningCache.Key(restVertices[offset],restVertices[offset+1],restVertices[offset+2],
                    binding.first(),binding.second(),binding.weight(),featureBones[index],
                    puffOffsets==null?0:puffOffsets[index*3],puffOffsets==null?0:puffOffsets[index*3+1],
                    puffOffsets==null?0:puffOffsets[index*3+2]);
        });
        quadFourth=new int[bindings.length];Arrays.fill(quadFourth,-1);quadRotation=new byte[bindings.length];
        for(var part:parts){
            if(bodySurface(part.name)||part.name.startsWith("face_")||!part.anatomy.isEmpty()||part.name.contains("puff"))continue;
            for(int first=part.start;first+5<part.start+part.count;first+=3){
                boolean rigid=true;
                for(int i=first;i<first+6;i++){
                    if(expressionVertices[i]||!bindings[first].equals(bindings[i])||featureBones[first]!=featureBones[i]){rigid=false;break;}
                    for(int k=5;k<8;k++)if(restVertices[first*8+k]!=restVertices[i*8+k])rigid=false;
                }
                if(!rigid)continue;
                int shared=0,missing=-1,fourth=-1;
                for(int i=0;i<3;i++){
                    boolean found=false;for(int j=3;j<6;j++)if(sameCorner(first+i,first+j)){found=true;break;}
                    if(found)shared++;else missing=i;
                }
                if(shared!=2)continue;
                for(int j=3;j<6;j++)if(!sameCorner(first,first+j)&&!sameCorner(first+1,first+j)&&!sameCorner(first+2,first+j))fourth=first+j;
                if(fourth<0||!coplanarPair(first,fourth))continue;
                quadFourth[first]=fourth;quadRotation[first]=(byte)((missing+2)%3);first+=3;
            }
        }
        boolean[] bodyVertices=new boolean[bindings.length];
        for(var part:parts)if(bodySurface(part.name))
            Arrays.fill(bodyVertices,part.start,part.start+part.count,true);
        bodyFloorVertices=skinningCache.uniqueIndices(index->bodyVertices[index]);
        float front=0,rear=0;
        for(int index:bodyFloorVertices) {
            float z=restVertices[index*8+2]/16;
            front=Math.max(front,-z);
            rear=Math.max(rear,z);
        }
        bodyFrontDepth=front;bodyRearDepth=rear;
        for(var part:parts)cacheHairVisibility(part,expressionVertices);
        for(var part:puffAttachments.values())cacheHairVisibility(part,expressionVertices);
        if(puffSurface!=null)cacheHairVisibility(puffSurface,expressionVertices);
    }

    private boolean coplanarPair(int first,int fourth){
        int a=first*8,b=(first+1)*8,c=(first+2)*8,d=fourth*8;
        var ab=new Vector3f(restVertices[b]-restVertices[a],restVertices[b+1]-restVertices[a+1],restVertices[b+2]-restVertices[a+2]);
        var ac=new Vector3f(restVertices[c]-restVertices[a],restVertices[c+1]-restVertices[a+1],restVertices[c+2]-restVertices[a+2]);
        var n=new Vector3f(ab).cross(ac);float length=n.length();if(length<1e-8f)return false;
        float distance=n.x*(restVertices[d]-restVertices[a])+n.y*(restVertices[d+1]-restVertices[a+1])+n.z*(restVertices[d+2]-restVertices[a+2]);
        if(Math.abs(distance)>length*1e-5f)return false;
        int e=(first+3)*8,f=(first+4)*8,g=(first+5)*8;
        ab.set(restVertices[f]-restVertices[e],restVertices[f+1]-restVertices[e+1],restVertices[f+2]-restVertices[e+2]);
        ac.set(restVertices[g]-restVertices[e],restVertices[g+1]-restVertices[e+1],restVertices[g+2]-restVertices[e+2]);
        return ab.cross(ac).dot(n)>0;
    }

    private boolean sameCorner(int a,int b){
        for(int k=0;k<8;k++)if(restVertices[a*8+k]!=restVertices[b*8+k])return false;
        return true;
    }

    private Part puffPart(JsonObject source,Part original,int vertexCount){
        int start=source.get("start").getAsInt(),count=source.get("count").getAsInt();
        float[] offsets=floats(source.getAsJsonArray("offsets"));
        if(start<0||count<0||count%3!=0||start+count>vertexCount||offsets.length!=count*3)throw new IllegalArgumentException("Invalid puff mesh range");
        System.arraycopy(offsets,0,puffOffsets,start*3,offsets.length);
        return new Part(original.name,start,count,original.anatomy,original.cardNormal);
    }

    BadgeDraw.Mount badgeMount(){return badgeMount;}
    static BadgeDraw.DetachedMount detachedBadge(String name){return detachedBadges.get(name);}
    String id(){return id;}
    List<Part> parts(){return parts;}
    float[] restVertices(){return restVertices;}
    Vector3f normal(){return normal;}
    Vector3f edge(){return edge;}
    float[] vertices(){return vertices;}
    Vector3f[] triangle(){return triangle;}
    Bone[] bones(){return bones;}
    Matrix4f[] world(){return world;}
    float[][] pose(){return pose;}
    /** Whether {@code bone} is {@code ancestor} or hangs under it. */
    boolean descends(int bone,int ancestor){return Rig.descends(bones,bone,ancestor);}
    static float[] floats(JsonArray values) {return Rig.floats(values);}

    public void render(String action, float elapsed, PoseStack stack, VertexConsumer buffer, int light, int overlay) {
        render(action, elapsed, stack, buffer, light, overlay, true, Behaviors.IDLE, 0);
    }

    public void render(String action, float elapsed, PoseStack stack, VertexConsumer buffer, int light, int overlay,
            boolean accessory, String behavior, float behaviorTicks) {
        render(action,elapsed,stack,buffer,light,overlay,accessory,behavior,behaviorTicks,0);
    }
    public void render(String action, float elapsed, PoseStack stack, VertexConsumer buffer, int light, int overlay,
            boolean accessory, String behavior, float behaviorTicks,int hairLoss) {
        render(action, elapsed, stack, buffer, light, overlay, accessory, behavior, behaviorTicks, hairLoss,
                null, PoseBridge.Mode.OFF, 0);
    }
    private void render(String action, float elapsed, PoseStack stack, VertexConsumer buffer, int light, int overlay,
            boolean accessory, String behavior, float behaviorTicks, int hairLoss, YukkuriView entity, PoseBridge.Mode mode, float partial) {
        rigidWorn=false;
        for(int i=0;i<pose.length;i++)System.arraycopy(defaultPose[i],0,pose[i],0,9);
        String selected=action;
        if(gripBones!=null&&(action.equals("idle")||action.equals("waddle"))){
            if(behavior.equals(Behaviors.HOUSE_PICKUP)||behavior.equals(Behaviors.HOUSE_DEPOSIT)||behavior.equals(Behaviors.HOUSE_CARRY))selected=behavior;
            else if(behavior.equals(Behaviors.HOUSE_CRAWL))selected="house_crawl";
        }
        // House work has an authored, synchronized pause before the next crawl.
        // A moving body keeps its locomotion; these clips never move the real entity.
        if(gripBones!=null&&!action.equals("waddle")&&!action.equals(YukkuriAction.SNEEZE_C.id())&&behavior.startsWith(Behaviors.HOUSE_PREFIX)&&clips.containsKey(behavior))selected=behavior;
        // Digging scrapes only while it stands at the face; walking between faces keeps the walk.
        if(behavior.equals(Behaviors.SHELTER_DIG)&&action.equals("idle")&&clips.containsKey(behavior))selected=behavior;
        if(gripBones!=null&&(behavior.equals(Behaviors.HOUSE_SLEEP)||behavior.equals(Behaviors.HOUSE_HIDE))&&action.equals("idle"))selected="sleep";
        // Ecology state is more specific than the shared base action: care must never collapse
        // into ordinary nuzzling, and early learning keeps its low crawl/short-hop rig.
        if (behavior.equals(Behaviors.NEWBORN_CRAWL) || ToiletPresentation.authored(behavior)) selected=behavior;
        // Harvesting and folding the leaves of a swaddle reuse the bedding clips.
        if (behavior.equals(Behaviors.LEAF_SWADDLE_HARVEST)) selected=Behaviors.NEST_HARVEST;
        else if (behavior.equals(Behaviors.LEAF_SWADDLE_FOLD)) selected=Behaviors.NEST_PRESS;
        // A transfer already chose its clip and clock. The old carry pose folds both locks by 52 degrees
        // (Marisa's left lock is ordinary hair) and tilts the child independently of the live contact.
        boolean liftClip=action.equals(YukkuriAction.BRAID_CRADLE_LIFT.id())||action.equals(YukkuriAction.MOUTH_BITE_HOLD.id())
                ||action.equals(YukkuriAction.BE_CRADLED.id());
        if(behavior.equals(Behaviors.HAT_WALK)||
                !liftClip&&(behavior.equals(Behaviors.BOAT_CARRY_YOUNG)||behavior.equals(Behaviors.BOAT_BE_CARRIED)||behavior.equals(Behaviors.BOAT_PREPARE_CARRY)||behavior.equals(Behaviors.BOAT_RELEASE_CARRY))
                ||behavior.equals(Behaviors.NEST_HARVEST)||behavior.equals(Behaviors.NEST_PLACE)||behavior.equals(Behaviors.NEST_SPREAD)||behavior.equals(Behaviors.NEST_PRESS))selected=behavior;
        if(carrying&&gripBones!=null&&(selected.equals("idle")||selected.equals("waddle")))selected="house_carry";
        gripping=carrying||selected.equals("house_pickup")||selected.equals("house_deposit")||selected.equals("house_carry");
        // Legacy idle cues suppress ordinary root clips. Authored sukkiri and anatomy clips keep their own clocks.
        boolean authoredAdult = action.startsWith("anatomy_")||YukkuriAction.sukkiri(action);
        if (adultStatePose && !authoredAdult) selected="idle";
        float adultTime = adultStatePose ? (authoredAdult ? elapsed : 0)
                : selected.equals(action) ? elapsed : behaviorTicks/20f;
        float tempo = 1;
        if (momentFrame != null && !adultStatePose && selected.equals(action)) {
            selected = momentFrame.clip();
            tempo = momentFrame.tempo();
            adultTime = momentFrame.seconds()*tempo;
        }
        sampledClip = clips.containsKey(selected) ? selected : "idle";
        Clip drawn = clips.get(sampledClip);
        var frame = mode == PoseBridge.Mode.OFF ? new Clips.Frame(sampledClip, adultTime)
                : entity.bodyFrame(sampledClip, elapsed, adultTime);
        frame.sample(drawn, pose, rootBone());
        takeCare(drawn, frame.seconds());
        adultTime = frame.seconds();
        sampledTime = drawn.time(adultTime);
        float intensity = 1;
        if (momentFrame != null && !adultStatePose && selected.equals(momentFrame.clip())) {
            intensity = momentFrame.intensity();
            Intensity.apply(pose, defaultPose, intensity);
        }
        if (selected.equals("house_carry") && action.equals("waddle")) {
            // Walking owns the body; the carry clip retains the two closed locks.
            sampledClip = "waddle";
            drawn = clips.get(sampledClip);
            drawn.sample(elapsed, pose);
            sampledTime = drawn.time(elapsed);
            tempo = 1;
            intensity = 1;
        }
        float[] envelope = puffEnvelopes.get(sampledClip);
        puffAmount = envelope != null && puffSurface != null ? puffEnvelope(envelope, sampledTime) : 0;
        // Those contact meshes have no puff morph bindings. Suppress even a puff fading out of the last clip.
        boolean allowPuff = !gripping && !drawingSurfaceMarks && woundDisplay == null;
        bridgeWeight = 1;
        bridgeFrom = null;
        PoseBridge.State bridge = null;
        boolean measure = false, trial = false;
        if (mode != PoseBridge.Mode.OFF) {
            long tick = entity.level().getGameTime();
            bridge = PoseBridge.history(entity, pose, tick);
            bridge.boundsFrame = -1;
            boolean near = PoseNeighbors.near;
            // A solver in an external frame can move the skin even under a common rigid bone transform.
            boolean constrained = wallClearance != null && wallClearance.presses() || dishTarget != null || wear != 0 || delivery != null || pregnancyBelly > 0
                    || woundDisplay != null || drawingSurfaceMarks || holdingItem || mouthHolding || gripping || braidPose.active()
                    || care != null || Float.isFinite(bowTo) || !bridge.bow.held().upright() || Float.isFinite(boardingPitch) || carryLean > 0
                    || carryCurlLeft > 0 || carryCurlRight > 0 || carryLoad > 0 || carryCheeks > 0 || stashCheeks > 0 || hatInBraid > 0
                    || entity.isPassenger() || entity.isVehicle() || !ContactBounds.uniformFrame(stack.last().pose())
                    || braidClearance != null && (puffAmount > 0 || hatScale != 1);
            // Replacement and damaged hats emit additional surfaces outside the ordinary skinned parts.
            measure = near && !constrained
                    && hatProp == null && Headwear.visualJunk(entity.visibleHeadwear()) == null
                    && hatDamageDraw.level() == 0 && hatDamageDraw.fit() == 1 && puffAmount == 0;
            trial = measure && PoseNeighbors.complete && fitted.keepPuff(false) && hatScale == 1;
            boolean external = constrained || near && !trial;
            bridge.sample(mode, sampledClip, drawn.loop, sampledTime * 20, tempo, intensity, (double)tick + partial, puffAmount, fitted, external);
            bridgeWeight = bridge.weight;
            bridgeFrom = bridge.fromClip;
            if (!allowPuff) bridge.puff = 0;
            puffAmount = bridge.puff;
        }
        else if (!allowPuff) puffAmount = 0;
        holdBelly();
        if(reproductiveAnatomy!=null&&reproductiveAmount>0&&delivery==null) {
            Clip extend=clips.get("anatomy_"+reproductiveAnatomy+"_extend");
            if(extend!=null)Overlays.extendAnatomy(bones,pose,extend,reproductiveAmount);
        }
        if(carryLoad>0&&selected.equals("waddle")){
            Overlays.gait(pose,defaultPose,carryLoad);
        }
        float cheeks=Math.max(carryCheeks,stashCheeks);
        if(cheeks>0){
            // Babies or stashed food in the mouth fill her out like the puff clip's held root swell, more with each one (up to 1.2 wide at three).
            Overlays.cheeks(pose[rootBone()],cheeks);
        }
        if(carrying&&gripBones!=null&&!selected.equals("house_pickup")&&!selected.equals("house_deposit")&&!selected.equals("house_carry")){
            // Carry survives interruption; only the lock joints override another body action.
            for(Track track:clips.get("house_carry").tracks)if(track.bone==gripBones[0]||track.bone==gripBones[1])track.sample(0,pose[track.bone]);
        }
        float hold=braidHoldShare(selected,clips.getOrDefault(selected,clips.get("idle")).time(adultTime));
        if(hold>0){
            // Her braid keeps the held item: only the braid chain takes the hold pose, so the body clip's walking,
            // sitting and rowing stay untouched (the house_carry locks work the same way). Handing over, it blends.
            for(Track track:clips.get(heldClip()).tracks)if(bones[track.bone].name().startsWith("hand_right")){
                float[] target=pose[track.bone];
                if(hold>=1){track.sample(0,target);continue;}
                System.arraycopy(target,0,heldPose,0,9);track.sample(0,heldPose);
                for(int k=track.offset;k<track.offset+3;k++)target[k]+=(heldPose[k]-target[k])*hold;
            }
        }
        boolean slowChew = behavior.equals(Behaviors.CHEW_GRUDGE) || behavior.equals(Behaviors.CHEW_RELUCTANT);
        // Plucking grass with the mouth is biting work too: the mouth opens and closes over each blade like a meal's chew.
        if (slowChew || behavior.equals(Behaviors.TAKE_FOOD) || behavior.equals(Behaviors.CHEW) || behavior.equals(Behaviors.FAMILY_CHEW) || behavior.equals(Behaviors.SING)
                || behavior.equals(Behaviors.NEST_HARVEST) || behavior.equals(Behaviors.LEAF_SWADDLE_HARVEST)) {
            float period = LivingPresentation.chewPeriod * (slowChew ? 1.6f : 1f);
            float wave = (float)(.5 + .5 * Math.sin(behaviorTicks * Math.PI * 2 / period));
            for (int i=0; i<bones.length; i++) if (bones[i].name.equals(LivingPresentation.mouthBone))
                pose[i][7] *= LivingPresentation.mouthMinimum + (LivingPresentation.mouthMaximum - LivingPresentation.mouthMinimum) * wave;
        }
        else if(carryMouth>0){
            for(int i=0;i<bones.length;i++)if(bones[i].name.equals(LivingPresentation.mouthBone))pose[i][7]*=1+.3f*carryMouth;
        }
        else if(mouthHolding){
            for(int i=0;i<bones.length;i++)if(bones[i].name.equals(LivingPresentation.mouthBone))pose[i][7]*=LipGrip.HELD_HEIGHT;
        }
        if(!hatMotion.isEmpty()){
            WornHatGeometry.applyMotion(pose,id,hatPhase,hatMotion.equals("HAT_RETURN"));
        }
        if(entity!=null){
            long shake=entity.shellShake();
            if(shake!=0L){
                int duration=(int)(shake&63L);
                long end=shake>>>6;
                float left=(float)(end-(entity.level().getGameTime()+partial));
                if(duration>0&&left>0f&&left<=duration){
                    int sb=shellBone();
                    if(sb>=0){
                        float fade=left/duration,age=duration-left;
                        float wave=(float)Math.sin(age*2.15f)*fade;
                        pose[sb][0]+=(float)Math.sin(age*2.9f)*fade*.25f;
                        pose[sb][3]+=wave*3.8f;
                        pose[sb][5]+=wave*5.2f;
                    }
                }
            }
        }
        if(Float.isFinite(boardingPitch)){
            Overlays.boarding(pose[rootBone()],boardingPitch,boardingRoll,boardingSquash,boardingYaw);
        }
        var says=entity==null?null:bodyMotion(entity,partial);
        if(says!=null)bodyLanguage.lay(says,pose);
        if(entity!=null||squeezeCollapsed)applyStruggleLayer(entity,stack,partial,accessory);
        composeWorld();
        bowing=pregnancyBelly<=.001f?trunk:delivery==null?MouthPlacement.bow(id,pregnancyBelly):null;
        if(care!=null&&care.mouth!=null&&trunk==null&&drawn.pair.approach()!=null){
            Overlays.overRim(contact,pose,world,rootBone(),care.mouth,drawn.pair.approach().near(sampledTime));
        }
        if(carryLean>0&&care==null&&!Float.isFinite(boardingPitch)){
            Overlays.carryLean(contact,pose,world,rootBone(),carryLean);
        }
        if(bowing!=null)bow(selected,bridge==null?null:bridge.bow,entity==null?0:entity.level().getGameTime()+(double)partial);
        if(!tailCurlChecked){tailCurlChecked=true;tailCurl=CarryTailCurl.of(this);}
        if(tailCurl!=null){if(carryCurlLeft>0||carryCurlRight>0)tailCurl.pose(world,carryCurlLeft,carryCurlRight);else tailCurl.clear();}
        hairDrawn=null;
        if(entity!=null)simulateHair(entity,stack,partial);
        if(pregnancyBelly>.001f)rideBelly();
        pushHat(stack);
        if(braidPose.active())braidPose.pose();
        if(pregnancyBelly>.001f)rideBraid(braidUse.contains(selected));
        itemAttachment=null;
        var selectedProps=clipProps.get(selected);
        ownClipItem=selectedProps!=null&&selectedProps.containsKey("item");
        if(attachItem||ownClipItem){
            // A clip with its own grip keys poses the item itself (opened for every body, braided or not, e.g. grave_stick);
            // otherwise the hold's own grip on the tuft carries it, wherever the braid is.
            boolean own=ownClipItem;String from=own?selected:heldClip();
            var props=clipProps.get(from);var prop=props==null?null:props.get("item");
            if(prop!=null){
                var heldProps=own&&hold>0?clipProps.get(heldClip()):null;var grip=heldProps==null?null:heldProps.get("item");
                itemAttachment=Overlays.item(bones,world,prop,grip,clips.get(from).time(own?adultTime:0),hold);
                if(!own&&pregnancyBelly>.001f)itemAttachment.translateLocal(braidPose.tipLift().div(16));
            }
        }
        Compose.features(bones,world,featureTransforms,featureParentInverse);
        if (dishTarget != null) {
            boolean drinking = behavior.equals(Behaviors.DRINK);
            float progress = Math.clamp((behaviorTicks - bowTicks) / DishFit.firstContact(ClipMarkers.of(drinking ? "drink" : "eat").length(), drinking), 0, 1);
            dishFit.begin(dishTarget, mouthPoint(), dishRimWidth, progress);
            for (var part : parts) if (part.name.equals("face_mouth")) {
                for (int i = part.start; i < part.start + part.count; i += 3) {
                    if (vertices[i * 8 + 7] >= -.15f) continue;
                    for (int j = 0; j < 3; j++) skin(i + j, triangle[j]);
                    dishFit.lipTriangle(triangle[0], triangle[1], triangle[2]);
                }
            }
            if (dishTarget.y > 0) for (var part : parts) if (bodySurface(part.name) || part.name.equals("face_mouth")) {
                for (int i = part.start; i < part.start + part.count; i += 3) {
                    for (int j = 0; j < 3; j++) skin(i + j, triangle[j]);
                    dishFit.rimTriangle(triangle[0], triangle[1], triangle[2]);
                }
            }
            if (dishTarget.y > 0) for (int index : bodyFloorVertices) {
                skin(index, triangle[0]);
                dishFit.sole(triangle[0]);
            }
            pressingDish = true;
        }
        // Contact solvers above change the bones repeatedly. Cache only after the final pose.
        skinningCache.begin();
        poseRigid(accessory);
        try {
            boolean locks=gripping||braidPose.active()||holdingItem||braidUse.contains(selected);
            boolean tails=carryCurlLeft>0||carryCurlRight>0;
            solveWallAndWear(stack,locks,tails);
            ContactBounds observe = measure ? bridge.bounds : null;
            if (observe != null) observe.clear();
            if (bridgeWeight < 1 && !bridge.contactFit && !bridge.releaseAll) {
                boolean clear = braidClearance == null || braidClearance.clear(fittedSkin, PoseNeighbors.basis);
                if (clear && trial) {
                    posedBounds(observe, accessory, hairLoss);
                    observe.place(PoseNeighbors.basis);
                    clear = PoseNeighbors.separate(observe);
                    if (clear) observe = null; // The tested bounds already describe the draw.
                }
                if (!clear) {
                    if(says!=null)bodyLanguage.lift(says,pose);
                    bridge.takeContactFrame(fitted);
                    if(says!=null)bodyLanguage.lay(says,pose);
                    bridgeWeight = bridge.weight;
                    if (!allowPuff) bridge.puff = 0;
                    puffAmount = bridge.puff;
                    holdBelly();
                    composeWorld();
                    if(bowing!=null)bow(selected,bridge.bow,entity.level().getGameTime()+(double)partial);
                    if(pregnancyBelly>.001f){rideBelly();rideBraid(braidUse.contains(selected));}
                    if (hairDrawn != null) for (int i = 0; i < hairSims.length; i++) hairSims[i].apply(hairDrawn.states[i], world);
                    pushHat(stack);
                    Compose.features(bones,world,featureTransforms,featureParentInverse);
                    skinningCache.begin();
                    poseRigid(accessory);
                    solveWallAndWear(stack,locks,tails);
                    if (observe != null) observe.clear();
                }
            }
            prepareRaincoat(entity,stack,accessory,hairLoss,partial);
            renderPosed(action,stack,buffer,light,overlay,accessory,hairLoss,observe);
            if(entity!=null&&PetTouchClient.touched(entity))meetHand(entity,stack,accessory,hairLoss,partial);
            if(entity!=null&&HeldHands.holds(entity))meetHolder(entity,stack,accessory,partial);
            if(entity!=null&&(wear&CareWearRenderer.PAPER_COVER)!=0)
                paperTentGrid=paperTent(entity,stack,accessory,hairLoss,Headwear.visualJunk(entity.visibleHeadwear()));
            activeIceShell=entity!=null&&entity.visibleStiff()
                    ? prepareIceShell(entity,accessory,hairLoss,Headwear.visualJunk(entity.visibleHeadwear()),partial) : null;
            if (observe != null) observe.place(PoseNeighbors.basis);
            if (measure) bridge.boundsFrame = PoseNeighbors.frame;
        } finally {
            skinningCache.end();
        }
    }

    /** Points of the surface a hand can rest on: every corner once, and points along the edges longer than {@link #TOUCH_STEP}. */
    private record TouchPoint(int part, int from, int to, float share) {}
    private static final float TOUCH_STEP = 1.2f;
    private List<TouchPoint> touchPoints;
    private float[] touchBuffer = new float[0];
    private List<TouchPoint> touchPoints() {
        if (touchPoints != null) return touchPoints;
        touchPoints = new ArrayList<>();
        var seen = new HashSet<Long>();
        for (int p = 0; p < parts.size(); p++) {
            var part = parts.get(p);
            if (part.face || !part.anatomy.isEmpty() || part.name.contains("puff")) continue;
            for (int first = part.start; first < part.start + part.count; first += 3) for (int c = 0; c < 3; c++) {
                int a = first + c, b = first + (c + 1) % 3;
                float dx = restVertices[b*8]-restVertices[a*8], dy = restVertices[b*8+1]-restVertices[a*8+1], dz = restVertices[b*8+2]-restVertices[a*8+2];
                int steps = Math.max(1, (int) Math.ceil(Math.sqrt(dx*dx+dy*dy+dz*dz) / TOUCH_STEP));
                for (int s = 0; s < steps; s++) {
                    float share = (float) s / steps;
                    long x = Math.round((restVertices[a*8]+dx*share)*16), y = Math.round((restVertices[a*8+1]+dy*share)*16), z = Math.round((restVertices[a*8+2]+dz*share)*16);
                    if (seen.add((x & 0xFFFF) << 32 | (y & 0xFFFF) << 16 | z & 0xFFFF)) touchPoints.add(new TouchPoint(p, a, b, share));
                }
            }
        }
        return touchPoints;
    }
    /** Lays the hand that touches this body on what has just been drawn of it. */
    private void meetHand(YukkuriView entity, PoseStack stack, boolean accessory, int hairLoss, float partial) {
        var view = stack.last().pose();
        var points = touchPoints();
        if (touchBuffer.length < points.size() * 3) touchBuffer = new float[points.size() * 3];
        boolean dress = PetTouchClient.ornament(entity);
        var low = new Vector3f(Float.POSITIVE_INFINITY);
        var high = new Vector3f(Float.NEGATIVE_INFINITY);
        int count = 0, last = -1;
        boolean skip = false, worn = false;
        for (var at : points) {
            if (at.part != last) {
                last = at.part;
                var part = parts.get(last);
                worn = accessoryPart(part);
                skip = worn && !accessory || hairHidden(part, hairLoss) || dress && !worn;
            }
            if (skip) continue;
            var point = triangle[0];
            skin(at.from, point);
            if (at.share > 0) {
                skin(at.to, triangle[1]);
                point.lerp(triangle[1], at.share);
            }
            view.transformPosition(point.div(16));
            if (dress) { low.min(point); high.max(point); }
            touchBuffer[count*3] = point.x; touchBuffer[count*3+1] = point.y; touchBuffer[count*3+2] = point.z;
            count++;
        }
        var mark = dress ? low.add(high).div(2) : view.transformPosition(mouthPoint().div(16));
        PetTouchClient.meet(entity, new HandTouch.Surface(touchBuffer, count), touchFrame(view), mark, new Matrix4f(view).scale(1/16f), partial);
    }
    /** The body's own frame as it is drawn. */
    private HandTouch.Frame touchFrame(Matrix4f view) {
        var frame = new Matrix4f(view).scale(1/16f).mul(world[rootBone()]);
        var middle = frame.transformPosition(new Vector3f(bodyCenterX()*16, bodyCenterY()*16, remainsSkinFrame == null ? 0 : remainsSkinFrame[1]));
        var left = frame.transformDirection(new Vector3f(1, 0, 0));
        var up = frame.transformDirection(new Vector3f(0, 1, 0));
        var back = frame.transformDirection(new Vector3f(0, 0, 1));
        float w = left.length()*bodyHalfWidth()*16, h = up.length()*bodyHalfHeight()*16, d = back.length()*bodyHalfDepth()*16;
        return new HandTouch.Frame(middle, left.normalize(), up.normalize(), back.normalize(), w, h, d);
    }

    /** Points of the skin (first) and of what is worn over it, the middles of wide faces included: a corner, the way to its neighbours. */
    private record HoldPoint(int part, int first, float b, float c) {}
    private static final float HOLD_STEP = 1;
    private List<HoldPoint> holdPoints;
    private float[] holdBuffer;
    private List<HoldPoint> holdPoints() {
        if (holdPoints != null) return holdPoints;
        holdPoints = new ArrayList<>();
        var seen = new HashSet<Long>();
        for (boolean worn : new boolean[]{false, true}) for (int p = 0; p < parts.size(); p++) {
            var part = parts.get(p);
            if (part.face || !part.anatomy.isEmpty() || part.name.contains("puff") || !(worn ? accessoryPart(part) : bodySurface(part.name))) continue;
            for (int first = part.start; first < part.start + part.count; first += 3) {
                float longest = 0;
                for (int c = 0; c < 3; c++) {
                    int a = (first + c) * 8, b = (first + (c + 1) % 3) * 8;
                    float dx = restVertices[b]-restVertices[a], dy = restVertices[b+1]-restVertices[a+1], dz = restVertices[b+2]-restVertices[a+2];
                    longest = Math.max(longest, dx*dx+dy*dy+dz*dz);
                }
                int n = Math.max(1, (int) Math.ceil(Math.sqrt(longest) / HOLD_STEP));
                for (int i = 0; i <= n; i++) for (int j = 0; j <= n - i; j++) {
                    float b = i / (float) n, c = j / (float) n, a = 1 - b - c;
                    long x = Math.round(16*(a*restVertices[first*8]+b*restVertices[first*8+8]+c*restVertices[first*8+16])), y = Math.round(16*(a*restVertices[first*8+1]+b*restVertices[first*8+9]+c*restVertices[first*8+17])),
                            z = Math.round(16*(a*restVertices[first*8+2]+b*restVertices[first*8+10]+c*restVertices[first*8+18]));
                    if (seen.add((x & 0xFFFF) << 32 | (y & 0xFFFF) << 16 | z & 0xFFFF)) holdPoints.add(new HoldPoint(p, first, b, c));
                }
            }
        }
        holdBuffer = new float[holdPoints.size() * 3];
        return holdPoints;
    }
    /** Lays the hands that hold this body on what has just been drawn of it and of what it wears. */
    private void meetHolder(YukkuriView entity, PoseStack stack, boolean accessory, float partial) {
        var view = stack.last().pose();
        int count = 0, skin = -1, last = -1;
        for (var at : holdPoints()) {
            boolean worn = accessoryPart(parts.get(at.part));
            if (worn && skin < 0) skin = count;
            if (worn && !accessory) break;
            if (at.first != last) for (int c = 0; c < 3; c++) skin(at.first + c, triangle[c]);
            last = at.first;
            var point = view.transformPosition(measured.set(triangle[0]).mul(1 - at.b - at.c).fma(at.b, triangle[1]).fma(at.c, triangle[2]).div(16));
            holdBuffer[count*3] = point.x; holdBuffer[count*3+1] = point.y; holdBuffer[count*3+2] = point.z;
            count++;
        }
        HeldHands.meet(entity, new HandTouch.Surface(holdBuffer, skin < 0 ? count : skin), new HandTouch.Surface(holdBuffer, count), touchFrame(view),
                new Matrix4f(view).scale(1/16f), struggleLimbs().covered(hangingCloth(accessory)), partial);
    }
    private final Vector3f measured = new Vector3f();

    private void solveWallAndWear(PoseStack stack, boolean locks, boolean tails) {
        wallTurns=null;
        if(wallClearance!=null){
            if(!wallYieldChecked){
                wallYieldChecked=true;int n=parts.size();var names=new String[n];var starts=new int[n];var counts=new int[n];
                for(int i=0;i<n;i++){names[i]=parts.get(i).name;starts[i]=parts.get(i).start;counts[i]=parts.get(i).count;}
                wallYield=WallYield.of(id,bones,bindings,restVertices,names,starts,counts);
            }
            if(wallYield!=null){
                // Working locks (house grip, braid reach/hold/use) and tails cradling a child keep their pose and their shape.
                wallYield.solve(fittedSkin,world,wallClearance.frame(stack.last().pose(),wallFrame),wallClearance.faces(),
                        kind->kind.equals("lock")&&locks||kind.equals("tail")&&tails);
                wallTurns=wallYield;
            }
        }
        // A swaddle or leaf lies under the hair: read the final posed skin before any hair is drawn (CareWearRenderer.clearHair).
        wearClear=false;
        if(wear!=0)wearClear=CareWearRenderer.prepareClearance(this,wear);
    }

    private void ensureRaincoat() {
        if(raincoat!=null)return;
        raincoat=new RaincoatShell(restVertices,8,parts.stream()
                .map(part->new RaincoatShell.Part(part.name,part.start,part.count,accessoryPart(part),!part.anatomy.isEmpty())).toList(),bindings);
        var bodySet=new java.util.TreeSet<Integer>();
        var featSet=new java.util.TreeSet<Integer>();
        bodySet.add(rootBone());
        for(int v:raincoat.sampledVertices()){
            var b=bindings[v];
            bodySet.add(b.first());
            if(b.weight()>0)bodySet.add(b.second());
            int f=featureBones[v];
            if(f>=0&&featureTransforms[f]!=null)featSet.add(f);
        }
        raincoatBones=bodySet.stream().mapToInt(Integer::intValue).toArray();
        raincoatFeatureBones=featSet.stream().mapToInt(Integer::intValue).toArray();
    }

    private void prepareRaincoat(YukkuriView entity, PoseStack stack, boolean accessory, int hairLoss, float partial) {
        coated=false;
        activeCoat=null;
        if((wear&CareWearRenderer.RAINCOAT)==0)return;
        ensureRaincoat();
        // A broken replacement hat has no brim: hide the absent native headwear so the hood peaks as for no hat.
        boolean showNativeAcc=accessory&&brokenHat()==null;
        boolean prop=hatProp!=null||junkHat;
        raincoat.pregnant(Belly.of(id),pregnancyBelly>.001f?pregnancyBelly:0,pregnancyContraction);
        raincoat.bones(world);
        if(entity==null){
            coated=raincoat.buildInto(this::skin,world[rootBone()],
                    index->!hairHidden(parts.get(index),hairLoss)&&(showNativeAcc||!accessoryPart(parts.get(index))),
                    prop,scratchCoat);
            if(coated)activeCoat=scratchCoat;
            return;
        }
        int flags=(showNativeAcc?1:0)|(prop?2:0)|(wearClear?4:0);
        int farKey=flags|(puffAmount>0?8:0)|(retention>0?16:0)|(hairLoss<<5)|(Math.round(pregnancyBelly*16)<<16);
        boolean dynamicDeform=wallTurns!=null&&wallTurns.turned()||pressingDish||woundDisplay!=null||softSkin!=null||squeezeState.active()||squeezeCheekFill>0.02f||squeezeCollapsed;
        long frame=PoseNeighbors.frame;
        double now=(entity.level().getGameTime()+(double)partial)/20.0;
        var entry=raincoatFits.get(entity);
        // The hem comes after the body, also where only the whole body travels or turns.
        var eye=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        var local=stack.last().pose();
        boolean hangs=!entity.onGround()&&!entity.isPassenger();
        boolean moved=entry!=null&&(entry.moved(local,eye.x,eye.y,eye.z)||entry.hangs!=hangs);
        if(entry!=null&&!dynamicDeform&&!moved&&entry.swing.still()&&entry.matchesExact(this,flags,hairLoss,puffAmount,pregnancyBelly,pregnancyContraction,
                hatShare,hatCarry,retention,bowing,activePatches,raincoatBones,world,raincoatFeatureBones,featureTransforms)){
            entry.lastFrame=frame;entry.swingTime=now;entry.storePlace(local,eye.x,eye.y,eye.z);
            entry.snapshot.clearExact();
            activeCoat=entry.snapshot;
            coated=true;
            return;
        }
        float scale=Math.max(.05f,entity.getScale()*entity.growthScale());
        float farDist=RaincoatShell.FAR_DISTANCE*scale;
        boolean far=cameraDistanceSquared(stack)>farDist*farDist;
        if(far&&entry!=null&&entry.model==this&&entry.farKey==farKey&&softSkin==null&&woundDisplay==null&&!squeezeState.active()
                &&!Double.isNaN(entry.buildTime)&&now>=entry.buildTime&&now<entry.nextRefresh){
            entry.lastFrame=frame;
            entry.snapshot.bindCarry(world[rootBone()],coatCarry);
            activeCoat=entry.snapshot;
            coated=true;
            return;
        }
        if(entry==null){entry=new CoatEntry();raincoatFits.put(entity,entry);}
        if(far)entry.swing.reset();
        else raincoat.swing(entry.swing,entry.swingDelta(local,eye.x,eye.y,eye.z),(float)(now-entry.swingTime),hangs,scale);
        entry.swingTime=now;entry.hangs=hangs;entry.storePlace(local,eye.x,eye.y,eye.z);
        coated=raincoat.buildInto(this::skin,world[rootBone()],
                index->!hairHidden(parts.get(index),hairLoss)&&(showNativeAcc||!accessoryPart(parts.get(index))),
                prop,entry.snapshot);
        if(!coated){raincoatFits.remove(entity);return;}
        // Stagger initial far refreshes across entities so a crowd never re-wraps on the same frame.
        double stagger=far&&entry.model!=this?((entity.getId()&7)+1)*(RaincoatShell.FAR_REFRESH_SECONDS/8.0):RaincoatShell.FAR_REFRESH_SECONDS;
        entry.store(this,flags,hairLoss,farKey,puffAmount,pregnancyBelly,pregnancyContraction,hatShare,hatCarry,retention,
                bowing,activePatches,raincoatBones,world,raincoatFeatureBones,featureTransforms,now,now+stagger,frame);
        activeCoat=entry.snapshot;
    }

    /** The raincoat as wrapped round the last drawn body. */
    RaincoatShell.Snapshot takeRaincoat(){var coat=activeCoat;activeCoat=null;return coat;}

    private static int boundGroup(Part part, boolean worn) {
        return switch (worn ? "hat" : PoseGeometry.group(part.name)) {
            case "body" -> ContactBounds.BODY;
            case "hair" -> ContactBounds.HAIR;
            case "hat" -> ContactBounds.HAT;
            default -> -1;
        };
    }

    private void posedBounds(ContactBounds bounds, boolean accessory, int hairLoss) {
        var point = triangle[0];
        for (int i = 0; i < parts.size(); i++) {
            var part = parts.get(i);
            boolean worn = accessoryPart(part);
            if (worn && !accessory || hairHidden(part, hairLoss)) continue;
            int group = boundGroup(part, worn);
            if (group < 0) continue;
            var curled = tailCurl == null ? null : tailCurl.part(i);
            for (int v = part.start; v < part.start + part.count; v++) {
                skin(v, point);
                if (curled != null) curled.transformPosition(point);
                // The draw computes a unit card normal later. Enclose every possible lift direction.
                float lift = part.cardNormal != null ? Skin.faceCardLift(part.name) : part.face ? Skin.faceLayerLift(part.name) : 0;
                if (lift > 0) {
                    bounds.add(group, point.sub(lift, lift, lift));
                    point.add(2 * lift, 2 * lift, 2 * lift);
                }
                bounds.add(group, point);
            }
        }
    }

    private void renderPosed(String action,PoseStack stack,VertexConsumer buffer,int light,int overlay,
                             boolean accessory,int hairLoss,ContactBounds observe) {
        PoseStack.Pose transform=stack.last();
        if(accessory&&hatDamageDraw.fit()<.999f)hatDamageDraw.poseHatSeat();
        if(puffNormals!=null&&puffAmount>0&&!drawingWoundedBody){
            for(var n:puffNormals.normals)n.zero();
            for(int first:puffNormals.triangles){
                for(int corner=0;corner<3;corner++)skin(first+corner,triangle[corner]);
                normal.set(triangle[1]).sub(triangle[0]);edge.set(triangle[2]).sub(triangle[0]);normal.cross(edge);
                for(int corner=0;corner<3;corner++)puffNormals.normals[puffNormals.groups[first+corner]].add(normal);
            }
            for(var n:puffNormals.normals){if(n.lengthSquared()>1e-16f)n.normalize();else n.set(0,0,-1);}
        }
        if(houseNormals!=null&&!drawingWoundedBody){
            for(var n:houseNormals.normals)n.zero();
            for(int first:houseNormals.triangles){
                for(int corner=0;corner<3;corner++)skin(first+corner,triangle[corner]);
                normal.set(triangle[1]).sub(triangle[0]);edge.set(triangle[2]).sub(triangle[0]);normal.cross(edge);
                for(int corner=0;corner<3;corner++)houseNormals.normals[houseNormals.groups[first+corner]].add(normal);
            }
            for(var n:houseNormals.normals){if(n.lengthSquared()>1e-16f)n.normalize();else n.set(0,0,-1);}
        }
        if(skinNormals!=null)updateSkinLight(skinNormals);
        if(puffSkinNormals!=null&&puffAmount>0)updateSkinLight(puffSkinNormals);
        cardNormals.clear();
        for(var card:parts)if(card.cardNormal!=null){
            var sum=card.cardNormal.zero();
            for(int first=card.start;first<card.start+card.count;first+=3){
                if(vertices[first*8+7]>=-.15f)continue;
                for(int corner=0;corner<3;corner++)skin(first+corner,triangle[corner]);
                normal.set(triangle[1]).sub(triangle[0]);edge.set(triangle[2]).sub(triangle[0]);sum.add(normal.cross(edge));
            }
            if(sum.lengthSquared()>1e-16f)cardNormals.put(card.name,sum.normalize());else cardNormals.remove(card.name);
        }
        var pregnantSurface=pregnancyBelly>.001f?pregnancySurface.begin(world[rootBone()]):null;
        if(pregnancyBelly>.001f){
            var belly=Belly.of(id);
            bellySkin().pose(pregnancyBelly,this::skinBase,(point,rest,first)->{
                belly.swell(point,rest,world[rootBone()],rootInverse,pregnancyBelly,pregnancyContraction,Belly.Layer.SKIN,bowing);
                applySqueeze(point);
                keep(first,point);
                clearOver(first,point);
            },(point,rest,first)->belly.swell(rootInverse.transformPosition(point),rest,pregnancyBelly,pregnancyContraction,Belly.Layer.SKIN),this::woundVertexNormal);
            bellySkin().press(softSkin);bellySkin().lie(this::patched,pregnantSurface);
            if(delivery!=null)delivery.open(pregnantSurface,world[rootBone()],pregnancyBelly,pregnancyContraction);
            if(woundDisplay!=null)for(var part:parts)if(bodySurface(part.name))
                for(int first=part.start;first<part.start+part.count;first+=3)woundDisplay.pregnancySurface(first,pregnantSurface);
        }
        var rearTransform=mamuPlacement==null?null:mamuPlacement.transform(
                AgitationPresentation.organSite(id)==null?new Matrix4f():world[rootBone()]);
        var bodyBuffer=buffer;boolean bellyDrawn=false;
        boolean hatAway=headwearAway(accessory);
        var sqFrame=(squeezeState.active()||squeezeCollapsed)?squeezeFrame():null;
        for (int partIndex=0;partIndex<parts.size();partIndex++) {
            Part part=puffAmount>0?(puffPartIndex==partIndex?puffSurface:puffAttachments.getOrDefault(partIndex,parts.get(partIndex))):parts.get(partIndex);
            boolean isAcc=accessoryPart(part);
            int bound = observe == null ? -1 : boundGroup(part, isAcc);
            buffer=evidenceBuffer(part.name,bodyBuffer);
            if(drawingWoundedBody&&WoundSurface.get(id).replaced.contains(part.name))continue;
            if(hairHidden(part,hairLoss))continue;
            if (hatAway && isAcc && !(kotatsuWrap && !TABLE.contains(part.name))) continue;
            boolean hatPart=(hatDamageDraw.level()>0||hatDamageDraw.fit()<.999f)&&isAcc;
            // Delivery draws and opens the same authored mamu itself; do not draw it twice here.
            // Explicit visibility also covers interruption, idle and resource reload.
            boolean explicitAnatomy=action.startsWith(part.anatomyAction);
            boolean layeredAnatomy=part.anatomy.equals(reproductiveAnatomy)&&reproductiveAmount>.001f;
            boolean rearAnatomy=layeredAnatomy&&part.anatomy.equals("mamu")&&rearTransform!=null;
            if (!part.anatomy.isEmpty() && (delivery!=null || !explicitAnatomy&&!layeredAnatomy)) continue;
            if (hatPart && hatDamageDraw.level() > 0) {
                var source=parts.get(partIndex);
                if(source.start==part.start&&source.count==part.count){
                    hatDamageDraw.renderHatFaces(buffer,transform,part,hatDamageDraw.hatFaces(partIndex),light,overlay,
                            woundDisplay==null?0xFFFFFF:woundDisplay.tint(part.name));
                    continue;
                }
            }
            int tint=woundDisplay!=null?woundDisplay.tint(part.name):drainTint(part.name);
            var curled=tailCurl==null?null:tailCurl.part(partIndex);
            var lifted=cardNormals.get(part.name);
            // Each face slot keeps its own depth layer so overlapping ink of two slots never z-fights.
            // House cards have no card lift: they take only their layer, along their own flat card's normal.
            float cardLift=lifted!=null?Skin.faceCardLift(part.name):0,layerLift=part.face?Skin.faceLayerLift(part.name):0;
            boolean projectFace=pregnancyBelly>.001f&&part.face;
            boolean belly=pregnancyBelly>.001f&&bodySurface(parts.get(partIndex).name);
            if(belly&&!bellyDrawn){
                bellyDrawn=true;var skinBuffer=buffer;
                bellySkin().draw(this::patched,(points,normals,uv)->bellyTriangle(points,normals,uv,observe,bound,stack,skinBuffer,light,overlay,tint,false));
            }
            for (int first = part.start; first < part.start + part.count; first += 3) {
                // A face on a belly lies on the skin that is left there, so a hole leaves it out where the hole is drawn.
                if(woundDisplay!=null&&!projectFace&&woundDisplay.triangle(first,stack,buffer,light,overlay))continue;
                // House expression cards overlap on the curved face. Their opaque
                // backs can hide neighbouring eyes with the no-cull entity material.
                // Keep the authored front ink; the head already supplies the skin.
                // Back and side faces of box cards are skipped on every model for the same reason.
                if(part.face&&vertices[first*8+7]>=-.15f)continue;
                if(projectFace){
                    float[] uv=triangleUv;
                    for(int corner=0;corner<3;corner++){skinBase(first+corner,triangle[corner]);swell(first+corner,restPoint,triangle[corner]);applySqueeze(triangle[corner]);keep(first+corner,triangle[corner]);uv[corner*2]=vertices[(first+corner)*8+3];uv[corner*2+1]=vertices[(first+corner)*8+4];}
                    PregnancyFaces.render(triangle,uv,delivery,stack,buffer,light,overlay,pregnantSurface,layerLift);continue;
                }
                if(belly)continue;
                boolean wrap=kotatsuWrap&&isAcc;
                boolean sqSubdiv=sqFrame!=null&&!wrap&&!held(first)&&!rearAnatomy&&curled==null&&(!hatPart||hatDamageDraw.fit()>=.999f);
                if(sqSubdiv){
                    float maxEdge=bodySurface(part.name)||part.face?SqueezeDeform.skinSubdivEdge(sqFrame):SqueezeDeform.otherSubdivEdge(sqFrame);
                    for(int corner=0;corner<3;corner++)skinUnwarped(first+corner,triangle[corner]);
                    var p0=triangle[0];var p1=triangle[1];var p2=triangle[2];
                    float maxEdgeSq=maxEdge*maxEdge;
                    if(p0.distanceSquared(p1)>maxEdgeSq||p1.distanceSquared(p2)>maxEdgeSq||p2.distanceSquared(p0)>maxEdgeSq){
                        var outBuf=buffer;
                        int triStart=first;
                        int rCol=tint>>16&255,gCol=tint>>8&255,bCol=tint&255;
                        int uv0=triStart*8+3,uv1=(triStart+1)*8+3,uv2=(triStart+2)*8+3;
                        float u0=vertices[uv0],v0=vertices[uv0+1],u1=vertices[uv1],v1=vertices[uv1+1],u2=vertices[uv2],v2=vertices[uv2+1];
                        boolean hasLayerDir=false;
                        if(lifted==null&&layerLift>0){
                            applyWarpAndCollapse(sqFrame,sqWP0.set(p0));
                            applyWarpAndCollapse(sqFrame,sqWP1.set(p1));
                            applyWarpAndCollapse(sqFrame,sqWP2.set(p2));
                            sqLayerDir.set(sqWP1).sub(sqWP0).cross(edge.set(sqWP2).sub(sqWP0));
                            if(sqLayerDir.lengthSquared()>1.0e-16f){sqLayerDir.normalize(layerLift);hasLayerDir=true;}
                        }
                        final boolean applyLayer=hasLayerDir;
                        boolean smoothSub=lifted==null;
                        if(smoothSub){
                            for(int corner=0;corner<3;corner++){
                                int vertex=triStart+corner;
                                var angled=puffAmount>0&&puffSkinNormals!=null&&puffSkinNormals.has(vertex)?puffSkinNormals
                                        :skinNormals!=null&&skinNormals.has(vertex)?skinNormals:null;
                                if(angled!=null)sqCornerNormals[corner].set(angled.normal(vertex));
                                else if(houseNormals!=null&&houseNormals.groups[vertex]>=0)sqCornerNormals[corner].set(houseNormals.normals[houseNormals.groups[vertex]]);
                                else{smoothSub=false;break;}
                                if(puffNormals!=null&&puffAmount>0&&puffNormals.groups[vertex]>=0)
                                    sqCornerNormals[corner].lerp(puffNormals.normals[puffNormals.groups[vertex]],puffAmount).normalize();
                            }
                        }
                        final boolean useSmooth=smoothSub;
                        final boolean keeps=housed(),strand=keeps&&strandVertex(triStart);
                        if(keeps)for(int corner=0;corner<3;corner++)belongs(triStart+corner,keptCorners[corner]);
                        SqueezeDeform.subdivideByEdge(p0,p1,p2,maxEdge,SqueezeDeform.SUBDIV_MAX_DEPTH,
                                (a0,a1,a2,b0,b1,b2,c0,c1,c2)->{
                                    sqA.set(p0.x*a0+p1.x*a1+p2.x*a2,p0.y*a0+p1.y*a1+p2.y*a2,p0.z*a0+p1.z*a1+p2.z*a2);
                                    sqB.set(p0.x*b0+p1.x*b1+p2.x*b2,p0.y*b0+p1.y*b1+p2.y*b2,p0.z*b0+p1.z*b1+p2.z*b2);
                                    sqC.set(p0.x*c0+p1.x*c1+p2.x*c2,p0.y*c0+p1.y*c1+p2.y*c2,p0.z*c0+p1.z*c1+p2.z*c2);
                                    applyWarpAndCollapse(sqFrame,sqA);
                                    applyWarpAndCollapse(sqFrame,sqB);
                                    applyWarpAndCollapse(sqFrame,sqC);
                                    if(keeps){
                                        rigid.keep(between(keptCorners,a0,a1,a2),strand,sqA);
                                        rigid.keep(between(keptCorners,b0,b1,b2),strand,sqB);
                                        rigid.keep(between(keptCorners,c0,c1,c2),strand,sqC);
                                    }
                                    if(lifted!=null){sqA.fma(cardLift,lifted);sqB.fma(cardLift,lifted);sqC.fma(cardLift,lifted);}
                                    else if(applyLayer){sqA.add(sqLayerDir);sqB.add(sqLayerDir);sqC.add(sqLayerDir);}
                                    clearOver(triStart,sqA);clearOver(triStart,sqB);clearOver(triStart,sqC);
                                    normal.set(sqB).sub(sqA);edge.set(sqC).sub(sqA);normal.cross(edge);
                                    if(normal.lengthSquared()<1.0e-16f)return;
                                    normal.normalize();
                                    float ua=u0*a0+u1*a1+u2*a2,va=v0*a0+v1*a1+v2*a2;
                                    float ub=u0*b0+u1*b1+u2*b2,vb=v0*b0+v1*b1+v2*b2;
                                    float uc=u0*c0+u1*c1+u2*c2,vc=v0*c0+v1*c1+v2*c2;
                                    if(bound>=0){observe.add(bound,sqA);observe.add(bound,sqB);observe.add(bound,sqC);}
                                    sqCorners[0].set(sqA);sqCorners[1].set(sqB);sqCorners[2].set(sqC);
                                    for(int corner=0;corner<4;corner++){
                                        int idx=Math.min(corner,2);
                                        var pt=sqCorners[idx];
                                        float u=idx==0?ua:idx==1?ub:uc,v=idx==0?va:idx==1?vb:vc;
                                        if(lifted!=null)sqVNorm.set(lifted);
                                        else if(useSmooth){
                                            float w0=idx==0?a0:idx==1?b0:c0,w1=idx==0?a1:idx==1?b1:c1,w2=idx==0?a2:idx==1?b2:c2;
                                            sqVNorm.set(sqCornerNormals[0]).mul(w0).fma(w1,sqCornerNormals[1]).fma(w2,sqCornerNormals[2]);
                                            if(sqVNorm.lengthSquared()>1.0e-16f)sqVNorm.normalize();else sqVNorm.set(normal);
                                        }else sqVNorm.set(normal);
                                        transform.transformNormal(sqVNorm,transformedNormal);
                                        outBuf.addVertex(transform.pose(),pt.x/16,pt.y/16,pt.z/16).setColor(rCol,gCol,bCol,255).setUv(u,v).setOverlay(overlay).setLight(light).setNormal(transformedNormal.x,transformedNormal.y,transformedNormal.z);
                                    }
                                });
                        continue;
                    }
                }
                for (int corner = 0; corner < 3; corner++) skin(first + corner, triangle[corner]);
                if(wrap)for(int corner=0;corner<3;corner++)wrapQuilt(first+corner,triangle[corner]);
                if(rearAnatomy)for(int corner=0;corner<3;corner++)rearTransform.transformPosition(triangle[corner]);
                if(curled!=null)for(int corner=0;corner<3;corner++)curled.transformPosition(triangle[corner]);
                if(lifted!=null)for(int corner=0;corner<3;corner++)triangle[corner].fma(cardLift,lifted);
                else if(layerLift>0){
                    normal.set(triangle[1]).sub(triangle[0]);edge.set(triangle[2]).sub(triangle[0]);normal.cross(edge);
                    if(normal.lengthSquared()>1e-16f){normal.normalize();for(int corner=0;corner<3;corner++)triangle[corner].fma(layerLift,normal);}
                }
                if(hatPart&&hatDamageDraw.fit()<.999f)for(int corner=0;corner<3;corner++)triangle[corner].sub(hatDamageDraw.seat()).mul(hatDamageDraw.fit()).add(hatDamageDraw.seat());
                normal.set(triangle[1]).sub(triangle[0]);
                edge.set(triangle[2]).sub(triangle[0]);
                normal.cross(edge);
                if (normal.lengthSquared() < 1.0e-16f) continue;
                normal.normalize();
                // An affine, flat pair has the same source diagonal as a native quad.
                // Keep nonlinear pregnancy/puff/delivery and damaged hats on their original triangles.
                int fourth=pregnancyBelly<=0&&puffAmount<=0&&delivery==null&&!hatPart&&!wrap&&woundDisplay==null&&!pressingDish&&!squeezeState.active()&&!squeezeCollapsed?quadFourth[first]:-1;
                if(fourth>=0){skin(fourth,fourthCorner);if(curled!=null)curled.transformPosition(fourthCorner);
                    if(rearAnatomy)rearTransform.transformPosition(fourthCorner);}
                int rotation=fourth>=0?quadRotation[first]:0;
                for (int corner = 0; corner < 4; corner++) {
                    int index=fourth>=0?(rotation+corner)%3:Math.min(corner,2);
                    boolean last=fourth>=0&&corner==3;
                    Vector3f point=last?fourthCorner:triangle[index];
                    if (bound >= 0) observe.add(bound, point);
                    int vertex=last?fourth:first+index;
                    int uv = vertex * 8 + 3;
                    Vector3f vertexNormal=houseNormals!=null&&houseNormals.groups[vertex]>=0
                            ?houseNormals.normals[houseNormals.groups[vertex]]:normal;
                    var angled=puffAmount>0&&puffSkinNormals!=null&&puffSkinNormals.has(vertex)?puffSkinNormals
                            :skinNormals!=null&&skinNormals.has(vertex)?skinNormals:null;
                    Vector3f smoothBase=angled==null?normal:angled.normal(vertex);
                    if(angled!=null)vertexNormal=smoothBase;
                    if(puffNormals!=null&&puffAmount>0&&puffNormals.groups[vertex]>=0)
                        vertexNormal=puffBlendedNormal.set(smoothBase).lerp(puffNormals.normals[puffNormals.groups[vertex]],puffAmount).normalize();
                    if(lifted!=null)vertexNormal=lifted;
                    transform.transformNormal(vertexNormal,transformedNormal);
                    buffer.addVertex(transform.pose(), point.x / 16, point.y / 16, point.z / 16)
                            .setColor(tint>>16&255, tint>>8&255, tint&255, 255).setUv(vertices[uv], vertices[uv + 1])
                            .setOverlay(overlay).setLight(light)
                            .setNormal(transformedNormal.x, transformedNormal.y, transformedNormal.z);
                }
                if(fourth>=0)first+=3;
            }
        }
    }

    private Vector3f between(Vector3f[] corners,float a,float b,float c){
        return keptFrom.set(corners[0]).mul(a).fma(b,corners[1]).fma(c,corners[2]);
    }

    /** The kotatsu form's accessory parts (placement-fit kotatsu.py): the wooden table with its heater frame, and what glows while it burns. */
    private static final Set<String> TABLE=Set.of("hat_taper_1","hat_taper_2","brim_center"),HEATER=Set.of("hat_taper_2","hat_tip_end");

    /** An additive pass over the drawn kotatsu: heater frame and lining at full brightness in their lit texture, warm light through the cloth, strongest at the hem. */
    void kotatsuGlow(PoseStack stack,VertexConsumer buffer,int overlay,int headwear,float fire,float redness){
        float top=0;
        for(var part:parts)if(accessoryPart(part))for(int v=part.start;v<part.start+part.count;v++)top=Math.max(top,vertices[v*8+1]);
        var pose=stack.last();var point=new Vector3f();var kindled=new KotatsuTable.Kindled(buffer);
        int hot=warm(fire,1,Mth.lerp(redness,1,.6f),Mth.lerp(redness,1,.38f)),through=warm(fire,.42f,.27f,.10f);
        wornAsDrawn(headwear);
        for(int partIndex=0;partIndex<parts.size();partIndex++){
            var part=parts.get(partIndex);boolean heater=HEATER.contains(part.name);
            if(!accessoryPart(part)||TABLE.contains(part.name)&&!heater)continue;
            var to=heater?kindled:buffer;
            // A frayed or torn one is drawn cell by cell, and so is its light: none hangs in the air over a hole.
            if(hatDamageDraw.level()>0){
                hatDamageDraw.renderHatFaces(to,pose,part,hatDamageDraw.hatFaces(partIndex),LightTexture.FULL_BRIGHT,overlay,heater?hot:through);
                continue;
            }
            for(int first=part.start;first<part.start+part.count;first+=3)for(int corner=0;corner<4;corner++){
                int v=first+Math.min(corner,2),tint=heater?hot:through;
                skin(v,point);
                fitted(point);
                float share=heater?1:1-.8f*Math.clamp(vertices[v*8+1]/top,0,1);
                to.addVertex(pose.pose(),point.x/16,point.y/16,point.z/16)
                        .setColor((int)((tint>>16&255)*share),(int)((tint>>8&255)*share),(int)((tint&255)*share),255).setUv(vertices[v*8+3],vertices[v*8+4])
                        .setOverlay(overlay).setLight(LightTexture.FULL_BRIGHT).setNormal(pose,0,1,0);
            }
        }
        hatDamageDraw.reset();
    }
    private static int warm(float fire,float r,float g,float b){return (int)(255*fire*r)<<16|(int)(255*fire*g)<<8|(int)(255*fire*b);}
    /** For a second pass over the drawn accessory: its damage and size as this frame's headwear has them. */
    private void wornAsDrawn(int headwear){
        hatDamageDraw.visual(headwear);
        if(hatDamageDraw.fit()<.999f)hatDamageDraw.poseHatSeat();
    }
    private void fitted(Vector3f point){
        if(hatDamageDraw.fit()<.999f)point.sub(hatDamageDraw.seat()).mul(hatDamageDraw.fit()).add(hatDamageDraw.seat());
    }

    /** The posed kotatsu board, from its place at rest (blocks): what stands on it tilts and hops with it. */
    Matrix4f kotatsuBoard(int headwear){
        wornAsDrawn(headwear);
        float fit=hatDamageDraw.fit();var seat=hatDamageDraw.seat();var board=new Matrix4f().scale(1/16f);
        if(fit<.999f)board.translate(seat).scale(fit).translate(-seat.x,-seat.y,-seat.z);
        for(var part:parts)if(part.name.equals("hat_taper_1")){board.mul(held(part.start)?rigid.frame(part.start):world[bindings[part.start].first()]);break;}
        hatDamageDraw.reset();
        return board.scale(16);
    }
    /** Without its table the quilt hangs on her: drawn in at the top and rounded over her head, its hem where it was. */
    private void wrapQuilt(int vertex,Vector3f point){
        HangingCloth.wrap(vertices[vertex*8],vertices[vertex*8+1],vertices[vertex*8+2],point);
    }

    /** Whether the wound art draws this triangle of the skin. */
    private boolean patched(int first){return woundDisplay!=null&&woundDisplay.replaced(first);}
    /** One triangle of the pregnant skin or its paint, opened where the child comes through. */
    private void bellyTriangle(Vector3f[] points,Vector3f[] normals,float[] uv,ContactBounds observe,int bound,PoseStack stack,VertexConsumer buffer,int light,int overlay,int tint,boolean paint){
        if(delivery!=null&&normals[0].z<-.15f&&(paint?delivery.drawPaint(stack,buffer,light,overlay,points,normals,uv,tint):delivery.drawMotherTriangle(stack,buffer,light,overlay,points,normals,uv)))return;
        var pose=stack.last();
        for(int i=0;i<4;i++){
            int corner=Math.min(i,2);var point=points[corner];
            if(bound>=0)observe.add(bound,point);
            pose.transformNormal(normals[corner],transformedNormal);
            buffer.addVertex(pose.pose(),point.x/16,point.y/16,point.z/16).setColor(tint>>16&255,tint>>8&255,tint&255,tint>>>24)
                    .setUv(uv[corner*2],uv[corner*2+1]).setOverlay(overlay).setLight(light)
                    .setNormal(transformedNormal.x,transformedNormal.y,transformedNormal.z);
        }
    }

    // ==== hair and mouth point ====
    /** Her locks lie round the belly while nothing works with them. */
    private void holdBelly(){
        if(pregnancyBelly<=.001f)return;
        if(!bellyHoldChecked){bellyHoldChecked=true;bellyHold=BellyHold.of(id,bones,defaultPose);}
        if(bellyHold!=null)bellyHold.pose(pose,pregnancyBelly,gripping||holdingItem?1:Math.max(hatInBraid,braidPose.weight()));
    }
    /**
     * Advance this entity's lock state to the frame's game time and turn the lock bones onto it. The frame matrix (model units to
     * world blocks) carries the body's travel and turning into the locks' inertia; a pause holds them, a gap restarts, and an
     * entity too far away or beyond the nearest-entities cap ({@link HairLod}) shows its posed locks.
     */
    /** Her ears and tails at this frame, or null for a form that has none. The tails are the clip's own while it moves them, a child sits on
     *  one, or something is wrapped round, holds or fastens her body. */
    private ChenBodyLanguage.Motion bodyMotion(YukkuriView entity,float partial){
        if(!bodyLanguageChecked){bodyLanguageChecked=true;bodyLanguage=ChenBodyLanguage.of(id,bones);}
        if(bodyLanguage==null)return null;
        var motion=bodyMotions.computeIfAbsent(entity,key->new ChenBodyLanguage.Motion(key.getUUID().hashCode()));
        double now=(entity.level().getGameTime()+(double)partial)/20;
        var face=PresentationFit.RULES.faces().get(entity.getExpressionId());
        var nature=Arrays.stream(entity.moodReadout().getIntArray("character")).mapToObj(word->CharacterWords.byId(word).name().toLowerCase(Locale.ROOT)).toList();
        var feeling=face==null?ChenBodyLanguage.feeling(sampledClip,"",List.of(),0,nature)
                :ChenBodyLanguage.feeling(sampledClip,face.family(),face.tags(),face.intensity(),nature);
        if(entity.visibleStiff()){bodyLanguage.hold(motion,now,feeling);return motion;}
        String contact=entity.contactPose();
        boolean free=wear==0&&(contact.equals("NONE")||contact.equals("SLIDE")||entity.squeezeStruggle()>0.02f)&&!clipsWithTails.computeIfAbsent(sampledClip,this::movesTails);
        bodyLanguage.step(motion,now,feeling,free&&carryCurlLeft==0,free&&carryCurlRight==0);
        return motion;
    }
    private boolean movesTails(String clip){
        return ChenBodyLanguage.keepsTails(clip)||clips.get(clip).tracks.stream().anyMatch(track->track.offset==3&&bodyLanguage.tailBone(track.bone)
                &&Arrays.stream(track.keys).anyMatch(key->Math.abs(key[1])+Math.abs(key[2])+Math.abs(key[3])>1));
    }

    private StruggleLimbs struggleLimbs() {
        if (struggleLimbs == null) {
            int n = parts.size(); var names = new String[n]; var starts = new int[n]; var counts = new int[n];
            for (int i = 0; i < n; i++) { names[i] = parts.get(i).name; starts[i] = parts.get(i).start; counts[i] = parts.get(i).count; }
            struggleLimbs = new StruggleLimbs(id, bones, restVertices, bindings, bodyCenterY() * 16f, HairSim.skin(restVertices, bindings, names, starts, counts));
        }
        return struggleLimbs;
    }

    /** How a held body's strands give way to the hands, and its struggle over its pose, on its own clock; dead or spent in the hand it hangs limp. */
    private void applyStruggleLayer(YukkuriView entity, PoseStack stack, float partial, boolean accessory) {
        if (squeezeCollapsed) {
            struggleLimbs().limp(pose);
            return;
        }
        if (entity.isDeadOrDying()) return;
        var wanted = SqueezeStruggle.fromSync(entity.squeezeStruggle(), entity.squeezeStruggleFlags());
        var held = struggles.get(entity);
        var arms = HeldHands.arms(entity);
        if (held == null) {
            if (!wanted.active() && arms.isEmpty()) return;
            struggles.put(entity, held = new StruggleLimbs.Held(entity.getId()));
        }
        if (!held.step((entity.level().getGameTime() + (double) partial) / 20.0, wanted, entity.growthScale() * entity.getScale(), !arms.isEmpty())) {
            struggles.remove(entity);
            return;
        }
        struggleLimbs().pose(pose, world, composer, held, squeezeState, squeezeFrame(), arms, hangingCloth(accessory));
        StruggleDrops.fling(entity, held.flung());
        squeezeState = squeezeState.wrung(held.wring());
        squeezeCheekFill = Math.max(squeezeCheekFill, held.cheeks());
        // Held quietly, strands no hand lies in go on swinging by their own weight.
        struggling = held.rhythm().strength() > 0 || held.givesWay();
    }

    /** Whether this body has given up struggling for now and hangs panting in the hand. */
    static boolean struggleSpent(YukkuriView entity) {
        var held = struggles.get(entity);
        return held != null && held.rhythm().spent();
    }

    /** The headwear this frame draws, for the strands to hang clear of: whole, or the quilt of a broken table wrapped round her. */
    private HangingCloth hangingCloth(boolean accessory) {
        boolean away = headwearAway(accessory);
        if (away && !kotatsuWrap) return null;
        int state = away ? 1 : 0;
        if (cloths[state] == null) {
            var ranges = new ArrayList<int[]>();
            for (var part : parts) if (part.anatomy.isEmpty() && accessoryPart(part) && !(away && TABLE.contains(part.name)))
                ranges.add(new int[]{part.start, part.count});
            cloths[state] = HangingCloth.of(restVertices, ranges, away, away || rigidParts() == null ? null : rigid.fastened());
        }
        return cloths[state];
    }
    private boolean headwearAway(boolean accessory) { return !accessory || hatProp != null || brokenHat() != null; }

    private void simulateHair(YukkuriView entity,PoseStack stack,float partial){
        if(struggling){
            // The strokes carry their own lag and weight, and the simulation knows no hands.
            var track=hairTracks.get(entity);
            if(track!=null){for(var state:track.states)state.reset();track.time=Double.NaN;}
            return;
        }
        if(hairSims==null){
            int n=parts.size();var names=new String[n];var starts=new int[n];var counts=new int[n];
            for(int i=0;i<n;i++){names[i]=parts.get(i).name;starts[i]=parts.get(i).start;counts[i]=parts.get(i).count;}
            var locks=HairSim.of(id,bones,restVertices,bindings,names,starts,counts);
            hairSims=bodyLanguage!=null?bodyLanguage.weight(id,bones,restVertices,bindings,names,starts,counts):locks!=null?new HairSim[]{locks}:new HairSim[0];
        }
        if(hairSims.length==0)return;
        var track=hairTracks.computeIfAbsent(entity,key->new HairTrack());
        if(track.sims!=hairSims){track.sims=hairSims;track.states=Arrays.stream(hairSims).map(HairSim::state).toArray(HairSim.State[]::new);track.time=Double.NaN;}
        double now=(entity.level().getGameTime()+partial)/20.0;
        var level=hairLod.level(now,cameraDistanceSquared(stack));
        if(level==HairLod.Level.POSED){for(var state:track.states)state.reset();track.time=Double.NaN;return;}
        var camera=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        var frame=track.now.translation((float)camera.x,(float)camera.y,(float)camera.z).mul(stack.last().pose());
        Matrix4f delta=null;float dt=0;
        if(!Double.isNaN(track.time)){dt=(float)(now-track.time);delta=track.delta.set(frame).invert().mul(track.frame);}
        boolean tailsPosed=carryCurlLeft>0||carryCurlRight>0;
        for(int i=0;i<hairSims.length;i++){
            var sim=hairSims[i];var state=track.states[i];
            // A tail that a child sits on is where the pose puts it.
            if(tailsPosed&&bodyLanguage!=null&&i==ChenBodyLanguage.TAILS){state.reset();continue;}
            state.size(entity.getScale()*entity.growthScale());sim.belly(state,Belly.of(id),pregnancyBelly,pregnancyContraction);
            sim.step(state,world,dt,delta,level==HairLod.Level.COARSE);
            sim.apply(state,world);
        }
        track.time=now;track.frame.set(frame);
        hairDrawn=track;
    }

    /** The mouth of a tall body, or one lifted by a belly, comes down to what it is wanted at, and a meal's bites nod it no further than they do a round one's. */
    private void bow(String clip,TrunkBow.Ease ease,double now){
        var anchor=LivingPresentation.variants.get(id);var mouth=new Vector3f(anchor.x(),anchor.y(),anchor.z()).mul(16);
        Belly.of(id).swell(mouth,pregnancyBelly,0,Belly.Layer.FACE);
        float[] value=pose[rootBone()];
        float deep=Float.isFinite(bowTo)?Overlays.bowReach(contact,bowing,pose,world,rootBone(),mouth,bowTo,bowToward)
                :clip.equals("eat")?bowing.nod(mouth,-value[3]):0;
        bowTicks=dishTarget==null?0:bowing.ticks(mouth,bowTo,bowToward);
        var wanted=TrunkBow.Held.at(bowToward,deep);
        Overlays.bow(contact,bowing,bones,pose,world,rootBone(),ease==null?wanted:ease.next(wanted,now));
    }

    private void composeWorld(){
        int hat=hatFollowBone();
        var anchor=hatScale!=1&&hat>=0?HatGeometry.anchor():null;
        composer.world(pose,world,hat,hatScale,anchor);
        if(hatProp!=null)Overlays.basinHat(sampledClip,pose[rootBone()][3],world[bones[hat].parent],world[hat],hatScale,anchor);
    }

    /** Minimum y of the true body skin after the current root pose, in model units. */
    private float bodyMinimumY(){
        float minimum=Float.MAX_VALUE;
        // Recompute each distinct body point for every candidate pose; no stale contact cache.
        for(int index:bodyFloorVertices){
            skinBase(index,triangle[0]);minimum=Math.min(minimum,triangle[0].y);
        }
        return minimum==Float.MAX_VALUE?0:minimum;
    }

    Vector3f mouthPoint(){
        var mouth=LivingPresentation.variants.get(id);if(mouth==null)return new Vector3f();
        var point=new Vector3f(mouth.x()*16,mouth.y()*16,mouth.z()*16);
        Belly.of(id).swell(point,pregnancyBelly,0,Belly.Layer.FACE);
        (bowing==null?world[rootBone()]:bowing.face(world[rootBone()],point.y)).transformPosition(point);
        applySqueeze(point);
        return point;
    }

    /** Squared distance from the camera to the entity origin: the render pose is camera-relative. */
    private static float cameraDistanceSquared(PoseStack stack){var pose=stack.last().pose();return pose.m30()*pose.m30()+pose.m31()*pose.m31()+pose.m32()*pose.m32();}

    public boolean woundGeometryCompatible(){return sourceHash.matches(WoundSurface.get(id).runtimeSourceHash);}
    WoundRenderer.Contact renderLiving(String action,float elapsed,PoseStack stack,VertexConsumer buffer,int light,int overlay,
            boolean accessory,String behavior,float behaviorTicks,int hairLoss,YukkuriView entity,String expression,
            MultiBufferSource buffers,WallClearance clearance,boolean adultPose,PoseBridge.Mode mode,float partial){
        try{
            activeCoat=null;
            wallClearance=clearance;
            drawEvidence=PoseTap.active()?new DrawEvidence(stack.last().pose()):null;
            drawingSurfaceMarks=WoundRenderer.active(entity);
            int leakOpacity=WoundRenderer.leakOpacity(entity);
            boolean floorBurn=(entity.visibleSigns()&BodySigns.FOOT_BURNED)!=0;
            var injuries=entity.visibleWounds();
            var marks=entity.visibleMarks();
            var squeezeMarks=entity.profile().houseBody()?List.<SqueezeMarks.Mark>of():entity.visibleSqueezeMarks();
            var contactWound=entity.contactWound();
            List<BodyWound> wounds=injuries;
            for(var mark:marks)if(mark.kind()==WoundKind.SCAR){
                if(wounds==injuries)wounds=new ArrayList<>(injuries);
                wounds.add(mark);
            }
            float stain=entity.squeezeMouthSmear();
            boolean mouthInk=stain>.02f||mouthPool>0;
            boolean compatible=(drawingSurfaceMarks||leakOpacity>0||contactWound!=null||floorBurn||mouthInk||!wounds.isEmpty()||!squeezeMarks.isEmpty())
                    &&woundGeometryCompatible();
            if((drawingSurfaceMarks||leakOpacity>0)&&!compatible){
                leakOpacity=0;
                drawingSurfaceMarks=false;if(!warnedWoundMismatch){
                        LoggerFactory.getLogger(YukkuriModel.class).warn("Wound attachment disabled for incompatible resource-pack geometry: {}",id);warnedWoundMismatch=true;}
            }
            drawingWoundedBody=false;
            setExpression(expression);
            drain=DryLook.of(entity).tint(entity,partial);
            float health=entity.getMaxHealth()<=0?1:Math.clamp(entity.getHealth()/entity.getMaxHealth(),0,1);
            adultStatePose=adultPose;
            hatMotion=entity.hatMotion();
            hatPhase=entity.hatPhase(partial);
            hatScale=HatScale.factor(entity.subspeciesFlags());
            hatProp=entity.subspeciesKind().hatProp();
            int headwear=entity.visibleHeadwear();
            junkHat=Headwear.visualJunk(headwear)!=null;
            hatDamageDraw.visual(headwear);
            kotatsuWrap=(headwear&Headwear.KOTATSU_WRAP)!=0;
            // Pieces licked together sit on the head as a cracked hat before they knit, though the owner is not yet recognised.
            boolean pieces=hatDamageDraw.level()==3;
            long perfStart=WoundLod.start();
            if(compatible&&HairWoundAssets.model(id)!=null&&(!wounds.isEmpty()||floorBurn||mouthInk))
                woundDisplay=HairWoundRenderer.prepare(entity,this,id,expression,wounds,entity.visibleSigns(),health,hairLoss,
                        hatProp==null&&(accessory||pieces||hatMotion.equals("HAT_REMOVE")),headwear,mouthInk,cameraDistanceSquared(stack));
            if(woundDisplay!=null)WoundLod.time(WoundLod.PREPARE,perfStart);
            // Taking the cap buffer here would end the body's buffer before any body vertices are written.
            hatDamageDraw.deferCaps();
            long bodyStart=woundDisplay==null?0:WoundLod.start();
            // The moment row runs on the animation clock, which `elapsed` already samples.
            momentFrame = entity.getMomentId().isEmpty() ? null : Moments.frame(entity.getMomentId(), elapsed);
            try {
                render(action,elapsed,stack,buffer,light,overlay,accessory||pieces||hatMotion.equals("HAT_REMOVE"),
                        behavior,behaviorTicks,hairLoss,entity,mode,partial);
            } finally { momentFrame = null; }
            if(pregnancyBelly>.001f)renderBellyPaint(stack,buffers,light,overlay);
            if(woundDisplay!=null)WoundLod.time(WoundLod.BODY,bodyStart);
            // The shared per-asset model keeps the last capture; every mouth-held prop, including a Myon's
            // free-mouth stick sword, must refresh it or it renders at a stale/root origin under the body.
            if(!entity.getMouthItem().isEmpty()||!entity.getMouthBodyFood().isEmpty()||!entity.getCarriedItem().isEmpty()
                    ||entity.visibleKanroken()||mouthHolding||gushing())captureMouthAttachment();
            long surfaceStart=woundDisplay==null?0:WoundLod.start();
            // The puff uses a different skin mesh; keep its clip instead of pinning the body to the sole decal.
            int soleOpacity=ExcitedLeak.soleOpacity(leakOpacity,puffAmount,entity.contactPose().equals("FIXED")||entity.contactPose().equals("SUPINE"));
            var contact=compatible&&(drawingSurfaceMarks||soleOpacity>0||contactWound!=null)
                    ?WoundRenderer.render(entity,expression,soleOpacity,world,stack,buffer,buffers,light,overlay,drawEvidence,
                            squeezeState,(squeezeState.active()||squeezeCollapsed)?squeezeFrame():null,squeezeCollapsed,squeezeCollapseGrounded):null;
            if(woundDisplay!=null){WoundLod.time(WoundLod.SURFACE,surfaceStart);long displayStart=WoundLod.start();
                woundDisplay.render(world,pregnancyBelly,stain,entity.mouthSmearGoes(),mouthPool,stack,buffers,light,overlay);WoundLod.time(WoundLod.DISPLAY,displayStart);WoundLod.drawn(!woundDisplay.simple);}

            if(leakOpacity>0&&!ExcitedLeak.FLOW_FACE.equals(expression))
                renderLeakStream(stack,buffers,light,overlay,leakOpacity);
            hatDamageDraw.drawCaps(evidenceBuffers("hat",buffers));
            boolean showHat=accessory||pieces||hatMotion.equals("HAT_REMOVE");
            if(showHat)renderReplacementHat(stack,buffers,light,overlay);
            var junk=Headwear.visualJunk(headwear);
            renderJunkHat(junk,stack,buffers,light,overlay);
            if ((wear & CareWearRenderer.PAPER_COVER) == 0) { paperFits.remove(entity); paperTentGrid = null; }
            if (!entity.visibleStiff()) { iceFits.remove(entity); activeIceShell = null; }
            if ((wear & CareWearRenderer.RAINCOAT) == 0) { raincoatFits.remove(entity); activeCoat = null; }
            PoseTap.model(entity, this, accessory, hairLoss, bridgeWeight, bridgeFrom);
            return contact;
        }finally{if(clearance!=null)clearance.finishDraw();wallClearance=null;wallTurns=null;drawEvidence=null;wear=0;retention=0;wearClear=false;coated=false;junkHat=false;woundDisplay=null;drain=0xFFFFFF;adultStatePose=false;drawingWoundedBody=false;drawingSurfaceMarks=false;mouthHolding=false;carryLoad=carryLean=carryCurlLeft=carryCurlRight=carryMouth=carryCheeks=stashCheeks=hatInBraid=0;hatMotion="";hatScale=1;hatProp=null;kotatsuWrap=false;struggling=false;stretch=null;hatDamageDraw.reset();setCare(null);setBraidReach(null,0);
                pressingDish=false;dishTarget=null;setBow(TrunkBow.Toward.GROUND,Float.NaN);
                setBoardingPose(Float.NaN,0,1,0);setExpression("");setReproductiveAnatomy(null);}
    }

    /** The glint and the navel of the belly come out as it grows. */
    private void renderBellyPaint(PoseStack stack,MultiBufferSource buffers,int light,int overlay){
        int shown=Math.round(255*Clips.smooth(pregnancyBelly/BELLY_PAINT));
        var buffer=evidenceBuffers("body",buffers).getBuffer(RenderType.entityTranslucent(BELLY_TEXTURE));
        bellySkin().paint(this::patched,(points,normals,uv)->bellyTriangle(points,normals,uv,null,-1,stack,buffer,light,overlay,shown<<24|0xFFFFFF,true));
    }

    /** Keep only leak A's mouth-effect card after the expression returns to ordinary life. */
    private void renderLeakStream(PoseStack stack, MultiBufferSource buffers, int light, int overlay, int alpha) {
        for(int index=0;index<parts.size();index++){
            Part part=parts.get(index);
            if(!part.name.equals("face_effect_mouth"))continue;
            if(puffAmount>0)part=puffAttachments.getOrDefault(index,part);
            var texture=HairWoundAssets.texture(id,ExcitedLeak.FLOW_FACE,0);
            var out=buffers.getBuffer(RenderType.entityTranslucent(texture));
            for(int first=part.start;first<part.start+part.count;first+=3){
                if(vertices[first*8+7]>=-.15f)continue;
                boolean projected=pregnancyBelly>.001f;
                for(int corner=0;corner<3;corner++){
                    int vertex=first+corner;
                    skin(vertex,triangle[corner]);
                    triangleUv[corner*2]=vertices[vertex*8+3];
                    triangleUv[corner*2+1]=vertices[vertex*8+4];
                }
                if(projected){
                    float opacity=alpha/255f;
                    woundPatch(part.name,triangle,null,triangleUv,stack,out,light,overlay,255,255,255,opacity,opacity,opacity);
                    continue;
                }
                normal.set(triangle[1]).sub(triangle[0]).cross(edge.set(triangle[2]).sub(triangle[0]));
                if(normal.lengthSquared()<1e-16f)continue;
                normal.normalize();
                var card=cardNormals.get(part.name);
                var lift=card==null?normal:card;
                for(var point:triangle)point.fma((card==null?Skin.faceLayerLift(part.name):Skin.faceCardLift(part.name))+ExcitedLeak.STREAM_LIFT,lift);
                WoundRenderer.emit(stack,out,light,overlay,triangle[0],triangle[1],triangle[2],
                        triangleUv[0],triangleUv[1],triangleUv[2],triangleUv[3],triangleUv[4],triangleUv[5],lift,lift,lift,alpha,edge);
            }
            return;
        }
    }
    // ==== remains ====
    /** The remains data a frame reads, derived once per synced snapshot (RemainsRenderer caches it per entity). */
    record RemainsInputs(int rotStage,int packedSigns,float fullness,int subspeciesFlags,boolean accessory,
                         int headwear,int hairLoss,int medal,int wear,JunkHeadwear junk,
                         float keptGrip,float keptClamp,List<BodyWound> wounds){
        RemainsInputs(int rotStage,int packedSigns,float fullness,int subspeciesFlags,boolean accessory,
                      int headwear,int hairLoss,int medal,int wear,JunkHeadwear junk){
            this(rotStage,packedSigns,fullness,subspeciesFlags,accessory,headwear,hairLoss,medal,wear,junk,0f,0f,List.of());
        }
        boolean hasSqueezeShape(){return keptGrip>0.005f||keptClamp>0.005f||!wounds.isEmpty();}
        /** The mesh-shaping inputs alone: the same value for every corpse that bakes to the same mesh (fullness only scales the pose). */
        RemainsInputs shape(){return new RemainsInputs(rotStage,packedSigns,1,subspeciesFlags,accessory,headwear,hairLoss,medal,wear&CareWearRenderer.RAINCOAT,junk);}
    }
    private static final UUID REMAINS_SEED=new UUID(0,0);
    RemainsInputs remainsInputs(CompoundTag data){
        var body=data.getCompound("Body");
        // Remains never draw the dead body's own wounds or marks: the death cause picks one fixed look (RemainsAssets), so a corpse
        // is a static mesh baked once (RemainsBake). Only the rot stage adds mould, as one fixed sign set per stage (no per-corpse seed).
        // Exception: squeezed remains carry their killing shape, deformation-derived TEAR cracks and DENT bruises.
        // Decay shows as mould patches (stale: middle tier, rotten: terminal) over the discoloured, sagging body (RemainsRenderer squashes it).
        int rotStage=RemainsRot.stage(data);
        int packedSigns=BodySigns.pack(rotStage==2?8:rotStage==1?4:0,false,false,false);
        float foodCapacity=CorpseFood.capacity(data);
        float fullness=foodCapacity<=0?0:Math.clamp(CorpseFood.remaining(data)/foodCapacity,0,1);
        float keptGrip=SqueezeMarksTags.readKeptGrip(body),keptClamp=SqueezeMarksTags.readKeptClamp(body);
        List<BodyWound> squeezeWounds=List.of();
        if(keptGrip>0.005f||keptClamp>0.005f){
            var mesh=WoundSurface.get(id);
            squeezeWounds=WoundTags.read(body).stream()
                    .filter(w->mesh.valid(w)&&(w.squeezeCrack()||(w.kind()==WoundKind.DENT&&w.shape()==WoundShape.BLUNT)))
                    .toList();
        }
        return new RemainsInputs(rotStage,packedSigns,fullness,data.getInt("SubspeciesFlags"),
                !data.contains("Accessory")||data.getBoolean("Accessory"),data.getInt("Headwear"),body.getInt("HairLoss"),data.getInt("Medal"),
                0,JunkHeadwear.read(data),keptGrip,keptClamp,squeezeWounds);
    }
    void renderRemains(Object key,RemainsInputs in,RemainsAssets.Look look,PoseStack stack,VertexConsumer buffer,
                              MultiBufferSource buffers,int light,int overlay){
        String face=look.face();
        boolean house=id.startsWith("house_");
        var wounds=in.wounds();int packedSigns=in.packedSigns();float fullness=in.fullness();
        var signs=WoundRenderer.signs(key,REMAINS_SEED,id,packedSigns,0,wounds);
        boolean compatible=woundGeometryCompatible();
        drawingSurfaceMarks=(!signs.isEmpty()||!wounds.isEmpty())&&compatible;
        drawingWoundedBody=!wounds.isEmpty()&&compatible&&HairWoundAssets.model(id)!=null;
        boolean hasRealCracks=wounds.stream().anyMatch(BodyWound::squeezeCrack);
        setCarrying(false);setPregnancy(0,0);setDelivery(null);setExpression(face);setWear(in.wear()&~CareWearRenderer.RAINCOAT);
        hatScale=HatScale.factor(in.subspeciesFlags());
        hatProp=SubspeciesLife.Kind.values()[in.subspeciesFlags()&15].hatProp();
        boolean accessory=in.accessory();
        int headwear=in.headwear();hatDamageDraw.visual(headwear);
        try{
            if(drawingWoundedBody)woundDisplay=HairWoundRenderer.prepare(key,this,id,face,wounds,packedSigns,fullness,in.hairLoss(),
                    hatProp==null&&accessory,headwear,hasRealCracks,0f);
            render("idle",0,stack,buffer,light,overlay,accessory,Behaviors.IDLE,0,in.hairLoss());
            if(drawingSurfaceMarks)WoundRenderer.render(key,id,face,wounds,signs,0,fullness,house,world,stack,buffer,buffers,light,overlay,
                    squeezeState,(squeezeState.active()||squeezeCollapsed)?squeezeFrame():null,squeezeCollapsed,squeezeCollapseGrounded);
            if(woundDisplay!=null)woundDisplay.render(world,0,hasRealCracks?1:0,false,0,stack,buffers,light,overlay);
            // Taken last: the body and wound passes above still write into their own buffers.
            if(look.overlay()!=null&&!hasRealCracks)renderRemainsSkin(stack,buffers.getBuffer(RenderType.entityCutoutNoCullZOffset(look.overlay())),light,overlay);
            if(accessory)renderBadge(in.medal(),stack,buffers,light,overlay);
            if(accessory)renderReplacementHat(stack,buffers,light,overlay);
            renderJunkHat(in.junk(),stack,buffers,light,overlay);
        }finally{woundDisplay=null;drawingWoundedBody=false;drawingSurfaceMarks=false;hatScale=1;hatProp=null;hatDamageDraw.reset();setExpression("");
            wear=0;retention=0;wearClear=false;coated=false;stretch=null;}
    }
    /**
     * Bakes the two layers of a split offered body (F14/G8): (1) the full splittable body, hair, face, headwear,
     * badge, replacement/junk hats, mould and overlay (all clipped along the sagittal plane), and (2) watertight posed
     * bodySurface for the sagittal cross-section caps, central core disc, and ground-contact hulls.
     */
    void renderRemainsSplit(Object key,RemainsInputs in,RemainsAssets.Look look,PoseStack stack,VertexConsumer bodyBuffer,
                            MultiBufferSource bodyBuffers,VertexConsumer surfaceBuffer,int light,int overlay){
        String face=look.face();
        boolean house=id.startsWith("house_");
        var wounds=List.<BodyWound>of();int packedSigns=in.packedSigns();float fullness=in.fullness();
        var signs=WoundRenderer.signs(key,REMAINS_SEED,id,packedSigns,0,wounds);
        drawingSurfaceMarks=!signs.isEmpty()&&woundGeometryCompatible();
        drawingWoundedBody=false;
        int splitWear=in.wear()&CareWearRenderer.RAINCOAT;
        setCarrying(false);setPregnancy(0,0);setDelivery(null);setExpression(face);setWear(splitWear);
        junkHat=in.junk()!=null;
        hatScale=HatScale.factor(in.subspeciesFlags());
        hatProp=SubspeciesLife.Kind.values()[in.subspeciesFlags()&15].hatProp();
        boolean accessory=in.accessory();
        int headwear=in.headwear();hatDamageDraw.visual(headwear);hatDamageDraw.deferCaps();
        boolean showHat=accessory||hatDamageDraw.level()==3;
        try{
            render("idle",0,stack,bodyBuffer,light,overlay,showHat,Behaviors.IDLE,0,in.hairLoss());
            if(drawingSurfaceMarks)WoundRenderer.render(key,id,face,wounds,signs,0,fullness,house,world,stack,bodyBuffer,bodyBuffers,light,overlay);
            if(look.overlay()!=null)renderRemainsSkin(stack,bodyBuffers.getBuffer(RenderType.entityCutoutNoCullZOffset(look.overlay())),light,overlay);
            hatDamageDraw.drawCaps(bodyBuffers);
            if(accessory)renderBadge(in.medal(),stack,bodyBuffers,light,overlay);
            if(showHat)renderReplacementHat(stack,bodyBuffers,light,overlay);
            renderJunkHat(in.junk(),stack,bodyBuffers,light,overlay);
            if(splitWear!=0&&coated)RaincoatRenderer.render(takeRaincoat(),stack,bodyBuffers,light,overlay);
            var transform=stack.last();
            for(var part:parts){
                if(!bodySurface(part.name))continue;
                for(int first=part.start;first<part.start+part.count;first+=3){
                    for(int corner=0;corner<3;corner++)skin(first+corner,triangle[corner]);
                    normal.set(triangle[1]).sub(triangle[0]);edge.set(triangle[2]).sub(triangle[0]);normal.cross(edge);
                    if(normal.lengthSquared()<1.0e-16f)continue;
                    normal.normalize();
                    for(int corner=0;corner<4;corner++){
                        int idx=Math.min(corner,2);
                        Vector3f pt=triangle[idx];
                        int uv=(first+idx)*8+3;
                        transform.transformNormal(normal,transformedNormal);
                        surfaceBuffer.addVertex(transform.pose(),pt.x/16,pt.y/16,pt.z/16)
                                .setColor(255,255,255,255).setUv(vertices[uv],vertices[uv+1])
                                .setOverlay(overlay).setLight(light)
                                .setNormal(transformedNormal.x,transformedNormal.y,transformedNormal.z);
                    }
                }
            }
        }finally{woundDisplay=null;drawingWoundedBody=false;drawingSurfaceMarks=false;hatScale=1;hatProp=null;hatDamageDraw.reset();setExpression("");
            wear=0;retention=0;wearClear=false;coated=false;junkHat=false;activeCoat=null;}
    }
    /** Sample a stopped living pose using the same body and headwear passes as the entity. */
    void renderBasketOccupant(int form, boolean accessory, int headwear, int hairLoss, int medal, boolean asleep, boolean raincoat,
                              PoseStack stack, MultiBufferSource buffers) {
        String face = asleep ? "sleep" : "neutral";
        var junk = Headwear.visualJunk(headwear);
        setCarrying(false);
        setHeldItem(false, false, false);
        setExpression(face);
        setWear(raincoat ? CareWearRenderer.RAINCOAT : 0);
        junkHat = junk != null;
        hatScale = HatScale.factor(form);
        hatProp = SubspeciesLife.kindFromFlags(form).hatProp();
        hatDamageDraw.visual(headwear);
        hatDamageDraw.deferCaps();
        boolean showHat = accessory || hatDamageDraw.level() == 3;
        try {
            var body = buffers.getBuffer(RenderType.entityCutoutNoCull(HairWoundAssets.texture(id, face, 0)));
            render(asleep ? "sleep" : "idle", 0, stack, body, 0, 0, showHat, Behaviors.IDLE, 0, hairLoss);
            hatDamageDraw.drawCaps(buffers);
            if (showHat) renderReplacementHat(stack, buffers, 0, 0);
            if (accessory) renderBadge(medal, stack, buffers, 0, 0);
            renderJunkHat(junk, stack, buffers, 0, 0);
            if (raincoat && coated) RaincoatRenderer.render(takeRaincoat(), stack, buffers, 0, 0);
        } finally {
            wear = 0; retention = 0; wearClear = false; coated = false; junkHat = false; activeCoat = null;
            hatDamageDraw.reset();
            hatScale = 1;
            hatProp = null;
            setExpression("");
        }
    }

    /** The prop uses the same authored hat frame, final braid pose and pregnancy lift as the original accessory. */
    private void renderReplacementHat(PoseStack stack,MultiBufferSource buffers,int light,int overlay){
        String broken=brokenHat();
        if(broken!=null){
            for(var part:parts)if(accessoryPart(part)){
                if(!held(part.start))break;
                stack.pushPose();stack.scale(1/16f,1/16f,1/16f);stack.mulPose(rigid.frame(part.start));stack.scale(16,16,16);
                PropModels.render(broken,8,stack,evidenceBuffers("hat",buffers),light,overlay);
                stack.popPose();return;
            }
            if(squeezeState.active()||squeezeCollapsed){
                PropModels.renderWarped(broken,8,0,crownMatrix(brokenHatBone()),stack,evidenceBuffers("hat",buffers),
                        light,overlay,squeezeState,squeezeFrame(),squeezeCollapsed,squeezeCollapseGrounded);
                return;
            }
            stack.pushPose();applyCrownFrame(stack,brokenHatBone());
            PropModels.render(broken,8,stack,evidenceBuffers("hat",buffers),light,overlay);
            stack.popPose();return;
        }
        if(hatProp==null)return;
        if(squeezeState.active()||squeezeCollapsed){
            var m=crownMatrix(hatFollowBone());
            var seat=HatGeometry.anchor();float fit=hatDamageDraw.fit();
            m.translate(seat.x,seat.y,seat.z).scale(fit,fit,fit).translate(-seat.x,-seat.y,-seat.z);
            PropModels.renderWarped(hatProp,8,hatDamageDraw.level(),m,stack,evidenceBuffers("hat",buffers),
                    light,overlay,squeezeState,squeezeFrame(),squeezeCollapsed,squeezeCollapseGrounded);
            return;
        }
        stack.pushPose();
        applyHatFrame(stack);
        var seat=HatGeometry.anchor().div(16);float fit=hatDamageDraw.fit();
        stack.translate(seat.x,seat.y,seat.z);stack.scale(fit,fit,fit);stack.translate(-seat.x,-seat.y,-seat.z);
        PropModels.renderHat(hatProp,hatDamageDraw.level(),-1,stack,evidenceBuffers("hat",buffers),light,overlay);
        stack.popPose();
    }
    /** Her own accessory when it is one that breaks like a shell: a mesh for each damage level, moved by the one bone of the whole one. */
    private String brokenHat(){return hatProp!=null?null:PropModels.broken("accessory_"+id,hatDamageDraw.level());}
    private int brokenHatBone(){
        for(var part:parts)if(accessoryPart(part))return bindings[part.start].first();
        throw new IllegalStateException("No accessory on "+id);
    }
    private int shellBone(){
        for(int i=0;i<bones.length;i++)if(bones[i].name().equals("shell"))return i;
        return -1;
    }
    private void applyHatFrame(PoseStack stack){applyCrownFrame(stack,hatFollowBone());}
    private void applyCrownFrame(PoseStack stack,int bone){
        stack.scale(1/16f,1/16f,1/16f);
        if(pregnancyBelly>.001f)stack.mulPose(crown);
        stack.mulPose(world[bone]);
        if(retention>0)stack.translate(0,0,retention*retentionCrownZ());
        stack.scale(16,16,16);
    }
    /**
     * Junk headwear sits on the bare crown of every form, living or remains: the features frame (the worn hat bone's parent,
     * so a Marisa's hat clips and the aquatic hat's size stay with her own hat) and the prop's authored seat for this form
     * (art/props/junk-headwear).
     */
    private void renderJunkHat(JunkHeadwear junk,PoseStack stack,MultiBufferSource buffers,int light,int overlay){
        if(junk==null)return;
        String prop="junk_"+junk.id();
        var seat=PropModels.anchor(prop,id);
        if(seat==null)throw new IllegalStateException("No junk headwear seat for "+id);
        if(squeezeState.active()||squeezeCollapsed){
            var m=crownMatrix(featuresBone()).scale(16f).mul(seat.matrix()).scale(1f/16f);
            PropModels.renderWarped(prop,0,0,m,stack,evidenceBuffers("hat",buffers),
                    light,overlay,squeezeState,squeezeFrame(),squeezeCollapsed,squeezeCollapseGrounded);
            return;
        }
        stack.pushPose();
        applyCrownFrame(stack,featuresBone());
        stack.mulPose(seat.matrix());
        PropModels.render(prop,0,stack,evidenceBuffers("hat",buffers),light,overlay);
        stack.popPose();
    }
    private float[] remainsSkinFrame;
    /** Midline X of the rest bodySurface bounds, in model blocks (sagittal split plane for F14). */
    float bodyCenterX(){
        if(remainsSkinFrame==null){
            float minX=Float.MAX_VALUE,minY=Float.MAX_VALUE,minZ=Float.MAX_VALUE,maxX=-Float.MAX_VALUE,maxY=-Float.MAX_VALUE,maxZ=-Float.MAX_VALUE;
            for(var part:parts)if(bodySurface(part.name))for(int v=part.start;v<part.start+part.count;v++){
                float x=restVertices[v*8],y=restVertices[v*8+1],z=restVertices[v*8+2];
                minX=Math.min(minX,x);maxX=Math.max(maxX,x);minY=Math.min(minY,y);maxY=Math.max(maxY,y);minZ=Math.min(minZ,z);maxZ=Math.max(maxZ,z);
            }
            if(minX>maxX)return 0f;
            remainsSkinFrame=new float[]{(minX+maxX)/2,(minZ+maxZ)/2,Math.max(.001f,(maxX-minX)/2),Math.max(.001f,(maxZ-minZ)/2),minY,Math.max(.001f,maxY-minY)};
        }
        return remainsSkinFrame[0]/16f;
    }
    /** Vertical midpoint of the rest bodySurface bounds, in model blocks (centered roll pivot over entity shadow). */
    float bodyCenterY(){
        bodyCenterX();
        return remainsSkinFrame==null?0f:(remainsSkinFrame[4]+remainsSkinFrame[5]/2)/16f;
    }
    /** Half-width of the rest bodySurface bounds, in model blocks. */
    float bodyHalfWidth(){
        bodyCenterX();
        return remainsSkinFrame==null?SqueezeDeform.REF_W/16f:remainsSkinFrame[2]/16f;
    }
    /** Half-height of the rest bodySurface bounds, in model blocks. */
    float bodyHalfHeight(){
        bodyCenterX();
        return remainsSkinFrame==null?SqueezeDeform.REF_CY/16f:remainsSkinFrame[5]*0.5f/16f;
    }
    /** Half-depth of the rest bodySurface bounds, in model blocks. */
    float bodyHalfDepth(){
        bodyCenterX();
        return remainsSkinFrame==null?SqueezeDeform.REF_CY/16f:remainsSkinFrame[3]/16f;
    }
    /**
     * The remains skin overlay: a cylindrical map over the rest skin (u around the body with the face at .5, v from the top to
     * the sole), drawn just outside the posed skin. Triangles an injury has replaced keep their own wound art.
     */
    void renderRemainsSkin(PoseStack stack,VertexConsumer buffer,int light,int overlay){
        if(remainsSkinFrame==null){
            float minX=Float.MAX_VALUE,minY=Float.MAX_VALUE,minZ=Float.MAX_VALUE,maxX=-Float.MAX_VALUE,maxY=-Float.MAX_VALUE,maxZ=-Float.MAX_VALUE;
            for(var part:parts)if(bodySurface(part.name))for(int v=part.start;v<part.start+part.count;v++){
                float x=restVertices[v*8],y=restVertices[v*8+1],z=restVertices[v*8+2];
                minX=Math.min(minX,x);maxX=Math.max(maxX,x);minY=Math.min(minY,y);maxY=Math.max(maxY,y);minZ=Math.min(minZ,z);maxZ=Math.max(maxZ,z);
            }
            if(minX>maxX)return;
            remainsSkinFrame=new float[]{(minX+maxX)/2,(minZ+maxZ)/2,Math.max(.001f,(maxX-minX)/2),Math.max(.001f,(maxZ-minZ)/2),minY,Math.max(.001f,maxY-minY)};
        }
        float[] f=remainsSkinFrame;float[] uv=new float[6];
        Vector3f n=new Vector3f(),e=new Vector3f(),a=new Vector3f(),b=new Vector3f(),c=new Vector3f();
        Vector3f na=new Vector3f(),nb=new Vector3f(),nc=new Vector3f();
        for(var part:parts){
            if(!bodySurface(part.name))continue;
            for(int first=part.start;first<part.start+part.count;first+=3){
                float minU=1,maxU=0;
                for(int corner=0;corner<3;corner++){
                    int offset=(first+corner)*8;
                    float u=(float)((Math.atan2((restVertices[offset]-f[0])/f[2],-(restVertices[offset+2]-f[1])/f[3])+Math.PI)/(2*Math.PI));
                    uv[corner*2]=u;uv[corner*2+1]=Math.clamp(1-(restVertices[offset+1]-f[4])/f[5],0,1);
                    minU=Math.min(minU,u);maxU=Math.max(maxU,u);
                    skin(first+corner,triangle[corner]);
                }
                // The back seam wraps like the sole char band (WoundRenderer.soleTexture).
                if(maxU-minU>.5f)for(int corner=0;corner<3;corner++)if(uv[corner*2]<.5f)uv[corner*2]+=1;
                n.set(triangle[1]).sub(triangle[0]).cross(e.set(triangle[2]).sub(triangle[0]));
                if(n.lengthSquared()<1e-16f)continue;n.normalize();
                // Smooth vertex normals keep neighbouring triangles on shared offset vertices (no seams); the polygon-offset render type
                // settles the fight with the skin, and the small lift stays below Skin.FACE_CARD_LIFT so the face cards win over the overlay.
                if(!woundVertexNormal(first,na))na.set(n);if(!woundVertexNormal(first+1,nb))nb.set(n);if(!woundVertexNormal(first+2,nc))nc.set(n);
                a.set(triangle[0]).fma(REMAINS_LIFT,na);b.set(triangle[1]).fma(REMAINS_LIFT,nb);c.set(triangle[2]).fma(REMAINS_LIFT,nc);
                WoundRenderer.emit(stack,buffer,light,overlay,a,b,c,uv[0],uv[1],uv[2],uv[3],uv[4],uv[5],na,nb,nc,255,e);
            }
        }
    }
    // ==== skin and wounds ====
    private void setExpression(String name){
        // A revision may carry its own named patch; otherwise borrow the alias's geometry.
        if(!expressionPatches.containsKey(name))name=geometryExpression(name);
        var next=expressionPatches.getOrDefault(name,List.of());
        if(next==activePatches)return;
        Skin.expression(restVertices,vertices,activePatches,next);
        activePatches=next;
    }

    private void cacheHairVisibility(Part part,boolean[] expressionVertices){
        // Resource-pack expression patches can move any part. Keep their original live scan.
        for(int index=part.start;index<part.start+part.count;index++)if(expressionVertices[index])return;
        int mask=(hairHidden(part,1)?1:0)|(hairHidden(part,2)?2:0)|(hairHidden(part,4)?4:0);
        staticHairMasks.put(part,mask);
    }
    boolean accessoryPart(Part part){
        // This configuration reloads after model construction, so read the current prefixes.
        var prefixes=LivingPresentation.variants.get(id).accessoryPrefixes();
        for(int i=0;i<prefixes.size();i++)if(part.name.startsWith(prefixes.get(i)))return true;
        return false;
    }
    private boolean hairHidden(Part part,int loss){
        if(loss==0)return false;
        Integer mask=staticHairMasks.get(part);if(mask!=null)return (loss&mask)!=0;
        var selected=HairWoundAssets.model(id);
        float x=0;for(int v=part.start;v<part.start+part.count;v++)x+=vertices[v*8];
        return (HairParts.lossMask(part.name,x,selected!=null&&selected.hair.contains(part.name))&loss)!=0;
    }
    private int[] skinRanges() {
        if (skinRanges == null) skinRanges = ranges(part -> part.anatomy.isEmpty() && bodySurface(part.name) && !part.name.contains("puff"));
        return skinRanges;
    }
    private int[] skinRanges;
    /** Ground a standing body's skin under the shared adult-state rotation and scale. */
    float presentationLift(float[] value, boolean accessory, int loss) {
        return Overlays.standingPresentationLift(restVertices, 8, skinRanges(), value);
    }

    /** Place the lowest visible source vertex above the floor during rigid contact poses. */
    public float contactLift(float angle,boolean accessory,int loss){
        float minimum=Float.MAX_VALUE,c=(float)Math.cos(angle*DEGREES),s=(float)Math.sin(angle*DEGREES);
        for(var part:parts){
            if(!part.anatomy.isEmpty()||part.name.contains("puff")||hairHidden(part,loss))continue;
            if(!accessory&&accessoryPart(part))continue;
            for(int v=part.start;v<part.start+part.count;v++)minimum=Math.min(minimum,(vertices[v*8+1]*c-vertices[v*8+2]*s)/16);
        }
        return minimum==Float.MAX_VALUE?0:.006f-minimum;
    }
    /** Exact lift (blocks) that keeps the standing body's lowest skin vertex on the ground when leaning by {@code degrees} ({@link LookUp}). */
    float leanLift(float degrees){
        return Overlays.standingPitchLift(restVertices, 8, skinRanges(), degrees);
    }
    /** Greatest lean-back angle (degrees) allowed by this model's geometry and visible worn/attached parts without sinking below ground. */
    float maxLean(boolean accessory, int loss) {
        return maxLeans.computeIfAbsent(loss * 2 + (accessory ? 1 : 0), key -> {
            int[] visible = ranges(part -> part.anatomy.isEmpty() && !part.name.contains("puff")
                    && !part.name.startsWith("face_") && !hairHidden(part, loss)
                    && (accessory || !accessoryPart(part)));
            return Overlays.maxStandingPitch(restVertices, 8, skinRanges(), visible, LookUp.MOST);
        });
    }
    private final Map<Integer, Float> maxLeans = new HashMap<>();
    /**
     * Exact lowest-vertex ground clearance (blocks) under an arbitrary axis-aligned forward roll
     * {@code Y(-relYaw) * X(-forwardAngle) * Y(+relYaw)}. Smoothly reaches zero at upright 360° multiples.
     */
    public float rollLift(float forwardAngle,float relYaw,boolean accessory,int loss){
        float minimum=Float.MAX_VALUE;
        for(var part:parts){
            if(!part.anatomy.isEmpty()||part.name.contains("puff")||hairHidden(part,loss))continue;
            if(!accessory&&accessoryPart(part))continue;
            for(int v=part.start;v<part.start+part.count;v++)
                minimum=Math.min(minimum,BodyRollMath.rotatedY(vertices[v*8],vertices[v*8+1],vertices[v*8+2],forwardAngle,relYaw));
        }
        return minimum==Float.MAX_VALUE?0:BodyRollMath.rollLift(minimum,forwardAngle);
    }
    /** The item follows the midpoint of the two actual transformed lock tips. */
    public Vector3f gripPoint(){
        if(!gripping||gripBones==null)return null;
        var result=new Vector3f();
        for(int i=0;i<2;i++)result.add(world[gripBones[i]].transformPosition(new Vector3f(gripPoints[i])));
        return result.div(32);
    }
    private RigidParts rigidParts(){
        if(!rigidRead){
            rigidRead=true;int n=parts.size();var names=new String[n];var starts=new int[n];var counts=new int[n];
            for(int i=0;i<n;i++){names[i]=parts.get(i).name;starts[i]=parts.get(i).start;counts[i]=parts.get(i).count;}
            rigid=RigidParts.of(id,names,starts,counts,bindings,restVertices,bones);
        }
        return rigid;
    }
    boolean hasHardParts(){return rigidParts()!=null;}
    /** What a renderer scales the whole picture by on top of this model's space, for the coming draw: hard parts are not squashed by it. */
    void setStretch(Matrix3f linear){stretch=linear;}
    /** Places the hard pieces for this frame's final bones. */
    private void poseRigid(boolean accessory){
        rigidWorn=accessory&&hatProp==null&&!kotatsuWrap;
        if(rigidParts()!=null)rigid.pose(this::carry,stretch);
    }
    private void carry(int vertex,Vector3f point){
        carriedRest.set(point);
        if(retention>0&&rigidGroups()[vertex]==1)point.z+=retention*retentionCrownZ();
        Skin.blend(point,carriedSecond,bindings[vertex],world);
        int feature=featureBones[vertex];if(feature>=0)featureTransforms[feature].transformPosition(point);
        swell(vertex,carriedRest,point);
        applySqueeze(point);
    }
    /** Whether this vertex is placed with its hard piece instead of skinned. */
    private boolean held(int vertex){return rigid!=null&&rigid.holds(vertex)&&(rigidWorn||!woundAccessoryVertex(vertex));}
    private boolean strandVertex(int vertex){
        if(strandVertices==null){strandVertices=new boolean[bindings.length];
            for(int i=0;i<bindings.length;i++)strandVertices[i]=WallYield.strand(bones,bindings[i].first());}
        return strandVertices[vertex];
    }
    /** Where a soft vertex belongs before any squeeze: a swinging strand where its bones put it, everything else at rest. */
    private Vector3f belongs(int vertex,Vector3f target){
        if(strandVertex(vertex))skinBase(vertex,target);
        else target.set(restVertices[vertex*8],restVertices[vertex*8+1],restVertices[vertex*8+2]);
        return target;
    }
    private boolean housed(){return rigid!=null&&rigidWorn&&rigid.houses();}
    /** The soft body stays inside the shell or table she has on. */
    private void keep(int vertex,Vector3f point){
        if(housed())rigid.keep(belongs(vertex,keptFrom),strandVertex(vertex),point);
    }
    /** Per vertex: a hair part, which hangs freely at the dish instead of being pressed onto the rim (lazy). */
    private boolean[] hairVertices;
    void skin(int index, Vector3f target) {
        if(held(index)){rigid.placed(index,target);if(wallTurns!=null)wallTurns.apply(index,target);return;}
        skinBase(index,target);
        skinOver(index,target);
    }
    /** Unwarped posed vertex (bones + pregnancy swell) before squeeze deformation, used for adaptive squeeze subdivision. */
    private void skinUnwarped(int index, Vector3f target) {
        skinBase(index,target);
        swell(index,restPoint.set(restVertices[index*8],restVertices[index*8+1],restVertices[index*8+2]),target);
    }
    /** What the belly, a wrap, a wall and a dish do to a skinned point of this vertex's part. */
    private void skinOver(int index,Vector3f target){
        swell(index,restPoint.set(restVertices[index*8],restVertices[index*8+1],restVertices[index*8+2]),target);
        applySqueeze(target);
        keep(index,target);
        clearOver(index,target);
    }
    private void clearOver(int index,Vector3f target){
        if(wearClear&&overWearVertex(index)&&(retention<=0||rigidGroups()[index]!=1))CareWearRenderer.clearHair(target);
        if(coated)raincoat.clear(activeCoat,index,target);
        if(wallTurns!=null)wallTurns.apply(index,target);
        if(pressingDish)dishFit.press(target, hairVertex(index));
    }
    private boolean hairVertex(int index) {
        if (hairVertices == null) {
            hairVertices = new boolean[bindings.length];
            for (var part : parts) if (!accessoryPart(part) && LeashRing.hair(part.name, !part.anatomy.isEmpty()))
                Arrays.fill(hairVertices, part.start, part.start + part.count, true);
        }
        return hairVertices[index];
    }
    private int featuresBone=-1;
    /** The face and crown features' frame, present on every form (the worn hat bone's parent on hatted forms). */
    private int featuresBone(){
        if(featuresBone<0){for(int i=0;i<bones.length;i++)if(bones[i].name().equals("features_squash"))featuresBone=i;
            if(featuresBone<0)throw new IllegalStateException("No features_squash bone in "+id);}
        return featuresBone;
    }
    private int hatFollowBone(){
        if(hatFollowBone==-2){hatFollowBone=-1;for(int i=0;i<bones.length;i++)if(bones[i].name().equals("hat_follow"))hatFollowBone=i;}
        return hatFollowBone;
    }
    /** Per vertex: 1 an accessory, 2 the body surface, 3 the face, 4 the mark on the rear, 0 the hair and everything else. */
    private byte[] rigidGroups(){
        if(rigidGroups==null){
            rigidGroups=new byte[bindings.length];var prefixes=LivingPresentation.variants.get(id).accessoryPrefixes();
            for(var part:parts){
                byte group=prefixes.stream().anyMatch(part.name::startsWith)?(byte)1
                        :bodySurface(part.name)||!part.anatomy.isEmpty()?(byte)2:part.face?(byte)3:Belly.rearMark(part.name)?(byte)4:0;
                Arrays.fill(rigidGroups,part.start,part.start+part.count,group);
            }
        }
        return rigidGroups;
    }
    /** The posed vertex on the pregnant body: the skin goes over into the belly, everything else rides the head above it. */
    private void swell(int index,Vector3f rest,Vector3f target){
        if(pregnancyBelly<=.001f)return;
        byte group=rigidGroups()[index];
        Belly.of(id).swell(target,rest,world[rootBone()],rootInverse,group==1?pregnancyBelly*hatShare:pregnancyBelly,pregnancyContraction,
                switch(group){case 2->Belly.Layer.SKIN;case 3->Belly.Layer.FACE;case 4->Belly.Layer.MARK;default->Belly.Layer.WORN;},bowing);
        if(softSkin!=null)softSkin.posed(target);
        if(group==1)target.add(hatCarry);
    }
    /** This frame's root for the belly; the hat lets go of it as a clip moves the hat away from its rest mount. */
    private void rideBelly(){
        int hat=hatFollowBone();
        rootInverse.set(world[rootBone()]).invert();hatCarry.zero();softSkin=delivery==null?null:delivery.softSkin(world[rootBone()]);
        hatShare=PregnancyAttachments.hatShare(hat>=0?pose[hat]:null);
        crown.set(world[rootBone()]).mul(Belly.of(id).crown(pregnancyBelly*hatShare,pregnancyContraction,new Matrix4f())).mul(rootInverse);
    }
    /** A posed point worn on the head (model units), carried on by her belly in place. */
    Vector3f rideBelly(Vector3f posed){
        if(pregnancyBelly>.001f)Belly.of(id).swell(posed,null,world[rootBone()],rootInverse,pregnancyBelly,pregnancyContraction,Belly.Layer.WORN,null);
        return posed;
    }
    /** The posed point that her belly carries to this drawn one. */
    Vector3f underBelly(Vector3f drawn){
        if(pregnancyBelly>.001f)world[rootBone()].transformPosition(Belly.of(id).crown(pregnancyBelly,pregnancyContraction,new Matrix4f()).invert()
                .transformPosition(rootInverse.transformPosition(drawn)));
        return drawn;
    }
    /** A hat her braid holds goes with its tip; where the clip itself lays the hat down, the braid follows the hat there. */
    private void rideBraid(boolean braidWorks){
        if(hatInBraid>0){
            var away=braidPose.tipLift();
            crown.lerp(new Matrix4f().translation(away),hatInBraid);hatShare*=1-hatInBraid;hatCarry.set(away).mul(hatInBraid);
        }else if(hatShare<1&&braidWorks)braidPose.lead(braidPose.tipLift().mul(hatShare-1));
    }
    private void skinBase(int index, Vector3f target) {
        // Wounds and retained attachments can separate corners that otherwise share a rest-point key.
        boolean moved=woundDisplay!=null&&woundDisplay.moved(index)||retention>0&&overWearVertex(index);
        if(!moved&&skinningCache.read(index,target))return;
        skinBase(index,target,world);
        // Pregnancy and rigid accessory lifts happen in skin(), after this cached base position.
        if(!moved)skinningCache.write(index,target);
    }
    private void skinBase(int index,Vector3f target,Matrix4f[] bones){
        Skin.base(index,target,second,vertices,bindings,bones,woundDisplay==null?retention>0?retain:null:retention>0?woundAndRetain:woundDeform,
                puffAmount,puffOffsets,featureBones,featureTransforms);
    }
    float[] woundVertices(){return vertices;}
    List<Part> woundParts(){return parts;}
    HairWoundRenderer.Topology woundTopology(){return woundTopology;}
    boolean woundVisible(Part part,int hairLoss,boolean accessory){return !hairHidden(part,hairLoss)&&((accessory&&hatProp==null)||!accessoryPart(part));}
    /** Reprojected fragment retains the original triangle's exact blended bone binding, without squeeze warp. */
    void woundSkinUnwarped(int triangle,float a,float b,float c,Vector3f rest,Vector3f target){
        if(retention>0){retain(triangle,retainedRest.set(rest));rest=retainedRest;}
        Skin.fragment(triangle,a,b,c,rest,target,second,bindings,world,featureBones,featureTransforms);
        swell(triangle,rest,target);
    }
    /** Applies post-squeeze clearances to a wound fragment matching {@link #woundSkin}. */
    void woundFinishSkin(int triangle,Vector3f target){
        if(hatDamageDraw.fit()<.999f&&woundAccessoryVertex(triangle))target.sub(hatDamageDraw.seat()).mul(hatDamageDraw.fit()).add(hatDamageDraw.seat());
        if(wearClear&&overWearVertex(triangle)&&(retention<=0||rigidGroups()[triangle]!=1))CareWearRenderer.clearHair(target);
        if(coated)raincoat.clear(activeCoat,triangle,target);
        if(wallTurns!=null)wallTurns.apply(triangle,target);
        if(pressingDish)dishFit.press(target, hairVertex(triangle));
    }
    /** Reprojected fragment retains the original triangle's exact blended bone binding. */
    void woundSkin(int triangle,float a,float b,float c,Vector3f rest,Vector3f target){
        if(held(triangle)){rigid.place(triangle,target.set(rest));if(wallTurns!=null)wallTurns.apply(triangle,target);return;}
        woundSkinUnwarped(triangle,a,b,c,rest,target);
        applySqueeze(target);
        if(housed())rigid.keep(strandVertex(triangle)?belongs(triangle,keptFrom):rest,strandVertex(triangle),target);
        woundFinishSkin(triangle,target);
    }
    private boolean woundAccessoryVertex(int vertex){
        if(woundAccessoryVertices==null){woundAccessoryVertices=new boolean[bindings.length];
            for(var part:parts)if(accessoryPart(part))Arrays.fill(woundAccessoryVertices,part.start,part.start+part.count,true);}
        return woundAccessoryVertices[vertex];
    }
    boolean woundDamagedHat(Part part){return hatDamageDraw.level()>0&&accessoryPart(part);}
    void woundHatQuad(int[] corners,float u,float v,Vector3f target){
        for(int i=0;i<4;i++){skin(corners[i],woundHatCorners[i]);if(hatDamageDraw.fit()<.999f)
            woundHatCorners[i].sub(hatDamageDraw.seat()).mul(hatDamageDraw.fit()).add(hatDamageDraw.seat());}
        target.set(woundHatCorners[0]).mul((1-u)*(1-v)).fma(u*(1-v),woundHatCorners[1])
                .fma(u*v,woundHatCorners[2]).fma((1-u)*v,woundHatCorners[3]);
    }
    /** The smooth normal the body loop draws this skin vertex with; false for non-skin parts and cards, which keep their own rules. */
    boolean woundVertexNormal(int vertex,Vector3f out){
        if(vertex<0||vertex>=bindings.length)return false;
        var angled=puffAmount>0&&puffSkinNormals!=null&&puffSkinNormals.has(vertex)?puffSkinNormals
                :skinNormals!=null&&skinNormals.has(vertex)?skinNormals:null;
        if(angled!=null)out.set(angled.normal(vertex));
        else if(houseNormals!=null&&houseNormals.groups[vertex]>=0)out.set(houseNormals.normals[houseNormals.groups[vertex]]);
        else return false;
        if(puffNormals!=null&&puffAmount>0&&puffNormals.groups[vertex]>=0)out.lerp(puffNormals.normals[puffNormals.groups[vertex]],puffAmount).normalize();
        return true;
    }
    /** The skin of a pregnant body, on which the wounds lie; null for one drawn on its own triangles. */
    BellySurface bellySurface(){return pregnancySurface;}
    BellySkin woundBelly(){return pregnancyBelly>.001f&&puffAmount<=0?bellySkin():null;}
    boolean woundPregnancyFace(String part){return pregnancyBelly>.001f&&part.startsWith("face_");}
    /** Replacement triangles retain the same pregnancy projection and real birth outlet subtraction; {@code normals} null: lit by its own plane. */
    boolean woundPatch(String part,Vector3f[] points,Vector3f[] normals,float[] uv,PoseStack stack,VertexConsumer buffer,int light,int overlay,
                       int red,int green,int blue,float alphaA,float alphaB,float alphaC){
        if(woundPregnancyFace(part)){
            PregnancyFaces.render(points,uv,delivery,stack,buffer,light,overlay,pregnancySurface,
                    Skin.faceLayerLift(part),red,green,blue,alphaA,alphaB,alphaC);return true;
        }
        return delivery!=null&&bodySurface(part)&&delivery.drawMotherTriangle(stack,buffer,light,overlay,points,normals,uv,
                red,green,blue,alphaA,alphaB,alphaC);
    }
}
