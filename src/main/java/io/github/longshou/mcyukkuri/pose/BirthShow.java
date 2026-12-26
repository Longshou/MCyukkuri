package io.github.longshou.mcyukkuri.pose;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;

/**
 * One way to show a birth: how far the child is and what the skin round the opening does, by the frames of the labour clip (0..139 one
 * child's cycle, 140..239 the lead-in; {@code LiveBirthGeometry.animationTick}). A version is one row of keys, so versions can be mixed.
 * The drafts live in standards/yukkuri-library/drafts/birth-show/; the game draws none until the user has chosen one.
 */
public final class BirthShow {
    /** Little blocks that fly about her (steam, a ring of sparks, sweat): middle, half size, turn and the colour's place in the sheet. */
    public record Speck(Vector3f middle,float half,float turn,int colour){}
    private record Skin(float dome,float domeWide,float firm,float firmWide,float collar,float collarWide,float pleat,float pleatWide,float twist,float lump,float lumpWide,float lumpX,float lumpY,
                        float ripple,float time,float gape,float scallop,float shade,int pleats){}
    private final JsonObject row;
    public BirthShow(JsonObject row){this.row=row;}

    /** The value of a row of [frame, value] keys, softly from key to key; 0 without any. */
    private static float at(JsonObject of,String name,float frame){
        if(of==null||!of.has(name))return 0;
        if(!of.get(name).isJsonArray())return of.get(name).getAsFloat();
        JsonArray keys=of.getAsJsonArray(name),before=keys.get(0).getAsJsonArray();
        for(var entry:keys){
            var key=entry.getAsJsonArray();
            if(key.get(0).getAsFloat()>frame){
                float from=before.get(0).getAsFloat(),to=key.get(0).getAsFloat(),a=before.get(1).getAsFloat(),b=key.get(1).getAsFloat();
                return to<=from?a:a+(b-a)*Clips.smooth((frame-from)/(to-from));
            }
            before=key;
        }
        return before.get(1).getAsFloat();
    }
    /** How far the child is out (0..1); it may slip back once before it comes. */
    public float progress(float frame){return at(row,"progress",frame);}
    public float contraction(float frame){return at(row,"contraction",frame);}
    /** How much longer the child is drawn on its way, thinner for it. */
    float stretch(float frame){return at(row,"stretch",frame);}

    Mould mould(float frame,Vector3f middle,float tall){
        var skin=row.getAsJsonObject("skin");if(skin==null)return null;
        return new Mould(new Skin(at(skin,"dome",frame),at(skin,"dome_wide",frame),at(skin,"firm",frame),at(skin,"firm_wide",frame),at(skin,"collar",frame),at(skin,"collar_wide",frame),
                at(skin,"pleat",frame),at(skin,"pleat_wide",frame),at(skin,"twist",frame),at(skin,"lump",frame),at(skin,"lump_wide",frame),at(skin,"lump_x",frame),at(skin,"lump_y",frame),
                at(skin,"ripple",frame),frame,at(skin,"gape",frame),at(skin,"scallop",frame),at(skin,"shade",frame),(int)at(skin,"pleats",frame)),middle,tall);
    }

    /** The specks in the air at this frame, in her model units, the feet at zero. */
    public List<Speck> specks(float frame){
        var out=new ArrayList<Speck>();if(!row.has("specks"))return out;
        for(var raw:row.getAsJsonArray("specks")){
            var one=raw.getAsJsonObject();float age=(frame-one.get("from").getAsFloat())/one.get("life").getAsFloat();
            if(age<=0||age>=1)continue;
            var a=Rig.floats(one.getAsJsonArray("at"));var way=Rig.floats(one.getAsJsonArray("way"));
            int count=one.has("count")?one.get("count").getAsInt():1,colour=one.get("colour").getAsInt();
            float half=one.get("size").getAsFloat()*(age<.25f?Clips.smooth(age/.25f):1-Clips.smooth((age-.45f)/.55f)),far=1-(1-age)*(1-age),drop=one.has("drop")?one.get("drop").getAsFloat()*age*age:0;
            if(one.has("ring")){
                // A ring in the plane of her front, opening round the place and what comes out there.
                float radius=one.get("ring").getAsFloat()*(.4f+.6f*far);
                for(int i=0;i<count;i++){
                    double turn=2*Math.PI*(i+.5)/count; // none before her mouth
                    out.add(new Speck(new Vector3f(a[0]+way[0]*far+radius*(float)Math.cos(turn),a[1]+way[1]*far-drop+radius*.8f*(float)Math.sin(turn),a[2]+way[2]*far),half,(float)turn,colour));
                }
            }else for(int i=0;i<count;i++){
                // A cloud: one large block with smaller ones leaning on it.
                double turn=i*2.4;float aside=i==0?0:half*1.05f,own=i==0?half:half*(.72f-.1f*(i%3));
                out.add(new Speck(new Vector3f(a[0]+way[0]*far+aside*(float)Math.cos(turn),a[1]+way[1]*far-drop+aside*(float)Math.sin(turn),a[2]+way[2]*far+(i%2==0?.12f:-.1f)*half),
                        own,.35f*i+age*.6f,colour+(i%2)));
            }
        }
        return out;
    }

    /** How her skin stands out round the opening at one moment, by the place on her front: added to its depth, and how dark it is there. */
    static final class Mould {
        /** The skin is cut along lines this far apart, so neighbours always share their corners; the light falls in squares of {@link #PIXEL}. */
        static final float GRID=1/7f,PIXEL=1/7f;
        /** Where only the belly's own tightening moves the skin, a cell is this many times as large; larger ones would lie over the face. */
        static final int WIDE=2;
        private final Skin skin;
        private final Vector3f middle;
        private final float tall,time;
        private List<Vector3f> hole=List.of();
        private float holeX,holeY;
        private final float reach,fine;

