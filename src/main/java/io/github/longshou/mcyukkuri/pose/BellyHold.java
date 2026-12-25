package io.github.longshou.mcyukkuri.pose;

import io.github.longshou.mcyukkuri.motor.geom.BodyShape;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The locks and the braid of a pregnant yukkuri lie round her belly, along the way modelled for them ({@link Belly#hold}). It is an
 * ordinary pose of their bones over the clip's: a clip that takes a lock away from its place at rest has it, the belly gets it
 * back as the clip brings it home, and the hair swings on from here ({@link HairSim}).
 */
public final class BellyHold {
    /** A chain holds the belly when it is at least this share of her height long; a shorter one hangs. */
    private static final float LONG=.6f;
    /** From this much of the belly on it is held. */
    private static final float SHOWS=.4f;
    /** The clip has the lock when it moves the end this share of its length from where it rests, and nothing of it below the first. */
    private static final float NEAR=.25f,FAR=.55f;
    /** One lock: the name of its way, its bones from the head down, and their joints with the far end at rest. */
    private record Chain(String way,int[] bones,float[] rest,float side,float length) {}

    private final Belly belly;
    private final Rig.Bone[] bones;
    private final int root;
    private final List<Chain> chains=new ArrayList<>();
    private final Overlays.BraidScratch scratch=new Overlays.BraidScratch();

    private BellyHold(String id,Rig.Bone[] bones,int root){belly=Belly.of(id);this.bones=bones;this.root=root;}

    /** What of this model holds the belly, or null when nothing of it is long enough. */
    public static BellyHold of(String id,Rig.Bone[] bones,int root,float[] vertices,Skin.Binding[] bindings){
        var hold=new BellyHold(id,bones,root);
        for(String way:new String[]{"lock","braid"})for(String side:new String[]{"left","right"}){
            String hand="hand_"+side;var found=new ArrayList<Integer>();
            for(int k=1,b;(b=HairSim.index(bones,hand+"_"+way+"_"+k))>=0;k++)found.add(b);
            if(found.isEmpty())continue;
            found.addFirst(HairSim.index(bones,hand));found.add(HairSim.index(bones,hand+"_tip"));
            for(int k=2,b;(b=HairSim.index(bones,hand+"_tip_"+k))>=0;k++)found.add(b);
            int[] chain=found.stream().mapToInt(Integer::intValue).toArray();int n=chain.length;var rest=new float[3*n+3];
            for(int i=0;i<n;i++){var bone=bones[chain[i]];rest[3*i]=bone.x;rest[3*i+1]=bone.y;rest[3*i+2]=bone.z;}
            var end=HairSim.lockEnd(new Vector3f(rest[3*n-3],rest[3*n-2],rest[3*n-1]),chain[n-1],vertices,bindings);
            rest[3*n]=end.x;rest[3*n+1]=end.y;rest[3*n+2]=end.z;
            float length=0;for(int i=0;i<n;i++)length+=Vector3f.distance(rest[3*i],rest[3*i+1],rest[3*i+2],rest[3*i+3],rest[3*i+4],rest[3*i+5]);
            if(length>LONG*BodyShape.of(id).height())hold.chains.add(new Chain(way,chain,rest,Math.signum(rest[0]),length));
        }
        return hold.chains.isEmpty()?null:hold;
    }

    /** Lay the locks of this posed body round her belly; {@code free} is the share of them that something else works with. */
    public void pose(Matrix4f[] world,float[][] pose,float amount,float contraction,float free){
        float shown=Clips.smooth(amount/SHOWS)*(1-free);if(shown<=0)return;
        // The way lies on the belly; the bones pose the ordinary body, whose head the belly carries.
        var under=belly.crown(amount,contraction,new Matrix4f()).invert();var unroot=new Matrix4f(world[root]).invert();
        for(var chain:chains){
            var joints=Overlays.joints(world,chain.bones,chain.rest);int n=chain.bones.length;
            var end=unroot.transformPosition(new Vector3f((float)joints[3*n],(float)joints[3*n+1],(float)joints[3*n+2]));
            float weight=shown*(1-Clips.smooth((end.distance(chain.rest[3*n],chain.rest[3*n+1],chain.rest[3*n+2])/chain.length-NEAR)/(FAR-NEAR)));
            if(weight<=0)continue;
            var way=belly.hold(chain.way,amount,chain.side);
            for(var point:way)world[root].transformPosition(under.transformPosition(point));
            Overlays.braid(bones,world,pose,chain.bones,joints,along(joints,way),weight,scratch);
        }
    }
    /** The joints drawn along the way at their own distances, from where the chain hangs; past its end straight on. */
    private static double[] along(double[] joints,Vector3f[] way){
        var out=joints.clone();var at=new Vector3f((float)joints[0],(float)joints[1],(float)joints[2]);
        var from=new Vector3f(at);int next=1;
        for(int i=3;i<joints.length;i+=3){
            float step=(float)Math.sqrt(Math.pow(joints[i]-joints[i-3],2)+Math.pow(joints[i+1]-joints[i-2],2)+Math.pow(joints[i+2]-joints[i-1],2));
            while(next<way.length-1&&at.distance(way[next])<step)from.set(way[next++]);
            // Where the line from the last corner to the next one leaves the reach of this step.
            var line=new Vector3f(way[next]).sub(from).normalize();var back=new Vector3f(from).sub(at);
            float half=back.dot(line),far=-half+(float)Math.sqrt(Math.max(0,half*half-back.lengthSquared()+step*step));
            var to=new Vector3f(from).fma(far,line).sub(at).normalize(step);
            at.add(to);from.set(at);out[i]=at.x;out[i+1]=at.y;out[i+2]=at.z;
        }
        return out;
    }
}
