package io.github.longshou.mcyukkuri.pose;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.longshou.mcyukkuri.motor.geom.GeometryJson;
import java.util.HashMap;
import java.util.Map;
import java.util.random.RandomGenerator;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The ways a live birth looks (standards/yukkuri-library/motions/variants/lore/births.json, exported with the root poses of her clips
 * into yukkuri_presentation/live_birth_pose.json): one is drawn for each birth and stays for all of it. Frames are those of her
 * labour clip, twenty a second.
 */
public final class BirthWay {
    private static final JsonObject DATA=GeometryJson.read("yukkuri_presentation/live_birth_pose.json").data();
    /** The knot parts round the child, and she is soft and squeezes it out through a line. */
    public static final BirthWay PARTED=new BirthWay("parted"),SQUEEZED=new BirthWay("squeezed");
    private static final BirthWay[] ALL={PARTED,SQUEEZED};
    /** The frame at which a child is born. */
    public static final int BORN=92;

    /** A band round what the opening is held apart by: how far it reaches beyond the one inside it, and its colours. */
    record Band(float wide,float high,int above,int below){}

    public final String id;
    private final JsonObject clips;
    final Band[] bands;
    final int inside;
    /** Half the width and height of the closed mark. */
    final float lineWide,lineHigh;
    /** How she and the child move, or null where the opening just parts. */
    final Soft soft;
    /** Where it just parts: from which frame it closes behind the child, how long that takes, and how wide it is then. */
    final float closeFrom,closeTicks,closeWide;

    /** The keys of the soft way. */
    static final class Soft {
        final Map<String,float[][]> skin,child;
        final float[][] wobbles;
        final float beat,fade,swing,shape,pixel,size,out,swell,bent,slipFrom,slipFar,slipPower;
        private Soft(JsonObject row){
            skin=keys(row.getAsJsonObject("skin"));child=keys(row.getAsJsonObject("child"));
            var wobble=row.getAsJsonObject("wobble");wobbles=rows(wobble.getAsJsonArray("at"));
            beat=number(wobble,"beat");fade=number(wobble,"fade");swing=number(wobble,"skin");shape=number(wobble,"child");
            var c=row.getAsJsonObject("child");pixel=number(row,"pixel");size=number(c,"size");out=number(c,"out");swell=number(c,"swell");bent=number(c,"bent");
            var slip=c.getAsJsonObject("slip");slipFrom=number(slip,"from");slipFar=number(slip,"far");slipPower=number(slip,"power");
        }
        /** What is soft swings on a little each time something comes free. */
        float wobble(float frame){
            float sum=0;
            for(var at:wobbles)if(frame>at[0])sum+=at[1]*(float)(Math.exp(-(frame-at[0])/fade)*Math.sin(2*Math.PI*(frame-at[0])/beat));
            return sum;
        }
    }

    private BirthWay(String id){
        this.id=id;var row=DATA.getAsJsonObject("ways").getAsJsonObject(id);clips=row.getAsJsonObject("clips");
        var line=Rig.floats(row.getAsJsonArray("line"));lineWide=line[0];lineHigh=line[1];inside=row.get("inside").getAsInt();
        var list=row.getAsJsonArray("bands");bands=new Band[list.size()];
        for(int i=0;i<bands.length;i++){var b=Rig.floats(list.get(i).getAsJsonArray());bands[i]=new Band(b[0],b[1],(int)b[2],(int)b[3]);}
        soft=row.has("skin")?new Soft(row):null;
        var close=row.getAsJsonObject("close");closeFrom=close==null?0:number(close,"from");closeTicks=close==null?1:number(close,"ticks");closeWide=close==null?0:number(close,"wide");
    }
    private static float number(JsonObject row,String name){return row.get(name).getAsFloat();}
    private static float[][] rows(JsonArray list){var out=new float[list.size()][];for(int i=0;i<out.length;i++)out[i]=Rig.floats(list.get(i).getAsJsonArray());return out;}
    private static Map<String,float[][]> keys(JsonObject row){
        var out=new HashMap<String,float[][]>();for(var e:row.entrySet())if(e.getValue().isJsonArray())out.put(e.getKey(),rows(e.getValue().getAsJsonArray()));return out;
    }
    /** Softly from key to key. */
    static float at(float[][] keys,float frame){
        if(frame<=keys[0][0])return keys[0][1];
        for(int i=1;i<keys.length;i++)if(frame<=keys[i][0]){float[] a=keys[i-1],b=keys[i];return a[1]+(b[1]-a[1])*Clips.smooth((frame-a[0])/(b[0]-a[0]));}
        return keys[keys.length-1][1];
    }

