package io.github.longshou.mcyukkuri.family;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import net.minecraft.util.Mth;
import java.util.HashSet;
import java.util.Random;

/** The life-stage size standard (family.json "growth", from standards/yukkuri-v1/profiles/growth.json): sizes relative
 *  to the variant's standard adult. Size follows nourishment along one continuous curve, from the live-birth size
 *  through the baby, juvenile and adult spans; the stage reached only caps it, and it never shrinks. */
public final class GrowthSize {
    private static final JsonObject DATA=FamilyGeometry.DATA.getAsJsonObject("growth");
    private record Span(float min,float max,float from,float to){}
    private static final Span[] ORDINARY=spans(DATA.getAsJsonArray("stages"),DATA.getAsJsonArray("stages")),
            HOUSE=spans(DATA.getAsJsonObject("house").getAsJsonArray("stages"),DATA.getAsJsonArray("stages"));
    private static final JsonObject BIRTH=DATA.getAsJsonObject("birth");
    /** Default preview sizes; concrete children use their persisted individual birth size. */
    public static final float LIVE=birth("live"),STEM=birth("stem"),EGG=birth("egg");
    private static float birth(String kind){return BIRTH.getAsJsonObject(kind).get("scale").getAsFloat();}
    /** Each stage's size range with the nourishment span (in maturity times) of the ordinary stages. */
    private static Span[] spans(JsonArray sizes,JsonArray ordinary){
        var out=new Span[3];
        for(int i=0;i<3;i++){
            var s=sizes.get(i).getAsJsonObject();var n=ordinary.get(i).getAsJsonObject().getAsJsonArray("nourishment");
            out[i]=new Span(s.get("min_scale").getAsFloat(),s.get("max_scale").getAsFloat(),n.get(0).getAsFloat(),n.get(1).getAsFloat());
        }
        return out;
    }
    public static float birth(FamilyData.BirthKind kind){return kind==FamilyData.BirthKind.STEM?STEM:kind==FamilyData.BirthKind.LIVE?LIVE:EGG;}
    public static float birth(FamilyData.BirthKind kind,FamilyData.Child child){
        return child!=null&&child.birthScale>0?child.birthScale:birth(kind);
    }
    /** Physical preview scale; the ledger and FamilyLife persist only the unmultiplied individual birth size. */
    public static float physicalBirth(FamilyData.BirthKind kind,FamilyData.Child child){
        return physicalBirth(birth(kind,child),child==null?0:child.subspeciesFlags);
    }
    public static float physicalBirth(float birthScale,int flags){
        return birthScale*((flags&SubspeciesLife.DEIBU_FLAG)!=0?1.5f:1);
    }
    /** The largest a child of so many on one stem is born: the more there are, the smaller they are, so the stem stays short. */
    public static float largestOnStem(int count){
        var sizes=BIRTH.getAsJsonObject("stem").getAsJsonArray("max_scale_by_count");return sizes.get(Math.clamp(count,1,sizes.size())-1).getAsFloat();
    }
    /** Project design: live births draw 0.0001 steps across the baby span; stems scale down with stalk and mother load. */
    public static void assignBirthSizes(FamilyData.Brood brood){
        assignBirthSizes(brood,brood.children.size());
    }
    public static void assignBirthSizes(FamilyData.Brood brood,int motherTotal){
        var used=new HashSet<Integer>();
        boolean stem=brood.kind==FamilyData.BirthKind.STEM;var range=BIRTH.getAsJsonObject(stem?"stem":"live");
        float minScale=range.get("min_scale").getAsFloat(),maxScale=stem?largestOnStem(brood.children.size()):range.get("max_scale").getAsFloat();
        int first=Math.round(minScale*10000),last=Math.round(maxScale*10000);
        for(var child:brood.children){
            if(brood.kind==FamilyData.BirthKind.EGG){child.birthScale=EGG;continue;}
            var random=new Random(brood.id.getMostSignificantBits()^brood.id.getLeastSignificantBits()
                    ^child.id.getMostSignificantBits()^Long.rotateLeft(child.id.getLeastSignificantBits(),17));
            int value=stem
                    ?Math.round(StalkRules.stemBirthScale(brood.children.size(),motherTotal,minScale,maxScale,random.nextDouble())*10000)
                    :first+random.nextInt(last-first+1);
            value=Math.clamp(value,first,last);
            while(!used.add(value))value=value==last?first:value+1;
            child.birthScale=value/10000f;
        }
        if(stem&&brood.children.size()<=5)heaviestLowest(brood.children);
    }
    /** Shrinks only what is still to grow on an already-attached stalk when more stalks are added to the mother. */
    public static void shrinkUnbornSizes(FamilyData.Brood brood,int motherTotal){
        if(brood.kind!=FamilyData.BirthKind.STEM||brood.cancelled)return;
        var range=BIRTH.getAsJsonObject("stem");
        float minScale=range.get("min_scale").getAsFloat(),maxScale=largestOnStem(brood.children.size());
        float progress=brood.progress();
        int count=brood.children.size();
        for(int i=0;i<count;i++){
            var child=brood.children.get(i);
            if(child.born||child.eggLost)continue;
            var random=new Random(brood.id.getMostSignificantBits()^brood.id.getLeastSignificantBits()
                    ^child.id.getMostSignificantBits()^Long.rotateLeft(child.id.getLeastSignificantBits(),17));
            float target=StalkRules.stemBirthScale(count,motherTotal,minScale,maxScale,random.nextDouble());
            float deibu=physicalBirth(1f,child.subspeciesFlags);
            float visible=FamilyGeometry.fruitScale(progress,count,i,physicalBirth(brood.kind,child));
            float floor=visible/deibu;
            child.birthScale=Math.clamp(Math.max(floor,Math.min(child.birthScale,target)),minScale,maxScale);
        }
        brood.motherTotalAtConception=Math.max(brood.motherTotalAtConception,motherTotal);
    }
    /** On a stalk the bigger ones hang lower: the sizes of the litter go to its places by the length of their pedicels. */
    private static void heaviestLowest(java.util.List<FamilyData.Child> children){
        int count=children.size();var sizes=children.stream().map(child->child.birthScale).sorted(java.util.Comparator.reverseOrder()).toList();
        var places=java.util.stream.IntStream.range(0,count).boxed().sorted(java.util.Comparator.comparingDouble(i->-FamilyGeometry.pendant(count,i,1))).toList();
        for(int k=0;k<count;k++)children.get(places.get(k)).birthScale=sizes.get(k);
    }
    public static FamilyLife.Stage birthStage(FamilyData.BirthKind kind){
        String key=kind==FamilyData.BirthKind.STEM?"stem":kind==FamilyData.BirthKind.LIVE?"live":"egg";
        return "juvenile".equals(BIRTH.getAsJsonObject(key).get("stage").getAsString())?FamilyLife.Stage.JUVENILE:FamilyLife.Stage.BABY;
    }
    /** The size for this nourishment (ticks) and maturity: along the curve, capped by the stage reached; an adult is at
     *  least the adult minimum and grows on to its own target. */
    public static float scale(FamilyLife.Stage stage,long nourishment,long maturity,float adultScale,boolean house){
        return scale(stage,nourishment,maturity,adultScale,house,house?EGG:LIVE);
    }
    public static float scale(FamilyLife.Stage stage,long nourishment,long maturity,float adultScale,boolean house,float birthScale){
        var s=house?HOUSE:ORDINARY;float q=nourishment/(float)Math.max(1,maturity);
        float start=birthScale>0?birthScale:house?EGG:LIVE,size;
        float adultFloor=house?s[2].min():Math.min(s[2].min(),adultScale);
        if(q<=s[0].to())size=Mth.lerp(q/Math.max(1e-6f,s[0].to()),start,s[0].max());
        else if(q<=s[1].to())size=Mth.lerp((q-s[1].from())/(s[1].to()-s[1].from()),s[1].min(),s[1].max());
        else size=Mth.lerp(Math.min(1,(q-s[2].from())/(s[2].to()-s[2].from())),adultFloor,house?s[2].max():adultScale);
        return switch(stage){
            case BABY->Math.min(size,s[0].max());
            case JUVENILE->Math.min(size,s[1].max());
            default->house?Math.max(size,s[2].min()):Math.min(adultScale,Math.max(size,adultFloor));
        };
    }
    /** Relative locomotion within the species: small children gradually acquire the adult's stride. */
    public static float movement(FamilyLife.Stage stage,float size,boolean house){
        if(stage==FamilyLife.Stage.ADULT)return 1;
        var spans=house?HOUSE:ORDINARY;
        float start=house?EGG:LIVE, baby=spans[0].max(), adult=spans[2].min();
        if(size<=baby)return Mth.lerp(Math.clamp((size-start)/Math.max(.001f,baby-start),0,1),.25f,.55f);
        return Mth.lerp(Math.clamp((size-baby)/Math.max(.001f,adult-baby),0,1),.55f,1f);
    }
    private GrowthSize(){}
}
