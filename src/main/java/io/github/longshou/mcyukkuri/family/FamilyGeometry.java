package io.github.longshou.mcyukkuri.family;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import java.io.IOException;
import java.io.UncheckedIOException;

/** Shared deterministic geometry. Source data comes from the packaged selected authoring recipe. */
public final class FamilyGeometry {
    public static final JsonObject DATA=read();
    private static final JsonObject STEM=DATA.getAsJsonObject("stem");
    private static final JsonObject GROWTH=DATA.getAsJsonObject("stemGrowth");
    private static final JsonArray EXTEND=GROWTH.getAsJsonArray("extend"), EMERGE=GROWTH.getAsJsonArray("fruit_emerge"),
            RIPEN=GROWTH.getAsJsonArray("fruit_ripen");
    private static final float BUD=GROWTH.get("bud_scale").getAsFloat(), PEDICEL_GROW=GROWTH.get("pedicel_grow").getAsFloat(),
            STAGGER=GROWTH.get("fruit_stagger").getAsFloat(), TIP_TAPER=GROWTH.get("tip_taper").getAsFloat()/16;
    private static final JsonObject PEDICEL=STEM.getAsJsonObject("pedicel");
    private static final double AHEAD=PEDICEL.get("forward").getAsDouble();
    /** Forehead placement of one stalk among {@code 1..3} springing from one spot (from {@code stem.json} {@code seats}): small root offset to her right (blocks), yaw turn and pitch tilt (degrees). */
    public record Seat(double right,float turn,float pitch){
        public Seat(double right,float turn){this(right,turn,0f);}
        public static final Seat CENTER=new Seat(0,0,0);
        Vec3 turn(Vec3 v){return turn==0?v:v.yRot((float)-Math.toRadians(turn));}
        /** Applies pitch around X (matching {@code Axis.XP.rotationDegrees(pitch)}) then yaw around Y ({@code -turn}). */
        public Vec3 orient(Vec3 v){
            Vec3 r=pitch==0?v:v.xRot((float)-Math.toRadians(pitch));
            return turn==0?r:r.yRot((float)-Math.toRadians(turn));
        }
    }
    private static final Seat[][] SEATS=seats();
    private static Seat[][] seats(){
        var raw=STEM.getAsJsonObject("seats");var out=new Seat[StalkRules.MAX_STALKS][];
        for(int total=1;total<=StalkRules.MAX_STALKS;total++){
            var row=raw.getAsJsonArray(String.valueOf(total));out[total-1]=new Seat[row.size()];
            for(int slot=0;slot<row.size();slot++){
                var vals=row.get(slot).getAsJsonArray();
                float pitch=vals.size()>=3?vals.get(2).getAsFloat():0f;
                out[total-1][slot]=new Seat(vals.get(0).getAsDouble()/16,vals.get(1).getAsFloat(),pitch);
            }
        }
        return out;
    }
    public static Seat seat(int total,int slot){
        var row=SEATS[Math.clamp(total,1,StalkRules.MAX_STALKS)-1];
        return row[Math.clamp(slot,0,row.length-1)];
    }
    /** A stalk with so many children (art/props/family-life/fit_stem.py), in blocks from its root at the mother's size 1. */
    private record Stalk(Vec3[] points,double[] radius,int[] sockets,int[] side,double[] reach,double[] drop){}
    private static final Stalk[] STALKS=new Stalk[5];
    static{for(int count=1;count<=5;count++)STALKS[count-1]=stalk(STEM.getAsJsonObject("stalks").getAsJsonObject(String.valueOf(count)));}
    private static Stalk stalk(JsonObject made){
        var at=made.getAsJsonArray("points");var points=new Vec3[at.size()];
        for(int k=0;k<points.length;k++){var p=at.get(k).getAsJsonArray();points[k]=new Vec3(p.get(0).getAsDouble()/16,p.get(1).getAsDouble()/16,p.get(2).getAsDouble()/16);}
        return new Stalk(points,blocks(made.getAsJsonArray("radius")),whole(made.getAsJsonArray("sockets")),whole(made.getAsJsonArray("side")),blocks(made.getAsJsonArray("reach")),blocks(made.getAsJsonArray("drop")));
    }
    private static double[] blocks(JsonArray units){var out=new double[units.size()];for(int k=0;k<out.length;k++)out[k]=units.get(k).getAsDouble()/16;return out;}
    private static int[] whole(JsonArray values){var out=new int[values.size()];for(int i=0;i<out.length;i++)out[i]=values.get(i).getAsInt();return out;}
    private static Stalk stalk(int count){return STALKS[Math.clamp(count,1,5)-1];}

