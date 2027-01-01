package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.family.FamilyFeedingContact;
import io.github.longshou.mcyukkuri.family.LiveBirthGeometry;
import io.github.longshou.mcyukkuri.social.TreasureLife;
import io.github.longshou.mcyukkuri.body.DetachedItems;

import io.github.longshou.mcyukkuri.client.capture.PoseTap;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.longshou.mcyukkuri.body.BodySigns;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.family.ParentCarry.Hold;
import io.github.longshou.mcyukkuri.headwear.Headwear;
import io.github.longshou.mcyukkuri.motor.BodyRoll;
import io.github.longshou.mcyukkuri.motor.TimelineClock;
import io.github.longshou.mcyukkuri.motor.geom.BodyRollMath;
import io.github.longshou.mcyukkuri.motor.geom.Gait;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.life.Consumables;
import io.github.longshou.mcyukkuri.life.Facilities;
import io.github.longshou.mcyukkuri.life.InfantFood;
import io.github.longshou.mcyukkuri.play.PlayBlock;
import io.github.longshou.mcyukkuri.pose.BirthWay;
import io.github.longshou.mcyukkuri.pose.IndividualLook;
import io.github.longshou.mcyukkuri.pose.Overlays;
import io.github.longshou.mcyukkuri.pose.TrunkBow;
import io.github.longshou.mcyukkuri.pose.SplitMesh;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.settlement.ShelterBlock;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Items;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import io.github.longshou.mcyukkuri.body.WoundPlacement;
import io.github.longshou.mcyukkuri.motor.action.Breathe;

public final class YukkuriRenderer extends EntityRenderer<YukkuriEntity> {
    private static final class ClientRoll {
        int tick = Integer.MIN_VALUE;
        float prevAngle, angle, prevSquash = 1f, squash = 1f, heading;
        boolean active;
    }
    private record RollSample(float angle, float heading, float squash) {}

    private final WallClearance clearance = new WallClearance();
    private final WeakHashMap<YukkuriEntity, ClientRoll> rollTracks = new WeakHashMap<>();

    private RollSample sampleRoll(YukkuriEntity source, boolean preview, float partialTick) {
        if (preview) return null;
        CompoundTag tag = source.componentData(BodyRoll.STATE);
        if (tag == null || !tag.getBoolean("On")) {
            rollTracks.remove(source);
            return null;
        }
        ClientRoll track = rollTracks.computeIfAbsent(source, k -> new ClientRoll());
        if (!track.active) {
            track.prevAngle = tag.getFloat("P");
            track.angle = tag.getFloat("A");
            track.prevSquash = 1f;
            track.squash = tag.getFloat("S");
            track.heading = tag.getFloat("H");
            track.tick = source.tickCount;
            track.active = true;
        } else if (source.tickCount != track.tick) {
            track.prevAngle = track.angle;
            track.angle = tag.getFloat("A");
            track.prevSquash = track.squash;
            track.squash = tag.getFloat("S");
            track.heading = tag.getFloat("H");
            track.tick = source.tickCount;
        }
        return new RollSample(
                Mth.lerp(partialTick, track.prevAngle, track.angle),
                track.heading,
                Mth.lerp(partialTick, track.prevSquash, track.squash));
    }

