package io.github.longshou.mcyukkuri.pose;

import io.github.longshou.mcyukkuri.motor.geom.BraidChain;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Presentation geometry only. Callers choose when each overlay applies. */
public final class Overlays {
    private Overlays() {}
    public static Matrix4f presentation(float[] value){
        return new Matrix4f().rotateZYX(value[2]*Compose.DEGREES,value[1]*Compose.DEGREES,value[0]*Compose.DEGREES)
                .scale(value[3],value[4],value[5]);
    }
    private static float minRotatedY(float[] vertices, int stride, int[] ranges, float c, float s) {
        float minimum = Float.MAX_VALUE;
        for (int r = 0; r < ranges.length; r += 2) {
            int start = ranges[r], end = start + ranges[r + 1];
            for (int v = start; v < end; v++) {
                minimum = Math.min(minimum, vertices[v * stride + 1] * c - vertices[v * stride + 2] * s);
            }
        }
        return minimum;
    }
    /** Ground a standing body's skin vertices (flat {@code [start, count]} pairs) under {@code rotateX(degrees)}. */
    public static float standingPitchLift(float[] vertices, int stride, int[] skinRanges, float degrees) {
        if (skinRanges.length == 0 || degrees == 0f) return 0f;
        float c = (float) Math.cos(degrees * Compose.DEGREES), s = (float) Math.sin(degrees * Compose.DEGREES);
        float restMin = minRotatedY(vertices, stride, skinRanges, 1f, 0f);
        float rotatedMin = minRotatedY(vertices, stride, skinRanges, c, s);
        return restMin == Float.MAX_VALUE ? 0f : (restMin - rotatedMin) / 16f;
    }
    /**
     * Greatest lean-back angle (degrees in {@code [0, limit]}) at which body skin rests on the ground and no visible worn
     * or attached part sinks below it. Computed purely from geometry (no species list).
     */
    public static float maxStandingPitch(float[] vertices, int stride, int[] skinRanges, int[] visibleRanges, float limit) {
        if (skinRanges.length == 0 || visibleRanges.length == 0 || limit <= 0f) return 0f;
        float restMin = minRotatedY(vertices, stride, skinRanges, 1f, 0f);
        if (restMin == Float.MAX_VALUE) return 0f;
        float floor = restMin - 0.01f; // 0.01 model units = 0.000625 blocks for coplanar seams
        float best = 0f;
        for (float deg = 0.25f; deg <= limit + 1e-4f; deg += 0.25f) {
            float angle = Math.min(deg, limit);
            float c = (float) Math.cos(angle * Compose.DEGREES), s = (float) Math.sin(angle * Compose.DEGREES);
            float lift = restMin - minRotatedY(vertices, stride, skinRanges, c, s);
            if (minRotatedY(vertices, stride, visibleRanges, c, s) + lift >= floor) best = angle;
            else break;
        }
        return best;
    }
    /** Ground a standing body's skin vertices under a full adult-state presentation transform. */
    public static float standingPresentationLift(float[] vertices, int stride, int[] skinRanges, float[] value) {
        if (skinRanges.length == 0) return 0f;
        var transform = presentation(value);
        var point = new Vector3f();
        float minimum = Float.MAX_VALUE;
        for (int r = 0; r < skinRanges.length; r += 2) {
            int start = skinRanges[r], end = start + skinRanges[r + 1];
            for (int v = start; v < end; v++) {
                point.set(vertices[v * stride], vertices[v * stride + 1], vertices[v * stride + 2]);
                minimum = Math.min(minimum, transform.transformPosition(point).y / 16f);
            }
        }
        return minimum == Float.MAX_VALUE ? 0f : Math.max(0f, ReproductionPose.GROUND_MARGIN - minimum);
    }
    public interface Contact {
        void compose();
        float minimumY();
        Vector3f mouth();
    }
    public static void extendAnatomy(Rig.Bone[] bones,float[][] pose,Clips.Clip extend,float amount) {
        for(var track:extend.tracks)if(bones[track.bone].name.startsWith("anatomy_"))
            track.sample(extend.duration*amount,pose[track.bone]);
    }
    /** The pitch a feeding body may lean with (degrees), and how far it goes sideways and ahead over a nest's rim (model units). */
    private static final float RIM_PITCH=10,RIM_SIDE=.08f*16,RIM_AHEAD=.03f*16;
    /**
     * Feeding over the rim of a nest: the young on its raised pad offers its mouth above hers. The rim keeps her soles where they are, so she leans
     * her mouth to {@code target} (the young's, in her frame) and stretches about her heel, as far as the contact has come ({@code blend} 0..1).
     */
    public static void overRim(Contact contact,float[][] pose,Matrix4f[] world,int root,Vector3f target,float blend){
        float floor=contact.minimumY();float[] value=pose[root];
        value[3]=Math.max(-RIM_PITCH,value[3]);contact.compose();
        float base=value[3],mouthY=contact.mouth().y,height=mouthY+(target.y-mouthY)*blend;
        // Down to a lower mouth or up to a higher one, inside the same pitch budget and at the same sole height.
        float side=mouthY>height?-1:1,low=0,high=Math.max(0,RIM_PITCH-side*base)*blend;
        for(int i=0;i<7;i++){
            float pitch=(low+high)*.5f;value[3]=base+side*pitch;contact.compose();
            if((contact.mouth().y+floor-contact.minimumY()-height)*side<0)low=pitch;else high=pitch;
        }
        value[3]=base+side*high;contact.compose();
        var mouth=contact.mouth();
        value[0]+=Math.clamp((target.x-mouth.x)*blend,-RIM_SIDE,RIM_SIDE);
        value[2]+=Math.clamp((target.z-mouth.z)*blend,-RIM_AHEAD,RIM_AHEAD);
        contact.compose();Compose.raise(world,floor-contact.minimumY());
        // Stretch about the heel. The sole centre shifts at most .7 model pixels toward the rim.
        float rear=2.5f,lip=contact.mouth().z,stretch=Math.clamp(1+(lip-target.z)*blend/(rear-lip),1,1.28f);
        for(var bone:world){
            bone.scaleLocal(1,1,stretch);
            bone.m32(bone.m32()+rear*(1-stretch));
        }
    }
    /** How far a tall body has to bow for its mouth to come down to {@code y} (model units). */
    public static float bowReach(Contact contact,TrunkBow trunk,float[][] pose,Matrix4f[] world,int root,Vector3f mouth,float y,TrunkBow.Toward toward){
        float[] value=pose[root];float pitch=value[3];
        value[3]=0;contact.compose();
        float reach=trunk.reach(mouth,new Matrix4f(world[root]).invert().transformPosition(new Vector3f(0,y,0)).y,toward);
        value[3]=pitch;contact.compose();
        return reach;
    }
    /** Bow a tall body down over its foot. What the clip tips the whole block forward goes into the bow. */
    public static void bow(Contact contact,TrunkBow trunk,Rig.Bone[] bones,float[][] pose,Matrix4f[] world,int root,TrunkBow.Held held){
        float[] value=pose[root];float sole=contact.minimumY();
        if(!held.upright()&&value[3]<0){value[3]*=held.tipped();contact.compose();value[1]+=sole-contact.minimumY();contact.compose();}
        trunk.apply(bones,world,root,held);
    }
    /** Existing full pickup / put-down bow, degrees of forward pitch about the root (within the 12 degree body budget). */
    public static final float CARRY_LEAN_DEGREES=9;
    /** Walking under a load keeps this share less of the authored sway (project design). */
    public static final float CARRY_GAIT_DAMP=.3f;
    public static void carryLean(Contact contact,float[][] pose,Matrix4f[] world,int root,float lean){
        float floor=contact.minimumY();pose[root][3]-=lean*CARRY_LEAN_DEGREES;contact.compose();
        float lowered=contact.minimumY();if(lowered<floor)Compose.raise(world,floor-lowered);
    }
    public static void gait(float[][] pose,float[][] defaults,float load){
        float keep=1-CARRY_GAIT_DAMP*load;
        for(int i=0;i<pose.length;i++)for(int k=0;k<9;k++)pose[i][k]=defaults[i][k]+(pose[i][k]-defaults[i][k])*keep;
    }
    public static void cheeks(float[] root,float amount){float wide=1+.2f*amount,tall=1+.14f*amount;root[6]*=wide;root[7]*=tall;root[8]*=wide;}
    /** Boarding pitch and roll share one body tilt budget (degrees, the neckless-ball rule): the lean keeps its direction, not its size. */
    public static final float BOARDING_TILT=12;
    public static void boarding(float[] root,float pitch,float roll,float squash,float yaw){
        root[4]=Math.clamp(root[4],-8,8)*yaw;
        float lean=(float)Math.hypot(pitch,roll),keep=lean>BOARDING_TILT?BOARDING_TILT/lean:1;
        root[0]=root[1]=root[2]=0;root[3]=pitch*keep;root[5]=roll*keep;
        float wide=1+(1-squash)*.5f;root[6]=wide;root[7]=squash;root[8]=wide;
    }
    public static void hat(float[] root,float phase,boolean returning,float lift,float depth){
        float q=Math.clamp(phase,0,1);if(returning)q=1-q;
        float rise=Math.min(1,q/.55f);rise=rise*rise*(3-2*rise);
        float forward=Math.max(0,(q-.4f)/.6f);forward=forward*forward*(3-2*forward);
        root[1]+=lift*rise;root[2]+=depth*forward;
    }
    /**
     * Roll the worn basin around the crown while its wearer lies on her back and rolls over. Its rear rim slides on the ground until
     * the head lifts it clear. It is left pushed back over the crown: the braid pulls it straight afterwards ({@code hat_straighten}).
     */
    public static void basinHat(String clip,float pitch,Matrix4f head,Matrix4f hat,float scale,Vector3f anchor){
        if(!clip.equals("supine_getup")&&!clip.equals("supine_slide")&&!clip.equals("supine_struggle"))return;
        // Keep the front clear of the eyes, letting the head turn under the basin as it rocks.
        float angle=(31-.71f*pitch)*Compose.DEGREES,seat=8.8f;
        hat.set(head).rotateX(angle);
        float back=(float)(anchor.z*Math.cos(angle)-9*Math.sin(angle));
        // The basin lip has 24 corners at y=8.1, .9 below the inner ring. Find the lowest corner after roll.
        double step=Math.PI/12;
        double low=Math.rint(Math.atan2(-hat.m01(),-hat.m21())/step)*step;
        float drop=10.13f*scale*(float)(hat.m01()*Math.sin(low)+hat.m21()*Math.cos(low));
        float floor=(hat.m31()+hat.m11()*(seat-.9f*scale)+drop-.001f)/-hat.m21();
        back=Math.min(back,floor);
        hat.translate(0,seat,back).scale(scale).translate(0,-9,-anchor.z);
    }
    /** Per-rig scratch: the extracted call boundary must not add escaping per-frame quaternions. */
    public static final class BraidScratch {
        private final Quaternionf turn=new Quaternionf(),full=new Quaternionf(),above=new Quaternionf();
    }
    /** The posed joints of a braid, then its tuft end. */
    public static double[] joints(Matrix4f[] world,int[] chain,float[] rest){
        int n=chain.length;
        double[] joints=new double[3*n+3];var p=new Vector3f();
        for(int i=0;i<=n;i++){
            world[chain[Math.min(i,n-1)]].transformPosition(p.set(rest[3*i],rest[3*i+1],rest[3*i+2]));
            joints[3*i]=p.x;joints[3*i+1]=p.y;joints[3*i+2]=p.z;
        }
        return joints;
    }
    /** Turn a braid from its posed joints toward the solved ones by this share. */
    public static void braid(Rig.Bone[] bones,Matrix4f[] world,float[][] pose,int[] chain,double[] joints,double[] solved,float weight,BraidScratch scratch){
        int n=chain.length;
        var at=new Vector3f((float)joints[0],(float)joints[1],(float)joints[2]);Vector3f from=new Vector3f(),to=new Vector3f();
        // Each segment swings from where the one above carried it, so the lobes never twist against each other.
        Quaternionf turn=scratch.turn.identity(),full=scratch.full.identity(),above=scratch.above.identity();var dir=new Vector3f();
        for(int i=0;i<n;i++){
            from.set((float)(joints[3*i+3]-joints[3*i]),(float)(joints[3*i+4]-joints[3*i+1]),(float)(joints[3*i+5]-joints[3*i+2]));
            to.set((float)(solved[3*i+3]-solved[3*i]),(float)(solved[3*i+4]-solved[3*i+1]),(float)(solved[3*i+5]-solved[3*i+2]));
            above.transform(dir.set(from));
            if(dir.lengthSquared()>1e-10f&&to.lengthSquared()>1e-10f)above.set(full.rotationTo(dir.x,dir.y,dir.z,to.x,to.y,to.z).mul(above));
            turn.identity().slerp(above,weight);
            world[chain[i]].set(new Matrix4f().translation(at).rotate(turn).translate((float)-joints[3*i],(float)-joints[3*i+1],(float)-joints[3*i+2])
                    .mul(world[chain[i]]));
            at.add(turn.transform(from));
        }
        // Any other bone under the chain (none on the authored rigs) follows its re-posed parent.
        for(int i=0;i<bones.length;i++){
            var bone=bones[i];if(bone.parent()<0||!Rig.descends(bones,i,chain[0]))continue;
            boolean inChain=false;for(int c:chain)inChain|=c==i;if(inChain)continue;
            float[] v=pose[i];
            Compose.local(world[i].set(world[bone.parent()]),bone,v);
        }
    }
    public static Matrix4f item(Rig.Bone[] bones,Matrix4f[] world,Clips.Track prop,Clips.Track grip,float time,float hold){
        var bone=bones[prop.bone];float[] v=new float[6];prop.sample(time,v);
        var turn=new Quaternionf().rotationZYX(v[5]*Compose.DEGREES,v[4]*Compose.DEGREES,v[3]*Compose.DEGREES);
        if(grip!=null&&grip.bone==prop.bone){
            float[] h=new float[6];grip.sample(0,h);
            for(int k=0;k<3;k++)v[k]+=(h[k]-v[k])*hold;
            turn.slerp(new Quaternionf().rotationZYX(h[5]*Compose.DEGREES,h[4]*Compose.DEGREES,h[3]*Compose.DEGREES),hold);
        }
        return new Matrix4f().scaling(1/16f).mul(world[prop.bone])
                .translate(bone.x+v[0],bone.y+v[1],bone.z+v[2]).rotate(turn).scale(16);
    }
}
