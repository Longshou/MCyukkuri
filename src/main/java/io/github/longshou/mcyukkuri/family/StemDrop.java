package io.github.longshou.mcyukkuri.family;

import com.google.gson.JsonObject;
import io.github.longshou.mcyukkuri.motor.geom.GeometryJson;

/**
 * The last seconds of a ripe stem (family.json {@code stemDrop}, passed as a film 12-27): the fruit get heavy and weigh the stalk down,
 * one after the other trembles, slips a little and lets go, and the stalk springs up each time. The clock is the server's
 * (ticks since the first fruit let go), so the place a fruit lets go from is the one it is drawn at.
 */
public final class StemDrop {
    private static final JsonObject DATA=GeometryJson.read("yukkuri_presentation/family.json").data().getAsJsonObject("stemDrop");
    /** From when on the fruit get heavy, when they are, how long one lets go after the other, and how long the empty stalk still swings after the last landing. */
    public static final int HEAVY=whole("from");
    private static final int RIPE=whole("ripe"),APART=whole("apart"),AFTER=whole("after");
    private static final float BEND=number("bend"),SPRING=number("spring_hz"),DAMPING=number("damping"),SWAY=number("sway"),SWAY_TICKS=number("sway_ticks"),BOB=number("bob"),
            TREMBLE=number("tremble"),SHAKE=number("shake"),SHAKE_HZ=number("shake_hz"),SHIVER=number("shiver"),STRETCH=number("stretch"),SLIP=number("slip"),SLIP_FAR=number("slip_far");
    private static float number(String name){return DATA.get(name).getAsFloat();}
    private static int whole(String name){return DATA.get(name).getAsInt();}
    private static final float TURN=(float)(2*Math.PI);
    private static float sin(float turn){return (float)Math.sin(turn);}
    private static float smooth(float q){q=Math.clamp(q,0,1);return q*q*(3-2*q);}

    /** When this fruit lets go, in ticks after the first one. */
    public static int release(int index){return index*APART;}
    /** When an emptied stalk of so many fruit has sprung back. */
    static int over(int count){return release(count-1)+AFTER;}
    /** How much of their weight the fruit pull with. */
    static float heavy(float ticks){return smooth((ticks-HEAVY)/(RIPE-HEAVY));}
    /** How far the stalk hangs down (radians at its tip): a spring under the weight of what still hangs on it. {@code shares}: how far out along it each fruit hangs. */
    static double bend(double[] shares,float ticks){
        double turns=2*Math.PI*SPRING/20,angle=0,speed=0,whole=0;for(double u:shares)whole+=u*u;
        final double step=.25;
        for(double t=HEAVY;t<ticks;t+=step){
            double load=0;for(int i=0;i<shares.length;i++)if(t<release(i))load+=shares[i]*shares[i];
            load*=BEND*heavy((float)t)/whole;speed+=(-turns*turns*(angle-load)-2*DAMPING*turns*speed)*step;angle+=speed*step;
        }
        return Math.toRadians(angle);
    }
    /** The stalk trembles with whichever fruit does (radians). */
    static double shiver(int count,float ticks){
        double sum=0;for(int i=0;i<count;i++)if(ticks>release(i)-TREMBLE&&ticks<release(i))sum+=Math.sin(2*Math.PI*SHAKE_HZ*ticks/20);
        return Math.toRadians(SHIVER*sum);
    }
    private static float slip(int index,float ticks){return smooth((ticks-release(index)+SLIP)/SLIP);}
    /** How much longer the twig of this fruit is drawn. */
    public static float stretch(int index,float ticks){float slip=slip(index,ticks);return 1+STRETCH*heavy(ticks)+SLIP_FAR*slip*slip;}
    /** How far a hanging fruit swings forward and to the right (tangents); {@code clock} runs on when a birth is held. The moment it lets go it hangs still. */
    public static float[] swing(int count,int index,float ticks,float clock){
        if(ticks<=HEAVY)return new float[]{0,0};
        float left=release(index)-ticks,shake=smooth((TREMBLE-left)/4),wide=SWAY*smooth((ticks-HEAVY)/30)*(1-.8f*shake),turn=TURN*(clock/SWAY_TICKS+.07f*index);
        float fore=wide*sin(turn),side=.55f*wide*sin(turn*.63f+.4f*index);
        // The others bob when one has let go.
        for(int k=0;k<count;k++){float since=ticks-release(k);if(k!=index&&since>0)fore+=BOB*(float)Math.exp(-since/14)*sin(TURN*since/13);}
        side+=SHAKE*shake*sin(TURN*SHAKE_HZ*ticks/20);
        float held=(1-slip(index,ticks))*(float)Math.PI/180;return new float[]{fore*held,side*held};
    }
    /** How long an empty twig is, a share of the whole pendant: it jumps up and curls in a little; long since still (before 0). */
    public static float stub(float since){if(since<0)return .48f;return 1.1f-.62f*(1-(float)Math.exp(-since/3)*(float)Math.cos(since*.9f));}
    private StemDrop(){}
}