        Mould(Skin skin,Vector3f middle,float tall){
            this.skin=skin;this.middle=middle;this.tall=tall;time=skin.time;holeX=middle.x;holeY=middle.y;
            float wide=Math.max(skin.dome!=0?skin.domeWide:0,skin.lump!=0?Math.max(Math.abs(skin.lumpX),Math.abs(skin.lumpY))+skin.lumpWide:0);
            fine=Math.max(wide,skin.ripple!=0?4.6f:skin.collar!=0||skin.pleat!=0?3.2f:0)*tall;reach=Math.max(skin.firm!=0?skin.firmWide*tall:0,fine);
        }
        float gape(){return skin.gape;}
        float sleeve(){return .85f*(skin.collar+skin.dome)*tall;}
        void open(List<Vector3f> hole,Vector3f center){this.hole=hole;if(hole.size()>2){holeX=center.x;holeY=center.y;}}
        boolean still(){return reach<=0;}
        boolean covers(float left,float right,float low,float high){
            return left<middle.x+reach&&right>middle.x-reach&&low<middle.y+reach&&high>middle.y-reach;
        }
        /** Whether a square from here on needs small cells. */
        boolean fine(float x,float y,float size){return x<middle.x+fine&&x+size>middle.x-fine&&y<middle.y+fine&&y+size>middle.y-fine;}
        /** The upper half gives way sooner: her mouth lies there. */
        private float far(float dx,float dy,float wide){return (float)Math.sqrt(dx*dx+(dy>0?dy*dy*1.7f:dy*dy))/(wide*tall);}
        private static float round(float q){return q>=1?0:1-Clips.smooth(q);}
        /** How far a place is from the edge of the hole, or from the mark while there is none. */
        private float edge(float x,float y){
            if(hole.size()<3){float dx=x-middle.x,dy=y-middle.y;return (float)Math.sqrt(dx*dx+(dy>0?dy*dy*1.7f:dy*dy));}
            float best=Float.MAX_VALUE;boolean inside=true;
            for(int i=0;i<hole.size();i++){
                Vector3f a=hole.get(i),b=hole.get((i+1)%hole.size());float ex=b.x-a.x,ey=b.y-a.y,q=Math.clamp(((x-a.x)*ex+(y-a.y)*ey)/Math.max(1e-9f,ex*ex+ey*ey),0,1);
                float dx=x-a.x-ex*q,dy=y-a.y-ey*q;best=Math.min(best,dx*dx+dy*dy);inside&=ex*(y-a.y)-ey*(x-a.x)>=-1e-5f;
            }
            return inside?0:(float)Math.sqrt(best)*(1+.3f*Clips.smooth((y-holeY)/tall));
        }
        private float pleats(float x,float y,float edge){
            return (float)Math.cos(skin.pleats*(Math.atan2(y-holeY,x-holeX)+skin.twist*edge));
        }
        /** How far this place stands out. */
        float out(float x,float y){
            return local(x,y)+(skin.firm==0?0:skin.firm*round(far(x-middle.x,y-middle.y,skin.firmWide))*tall);
        }
        /** The same without the belly's own tightening, which is too wide to draw a shade. */
        private float local(float x,float y){
            float dx=x-middle.x,dy=y-middle.y,d=0;
            if(skin.dome!=0)d+=skin.dome*round(far(dx,dy,skin.domeWide));
            if(skin.lump!=0)d+=skin.lump*round(far(dx-skin.lumpX*tall,dy-skin.lumpY*tall,skin.lumpWide));
            if(skin.collar!=0||skin.pleat!=0||skin.ripple!=0){
                float edge=edge(x,y)/tall;
                if(skin.collar!=0){
                    float q=edge/skin.collarWide,sleeve=q>=1?0:(1-q)*(1-q)*(1+q*.6f);
                    d+=skin.collar*sleeve*(1+skin.scallop*pleats(x,y,edge));
                }
                if(skin.pleat!=0){
                    // Deepest a little way off the middle, gone where the skin is smooth again.
                    float env=Clips.smooth(edge/.35f)*(1-Clips.smooth((edge-.55f)/Math.max(.1f,skin.pleatWide-.55f)));
                    d+=skin.pleat*env*(.5f+.5f*pleats(x,y,edge));
                }
                if(skin.ripple!=0)d+=skin.ripple*(float)Math.cos(edge*2.6f-time*.75f)*(1-Clips.smooth(edge/3.2f));
            }
            return d*tall;
        }
        /** The light of a place whose skin was lit by {@code light}, turned by the slope of what stands out. */
        Vector3f light(Vector3f light,float x,float y){
            float h=.06f,sx=(out(x+h,y)-out(x-h,y))/(2*h),sy=(out(x,y+h)-out(x,y-h))/(2*h),front=Math.max(.2f,-light.z);
            return new Vector3f(light).add(-sx*front,-sy*front,0).normalize();
        }
        /** How bright her skin is in the little square this place lies in, 1 as ever: darker down in the folds and at the foot of what stands out. */
        float tone(float x,float y){
            if(skin.shade==0)return 1;
            float px=(float)(Math.floor(x/PIXEL)+.5)*PIXEL,py=(float)(Math.floor(y/PIXEL)+.5)*PIXEL,step=PIXEL*1.3f,here=local(px,py),above=local(px,py+step),below=local(px,py-step);
            float hollow=(local(px+step,py)+local(px-step,py)+above+below)/4-here,slope=(above-below)/(2*step);
            float dark=skin.shade*(Math.max(0,hollow)*4+Math.max(0,slope-.12f)*.3f);
            return dark<.07f?1:dark<.18f?13/14f:12/14f-(dark<.42f?0:1/14f);
        }
    }
}
