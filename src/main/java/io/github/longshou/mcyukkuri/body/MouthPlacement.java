package io.github.longshou.mcyukkuri.body;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.motor.geom.BodyShape;
import io.github.longshou.mcyukkuri.pose.TrunkBow;
import io.github.longshou.mcyukkuri.pose.Belly;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Same exported mouth coordinates used by held food; common code never loads a client class. */
public final class MouthPlacement {
    private static final Map<String,Vector3f> ANCHORS=new HashMap<>();
    static {
        for(var resource:new String[]{"living.json","subspecies.json"})
        try(var input=MouthPlacement.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/"+resource);var reader=new InputStreamReader(input,StandardCharsets.UTF_8)){
            var root=JsonParser.parseReader(reader).getAsJsonObject();
            var variants=root.has("variants")?root.getAsJsonObject("variants"):root;
            for(var entry:variants.entrySet()){
                var a=entry.getValue().getAsJsonObject().getAsJsonArray("mouth");ANCHORS.put(entry.getKey(),new Vector3f(a.get(0).getAsFloat(),a.get(1).getAsFloat(),a.get(2).getAsFloat()));
            }
        }catch(IOException error){throw new UncheckedIOException(error);}
    }
    /** The unscaled mouth anchor in model units for this form (a copy). */
    public static Vector3f anchor(YukkuriView view){
        return new Vector3f(ANCHORS.getOrDefault(view.assetId(),ANCHORS.get(view.getVariant().assetId())));
    }
    /** The same for a body model id; null for a model without one. */
    public static Vector3f anchor(String model){var mouth=ANCHORS.get(model);return mouth==null?null:new Vector3f(mouth);}
    public static Vec3 position(YukkuriEntity entity){
        var point=new Vector3f(ANCHORS.getOrDefault(entity.subspecies().assetId(),ANCHORS.get(entity.getVariant().assetId())));
        swell(entity,point);
        return entity.position().add(new Vec3(WoundPlacement.transform(entity).transformPosition(point)));
    }
    private static void swell(YukkuriEntity entity,Vector3f mouth){Belly.of(entity.assetId()).swell(mouth,entity.livePregnancyProgress(),0,Belly.Layer.FACE);}
    /** How this body model with so much of a belly brings its mouth down, or null for one whose mouth is low already. Every caller lays its own bow. */
    public static TrunkBow bow(String model,float belly){
        var mouth=ANCHORS.get(model);if(mouth==null)return null;
        return belly>.001f?TrunkBow.of(Belly.of(model),belly,mouth):TrunkBow.of(BodyShape.of(model),mouth.y);
    }
    /** Where this mouth comes to when it goes for something on the ground or in a dish at the world height {@code y}: a tall body, or one with
     *  a belly, bows over it. */
    public static Vec3 position(YukkuriEntity entity,double y){
        var bow=bow(entity.assetId(),entity.livePregnancyProgress());if(bow==null)return position(entity);
        var mouth=anchor(entity);swell(entity,mouth);
        var lowered=bow.place(bow.reach(mouth,modelHeight(entity,y),TrunkBow.Toward.GROUND),TrunkBow.Toward.GROUND,mouth);
        return entity.position().add(new Vec3(WoundPlacement.transform(entity).transformPosition(lowered)));
    }
    /** How long this body takes to bring its mouth down to its food at the world height {@code y}: a round one has it there as it arrives. */
    public static int bowTicks(YukkuriEntity entity,double y){
        var bow=bow(entity.assetId(),entity.livePregnancyProgress());if(bow==null)return 0;
        var mouth=anchor(entity);swell(entity,mouth);return bow.ticks(mouth,modelHeight(entity,y),TrunkBow.Toward.GROUND);
    }
    private static float modelHeight(YukkuriEntity entity,double y){
        return new Matrix4f(WoundPlacement.transform(entity)).invert().transformPosition(new Vector3f(0,(float)(y-entity.getY()),0)).y;
    }
    /** The held paper follows the posed lips of its action, including while the actor is still turning into place. */
    public static Vec3 heldOffset(YukkuriEntity entity, String clip, float time, float yaw) {
        var lip = WoundSurface.get(entity.assetId()).heldLip(clip, time, entity.livePregnancyProgress());
        return new Vec3(WoundPlacement.transform(entity).transformPosition(lip))
                .yRot((float) Math.toRadians(entity.bodyYaw() - yaw));
    }
    public static Vec3 outward(YukkuriEntity entity){return new Vec3(WoundPlacement.transform(entity).transformDirection(new Vector3f(0,0,-1)).normalize());}
    private MouthPlacement(){}
}