    private static float sample(JsonArray knots,float progress) {
        var start=knots.get(0).getAsJsonArray();
        for(int i=1;i<knots.size();i++){
            var end=knots.get(i).getAsJsonArray();
            float from=start.get(0).getAsFloat(),to=end.get(0).getAsFloat();
            if(progress<=to)return Mth.lerp(Math.clamp((progress-from)/(to-from),0,1),start.get(1).getAsFloat(),end.get(1).getAsFloat());
            start=end;
        }
        return start.get(1).getAsFloat();
    }
    /** The stem grows by extension (reference: art/props/family-life/stem_growth.py): the grown arc-length fraction of
     *  the full stalk, revealed from the forehead root toward its tip. */
    public static float extension(float progress) { return progress>0?sample(EXTEND,progress):0; }
    /** Blocks (at maternal scale 1) behind the growing end over which the stalk narrows to its own tip radius. */
    public static double tipTaper() { return TIP_TAPER; }
    /** A pedicel starts when the growing tip reaches its socket's arc fraction and reaches full length over a fixed span of progress. */
    public static float pedicelGrowth(float progress,double fraction) {
        if(progress<=0)return 0;
        var start=EXTEND.get(0).getAsJsonArray();
        float reached=EXTEND.get(EXTEND.size()-1).getAsJsonArray().get(0).getAsFloat();
        for(int i=1;i<EXTEND.size();i++){
            var end=EXTEND.get(i).getAsJsonArray();
            float from=start.get(1).getAsFloat(),to=end.get(1).getAsFloat();
            if(fraction<=to){reached=Mth.lerp((float)Math.clamp((fraction-from)/(to-from),0,1),start.get(0).getAsFloat(),end.get(0).getAsFloat());break;}
            start=end;
        }
        return Math.clamp((progress-reached)/PEDICEL_GROW,0,1);
    }
    /** Fruit set after the whole stalk and their own pedicels, from the root (the highest index) toward the tip. */
    public static float fruitScale(float progress,int count,int index,float birthScale) {
        return sample(EMERGE,progress-STAGGER*(count-1-index))*Mth.lerp(sample(RIPEN,progress),Math.min(BUD,birthScale),birthScale);
    }
    private static JsonObject read() {
        try(var stream=FamilyGeometry.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/family.json")) {
            if(stream==null)throw new IllegalStateException("Missing family authoring export");
            return JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
        }catch(IOException error){throw new UncheckedIOException(error);}
    }
    /** How long the stalk is as a share of the longest. */
    public static double length(int count,float variance) { return DATA.getAsJsonArray("lengthScale").get(Math.clamp(count,1,5)-1).getAsDouble()*variance; }
    /** How thick the stalk is at each of its points, in blocks. */
    public static double[] radii(int count,float scale,float variance) {
        var made=stalk(count).radius();var out=new double[made.length];for(int k=0;k<out.length;k++)out[k]=made[k]*variance*scale;return out;
    }
    /** Which of its points carries this child, from the end of the stalk to the root. */
    public static int knot(int count,int index) { return stalk(count).sockets()[index]; }
    public static Vec3 root(YukkuriVariant mother) {
        var a=DATA.getAsJsonObject("variants").getAsJsonObject(mother.assetId()).getAsJsonArray("root");
        return new Vec3(a.get(0).getAsDouble()/16,a.get(1).getAsDouble()/16,a.get(2).getAsDouble()/16);
    }
    /** A point of the stalk on this mother: from her root, shifted to its seat, turned outward and carried out over her brim or fringe within its first rise. */
    private static Vec3 point(Vec3 at,float scale,float variance,YukkuriVariant mother,Seat seat) {
        var variant=DATA.getAsJsonObject("variants").getAsJsonObject(mother.assetId());
        // The places never shrink below the standard parent's, so small adults cannot press the children into one another.
        double extent=Math.max(1,scale),rise=at.y*variance*extent;
        double out=variant.has("depth_clearance")?variant.get("depth_clearance").getAsDouble()/16*extent*Math.clamp(rise/(variant.get("clearance_rise").getAsDouble()/16*extent),0,1):0;
        var relative=new Vec3(at.x*variance*extent,rise,at.z*variance*extent-out);
        return root(mother).scale(scale).add(seat.right()*scale,0,0).add(seat.orient(relative));
    }
    /** The authored points of the full-length stalk; a growing stem shows only its first part. */
    public static List<Vec3> arc(int count,float scale,float variance,YukkuriVariant mother) {
        return arc(count,scale,variance,mother,Seat.CENTER);
    }
    public static List<Vec3> arc(int count,float scale,float variance,YukkuriVariant mother,Seat seat) {
        List<Vec3> result=new ArrayList<>();for(var at:stalk(count).points())result.add(point(at,scale,variance,mother,seat));
        return result;
    }
    public static Vec3 socket(int count,int index,float scale,float variance,YukkuriVariant mother) {
        return socket(count,index,scale,variance,mother,Seat.CENTER);
    }
    public static Vec3 socket(int count,int index,float scale,float variance,YukkuriVariant mother,Seat seat) {
        return point(stalk(count).points()[knot(count,index)],scale,variance,mother,seat);
    }
    /** Where a pedicel points as it leaves its knot: to alternate sides and a little on along the stalk; an only child hangs straight down. */
    public static Vec3 branchHeading(int count,int index) {
        int side=stalk(count).side()[index];
        return side==0?Vec3.ZERO:new Vec3(side*Math.sqrt(1-AHEAD*AHEAD),0,-AHEAD);
    }
    /** Reach of the bent pedicel: at rest the child hangs plumb below its knot + this offset. */
    public static Vec3 hangOffset(int count,int index,float scale) {
        return hangOffset(count,index,scale,Seat.CENTER);
    }
    public static Vec3 hangOffset(int count,int index,float scale,Seat seat) {
        return seat.turn(branchHeading(count,index).scale(stalk(count).reach()[index]*Math.max(1,scale)));
    }
    /** This child's pedicel: its drop below the hang point before a fruit's own hang clearance, in blocks; no two on a stalk are alike. */
    public static double pendant(int count,int index,float motherScale) { return stalk(count).drop()[index]*motherScale; }
    /** Where the pedicel meets a fruit of this size, relative to its body origin in blocks: the registered hanging anchor, else the crown top. */
    public static Vec3 hangingAnchor(YukkuriVariant child,float fruitScale) {
        var shape=DATA.getAsJsonObject("variants").getAsJsonObject(child.assetId());
        var anchor=shape.getAsJsonArray("hanging_anchor");double size=fruitScale/16;
        return anchor==null?new Vec3(0,shape.get("crown_height").getAsDouble()*size,0)
                :new Vec3(anchor.get(0).getAsDouble()*size,anchor.get(1).getAsDouble()*size,anchor.get(2).getAsDouble()*size);
    }
    public static double hangClearance(YukkuriVariant child,float fruitScale) {
        var config=DATA.getAsJsonObject("variants").getAsJsonObject(child.assetId());
        return config.get(config.has("hang_clearance_height")?"hang_clearance_height":"crown_height").getAsDouble()/16*fruitScale;
    }
    /** At rest the curved pedicel ends hanging plumb: the fruit's anchor lies directly below socket + hangOffset. Birth drops from here. */
    public static Vec3 childBase(int count,int index,float progress,float motherScale,float variance,YukkuriVariant mother,YukkuriVariant child) {
        return childBase(count,index,progress,motherScale,variance,mother,child,GrowthSize.STEM);
    }
    public static Vec3 childBase(int count,int index,float progress,float motherScale,float variance,YukkuriVariant mother,YukkuriVariant child,float birthScale) {
        float size=fruitScale(progress,count,index,birthScale);
        var anchor=hangingAnchor(child,size);
        return socket(count,index,motherScale,variance,mother).add(hangOffset(count,index,motherScale))
                .add(-anchor.x,-pendant(count,index,motherScale)-hangClearance(child,size),-anchor.z);
    }
    /** Rest drop of the full pedicel's tip below its hang point, down to the anchor of a fruit of this size. */
    public static double pedicel(int count,int index,float motherScale,YukkuriVariant child,float fruitScale) {
        return pendant(count,index,motherScale)+hangClearance(child,fruitScale)-hangingAnchor(child,fruitScale).y;
    }
    public static Vec3 toWorld(YukkuriEntity mother,Vec3 local) {
        return toWorld(mother.position(),mother.yBodyRot,mother.getScale(),local);
    }
    /** A point of the mother's local frame for her standing at {@code at} turned to {@code yaw} (a stand she is still to take). */
    public static Vec3 toWorld(Vec3 at,float yaw,float scale,Vec3 local) {
        return at.add(local.yRot((float)Math.toRadians(180-yaw)).scale(scale));
    }
    private FamilyGeometry() {}
}
