package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.List;

/**
 * The locks and the braid of a pregnant yukkuri lie round her belly, as posed on the model at some amounts of it ({@link Belly#hold}).
 * It is an ordinary turn of their bones on top of the clip's, so they keep their sway and the hair swings from here ({@link HairSim}).
 * A clip that works with a lock turns it far from its rest and so has it; as the clip brings it home the belly gets it back.
 */
public final class BellyHold {
    /** Degrees a clip may turn a chain in all with the belly keeping it, and from where on the clip has it alone. */
    private static final float SWAY=20,WORK=50;
    /** One lock: the name of its pose, its bones from the head down, and the side it is on. */
    private record Chain(String pose,int[] bones,float side) {}
    private final Belly belly;
    private final float[][] defaults;
    private final List<Chain> chains=new ArrayList<>();

    private BellyHold(String id,float[][] defaults){belly=Belly.of(id);this.defaults=defaults;}

    /** What of this model holds the belly, or null for one without such locks or whose locks lie better the way they hang; {@code defaults} is its pose at rest. */
    public static BellyHold of(String id,Rig.Bone[] bones,float[][] defaults){
        if(Belly.HANGING.contains(id))return null;
        var hold=new BellyHold(id,defaults);
        for(String pose:hold.belly.holds())for(int side=-1;side<=1;side+=2){
            String hand=side<0?"hand_left":"hand_right";var found=new ArrayList<Integer>();
            for(int k=1,b;(b=Rig.index(bones,hand+"_"+pose+"_"+k))>=0;k++)found.add(b);
            if(found.isEmpty())continue;
            found.addFirst(Rig.index(bones,hand));found.add(Rig.index(bones,hand+"_tip"));
            for(int k=2,b;(b=Rig.index(bones,hand+"_tip_"+k))>=0;k++)found.add(b);
            hold.chains.add(new Chain(pose,found.stream().mapToInt(Integer::intValue).toArray(),side));
        }
        return hold.chains.isEmpty()?null:hold;
    }

    /** Lay the locks of this pose round her belly before the bones are composed; {@code free} is the share of them that something else works with. */
    public void pose(float[][] pose,float amount,float free){
        for(var chain:chains){
            float x=0,y=0,z=0;
            for(int bone:chain.bones){x+=pose[bone][3]-defaults[bone][3];y+=pose[bone][4]-defaults[bone][4];z+=pose[bone][5]-defaults[bone][5];}
            float weight=(1-free)*(1-Clips.smooth(((float)Math.sqrt(x*x+y*y+z*z)-SWAY)/(WORK-SWAY)));
            for(int i=0;i<chain.bones.length;i++){
                var turn=belly.hold(chain.pose,i,amount);var bone=pose[chain.bones[i]];
                bone[3]+=weight*turn.x;bone[4]+=weight*turn.y*chain.side;bone[5]+=weight*turn.z*chain.side;
            }
        }
    }
}