    public YukkuriRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = .32f;
    }

    @Override
    public Vec3 getRenderOffset(YukkuriEntity entity, float partialTick) {
        if (entity.isPassenger()) return Vec3.ZERO;
        var feet = entity.getPosition(partialTick);
        var carton = ShelterBlock.foundInterior(entity.level(), BlockPos.containing(feet));
        if (carton == null) return Vec3.ZERO;
        var core = carton.getBlockPos();
        var facing = carton.facing();
        double x = feet.x - core.getX() - .5, z = feet.z - core.getZ() - .5;
        double forward = x * facing.getStepX() + z * facing.getStepZ();
        double across = Math.abs(x * facing.getStepZ() - z * facing.getStepX());
        // Ease onto the 30-by-15-texel sheet over one texel at its edges.
        double edge = Math.min(.5 - forward, Math.min(forward + 7/16., 15/16. - across));
        // The floor sheet is 1/128 block thick, with another 1/128 for bedding (cardboard.py).
        double top = core.getY() + (carton.lining() > 0 ? 2 : 1) / 128.0;
        return new Vec3(0, Math.max(0, top - feet.y) * Mth.clamp(edge * 16, 0, 1), 0);
    }

    @Override
    public boolean shouldRender(YukkuriEntity source, Frustum frustum, double x, double y, double z) {
        YukkuriView entity=source;
        if (super.shouldRender(source, frustum, x, y, z)) return true;
        // Her stick lying in her set-down hat is drawn with her: seen whenever that hat is.
        var hat=entity.getHeldItem().isEmpty()||entity.heldPlace().hat()<0?null:entity.level().getEntity(entity.heldPlace().hat());
        if(hat!=null&&frustum.isVisible(hat.getBoundingBoxForCulling().inflate(1)))return true;
        // The body-sized collision box excludes tall hats and animated stretches.
        double margin = entity.broodCount()>0?3:entity.profile().houseBody() ? .4 : 1.2;
        return source.shouldRender(x, y, z) && frustum.isVisible(entity.getBoundingBoxForCulling().inflate(margin));
    }

    @Override
    public ResourceLocation getTextureLocation(YukkuriEntity source) {
        YukkuriView entity=source;
        return textureAt(entity, expression(entity));
    }

    /** What a squeezed body shows while it fights the hand (OperationLife). */
    private static final Set<String> STRUGGLING = Set.of(StateOverrides.face("operation.grip"), "squeezed_frown", "squeezed_sob");

    private static String expression(YukkuriView entity) {
        if ((entity.visibleSigns() & BodySigns.DYING) != 0 && entity.contactPose().equals("GRIP")) {
            // Immediate death face: blank lifeless eyes during last words, shut eyes in silent limp death, once the last filling is out.
            return FillingLumps.gushing(entity) ? "squeezed_sob" : entity.level().getGameTime() < entity.speechEnd() ? "dying_blank" : "dying_closed";
        }
        String face = ParentCarryPresentation.expression(entity, entity.getExpressionId());
        // The face of the struggle is held through a whole burst; between two bursts she has no breath left for it.
        if (STRUGGLING.contains(face) && entity.contactPose().equals("GRIP") && YukkuriModel.struggleSpent(entity)) face = StateOverrides.face("operation.grip_spent");
        if (FaceLibrary.openMouth(face) && !ParentCarryPresentation.openingMouth(entity)
                && !StateOverrides.face("death").equals(face)) {
            if (HeldItemPresentation.stashedFull(entity)) face = StateOverrides.face("mouth.full_worried");
            else if (!entity.getMouthItem().isEmpty() || !entity.getMouthBodyFood().isEmpty()
                    || !entity.getCarriedItem().isEmpty() && !HeldItemPresentation.braidCarried(entity)
                    || ParentCarry.mouthCarrying(entity) || HeldItemPresentation.hasMouthKit(entity))
                face = (entity.subspeciesFlags() & SubspeciesLife.DEIBU_FLAG) != 0
                        ? StateOverrides.face("mouth.full") : "teary_frown";
        }
        return FaceLibrary.expression(entity, face);
    }

    private ResourceLocation textureAt(YukkuriView entity, String expression) {
        int dry=Math.max(DryLook.of(entity).skin(entity),HairWoundAssets.wholeBurn(entity.visibleWounds(),entity.profile().houseBody()));
        return HairWoundAssets.texture(entity.assetId(),expression,dry);
    }

    @Override
    public void render(YukkuriEntity source, float yaw, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int packedLight) {
        render(source, yaw, partialTick, pose, buffers, packedLight, false);
    }

    void renderPreview(YukkuriEntity entity, float partialTick, PoseStack pose, MultiBufferSource buffers, int packedLight) {
        PoseTap.inGui(() -> render(entity, entity.getYRot(), partialTick, pose, buffers, packedLight, true));
    }

    private void render(YukkuriEntity source, float yaw, float partialTick, PoseStack pose,
                        MultiBufferSource buffers, int packedLight, boolean preview) {
        YukkuriView entity=source;
        if(entity.isDeadOrDying())return;
        var holder=entity.vehicleYukkuri();
        // A carried child (any hold) rides on its carrier above the ground: only the carrier casts a shadow.
        if(!preview)shadowRadius=holder!=null&&holder.hasPassengerId(entity.getUUID())?0:entity.profile().shadowRadius()*entity.growthScale();
        // A baby inside its parent's closed mouth is not seen.
        if(holder!=null&&ParentCarryPresentation.swallowed(entity,holder,partialTick))return;
        if (!entity.isInvisible()) {
            // pushPose copies the top, leaving the render origin available to attachments and capture.
            var origin=pose.last();
            var start=origin.pose();
            if(!preview){
                KotatsuTable.round(entity,partialTick,pose,buffers);
                packedLight=KotatsuTable.lit(entity,packedLight);
            }
            pose.pushPose();
            var parent=holder;
            boolean carried=parent!=null&&parent.hasPassengerId(entity.getUUID());
            boolean hatCarrier=ParentCarry.brimCarrying(entity);
            var reproduction=ReproductionPresentation.frame(entity,partialTick);
            if(!preview&&!hatCarrier&&!carried) {
                var offset=reproduction.offset();
                pose.translate(offset.x,0,offset.z);
            }
            float renderedBodyYaw = Mth.rotLerp(partialTick,entity.previousBodyYaw(),entity.bodyYaw());
            // A carried child is drawn on the carrier's live lips, brim, tail or braid; a child just set down eases to the ground.
            if(carried&&!preview)renderedBodyYaw=ParentCarryPresentation.place(entity,parent,pose,partialTick);
            else {
                if(!preview)ParentCarryPresentation.settle(entity,pose,partialTick);
                float bodyYaw=renderedBodyYaw;
                String waterPhase=entity.waterDistressPhase();
                if(waterPhase.equals("IMPACT")||waterPhase.equals("STRUGGLE")||waterPhase.equals("EXHAUSTED")){
                    float headYaw=Mth.rotLerp(partialTick,entity.previousHeadYaw(),entity.getYHeadRot());
                    bodyYaw+=Mth.clamp(Mth.wrapDegrees(headYaw-bodyYaw),-35,35);
                }
                // A rider stands on the hat's floor: it leans and dips with the hull's synced tilt and visual boarding response.
                var host=entity.vehicleHat();
                if(host!=null&&!preview){
                    var extra=PlacedHatRenderer.visualOffset(host,partialTick);
                    float hostYaw=180-Mth.rotLerp(partialTick,host.previousYaw(),host.getYRot());
                    if(!extra.zero()){
                        var rel=entity.getPosition(partialTick).subtract(host.getPosition(partialTick)).toVector3f();
                        var base=new Quaternionf().rotationY(hostYaw*Mth.DEG_TO_RAD)
                                .rotateZ(host.roll(partialTick)*Mth.DEG_TO_RAD).rotateX(host.pitch(partialTick)*Mth.DEG_TO_RAD);
                        var shifted=new Quaternionf().rotationY(hostYaw*Mth.DEG_TO_RAD)
                                .rotateZ((host.roll(partialTick)+extra.rollDeg())*Mth.DEG_TO_RAD)
                                .rotateX((host.pitch(partialTick)+extra.pitchDeg())*Mth.DEG_TO_RAD);
                        var moved=new Vector3f(rel);
                        base.invert().transform(moved);
                        shifted.transform(moved);
                        pose.translate(moved.x-rel.x,moved.y-rel.y+extra.dipY(),moved.z-rel.z);
                    }
                    pose.mulPose(Axis.YP.rotationDegrees(hostYaw));
                    pose.mulPose(Axis.ZP.rotationDegrees(host.roll(partialTick)+extra.rollDeg()));
                    pose.mulPose(Axis.XP.rotationDegrees(host.pitch(partialTick)+extra.pitchDeg()));
                    pose.mulPose(Axis.YP.rotationDegrees(-hostYaw));
                }
                pose.mulPose(Axis.YP.rotationDegrees(180-bodyYaw));
                renderedBodyYaw=bodyYaw;
            }
            if (entity.deathTicks() > 0) pose.mulPose(Axis.ZP.rotationDegrees(Math.min(90, (entity.deathTicks() + partialTick) * 4.5f)));
            if(entity.stemDepletionWarning()&&!entity.getAnimationId().equals("tremble"))
                pose.mulPose(Axis.ZP.rotationDegrees(2*Mth.sin((entity.ageTicks()+partialTick)*1.7f)));
            pose.scale(entity.getScale(),entity.getScale(),entity.getScale());
            // Her size alone: whatever scales the picture unevenly after this squashes her body but not the shell or table she has on.
            var unsquashed=new Matrix3f(pose.last().pose()).scale(entity.growthScale());
            // Keep the body, badges, carried items and stem family under the same daily-motion transform.
            if(!hatCarrier&&!carried)dailyMotion(entity,partialTick,pose);
            pose.pushPose();pose.scale(entity.growthScale(),entity.growthScale(),entity.growthScale());
            var model=YukkuriModel.get(entity.assetId());
            String contact=entity.contactPose();boolean operated=!contact.equals("NONE")&&!contact.equals("SLIDE");
            boolean fixed=contact.equals("FIXED");
            String tool=fixed?entity.tableTool():contact;
            if(contact.equals("BOX"))PropModels.render("iron_enclosure_"+entity.assetId(),1,pose,buffers,packedLight,OverlayTexture.NO_OVERLAY);
            if(contact.equals("WRAPPED")){
                PropModels.render("wrap_sling_"+entity.assetId()+(entity.hasVisibleAccessory()?"":
                        "_bare"),1,pose,buffers,packedLight,OverlayTexture.NO_OVERLAY);
            }
            boolean rigidContact = contact.equals("SUPINE") || contact.equals("FIXED") || contact.equals("HOOK")
                    || contact.equals("RUMP") || contact.equals("ASSIST");
            var roll = rigidContact ? null : sampleRoll(source, preview, partialTick);
            float contactAngle=switch(contact){case "SUPINE","FIXED","HOOK"->90;case "ROLL"->entity.contactTurn();case "RUMP","ASSIST"->-12;default->0;};
            float rollRelYaw = roll == null ? 0f : BodyRollMath.relativeYaw(roll.heading(), renderedBodyYaw);
            float lift = roll != null
                    ? model.rollLift(roll.angle(), rollRelYaw, entity.hasVisibleAccessory(), entity.visibleHairLoss())
                    : contactAngle == 0 ? 0 : model.contactLift(contactAngle, entity.hasVisibleAccessory(), entity.visibleHairLoss());
            pose.pushPose();
            if (roll != null) {
                float sy = roll.squash();
                float sxz = BodyRollMath.volumePreservingWidth(sy);
                float cy = model.bodyCenterY();
                pose.scale(sxz, sy, sxz);
                pose.translate(0, lift + BodyRollMath.rollCenterY(cy, roll.angle()), 0);
                pose.mulPose(Axis.YP.rotationDegrees(-rollRelYaw));
                pose.mulPose(Axis.XP.rotationDegrees(-roll.angle()));
                pose.mulPose(Axis.YP.rotationDegrees(rollRelYaw));
                pose.translate(0, -cy, 0);
            } else if (contactAngle != 0) {
                pose.translate(0, lift, fixed ? WoundPlacement.tableDepth(entity.assetId()) : 0);
                pose.mulPose(Axis.XP.rotationDegrees(contactAngle));
            } else if (!preview && !carried && !hatCarrier) {
                boolean held = contact.equals("LIFT") || contact.equals("GRIP");
                float maxLean = held ? LookUp.MOST : model.maxLean(entity.hasVisibleAccessory(), entity.visibleHairLoss());
                float lean = held || !operated ? LookUp.lean(source, held, maxLean, partialTick) : 0;
                if (lean != 0) {
                    // In the hands it turns about its middle, on the ground over its hind edge.
                    float middle = held ? model.bodyCenterY() : 0;
                    pose.translate(0, held ? middle : model.leanLift(lean), 0);
                    pose.mulPose(Axis.XP.rotationDegrees(lean));
                    pose.translate(0, -middle, 0);
                }
            }
            if(fixed&&tool.equals("BOX"))PropModels.render("iron_enclosure_"+entity.assetId(),1,pose,buffers,packedLight,OverlayTexture.NO_OVERLAY);
            if(fixed&&tool.equals("WRAPPED"))PropModels.render("wrap_sling_"+entity.assetId()+(entity.hasVisibleAccessory()?"":"_bare"),
                    1,pose,buffers,packedLight,OverlayTexture.NO_OVERLAY);
            // House bodies retain wound mechanics but never show the wounded-skin silhouette.
            boolean open = false;
            if (!entity.profile().houseBody()) {
                for (var wound : entity.visibleWounds()) {
                    if (BodySigns.open(wound)) { open = true; break; }
                }
            }
            float health=entity.getMaxHealth()<=0?1:entity.getHealth()/entity.getMaxHealth();
            float animationTicks = entity.getAnimationId().equals(ParentCarry.BRIM_LIFT)
                    ? (float) TimelineClock.elapsed(entity.level(), entity.getAnimationStartTick(), partialTick)
                    // A labour plays on the clock of the birth, as her skin and the child do: a held one stands still.
                    : BirthWay.labour(entity.getAnimationId()) && entity.liveDeliveryTicks() >= 0 ? LiveBirthGeometry.frame(entity.liveDeliveryTicks(partialTick))
                    : entity.level().getGameTime() - entity.getAnimationStartTick() + partialTick;
            float elapsed = Math.max(0, animationTicks / 20f);
            elapsed = WaterMotionClock.seconds(entity, partialTick, elapsed);
            if (!preview) elapsed = GaitClock.seconds(entity, partialTick, elapsed);
            // No red flash covers the filling while it gathers in the cheeks and comes out of the mouth.
            boolean pressed = !preview && (entity.squeezeCheekFill() >= .35f || FillingLumps.gushing(entity));
            int overlay = OverlayTexture.pack(0, entity.hurtTicks() > 0 && !pressed || entity.deathTicks() > 0);
            var splitLook = !preview && !operated && !carried && !hatCarrier ? RemainsAssets.split() : null;
            float splitElapsed = splitLook == null ? -1f : SplitHalfMesh.offerSplitElapsed(entity.getAnimationId(), elapsed);
            if (splitLook != null && splitElapsed >= 2.2f) {
                // F14 living split beat (2.2-4.0 s): swap masked by puff/seam to the cached two-half baked mesh,
                // sized by synced healthRatio (matching BodyLife.freezeFood) so tick 79 hands off seamlessly to remains tick 0.
                SplitHalfMesh.emitSplitPuff(entity, splitElapsed);
                float u = SplitMesh.smoothstep((splitElapsed - 2.2f) / 1.3f);
                float r = Math.clamp(health, 0f, 1f);
                float liveW = BodySigns.sagWidth(health, open);
                float liveH = BodySigns.sagHeight(health, open);
                float drainW = DryLook.of(entity).width(entity,partialTick);
                float endXz = splitLook.scaleXz(r);
                float endY = splitLook.scaleY(r);
                float sx = Mth.lerp(u, liveW * drainW, endXz);
                float sy = Mth.lerp(u, liveH, endY);
                float sz = Mth.lerp(u, liveW, endXz);
                var offeredLook = RemainsAssets.offeredLook(entity.assetId());
                int headwear = entity.visibleHeadwear();
                var shape = new YukkuriModel.RemainsInputs(0, 0, 1f, entity.subspeciesFlags(), entity.hasVisibleAccessory(),
                        Headwear.nativeVisual(headwear), entity.visibleHairLoss(), entity.visibleMedal(),
                        entity.visibleWear() & CareWearRenderer.RAINCOAT, Headwear.visualJunk(headwear),
                        IndividualLook.of(entity.assetId(), entity.getUUID()));
                SplitHalfMesh.get(entity.assetId(), offeredLook, shape)
                        .renderHalves(splitLook, u, r, sx, sy, sz, r, sx, sy, sz, 0, pose, buffers, packedLight, overlay);
                pose.popPose();
                pose.popPose();
                pose.popPose();
            } else {
            pose.scale(BodySigns.sagWidth(health,open),BodySigns.sagHeight(health,open),BodySigns.sagWidth(health,open));
            pose.scale(DryLook.of(entity).width(entity,partialTick),1,1);
            if(tool.equals("VIBRATE"))pose.translate(Math.sin((entity.ageTicks()+partialTick)*2)*.008,0,0);
            String expression = expression(entity);
            var buffer = buffers.getBuffer(RenderType.entityCutoutNoCull(textureAt(entity, expression)));
            String behavior = hatCarrier||carried?Behaviors.IDLE:entity.getBehaviorId();
            if(!preview&&behavior.equals(Behaviors.SLIDE_DOWN)){
                var facility=PlayBlock.facility(entity.level(),entity.blockPosition());
                if(facility!=null&&facility.kind()==PlayBlock.Kind.SLIDE){
                    var relative=entity.getPosition(partialTick).subtract(Vec3.atBottomCenterOf(facility.getBlockPos()));
                    double along=relative.x*facility.facing().getStepX()+relative.z*facility.facing().getStepZ();
                    float blend=(float)(Mth.clamp((along+.1)/.5,0,1)*Mth.clamp((2.7-along)/.4,0,1));
                    pose.translate(0,-.375*(15.0/34)*blend,0);
                    pose.mulPose(Axis.XP.rotationDegrees((float)(-Math.toDegrees(Math.atan(15.0/34))*blend)));
                }
            }
            if(!preview&&!hatCarrier&&!carried&&entity.onGround()){
                // The bed gives under the body while it is in contact: the body sinks with it (the bed is drawn by PlaygroundRenderer).
                var facility=PlayBlock.facility(entity.level(),entity.blockPosition());
                if(facility!=null&&facility.kind()==PlayBlock.Kind.TRAMPOLINE
                        &&Math.abs(entity.getY()-facility.getBlockPos().getY()-PlayBlock.BED_HEIGHT)<1e-6)pose.translate(0,-facility.bedDepression(partialTick),0);
            }
            if (!preview && !hatCarrier && !carried) {
                String clip = entity.getAnimationId();
                // A flier's body rises and sinks with its wingbeat instead of gliding on a flat line.
                if (clip.equals(Behaviors.PREDATOR_FLY)) pose.translate(0, Gait.flapBob(elapsed), 0);
                // A spent body (the panting face) plays the ordinary walk slower with its carriage lowered.
                else if ((clip.equals(YukkuriAction.WADDLE.id()) || clip.equals(YukkuriAction.RUN.id()))
                        && Breathe.pants(entity.getExpressionId())) pose.scale(1, (float) Gait.tiredSag(elapsed), 1);
            }
            float phaseTicks = Math.max(0, entity.level().getGameTime() - entity.getBehaviorStartTick() + partialTick);
            if (entity.isCrawling()&&!hatCarrier&&!carried) {
                behavior = Behaviors.HOUSE_CRAWL;
                phaseTicks = Math.max(0, entity.level().getGameTime()-entity.getCrawlStartTick()+partialTick);
            }
            // Models with the world-setting sleep clips breathe and wake in the clip itself.
            if (!model.hasClip("sleep")) {
                if (behavior.equals(Behaviors.SLEEP_ENTER)) pose.scale(1, 1 - Math.min(1, phaseTicks/20)*.04f, 1);
                else if (behavior.equals(Behaviors.SLEEP)) pose.scale(1, .96f, 1);
                else if (behavior.equals(Behaviors.WAKE)) pose.scale(1, .96f + Math.min(1, phaseTicks/20)*.04f, 1);
            }
            model.setCarrying(!entity.getCarriedItem().isEmpty());
            // Her held stack is drawn where the server's record puts it: the hold pose carries it only while her grip has it.
            var heldNow=HeldItemPresentation.now(entity,partialTick);
            model.setHeldItem(heldNow!=null&&heldNow.overlay(),heldNow!=null&&heldNow.attach(),entity.vehicleHat()!=null);
            model.setStashCheeks(HeldItemPresentation.stashCheeks(entity));
            model.setSqueezeCheekFill(preview ? 0f : Math.max(entity.squeezeCheekFill(), FillingLumps.cheeks(entity, partialTick)));
            model.setMouthPool(!preview && expression.equals("squeezed_sob") ? FillingLumps.pool(entity, partialTick) : 0f);
            model.setMouthHolding(!HeldItemPresentation.stashedFull(entity)&&(HeldItemPresentation.closedGrip(entity)||!entity.getMouthBodyFood().isEmpty()||ParentCarry.mouthCarrying(entity)
                    ||operated&&!entity.getMouthItem().isEmpty()
                    ||heldNow!=null&&heldNow.mouth()));
            boolean checkedCaregiver=false;YukkuriView caregiver=null;
            if(!entity.careContact()&&!entity.cheekToCheek()){caregiver=PoseNeighbors.caregiver(entity);checkedCaregiver=true;}
            configureCare(entity,partialTick,model,caregiver);
            var dish = entity.dishContact();
            if (!preview && (behavior.equals(Behaviors.DRINK) || behavior.equals(Behaviors.TAKE_FOOD)) && !dish.equals(Vec3.ZERO)) {
                var offset = dish.add(Vec3.atLowerCornerOf(entity.blockPosition())).subtract(entity.getPosition(partialTick)).toVector3f();
                start.transformPosition(offset);
                model.dishTarget(new Matrix4f(pose.last().pose()).invert().transformPosition(offset).mul(16),
                        1 / (entity.getScale() * entity.growthScale() * BodySigns.sagWidth(health,open)));
            }
            var delivery=LiveBirthRenderer.prepare(entity,model,partialTick);float belly=LiveBirthGeometry.drawnBelly(entity,partialTick);
            model.setPregnancy(belly,LiveBirthRenderer.contraction(entity,partialTick));model.setDelivery(delivery);
            if((model.tall()||belly>0)&&!preview&&!operated&&!carried){
                if(!checkedCaregiver&&!entity.careContact()&&!behavior.equals(Behaviors.NUZZLE)&&!entity.pairedContact())
                    caregiver=PoseNeighbors.caregiver(entity);
                configureBow(entity,behavior,partialTick,model,caregiver);
            }
            // A braid-held child is cradled; a carrier whose braid reaches plays the braid clip on its Grab's clock.
            boolean cradled=carried&&ParentCarry.hold(parent,entity)==Hold.BRAID;
            // Held through its carrier's hop it tucks in; one on her head sits on it as it does at rest.
            boolean carriedHop=carried&&parent.motorAction().equals(Hop.ID)&&ParentCarry.hold(parent,entity)!=Hold.HEAD;
            String braidClip=carried?null:ParentCarryPresentation.liftClip(entity);
            // A brim young steps along the brim between the braid at its edge and its spot on its own feet.
            float brimWalkClock=carried?ParentCarry.brimWalkClock(parent,entity,partialTick):-1;
            boolean stepping=brimWalkClock>=0;
            boolean brimHopping=carried&&ParentCarry.brimHopping(parent,entity);
            boolean leavingBrim=carried&&ParentCarry.hold(parent,entity)==Hold.BRIM&&entity.motorAction().equals(Hop.ID);
            String action=braidClip!=null?braidClip:brimHopping?"hop_leg":carriedHop?"boat_be_carried":cradled?"be_cradled":stepping?"waddle":carried&&!leavingBrim?"idle":hatCarrier?ParentCarry.carryAction(entity):entity.getAnimationId();
            float clock=braidClip!=null?Math.max(0,(entity.level().getGameTime()-entity.motorStart()+partialTick)/20f)
                    :brimHopping?ParentCarry.brimHopClock(parent,entity,partialTick)
                    :carriedHop?(entity.level().getGameTime()-parent.motorStart()+partialTick)/20f
                    :stepping?brimWalkClock:cradled?(entity.level().getGameTime()+partialTick)/20f:carried&&!leavingBrim?0:elapsed;
            var anatomy=reproduction.anatomy();
            model.setReproductiveAnatomy(anatomy);
            if(!carried)ParentCarryPresentation.configure(entity,model,heldNow,partialTick);
            // The worn wrap lies under the hair; the model lifts the hair over it as it draws (CareWearRenderer.clearHair). A coat stays on in every pose.
            int wear=preview||!hatCarrier&&!carried?entity.visibleWear():entity.visibleWear()&CareWearRenderer.RAINCOAT;
            model.setWear(wear);
            var wallClearance=preview||operated?null:clearance.nearby(source,model,action,partialTick,start,(wear&CareWearRenderer.PAPER_COVER)!=0);
            boolean adultPose = AgitationPresentation.selected(entity);
            boolean braidTransfer = braidClip != null || action.equals(ParentCarry.BRIM_LIFT) || action.equals(ParentCarry.BRIM_LOWER);
            // Brim hops and steps are carried draws too. A slide still owns contact even with a live clip.
            boolean hatLock = hatCarrier && !PoseBridge.releasingDance(entity, action);
            var mode = PoseBridge.mode(preview, carried || hatLock || braidTransfer || !contact.equals("NONE") || adultPose || entity.pairedContact() && !entity.cheekToCheek(),
                    entity.hurtTicks(), entity.deathTicks(), entity.waterDistressPhase(), entity.getBehaviorId());
            if (mode != PoseBridge.Mode.OFF) PoseNeighbors.collect(source, partialTick, start, pose.last().pose());
            boolean dyingGrip = !preview && (entity.visibleSigns() & BodySigns.DYING) != 0 && entity.contactPose().equals("GRIP");
            var squeezeState = preview
                    ? io.github.longshou.mcyukkuri.pose.SqueezeDeform.State.NONE
                    : SqueezeClient.state(entity, partialTick);
            WoundRenderer.Contact toolContact;
            YukkuriModel.StemFrame stemFrame = null;
            model.setSqueeze(squeezeState);
            model.setSqueezeCollapsed(dyingGrip);
            try {
            model.setStretch(unsquashed.invert().mul(new Matrix3f(pose.last().pose())));
            toolContact=model.renderLiving(operated||behavior.equals(Behaviors.SLIDE_DOWN)?"idle":action, operated?0:clock, pose, buffer, packedLight, overlay,
                    entity.hasVisibleAccessory(), operated?Behaviors.IDLE:behavior,phaseTicks,entity.visibleHairLoss(),entity,expression,buffers,wallClearance,
                    adultPose,mode,partialTick);
            if (splitLook != null && splitElapsed >= 1.5f) {
                // F14 crack beat (1.5-2.2 s): cylindrical midline seam following live skinning + filling particle puff.
                SplitHalfMesh.emitSplitPuff(entity, splitElapsed);
                model.renderRemainsSkin(pose, buffers.getBuffer(RenderType.entityCutoutNoCullZOffset(splitLook.seam())), packedLight, overlay);
            }
            if(!preview)PuffBreath.drawn(entity,model.drawnClip(),model.drawnSeconds());
            // Captured before anything else poses this shared model (stem fruits reuse it).
            PoseTap.body(entity,start,pose.last().pose(),partialTick);
            if(!preview&&model.gushing())FillingLumps.drawn(entity,model.mouthAttachmentPose(),model.mouthFit(),pose.last().pose());
            if(!preview)PlaytestMarkClient.observeBody(source,model,start,pose.last().pose(),partialTick,expression);
            if(!preview)PoseNeighbors.posed(source,model,start,pose.last().pose(),operated,partialTick);
            if(!preview&&!carried)ParentCarryPresentation.capture(entity,model,start,pose.last().pose(),renderedBodyYaw,partialTick);
            // The stool keeps the clock its body clip is sampled on (YukkuriModel: the action's own clock when the action is that clip), so
            // the server's release at clip tick DROP_TICKS is the tick this prop hands over to the item.
            ToiletPresentation.renderStool(entity,behavior,behavior.equals(action)?clock*20:phaseTicks,pose,buffers,packedLight);
            stemFrame=FamilyRenderer.visible(entity)?model.stemFrame(entity.getVariant()):null;
            MomentEmote.mark(entity,expression,model,partialTick,pose,buffers,packedLight,overlay);
            if(entity.hasVisibleAccessory()||entity.hatMotion().equals("HAT_REMOVE")) model.renderBadge(entity.visibleMedal(),pose,buffers,packedLight,overlay);
            if(wear!=0)CareWearRenderer.render(model,wear,pose,buffers,packedLight,overlay);
            if((wear&CareWearRenderer.RAINCOAT)!=0)RaincoatRenderer.render(model.takeRaincoat(),pose,buffers,packedLight,overlay);
            KotatsuTable.render(entity,model,RenderType.eyes(textureAt(entity,expression)),partialTick,preview?null:start,pose,buffers,packedLight,overlay);
            // The house body is too small for a rope; its lead still ends at the entity's leash offset.
            if(source.isLeashed()&&!entity.profile().houseBody())LeashLoopRenderer.render(model.leashRing(wear),pose,buffers,packedLight,overlay);
            } finally {
                model.clearSqueeze();
            }
            var presentation=LivingPresentation.variants.get(entity.assetId());
            if(!entity.getMouthBodyFood().isEmpty()) {
                pose.pushPose();
                HeldItemPresentation.mouth(pose,model);
                BodyFoodMouthRenderer.render(entity.getMouthBodyFood(),entity.assetId(),pose,buffers,packedLight,overlay);
                pose.popPose();
            }
            for(int heldIndex=0;heldIndex<2;heldIndex++){
                // A prepared mash remains at the caregiver's mouth until the server atomically
                // places that same stack in the child's mouth; food never travels as an independent projectile.
                var held=heldIndex==0?entity.getMouthItem():entity.getCarriedItem();
                if(held.isEmpty()||heldIndex==0&&HeldItemPresentation.stashedFull(entity))continue;
                boolean mash=InfantFood.isMash(held);
                // The parent's real pending twig is mouth-held until the server hands that same item to the child.
                var grip=heldIndex==1&&!behavior.equals(Behaviors.FAMILY_CHEW)&&!mash?model.gripPoint():null;
                pose.pushPose();
                boolean clipProp=heldIndex==0&&model.hasOwnClipItem()&&model.itemAttachmentPose()!=null;
                if(grip!=null)pose.translate(grip.x,grip.y,grip.z);
                else if(clipProp)pose.mulPose(model.itemAttachmentPose());
                else if (heldIndex == 0) HeldItemPresentation.meal(pose, model, entity, action, clock);
                else HeldItemPresentation.mouth(pose,model);
                if(mash){
                    // It sits in her open mouth and gets less as she gives it.
                    float portionScale=entity.profile().portionScale()*(entity.careContact()?model.serving():1);
                    if(portionScale<=0){pose.popPose();continue;}
                    pose.scale(portionScale,portionScale,portionScale);
                    PropModels.render("food_mash_serving",1,pose,buffers,packedLight,overlay);pose.popPose();continue;
                }
                if(held.is(ModItems.WASTE.get())){
                    float inverseBody=1/(entity.growthScale()*entity.getScale());pose.scale(inverseBody,inverseBody,inverseBody);
                    WastePresentation.render(DetachedItems.volume(held),false,pose,buffers,packedLight,overlay);
                    pose.popPose();continue;
                }
                if(KotatsuTable.mouthful(held)){PropModels.render("kotatsu_stew_mouthful",1,pose,buffers,packedLight,overlay);pose.popPose();continue;}
                String houseProp=grip==null?null:HouseScrapRenderer.smallProp(held);
                if(houseProp!=null){
                    // Bypass inventory display scaling: the same real lint/egg keeps its size
                    // from the floor to the authored hair grip and back into the nest.
                    float scale=HouseScrapRenderer.smallScale(houseProp)/Math.max(.01f,entity.growthScale()*entity.getScale());pose.scale(scale,scale,scale);
                    PropModels.center(houseProp,pose,false);
                    PropModels.render(houseProp,8,pose,buffers,packedLight,overlay);pose.popPose();continue;
                }
                String mouthful=HeldItemPresentation.mouthful(held);
                if(mouthful!=null){
                    float fit=model.mouthFit();pose.scale(fit,fit,fit);
                    PropModels.render(mouthful,0,pose,buffers,packedLight,overlay);pose.popPose();continue;
                }
                if(heldIndex==0&&Consumables.oral(held)){
                    String serving=Consumables.water(held)?"water_serving":switch(Consumables.kind(held)){
                        case YOGURT->"yogurt_serving";case STIMULANT->"stimulant_serving";default->"sitataran_serving";
                    };
                    float portionScale=entity.profile().portionScale();pose.scale(portionScale,portionScale,portionScale);
                    PropModels.render(serving,1,pose,buffers,packedLight,overlay);pose.popPose();continue;
                }
                if(grip==null&&oilGrain(held)){
                    float portionScale=entity.profile().portionScale();pose.scale(portionScale,portionScale,portionScale);
                    PropModels.render("oil_grain_serving",1,pose,buffers,packedLight,overlay);pose.popPose();continue;
                }
                if(grip==null&&Facilities.doll(held)){
                    String dollProp=BuiltInRegistries.ITEM.getKey(held.getItem()).getPath();
                    if(PropModels.has(dollProp)){
                        float bodyScale=Math.max(.01f,entity.growthScale()*entity.getScale());
                        float inverseBody=1/bodyScale;pose.scale(inverseBody,inverseBody,inverseBody);
                        var bounds=PropModels.bounds(dollProp,Integer.MAX_VALUE);
                        float lipWorldY=model.mouthAttachmentPose().m31()*bodyScale;
                        float halfDepth=(float)(bounds.maxZ-bounds.minZ)*.5f;
                        float dollHeight=(float)(bounds.maxY-bounds.minY);
                        // Keep a mouth-carried doll at full placed prop size (not shrunk to foodScale), held just
                        // in front of the lips with its base kept clear of the floor regardless of carrier scale.
                        float dropY=Math.max(-lipWorldY+.02f,-dollHeight*.25f);
                        pose.translate(0,dropY,-halfDepth*.9f);
                        PropModels.center(dollProp,pose,true);
                        PropModels.render(dollProp,Integer.MAX_VALUE,pose,buffers,packedLight,overlay);
                        pose.popPose();continue;
                    }
                }
                float itemScale=grip!=null&&held.is(ModItems.FOOD_SCRAP.get())?HouseScrapRenderer.HELD_SCALE:presentation.foodScale();
                // A treasure keeps the half-block scale of a loose item, even at a juvenile's lips.
                if(heldIndex==0&&TreasureLife.treasure(held)&&!held.is(YukkuriEntity.FOOD))
                    itemScale=.5f/(entity.growthScale()*entity.getScale());
                pose.scale(itemScale,itemScale,itemScale);
                Minecraft.getInstance().getItemRenderer().renderStatic(held,ItemDisplayContext.FIXED,packedLight,overlay,
                        pose,buffers,entity.level(),entity.getId());
                pose.popPose();
            }
            if(heldNow!=null)HeldItemPresentation.held(entity.getHeldItem(),entity,model,heldNow,start,pose,buffers,packedLight,overlay,partialTick);
            if(!operated&&HeldItemPresentation.kanroken(entity,behavior)){
                // A Myon's stick sword rides crosswise in the free mouth, on the same mouth pose as food (rare/MyonLife).
                pose.pushPose();HeldItemPresentation.mouth(pose,model);
                PoseTap.mouthProp(entity,"kanroken",start,pose.last().pose(),partialTick);
                PropModels.render("kanroken",1,pose,buffers,packedLight,overlay);pose.popPose();
            }
            if(toolContact!=null){
                if(tool.equals("PIN"))OperationAttachments.pin(entity,toolContact,pose,buffers,packedLight);
                if(fixed&&tool.equals("HOOK"))OperationAttachments.hook(entity,toolContact,new Vector3f(0,0,-1),pose,buffers,packedLight);
            }
            if(tool.equals("VIBRATE"))model.renderSurfaceProp("care_vibrator",1,1,pose,buffers,packedLight,OverlayTexture.NO_OVERLAY);
            if(contact.equals("ASSIST"))LiveBirthRenderer.renderDose(entity,pose,buffers,packedLight);
            if(contact.equals("HOOK")||contact.equals("WRAPPED"))OperationAttachments.render(entity,toolContact,start,pose,buffers,packedLight,partialTick);
            if(delivery!=null)delivery.render(pose,buffers,packedLight,start,partialTick);
            if(fixed&&!preview)RestraintStraps.render(entity,partialTick,origin,pose.last().pose(),buffers,packedLight);
            // The stem grows from the posed forehead skin: draw inside the same pose/squash/tilt/scale transform as the body.
            if (stemFrame!=null) FamilyRenderer.render(entity,partialTick,stemFrame,pose,buffers,packedLight);
            // Translucent bevelled ice shell (R5 cold-stiff): drawn last in body space over opaque body, hair, headwear and wear.
            if(entity.visibleStiff())IceShellRenderer.render(model.takeIceShell(),pose,buffers,packedLight,OverlayTexture.NO_OVERLAY);
            model.setDelivery(null);model.setPregnancy(0,0);
            pose.popPose();
            pose.popPose();
            pose.popPose();
            }
        }
        if(!preview){
            super.render(source, yaw, partialTick, pose, buffers, packedLight);
            RapemOverlayRenderer.render(entity, partialTick, pose, buffers, packedLight);
            SpeechBubble.render(entity, partialTick, pose, buffers, packedLight);
            MomentEmote.render(entity, partialTick, pose, buffers, packedLight);
            ReservationMark.render(entity, pose, buffers, packedLight);
        }
    }

    /** The other body of a care act or a nuzzle, for the one that does it as well as for the one it is done to: where it is and what it plays ({@link YukkuriModel.Care}). */
    private static void configureCare(YukkuriView body,float partialTick,YukkuriModel model,YukkuriView caregiver) {
        var other=body.careContact()?body.yukkuriView(body.carePartnerId()):body.cheekToCheek()?body.yukkuriView(body.nuzzlePartnerId()):caregiver;
        if(other==null){model.setCare(null);return;}
        float own=body.getScale()*body.growthScale(),theirs=other.getScale()*other.growthScale();
        float yaw=yaw(body,partialTick),peerYaw=yaw(other,partialTick);
        var at=other.getPosition(partialTick).subtract(body.getPosition(partialTick)).toVector3f().rotateY(-yaw).mul(16/Math.max(.001f,own));
        Vector3f mouth=null;
        var lips=LivingPresentation.variants.get(other.assetId());
        if(lips!=null&&body.careContact()&&FamilyFeedingContact.atCanopyRim(body,other))
            mouth=new Vector3f(lips.x(),lips.y(),lips.z()).mul(16*theirs/own).rotateY(peerYaw-yaw).add(at);
        model.setCare(new YukkuriModel.Care(YukkuriModel.get(other.assetId()),other.getAnimationId(),
                Math.max(0,other.level().getGameTime()-other.getAnimationStartTick()+partialTick)/20f,theirs/own,peerYaw-yaw,at,mouth));
    }
    private static float yaw(YukkuriView body,float partialTick){return (180-Mth.rotLerp(partialTick,body.previousBodyYaw(),body.bodyYaw()))*Mth.DEG_TO_RAD;}

    /** What the mouth of a tall body, or one with a belly, comes down to now: whatever it eats, drinks or takes, and for a tall one a partner it feeds, licks, rubs or is fed by; upright without one. */
    private static void configureBow(YukkuriView body,String behavior,float partialTick,YukkuriModel model,YukkuriView caregiver) {
        // Two cheek to cheek are laid against each other by their clips alone; settling, she would widen into the other's skin.
        if(body.cheekToCheek())return;
        var at=body.getPosition(partialTick);
        float unit=16/Math.max(.001f,body.getScale()*body.growthScale());
        boolean cares=body.careContact();
        YukkuriView other=cares?body.yukkuriView(body.carePartnerId())
                :behavior.equals(Behaviors.NUZZLE)||body.pairedContact()?body.yukkuriView(body.nuzzlePartnerId()):caregiver;
        // Whoever is tended at the rear keeps standing as it is.
        if(other!=null&&(!model.tall()||!cares&&ToiletPresentation.rearCare(other.getBehaviorId())))return;
        if(other!=null) {
            var theirs=other.getPosition(partialTick);
            float reach=cares&&ToiletPresentation.rearCare(behavior)?.04f:LivingPresentation.variants.get(other.assetId()).y()*other.getScale()*other.growthScale();
            var toward=theirs.subtract(at).multiply(1,0,1).normalize();
            boolean ahead=Vec3.directionFromRotation(0,Mth.rotLerp(partialTick,body.previousBodyYaw(),body.bodyYaw())).dot(toward)>.5;
            model.setBow(ahead?TrunkBow.Toward.PARTNER:TrunkBow.Toward.SIDE,(float)(theirs.y-at.y+reach)*unit);
        } else model.setBow(TrunkBow.Toward.GROUND,body.mouthDown()*unit);
    }

    private static void dailyMotion(YukkuriView entity,float partialTick,PoseStack pose) {
        AgitationPresentation.pose(entity,partialTick,pose);
        ReproductionPresentation.pose(entity,partialTick,pose);
        String behavior=entity.getBehaviorId(),contact=entity.contactPose();
        boolean operated=!contact.equals("NONE")&&!contact.equals("SLIDE");
        float phaseTicks=Math.max(0,entity.level().getGameTime()-entity.getBehaviorStartTick()+partialTick);
        float wave=(float)Math.sin(phaseTicks*Math.PI/20);
        YukkuriView young;
        // The nuzzle, sing and sway clips carry the rubbing and swaying; only the approach stays here.
        if(YukkuriModel.get(entity.assetId()).hasClip(entity.getAnimationId()))wave=0;
        PetTouchClient.lean(entity,partialTick,pose);
        if(!operated&&behavior.equals(Behaviors.NUZZLE)) {
            float lean=0;
            YukkuriView peer;
            // Only face-to-face rubbing closes a gap along the face. The greeting and the shared side press
            // already have their own spacing, including while the behavior and clip updates arrive separately.
            if(behavior.equals(Behaviors.NUZZLE)&&entity.getAnimationId().equals("nuzzle")
                    &&(peer=entity.yukkuriView(entity.nuzzlePartnerId()))!=null
                    &&peer.nuzzlePartnerId()==entity.getId()&&peer.getBehaviorId().equals(Behaviors.NUZZLE)
                    &&peer.getAnimationId().equals("nuzzle")
                    &&Math.abs(Mth.wrapDegrees(entity.bodyYaw()-peer.bodyYaw()))>90) {
                float scale=entity.getScale()*entity.growthScale(),peerScale=peer.getScale()*peer.growthScale();
                double distance=entity.getPosition(partialTick).subtract(peer.getPosition(partialTick)).horizontalDistance();
                double gap=distance-YukkuriModel.get(entity.assetId()).faceDepth()*scale
                        -YukkuriModel.get(peer.assetId()).faceDepth()*peerScale;
                float blend=Math.min(1,phaseTicks/8)*Math.min(1,Math.max(0,(60-phaseTicks)/8));
                if(entity.getScale()>0)lean=(float)Math.clamp((gap-.006)/2,0,.2)/entity.getScale()*blend;
            }
            pose.translate(wave*.015*entity.growthScale(),0,-lean);
            pose.mulPose(Axis.YP.rotationDegrees(wave*6));
        } else if(!operated&&(behavior.equals(Behaviors.SING)||behavior.equals(Behaviors.EXERCISE_WATCH))) {
            pose.mulPose(Axis.YP.rotationDegrees(wave*4));
        }
    }

    private static boolean oilGrain(ItemStack held) {
        return held.is(ModItems.GRAIN_BUDGET.get()) || held.is(ModItems.GRAIN_REGULAR.get())
                || held.is(ModItems.GRAIN_PREMIUM.get()) || Consumables.kind(held) == Consumables.Kind.SPICY;
    }

}