    public static BirthWay draw(RandomGenerator random){return ALL[random.nextInt(ALL.length)];}
    public static BirthWay byId(String id){return id.equals(SQUEEZED.id)?SQUEEZED:PARTED;}
    /** Her clip in it for an ordinary one ("labor", "boat_labor" or "postpartum"). */
    public String clip(String ordinary){return clips.get(ordinary).getAsString();}
    /** The way that has this clip, or null. */
    public static BirthWay ofClip(String clip){for(var way:ALL)for(var own:way.clips.entrySet())if(own.getValue().getAsString().equals(clip))return way;return null;}
    /** Whether this is the clip of a labour, whichever way. */
    public static boolean labour(String clip){return plays(clip,"labor")||plays(clip,"boat_labor");}
    /** Whether this is the clip of the rest after a birth, whichever way. */
    public static boolean resting(String clip){return plays(clip,"postpartum");}
    /** Whether this is the clip that stands for this ordinary one in one of the ways. */
    public static boolean plays(String clip,String ordinary){for(var way:ALL)if(way.clip(ordinary).equals(clip))return true;return false;}

    /** Her root bone at this frame of a clip a birth is played in (a labour, or tending the ripe stalk), as her model has it, in model units; a model without a pose of its own stands still. */
    public static Matrix4f root(String model,String clip,float frame){
        var out=new Matrix4f();var own=DATA.getAsJsonObject("variants").getAsJsonObject(model);if(own==null)return out;
        var tracks=own.getAsJsonObject("clips").getAsJsonObject(clip);if(tracks==null)return out;
        var pivot=Rig.floats(own.getAsJsonArray("pivot"));float seconds=frame/20,length=number(tracks,"duration");
        if(tracks.get("loop").getAsBoolean())seconds%=length;
        Vector3f move=track(tracks,"position",seconds,0),turn=track(tracks,"rotation",seconds,0).mul((float)Math.PI/180),size=track(tracks,"scale",seconds,1);
        return out.translation(pivot[0]+move.x,pivot[1]+move.y,pivot[2]+move.z).rotateZYX(turn.z,turn.y,turn.x).scale(size).translate(-pivot[0],-pivot[1],-pivot[2]);
    }
    private static Vector3f track(JsonObject tracks,String channel,float seconds,float otherwise){
        var keys=tracks.getAsJsonArray(channel);if(keys==null||keys.isEmpty())return new Vector3f(otherwise);
        // The keys are evenly spaced.
        int n=keys.size();float end=keys.get(n-1).getAsJsonArray().get(0).getAsFloat();
        int i=Math.clamp((int)(seconds/end*(n-1)),0,Math.max(0,n-2));
        while(i>0&&keys.get(i).getAsJsonArray().get(0).getAsFloat()>seconds)i--;
        while(i<n-2&&keys.get(i+1).getAsJsonArray().get(0).getAsFloat()<seconds)i++;
        float[] a=Rig.floats(keys.get(i).getAsJsonArray()),b=Rig.floats(keys.get(Math.min(n-1,i+1)).getAsJsonArray());
        float q=b[0]>a[0]?Math.clamp((seconds-a[0])/(b[0]-a[0]),0,1):0;
        return new Vector3f(a[1],a[2],a[3]).lerp(new Vector3f(b[1],b[2],b[3]),q);
    }
}
