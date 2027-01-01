package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.headwear.JunkHeadwear;

import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.body.BodyHit;
import io.github.longshou.mcyukkuri.body.BodyWound;
import io.github.longshou.mcyukkuri.body.SqueezeMarks;
import io.github.longshou.mcyukkuri.pose.Gush;
import io.github.longshou.mcyukkuri.pose.HandTouch;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import io.github.longshou.mcyukkuri.pose.SqueezeStruggle;
import io.github.longshou.mcyukkuri.body.WoundKind;
import io.github.longshou.mcyukkuri.body.WoundShape;
import io.github.longshou.mcyukkuri.body.WoundSurface;
import io.github.longshou.mcyukkuri.body.WoundPlacement;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import java.util.List;
import io.github.longshou.mcyukkuri.event.HomeClaim;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.family.DetachedStemBlockEntity;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.HeldCourse;
import io.github.longshou.mcyukkuri.family.KinWitness;
import io.github.longshou.mcyukkuri.headwear.WornHatGeometry;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.item.AccessoryItem;
import io.github.longshou.mcyukkuri.item.OperationToolItem.Tool;
import io.github.longshou.mcyukkuri.life.Facilities;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.mind.MindLife;
import io.github.longshou.mcyukkuri.mind.Sweetness;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.action.OperationRoll;
import io.github.longshou.mcyukkuri.motor.geom.BodyRollMath;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.social.BondLevels;
import java.util.EnumSet;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.DailyLife;
import io.github.longshou.mcyukkuri.social.Disposition;
import io.github.longshou.mcyukkuri.social.OwnerFear;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.OwnerAttention;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality;
import io.github.longshou.mcyukkuri.social.YukkuriSocial;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.LearnedFear;
import io.github.longshou.mcyukkuri.status.PunishmentReaction;
import io.github.longshou.mcyukkuri.dialogue.SpeechAddress;
import io.github.longshou.mcyukkuri.pet.CommandMath;
import io.github.longshou.mcyukkuri.pet.OwnerHandReaction;
import io.github.longshou.mcyukkuri.pet.rules.Interrogation;
import io.github.longshou.mcyukkuri.pet.rules.Penance;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Exclusive physical operations and the durable pin bound to a wound. */
public final class OperationLife {
    public enum Pose { NONE, LIFT, GRIP, SLIDE, RUB, ROLL, SUPINE, PIN, FIXED, WRAPPED, HOOK, RUMP, VIBRATE, BOX, ASSIST, HAT_REMOVE, HAT_RETURN }
    private static final int BOX_BEAT = 80, ROTOR_PLEA = 100;
    private static final int ROLL_TICKS = 60;
    /** The hand lifting the hat off (or setting it back), the length of the old free-body hat pose. */
    private static final int HAT_TICKS = 21;
    /** Staged accessory removal: while gripped, approach (shrink/struggle) then lift off, totalling HAT_TICKS; unheld lifts immediately. */
    private static final int TAKE_APPROACH_TICKS = 7, TAKE_LIFT_GRIP_TICKS = HAT_TICKS - TAKE_APPROACH_TICKS, TAKE_LIFT_FREE_TICKS = 16;
    private static final float FLICK_DAMAGE = .5f;
    /** How far from the eye a held body is set down (blocks), and how long the hand takes at most to lower it there. */
    private static final double SET_DOWN_REACH = 3.5;
    private static final int LOWER_TICKS = 20;
    /** Blocks per tick a body is moved to its place: gently on the ground, in the hand fast enough for any pace of the player. */
    private static final double PLACE_SPEED = .3, CARRY_SPEED = 1;
    /** Ticks a hand takes to lift a body up to where it holds it, and to set it down again (less than half a second). */
    private static final int HAND_TICKS = 9;
    /** The turn a held pose is synced with while the hand lowers the body to where it is set down. */
    private static final float LOWERED = 1;
    /** An own pet's gladness at a stroke: the strength of play (EmotionEvent.PLAYED .2), a little under praise (.25). */
    private static final float RUB_JOY = .2f;
    /** Lifted again within this many ticks of the last hold it still knows the feeling. */
    private static final int SKY_AGAIN = 1200;
    /** Below this nutrition the gentle sling no longer soothes: it wants to come down (MindLife). */
    public static final float SLING_HUNGER = 20;
    /** Exposed shank beside the embedded tip, in blocks at adult render scale. */
    private static final double HOOK_GRIP_OFFSET = .08;
    private final YukkuriEntity entity;
    private Pose pose=Pose.NONE;
    private UUID operator;
    private BlockPos table;
    private UUID tableOperator;
    private boolean staffTable;
    private ItemStack inserted=ItemStack.EMPTY;
    private BlockPos ceiling;
    private Vec3 anchor=Vec3.ZERO,last=Vec3.ZERO;
    private int remaining,elapsed,cooldown;
    /** Runtime only, of the present hold: ticks since the hand closed hard, whether it ever did, and where it is being lowered to. */
    private int squeezeTicks,lowering,gushFaceTicks;
    private float tearStrain,vomitBuildup;
    private boolean squeezed, limpInHand;
    private List<BodyWound.Site> gripSites = List.of();
    private boolean[] gripPending = new boolean[0];
    private Vec3 setDown;
    private float turn,abrasion,anchorYaw;
    private boolean ownDamage,settlingFlick;
    /** The ticks a flick's daze still waits for the hit face to end (not saved). */
    private int dazeWait;
    private static final int DAZE_WAIT=200;
    private UUID attachedWound;
    private WoundShape settlingShape=WoundShape.NONE;
    private BodyWound.Site settlingSite;
    /** The hat in the hand: which way it goes and the ticks left (not saved: a reload finds it where the custody put it). */
    private String hatMotion="";
    private int hatTicks;
    /** Runtime-only staged accessory take-off: the ornament stays on the head until the exact commit tick (never in two places). */
    private UUID takeOperator;
    private boolean takeDiscipline;
    private String takeReaction = "";
    private int takeElapsed, takeApproach, takeLift;
    public boolean takingAccessory() { return takeOperator != null; }
    /** Transient E01 rub state: pending post-warning beat during Pose.RUB, 200t warmed-lift window, and once-per-round melt award. */
    private static final int WARM_LIFT_TICKS = 200;
    private AnswerBeat.RubBeat rubFollow;
    private static final int WARN_HOLDS = 6;
    /** It drew off from the hand that strokes it now, but not so far gone in fear that it dares not look once the hand has left. */
    private boolean peeksAfter;
    /** A trusting pet leans after the hand that leaves its head or cheek and asks for more. */
    private boolean moreAfter;
    private long warmedUntil;
    private UUID warmedBy;
    private boolean liftWarmed, meltAwarded;
    /** Flying in the sky, just lifted (runtime only): its whole length, what is left of it, and when a hand last had her. */
    private int skyLeft;
    private long heldAt = -1;
    /** Whether the last lift was cried out about as flying in the sky: lifted again at once it says something else. */
    private boolean saidSky;
    /** A little one taken up only to be kneaded (runtime only): the ticks left of it, where it stood, and whether it goes back there by itself. */
    private int kneading;
    private Vec3 kneadedFrom;
    private boolean goesBack;
    /** Ticks after a little one is taken up at which the other hand sets out to it. */
    private static final int KNEAD_AFTER = 8;
    /** How a long hold wears on the held one, what it does about it and when it next weighs it (runtime only). */
    private final HeldCourse course = new HeldCourse();
    private HeldCourse.Own doing = HeldCourse.Own.ASK;
    private final EnumSet<HeldCourse.Own> said = EnumSet.noneOf(HeldCourse.Own.class);
    private long weighedAt, beatAt;
    private OperationRoll rollAction;
    private boolean rollStarted;
    private float rollHeading;
    private int rollSign = 1;
    private final MotorOwner rollOwner = new MotorOwner() {
        @Override public String ownerId() { return OperationRoll.ID; }
        @Override public boolean active() { return pose == Pose.ROLL; }
        @Override public void finished(Action action, Outcome outcome) {
            if (action == rollAction) rollAction = null;
        }
    };
    /** The dose occupies the same durable reservation slot as a physical tool. */
    public boolean beginAssistance(Player player,InteractionHand hand){
        var stack=player.getItemInHand(hand);
        if(!FamilyData.get((ServerLevel)entity.level()).canAssist(entity))return false;
        if(!begin(player,Pose.ASSIST,60,null))return false;
        if(!player.getAbilities().instabuild)inserted=stack.split(1);
        player.swing(hand);return true;
    }
    public OperationLife(YukkuriEntity entity){this.entity=entity;}
    public boolean active(){return table!=null||pose!=Pose.NONE;}
    /** True only inside this operation's accepted damage transaction, never for an unrelated incoming attack. */
    public boolean settlingDamage(){return ownDamage;}
    /** True only inside a forehead flick's synchronous damage transaction. */
    public boolean settlingFlick(){return ownDamage&&settlingFlick;}
    /** True during care-act strikes aimed directly at the body (forehead flick, cut or puncture). */
    public boolean settlingBodyStrike(){return ownDamage&&(settlingFlick||settlingShape==WoundShape.CUT||settlingShape==WoundShape.PUNCTURE);}
    public WoundShape settlingShape(){return settlingShape;}
    public BodyWound.Site settlingSite(){return settlingSite;}
    public boolean controlling(){return table!=null||pose!=Pose.NONE&&pose!=Pose.SLIDE;}
    public Pose pose(){return table!=null?Pose.FIXED:pose;}
    public boolean pinned(){return pose==Pose.PIN;}
    /** True while receiving a gentle hand stroke (not a restraint, lift, pin, or surgical operation). */
    public boolean rubbing(){return pose==Pose.RUB&&table==null;}
    public int rollRemaining(){return remaining;}
    /** Starts the roll motor action from the deciding pass ({@code OperationGoal}), never from the component tick. */
    public void driveRoll(){
        if(pose!=Pose.ROLL||rollStarted||!(entity.level() instanceof ServerLevel))return;
        if(!(loadedOperator() instanceof LivingEntity actor))return;
        var candidate=new OperationRoll(actor, rollHeading, rollSign);
        if(entity.motor().run(rollOwner,candidate)){
            rollAction=candidate;
            rollStarted=true;
        }else if(!entity.motor().refusedBusy()){
            end("motor_refused");
        }
    }
    private void startOperationRoll(LivingEntity actor, boolean fromSupine) {
        var push = entity.position().subtract(actor.position()).multiply(1, 0, 1);
        if (push.lengthSqr() < 1e-6) push = actor.getLookAngle().multiply(1, 0, 1);
        if (push.lengthSqr() < 1e-6) push = new Vec3(0, 0, 1);
        push = push.normalize();
        if (fromSupine) {
            float supineYaw = BodyRollMath.wrapDegrees(entity.bodyYaw() + 180f);
            double rad = Math.toRadians(supineYaw);
            double dot = push.x * -Math.sin(rad) + push.z * Math.cos(rad);
            rollHeading = supineYaw;
            rollSign = dot >= 0 ? 1 : -1;
            turn = 90f;
        } else {
            rollHeading = BodyRollMath.headingYaw(push.x, push.z);
            rollSign = 1;
            turn = 0f;
        }
        entity.component(YukkuriComponents.BODY_ROLL).startOperationRoll(rollHeading, turn);
        entity.syncOperation(Pose.ROLL.name(), turn);
        GameplayLog.event(entity, "interaction", "roll started; actor={} from_supine={} heading={} sign={} start_angle={}",
                actor.getUUID(), fromSupine, Math.round(rollHeading), rollSign, Math.round(turn));
    }
    /** On its back in this player's hold (laid down, or lying on its command): the one hold a roll may take over (the wheel's 滚动·放倒 item). */
    public boolean laidOutBy(Player player){return pose==Pose.SUPINE&&table==null&&player.getUUID().equals(operator);}
    public boolean pinsWound(UUID wound){return pinned()&&wound.equals(attachedWound);}
    public boolean releasePinForTreatment(){return !pinned()||end("wound_closed");}
    public UUID operator(){return operator!=null?operator:tableOperator;}
    public BlockPos table(){return table;}
    public UUID hookWound(){return pose==Pose.HOOK?attachedWound:null;}
    public Vec3 hookContact(){
        if(hookWound()==null)return null;
        for(var wound:entity.body().wounds())if(attachedWound.equals(wound.id()))
            return WoundPlacement.outlet(entity,wound)
                    .add(WoundPlacement.outward(entity,wound).scale(HOOK_GRIP_OFFSET*entity.getScale()*entity.growthScale()));
        return null;
    }
    /** The same release as a player uses, with the helper's own supported mouth contact. */
    public boolean releaseHook(YukkuriEntity helper, UUID wound){
        if(!wound.equals(hookWound())||!entity.isAlive()||!helper.onGround()||helper.isPassenger()
                ||helper.component(YukkuriComponents.MOUTH).purpose()!=null
                ||!SurfaceApproach.supportedGround(helper,helper.position()))return false;
        var point=hookContact();
        if(point==null||!ContactGeometry.mouthReachesPoint(helper,helper.position(),helper.yBodyRot,point))return false;
        end("interrupted");
        return true;
    }
    public ItemStack inserted(){return inserted.copy();}
    public void damaged(DamageSource source){if(pose!=Pose.NONE&&!OperationRules.keptThroughInterrupt(restrained())&&!ownDamage)end("interrupted");}
    /** Whether a ground-pinned body is currently in an active in-place struggle burst (no movement off anchor). */
    public boolean pinStruggling(){
        if(!pinned()||table!=null||entity.body().dying()||entity.mind().active()||entity.life().isSleeping()||entity.coldStiff())return false;
        var p=entity.life().personality();
        return PinBehavior.struggling(elapsed,p.boldness(),p.selfControl(),entity.life().energy(),entity.body().weak());
    }
    boolean canRelease(){return active()||!inserted.isEmpty();}
    public boolean cooling(){return cooldown>0;}
    public boolean ready(){return !canRelease()&&cooldown==0;}
    private boolean inHand(){return table==null&&(pose==Pose.LIFT||pose==Pose.GRIP);}
    /** Whether this player's own hand has the body, lifted or pressed down, and only this player ends that. */
    public boolean heldBy(Player player){return table==null&&pose!=Pose.NONE&&remaining==OperationRules.UNTIL_LET_GO&&player.getUUID().equals(operator);}
    /** Whether the hand that has it now has squeezed it. */
    public boolean squeezedInHand(){return inHand()&&squeezed;}
    /** What the filling pressed up by the hand does to its mouth, a state of the face table: gathering in the cheeks, coming out, or out ("" none of it). */
    public String pressedMouth(){
        if(limpInHand)return "";
        if(gushFaceTicks>0)return gushFaceTicks>Gush.SLACK_TICKS?"operation.gushing":"operation.gushed";
        return SqueezeMarks.cheekFillFor(vomitBuildup)>=.35f?"operation.cheeks_full":"";
    }
    /** Whether the hand is actively squeezing a living body (not yet burst/limp). */
    public boolean squeezing(){return pose==Pose.GRIP&&!limpInHand;}
    /** Whether a burst squeeze victim is hanging limp in the hand awaiting put-down. */
    public boolean limpInHand(){return limpInHand;}
    /** Called by {@link BodyLife#startSqueezeDeath} when the squeezed body bursts in hand. */
    public void onSqueezeDeathBurst(){
        if(pose!=Pose.GRIP&&pose!=Pose.LIFT)return;
        limpInHand=true;tearStrain=0f;vomitBuildup=0f;gushFaceTicks=0;
        entity.body().setSqueezeCheekFill(0f);
        entity.body().setSqueezeStruggle(0f,0);
        entity.body().syncSqueezeMarksNow();
        GameplayLog.event(entity,"interaction","squeeze death burst limp in hand; actor={} kept={}",
                operator,round2(entity.body().keptDeformTotal()));
    }
    /** The hand that squeezed holds on gently again. */
    void ease(){
        if(pose!=Pose.GRIP||limpInHand)return;
        GameplayLog.event(entity,"interaction","squeeze eased; actor={} ticks={} kept_grip={} kept_clamp={}",
                operator,squeezeTicks,round2(entity.body().keptGrip()),round2(entity.body().keptClamp()));
        pose=Pose.LIFT;squeezeTicks=0;tearStrain=0f;vomitBuildup=0f;gushFaceTicks=0;gripSites=List.of();gripPending=new boolean[0];
        entity.body().setSqueezeCheekFill(0f);
        entity.body().syncSqueezeMarksNow();
        entity.syncOperation(pose.name(),0);
    }
    /** How much it fears the one holding it (0..1): its owner by its dread of that owner, anyone else by what it has learnt of them. */
    private float fearOf(Entity actor){
        return entity.pet().ownedBy(actor.getUUID())&&entity.pet().isPet()?(float)SocialDisposition.ownerDread(entity,actor.getUUID())
                :entity.life().personality().fear(actor.getUUID())/100f;
    }
    private void resolveGripSites(LivingEntity actor){
        boolean leftMain=actor instanceof Player p&&p.getMainArm()==net.minecraft.world.entity.HumanoidArm.LEFT;
        float pitchRad=actor.getXRot()*(float)(Math.PI/180.0);
        gripSites=WoundPlacement.handContactSites(entity,leftMain,pitchRad);
        gripPending=new boolean[gripSites.size()];
    }
    private void squeeze(){
        // What it still showed about being lifted ends under the pressing hand.
        entity.cancelReaction(); // a squeeze shows at once, whatever face was held before
        kneading=0;
        skyLeft=0;
        pose=Pose.GRIP;squeezeTicks=0;tearStrain=0f;vomitBuildup=0f;gushFaceTicks=0;squeezed=true;
        entity.life().chokeOnMeal();
        if(loadedOperator() instanceof LivingEntity actor)resolveGripSites(actor);
        else{gripSites=List.of();gripPending=new boolean[0];}
        entity.syncOperation(pose.name(),0);
        if (operator != null) io.github.longshou.mcyukkuri.perception.PersonAwareness.noteSawMistreatment(entity, operator, io.github.longshou.mcyukkuri.perception.Cue.HELD_CRY);
        GameplayLog.event(entity,"interaction","squeeze started; actor={} held={} sites={}",operator,elapsed,gripSites.size());
    }
    /** The player lets go: a held body is lowered to where the player points when it fits there, otherwise it drops from the hand. */
    void letGo(Player player){
        if(!limpInHand)ease();
        // Set down before it knew the hand: the wonder ends here, not at the bottom of the way down.
        endWonder();
        lower(player,pose==Pose.LIFT||limpInHand?pointedSpot(player):null);
    }
    /** The hand lowers what it holds to this place; without one it drops from the hand. */
    private void lower(Player player,Vec3 spot){
        setDown=spot;
        lowering=kneading=0;
        // The hand stays on it until it stands: it is only on its way down now.
        entity.syncOperation(pose.name(),LOWERED);
        HandHold.tell(entity,operator,HandHold.Lasting.NONE);
        GameplayLog.event(entity,"interaction","let go; actor={} pose={} limp={} elapsed={} at={}",operator,pose,limpInHand,elapsed,setDown==null?"in_place":setDown);
        if(setDown==null)end("released");
    }
    private Vec3 pointedSpot(Player player){
        if(!(player.pick(SET_DOWN_REACH,1,false) instanceof BlockHitResult hit)||hit.getType()!=HitResult.Type.BLOCK)return null;
        var face=hit.getDirection();
        var at=hit.getLocation();
        if(face==Direction.DOWN)at=at.add(0,-entity.getBbHeight(),0);
        else if(face!=Direction.UP)at=at.add(Vec3.atLowerCornerOf(face.getNormal()).scale(entity.getBbWidth()/2));
        return entity.level().noCollision(entity,entity.getDimensions(entity.getPose()).makeBoundingBox(at).deflate(.01))?at:null;
    }
    /** Held in a restraint, hung, boxed, carried or gripped: nothing new can be done to it until it is released (the care wheel offers the release). */
    public boolean restrained(){
        return table!=null||switch(pose){case LIFT,GRIP,PIN,WRAPPED,HOOK,VIBRATE,BOX->true;default->false;};
    }
    /**
     * What can still be done to a body that is held: scold it, flick it, take an ornament off it; in the player's hand also take its swaddle
     * off and, while the hand is gentle, stroke, praise and squeeze it. None of it ends the hold; only the release does.
     */
    boolean allowsWhileHeld(CareAction action){
        if(limpInHand)return false;
        return switch(action){
            case COLD,FLICK,TAKE_ACCESSORY -> true;
            case UNWRAP,REMOVE_RAINCOAT -> inHand();
            case RUB,PRAISE,GRIP -> pose==Pose.LIFT&&setDown==null;
            default -> false;
        };
    }
    /**
     * Why a new care action cannot start now: "busy" while restrained, "throttle" while a short animation or the 20-tick contact
     * pause plays (the click is dropped, the pet is already answering), null when free.
     */
    String startRefusal(){return restrained()?"busy":!ready()&&!(rubbing()&&cooldown==0)?"throttle":null;}
    /** Why an action allowed on a held body cannot start now: the same 20-tick contact pause as any care action, so a held pet is not stroked or flicked faster than a free one. The squeeze follows the button at once. */
    String heldRefusal(CareAction action){return cooldown==0||action==CareAction.GRIP?null:"throttle";}
    boolean toolReady(boolean insertedTool) {
        return cooldown==0 && (pose==Pose.NONE && inserted.isEmpty() || table!=null && !insertedTool);
    }
    public void strap(LivingEntity actor, BlockPos pos) {
        stopForContact(actor, true, "table_strap");
        table=pos.immutable();tableOperator=actor.getUUID();
        staffTable=actor instanceof HumanNpc;
        Motor.velocity(entity,Vec3.ZERO,"table_strap");
        entity.syncOperation(Pose.FIXED.name(),0);
        entity.syncOperationAnchor(table);
        RestraintTableBlock.setOccupied(entity.level(),table,true);
        entity.mind().felt(EmotionEvent.FRIGHTENED);
        PunishmentReaction.human(entity,actor,"fix_supine");
        GameplayLog.event(entity,"interaction","table strapped; actor={} table={}",tableOperator,GameplayLog.at(RestraintTableBlock.surface(table)));
    }
    public boolean unstrap(String reason) {
        GameplayLog.event(entity,"interaction","table unstrapped; actor={} table={} reason={}",tableOperator,GameplayLog.at(RestraintTableBlock.surface(table)),reason);
        RestraintTableBlock.setOccupied(entity.level(),table,false);
        table=null;tableOperator=null;staffTable=false;
        if(pinned()){
            anchor=entity.position();
            entity.syncOperation(Pose.PIN.name(),0);
            entity.syncOperationAnchor(null);
            entity.syncTableTool(Pose.NONE.name());
            return true;
        }
        return end(reason);
    }
    boolean hasRoom(){
        return !entity.level().getBlockCollisions(entity,entity.getBoundingBox().inflate(.6,0,.6)
                .expandTowards(0,.4,0).move(0,.01,0)).iterator().hasNext();
    }
    boolean staffBinding(LivingEntity actor) {
        return pose == Pose.PIN && actor.getUUID().equals(operator) || actor.getUUID().equals(tableOperator);
    }
    boolean releaseStaffBinding(LivingEntity actor) {
        return pinned() ? actor.getUUID().equals(operator) && release(actor) : unstrap("released");
    }
    boolean release(LivingEntity actor) {
        if (table!=null && !pinned()) return unstrap("released");
        Pose released = pose;
        int pinElapsed = elapsed;
        Player extractor = actor instanceof Player p ? p : null;
        boolean returned = end("released", extractor);
        if (returned && released == Pose.PIN) {
            actor.swing(InteractionHand.MAIN_HAND);
            reactToPinExtracted(actor, pinElapsed);
        }
        if (returned && released == Pose.VIBRATE)
        if (SocialDisposition.selfEsteem(entity) >= 50) Performances.play(entity, "joy.feel_valued", Facts.of(""));
        else Performances.play(entity, "anger.release_puff", Facts.of(""));
        return returned;
    }
    private void reactToPinExtracted(LivingEntity actor, int pinElapsed) {
        if (!entity.isAlive() || entity.body().dying() || entity.mind().nonYukkuri()
                || entity.coldStiff() || entity.life().isSleeping() || entity.isInWaterOrBubble() || entity.isOnFire()) {
            GameplayLog.event(entity,"interaction","pin extracted; actor={} reaction=none",actor.getUUID());
            return;
        }
        var p = entity.life().personality();
        var outcome = PinBehavior.extract(new PinBehavior.Stats(
                entity.body().healthRatio(), entity.mind().unease(), p.fear(actor.getUUID()), p.trust(actor.getUUID()),
                p.boldness(), p.selfControl(), entity.body().weak(), pinElapsed));
        if (outcome.relief() > 0) entity.mind().add(-outcome.relief(), "pin_removed");
        var clip = YukkuriAction.byId(outcome.clip()).orElse(null);
        if (clip != null) entity.showReaction(clip, outcome.face(), outcome.line(), clip.durationTicks(), FaceRules.Tier.MEDIUM, actor);
        else entity.showReaction(outcome.face(), outcome.line(), FaceRules.Tier.MEDIUM, actor);
        GameplayLog.event(entity,"interaction","pin extracted; actor={} reaction={} face={} line={} relief={}",
                actor.getUUID(),outcome.kind(),outcome.face(),outcome.line().isEmpty()?"none":outcome.line(),outcome.relief());
    }

    boolean performTool(LivingEntity actor, CareAction action) {
        if (actor instanceof Mob) Motor.face(actor, entity.getBoundingBox().getCenter());
        var stack = actor.getMainHandItem();
        var item = stack.getItem();
        int count = stack.getCount(), damage = stack.getDamageValue();
        float health = entity.getHealth();
        boolean done = switch (action) {
            case PIN -> punctureAndBind(actor, Pose.PIN, 0, Tool.PIN, null);
            case PIERCE, BURN -> strike(actor, 2, WoundShape.PUNCTURE);
            case WRAP_HANG -> begin(actor, Pose.WRAPPED, 300, Tool.SLING, ceiling(), null);
            case HOOK_HANG -> punctureAndBind(actor, Pose.HOOK, 300, Tool.HOOK, ceiling());
            case VIBRATE -> begin(actor, Pose.VIBRATE, 120, Tool.VIBRATOR);
            case ENCLOSE -> begin(actor, Pose.BOX, 400, Tool.BOX);
            default -> throw new IllegalArgumentException(action.name());
        };
        if (done) {
            finishContact(actor, action);
            if (!action.tool.inserted) stack.hurtAndBreak(1, actor, EquipmentSlot.MAINHAND);
            switch (action) {
                case WRAP_HANG, VIBRATE, ENCLOSE -> {
                    if (pose == Pose.BOX && !calmInBox())
                        entity.mind().felt(EmotionEvent.FRIGHTENED);
                    PunishmentReaction.human(entity, actor, action.key());
                }
                default -> {} // Accepted strikes and punctures commit through their damage paths.
            }
            GameplayLog.event(entity, "interaction",
                    "tool used; actor={} action={} item={} hand_count={} -> {} damage={} -> {} health={} -> {} pose={}",
                    actor.getUUID(), action, item, count, stack.getCount(), damage, stack.getDamageValue(), health, entity.getHealth(), pose());
        }
        logResult(actor, action, done);
        return done;
    }

    private void finishContact(LivingEntity actor, CareAction action) {
        cooldown=20;actor.swing(InteractionHand.MAIN_HAND);
        // Scold calls contact(false) inside YukkuriSocial.talk when it actually lands (never while groggy, never twice).
        if (action == CareAction.COLD) return;
        entity.pet().contact(actor.getUUID(), action.positiveContact());
    }

    private void logResult(LivingEntity actor, CareAction action, boolean done) {
        GameplayLog.event(entity,"interaction","care result; actor={} action={} success={} health={}/{} pose={}",
                actor.getUUID(),action,done,entity.getHealth(),entity.getMaxHealth(),pose);
    }

    /** "Show your rump": a willing, cheerful, free pet shakes it (the rump-shake dance, as its session, or in the seat its domain runs:
     *  the captain in her hull); a shy, tired or hurt one holds the still pose. */
    private boolean showRump(Player player){
        var daily=entity.dailyLife();
        return daily.canInvite(player,DailyLife.Kind.DANCE)&&daily.invite(player,DailyLife.Kind.DANCE)||daily.inviteSeated(player)
                ||begin(player,Pose.RUMP,80,null);
    }

    boolean perform(Player player,CareAction action){
        // False when a scold arrived inside its cooldown: the pet still answers on screen, but nothing lasting is taught again.
        boolean statApplied=true;
        // Only a body that cannot answer (dead, dying, asleep, unconscious/dazed, frozen, broken mind) skips the fixed flying reflex.
        boolean aware=action==CareAction.LIFT&&OperationRules.canFlyReflex(entity.isAlive(),entity.body().dying(),
                entity.life().isSleeping(),entity.life().groggy(),entity.life().drugSleep()>0,entity.coldStiff(),entity.mind().active());
        boolean done=switch(action){
            case COLD -> {
                // A scold loud enough to wake a sleeper wakes it with its own face; a tired, deep, timid or young sleeper stays groggy before the scold lands.
                var life = entity.life();
                if (life.isSleeping() && !life.wakeableByVoice()) {
                    statApplied = false;
                    yield false;
                }
                // A scold that reaches a pet at its secret act (or one that denied) is the catch: the performance then takes the scold as its verdict.
                entity.pet().conscience().interrupted(player,"scold");
                io.github.longshou.mcyukkuri.perception.PersonAwareness.noteSawMistreatment(entity, player.getUUID(), io.github.longshou.mcyukkuri.perception.Cue.OWNER_SCOLD);
                // A follower that wandered off its owner's heel snaps back at the scold.
                entity.pet().care().commands().scolded(player);
                if (life.wakeableByVoice()) {
                    boolean startled = CommandMath.wakesStartled(life.personality().boldness(),
                            SocialDisposition.ownerDread(entity, player.getUUID()), !entity.family().adult());
                    if (life.wakeForScold(player, startled)) {
                        statApplied = false;
                        yield true;
                    }
                } else {
                    life.cancelGroggyScold();
                }
                var talked = entity.social().talk(player,false);
                statApplied = talked == YukkuriSocial.Talked.APPLIED;
                io.github.longshou.mcyukkuri.life.YukkuriLife.heardBanditThreat((ServerLevel) entity.level(), player.position(), player, 0.48, "scold");
                yield talked.answered();
            }
            case ADOPT -> WildEvents.adopt(entity,player);
            case ABANDON -> WildEvents.abandon(entity,player);
            case DECLINE_EVENT -> entity.pet().care().requests().declineDemand(player) || entity.social().dismissFoodRequest(player) || WildEvents.decline(entity,player);
            case SING -> entity.dailyLife().invite(player,DailyLife.Kind.SING);
            case EXERCISE -> entity.dailyLife().invite(player,DailyLife.Kind.EXERCISE);
            case PRAISE -> {
                var pet = entity.pet();
                // A lesson or a habit waiting for the owner's word is answered by that word; otherwise it is plain kind words.
                if (pet.lessons().praise(player) || pet.care().praise(player)) yield true;
                // Plain praise warms the bond (damped on rapid repeats) but teaches nothing: obedience only grows from praise that answers a lesson or habit.
                var damp = entity.life().personality().praisedDamped(player.getUUID());
                float factor = damp.factor();
                if (factor > 0) entity.mind().feltScaled(EmotionEvent.PRAISED, factor, player.getUUID(), null);
                else statApplied = false;
                // A pet paying penance answers with its own performance, not the generic pleased face.
                if (!pet.conscience().judged(player, Penance.Verdict.FORGIVEN, false)) praiseKindness(player, damp.fBefore());
                // A parent paying penance to this owner reads the treatment of its child as the answer to its own confession.
                pet.conscience().treatedBy(player, Penance.Verdict.FORGIVEN, false);
                yield true;
            }
            case ALLOW_EAT -> entity.life().permitServing(player);
            case DISLIKE -> {
                if (entity.life().isSleeping()) {
                    statApplied = false;
                    yield true;
                }
                float factor = entity.life().personality().slighted(player.getUUID());
                if (factor > 0) entity.mind().feltScaled(EmotionEvent.INSULTED, factor, player.getUUID(),
                        "owner_act:" + player.getUUID() + ":" + entity.level().getGameTime());
                else statApplied = false;
                // A pet paying penance answers with its own performance, not the generic startled face.
                if (!entity.pet().conscience().judged(player, Penance.Verdict.PUNISHED, false))
                    Performances.play(entity, "fear.owner_dislike", Facts.of("owner_slight").to(player).reason("owner_slight").phase("noticed"));
                // An own pet slighted by its owner: a beat of its aftermath (after the startle above it shrinks or braces).
                io.github.longshou.mcyukkuri.perception.PersonAwareness.noteSawMistreatment(entity, player.getUUID(), io.github.longshou.mcyukkuri.perception.Cue.OWNER_SCOLD);
                entity.mind().feeling().disciplined(player, EmotionCourse.Discipline.SLIGHT, EmotionCourse.Discipline.SLIGHT.power);
                io.github.longshou.mcyukkuri.life.YukkuriLife.heardBanditThreat((ServerLevel) entity.level(), player.position(), player, 0.44, "scold");
                yield true;
            }
            case LIFT -> {
                if(laidOutBy(player))end("lifted");
                if(!begin(player,Pose.LIFT,OperationRules.UNTIL_LET_GO,null))yield false;
                liftWarmed = entity.pet().ownedBy(player.getUUID())
                        && player.getUUID().equals(warmedBy)
                        && entity.level().getGameTime() <= warmedUntil;
                HomeClaim.displaced(entity,player);
                io.github.longshou.mcyukkuri.life.YukkuriLife.memberLifted(entity, player);
                if(aware)fly(player);
                else takenUp(player);
                yield true;
            }
            case GRIP -> {
                if(pose!=Pose.LIFT)yield begin(player,Pose.GRIP,OperationRules.UNTIL_LET_GO,null);
                squeeze();
                yield true;
            }
            case RUB -> {
                // A carried pet is stroked where it is held: the stroke's own pose would be a second owner of the body.
                boolean carried = pose == Pose.LIFT;
                // Too small for the hand to stroke on the ground: it is taken up and kneaded in the palm.
                if(!carried&&fitsInHand()&&InteractionDispatch.refusal(player,entity,CareAction.LIFT)==null){
                    var stood=entity.position();
                    if(!perform(player,CareAction.LIFT))yield false;
                    kneading=KNEAD_AFTER+HandTouch.Kind.KNEAD.total();
                    kneadedFrom=stood;
                    goesBack=true;
                    yield true;
                }
                // Stroked again in the hand it is to stay there.
                if(carried){stroked(player);soothed(player);goesBack=false;}
                else if(!begin(player,Pose.RUB,40,null))yield false;
                var damp = entity.life().personality().talkDamped(player.getUUID(), true);
                float factor = damp.factor();
                if(factor>0)entity.mind().easeScaled(Math.abs(EmotionEvent.COMFORTED.delta()),factor,"warm",player.getUUID());
                // A stroke on a pet that denied drops the matter; otherwise it answers a penance, or plays the E01 reaction beat.
                var conscience=entity.pet().conscience();
                // One that is being forgiven, or is still sore, takes the hand by how much it dreads its owner.
                float welcome=welcome(player);
                AnswerBeat.RubBeat beat=null;
                if(!conscience.judged(player,Penance.Verdict.FORGIVEN,false)&&!conscience.letGo(player)){
                    beat=rubKindness(player,damp,carried);
                    if(beat!=null)welcome=beat.welcome();
                }
                peeksAfter=!carried&&welcome<=-.5f&&welcome>-1;
                moreAfter=!carried&&beat!=null&&beat.branch().startsWith("trust_");
                HandHold.touch(entity,player,carried&&fitsInHand()?HandTouch.Kind.KNEAD:HandTouch.Kind.STROKE,welcome,ItemStack.EMPTY);
                entity.pet().conscience().treatedBy(player,Penance.Verdict.FORGIVEN,false);
                // A stroke settles a quarrel this pet started, and housemates who see the hand busy with it may be jealous.
                entity.social().ownerVerdict(player,"rub");
                OwnerAttention.attends(entity,player);
                yield true;
            }
            case FLICK -> {
                entity.pet().conscience().judged(player,Penance.Verdict.PUNISHED,true);
                if(!strike(player,FLICK_DAMAGE,WoundShape.NONE,true))yield false;
                HandHold.touch(entity,player,HandTouch.Kind.FLICK,-.6f,ItemStack.EMPTY);
                // A held body takes the blow where it hangs: it is not knocked loose and the hold goes on.
                if(!restrained()){
                    var away=entity.position().subtract(player.position()).multiply(1,0,1).normalize();
                    Motor.velocity(entity, away.scale(.25).add(0,.16,0), "care_knockback");
                    if(entity.isAlive())begin(player,Pose.SLIDE,30,null);
                }
                dazeWait=DAZE_WAIT;
                yield true;
            }
            case ROLL -> {
                // A pet already laid out on its back by this player is rolled from there: the hold hands over with zero angular snap.
                boolean fromSupine = laidOutBy(player);
                if (fromSupine) end("rolled");
                if (!begin(player, Pose.ROLL, ROLL_TICKS, null)) yield false;
                startOperationRoll(player, fromSupine);
                yield true;
            }
            case LAY_DOWN -> begin(player,Pose.SUPINE,OperationRules.UNTIL_LET_GO,null);
            case LIE_COMMAND -> begin(player,Pose.SUPINE,80,null);
            case SHOW_RUMP -> showRump(player);
            case TRIM_HAIR,CUT_LEFT,CUT_RIGHT -> entity.body().cutHair(action.hairParts(),player);
            case CUT_ACCESSORY -> cutAccessory(player);
            case STERILIZE_STALK, STERILIZE_BELLY -> {
                if(!strike(player,2,WoundShape.CUT)||!entity.isAlive())yield false;
                yield action==CareAction.STERILIZE_STALK?entity.family().sterilizeStalk():entity.family().sterilizeBelly();
            }
            case CUT_STEM,BOTTLE_STEM -> DetachedStemBlockEntity.cut(entity,player,action==CareAction.BOTTLE_STEM);
            case TAKE_ACCESSORY -> takeAccessory(player);
            case ASK -> entity.pet().conscience().questioned(player,Interrogation.Kind.ASK)||entity.pet().care().ask(player);
            case ASK_GOOD -> entity.pet().conscience().questioned(player,Interrogation.Kind.ASK_GOOD);
            case QUESTION -> entity.pet().conscience().questioned(player,Interrogation.Kind.QUESTION);
            case REMOVE_BADGE -> entity.pet().confiscate(player);
            case UNWRAP -> entity.leafSwaddle().worn()?entity.leafSwaddle().takenOff(player):entity.pet().care().takeOffSwaddle(player);
            case REMOVE_RAINCOAT -> entity.pet().care().takeOffRaincoat(player);
            case RELEASE -> release(player);
            case CMD_COME -> entity.pet().care().commands().give(player,CommandMath.Command.COME);
            case CMD_FOLLOW -> entity.pet().care().commands().give(player,CommandMath.Command.FOLLOW);
            case CMD_STAY -> entity.pet().care().commands().give(player,CommandMath.Command.STAY);
            case CMD_NEST -> {
                // Sent to the nest by a pet that is paying penance: the owner's word is its punishment, then it goes.
                if(entity.pet().conscience().payingTo(player))entity.social().talk(player,false);
                yield entity.pet().care().commands().give(player,CommandMath.Command.NEST);
            }
            case CMD_POINT -> entity.pet().care().commands().give(player,CommandMath.Command.POINT);
            case CMD_FREE -> entity.pet().care().commands().free(player);
            default -> throw new IllegalArgumentException(action.name());
        };
        if(done&&action!=CareAction.RELEASE){
            if(action.shears()&&!action.sterilizes())LearnedFear.witnessed(entity,player,action.key());
            if(statApplied&&(action==CareAction.COLD||action==CareAction.FLICK)){
                entity.pet().lessons().reprimand(player,action);
                entity.pet().care().reprimand(player,action);
                entity.mind().senseStimulus(action == CareAction.FLICK ? 0.65f : 0.55f, 0.80f, false,
                        action == CareAction.FLICK ? "flick" : "scold", "scold", 60L);
            }
            if(action==CareAction.LIFT&&skyLeft>0){cooldown=20;player.swing(InteractionHand.MAIN_HAND);}
            else finishContact(player,action);
            if(action.shears())player.getMainHandItem().hurtAndBreak(1,player,EquipmentSlot.MAINHAND);
            switch(action){
                case STERILIZE_STALK -> {
                    Performances.play(entity, "sad.sterilized", Facts.of(""));
                    message(player,"sterilized_stalk");
                }
                case STERILIZE_BELLY -> {
                    Performances.play(entity, "sad.sterilized", Facts.of(""));
                    message(player,entity.profile().houseBody()?"sterilized_egg":"sterilized_belly");
                }
                case ABANDON -> message(player,"abandoned");
                case DECLINE_EVENT -> message(player,"declined");
                default -> {}
            }
        }
        if(done&&action==CareAction.RELEASE)message(player,"released");
        // What a hand does to a young is its parents' to see (the gentle lift, the hard grip, and what is done to it while gripped).
        if(done)switch(action){
            case LIFT -> KinWitness.seen(entity,player,KinWitness.Act.LIFT);
            case GRIP -> {
                // The young squeezed in the hand wails (the cry its parent hears, Cue.HELD_CRY); one grown past a young's voice has no wail.
                entity.speak("kin_grip_cry");
                KinWitness.seen(entity,player,KinWitness.Act.GRIP);
            }
            case COLD -> { if (!entity.life().groggyScoldPending()) KinWitness.seen(entity,player,KinWitness.Act.SCOLD); }
            case FLICK -> KinWitness.seen(entity,player,KinWitness.Act.FLICK);
            case TAKE_ACCESSORY -> { if (!takingAccessory()) KinWitness.seen(entity,player,KinWitness.Act.TAKE_ACCESSORY); }
            default -> {}
        }
        logResult(player,action,done);
        return done;
    }
    /**
     * Fixed reflex of the kind on lift: whatever its mood, temper, fear, pain or holder, it beams and shouts "like flying in the sky"
     * for about two seconds (shorter on an immediate re-lift), reading no mood and changing none. A full mouth keeps cheeks shut and muffles.
     */
    private void fly(Player player){
        long since=heldAt<0?-1:entity.level().getGameTime()-heldAt;
        var p=entity.life().personality();
        int ticks=OperationRules.skyTicks(since,p.selfControl(),p.intelligence());
        boolean muffled=entity.mouthObstructed();
        String face=OperationRules.flyFace(muffled);
        var clip=muffled?YukkuriAction.LOOK_AROUND:YukkuriAction.JOY_HOP;
        // The lift is the hand's act, whoever's hand it is: its shout cuts prior lines and ignores gaps/chorus.
        entity.ownerAction();
        // Taken up once more while it still knows the feeling, it does not cry the same again.
        boolean again=saidSky&&since>=0&&since<SKY_AGAIN;
        saidSky=!again;
        entity.reflexReaction(clip,face,"lifted_sky",again?"again":"plain",ticks);
        skyLeft=ticks;
        GameplayLog.event(entity,"interaction","flying; actor={} ticks={} since_held={} face={} clip={} muffled={}",
                operator,ticks,since,face,clip.id(),muffled);
    }
    /** The wonder leaves the face at once; whatever the body feels, or the hand has since done to it, shows. */
    private void endWonder(){
        if(skyLeft>0&&entity.reactingTo("lifted_sky"))entity.cancelReaction();
    }
    /**
     * What the body makes of the hand holding it: an owned pet (past newcomer settling) by its own numbers and its relation, any other
     * by how it takes a stranger or an acquaintance. A pet woken by a scold stays groggy first: nothing cuts across that beat.
     */
    private void takenUp(Player player){
        if (entity.life().groggy()) return;
        if (kneading > 0) kneadKindness(player);
        else if (entity.pet().ownedBy(player.getUUID()) && entity.pet().isPet()) {
            if (!entity.pet().care().newcomerBeats(player)) {
                var beat = OwnerHandReaction.decide(OwnerHandReaction.Moment.PICKED_UP,
                        ownerHandSubject(entity, player.getUUID(), liftWarmed));
                playOwnerHand(entity, beat, player);
            }
        } else {
            playNonOwnerLift(player);
        }
        // The first answer is heard out before the hold begins to wear on it.
        beatAt = entity.level().getGameTime() + BEAT_EVERY;
    }
    /** Whether it fits in one hand: such a one is kneaded in the palm where a bigger one is stroked. */
    private boolean fitsInHand(){return entity.growthScale()*entity.getScale()<SqueezeDeform.TWO_HAND_SCALE;}
    /** How one takes a hand it has not answered yet: by how much it dreads its owner, or a stranger. */
    private float welcome(Entity player){return (float)Math.clamp(.5-1.6*SocialDisposition.ownerDread(entity,player.getUUID()),-1,1);}
    /** The kneading of one taken up for it: the other hand comes, and when it is over the little one goes back to where it stood unless more was done with it. */
    private void tickKnead(Player player){
        if(--kneading==HandTouch.Kind.KNEAD.total())HandHold.touch(entity,player,HandTouch.Kind.KNEAD,welcome(player),ItemStack.EMPTY);
        if(kneading>0||!goesBack)return;
        var spot=kneadedFrom.distanceToSqr(player.position())<=SET_DOWN_REACH*SET_DOWN_REACH
                &&entity.level().noCollision(entity,entity.getDimensions(entity.getPose()).makeBoundingBox(kneadedFrom).deflate(.01))?kneadedFrom:pointedSpot(player);
        // Nowhere to put it: it stays in the hand until the player says where.
        if(spot!=null)lower(player,spot);
    }
    /** What it says to being kneaded: it giggles with a hand it likes and squeals in one it does not. */
    private void kneadKindness(Player player){
        stroked(player);soothed(player);
        var damp=entity.life().personality().talkDamped(player.getUUID(),true);
        if(damp.factor()>0)entity.mind().easeScaled(Math.abs(EmotionEvent.COMFORTED.delta()),damp.factor(),"warm",player.getUUID());
        var conscience=entity.pet().conscience();
        if(!conscience.judged(player,Penance.Verdict.FORGIVEN,false)&&!conscience.letGo(player))rubKindness(player,damp,true);
        conscience.treatedBy(player,Penance.Verdict.FORGIVEN,false);
        entity.social().ownerVerdict(player,"rub");
        OwnerAttention.attends(entity,player);
    }
    /**
     * A stroke that no penance took (E01): during an aftermath it lifts the recovery ladder one rung; otherwise its
     * face, bounded clip and optional pre-warning beat are split by the pet's own numbers and {@code "warm"} fatigue. Null: the ladder answered.
     */
    private AnswerBeat.RubBeat rubKindness(Player player, Sweetness.Damp damp, boolean carried) {
        var feeling = entity.mind().feeling();
        if (feeling.soothed(EmotionCourse.Kindness.RUB) != null) return null;
        boolean owned = entity.pet().ownedBy(player.getUUID());
        boolean canMelt = owned && !carried && !entity.isPassenger() && !entity.isInWaterOrBubble()
                && !entity.life().isSleeping()
                && entity.life().nutrition() >= 20
                && !entity.body().weak() && !entity.body().dying()
                && entity.life().weakness() < YukkuriLife.WEAKNESS_WARNING
                && entity.body().condition().painSeverity() == 0
                && !entity.body().condition().hasSicknessPressure()
                && entity.body().healthRatio() > .6f
                && entity.body().wounds().isEmpty();
        boolean beautyHat = entity.life().hasAccessory() && switch (entity.getVariant()) {
            case ALICE, PATCHOULI, MARISA, REMILIA -> true;
            default -> false;
        };
        boolean crouching = player.isSecondaryUseActive();
        boolean mouthFull = WheelAnswers.mouthOccupied(entity);
        var stats = WheelAnswers.stats(entity, player);
        boolean longAbsence = owned && entity.pet().neglect() >= 25;
        var beat = AnswerBeat.rub(stats, new AnswerBeat.RubContext(damp.fBefore(), crouching, canMelt, beautyHat, mouthFull,
                entity.mind().unease(), longAbsence));

        if (damp.fBefore() < AnswerBeat.TRUST_WARM_LO) meltAwarded = false;
        if (owned && beat.grantsJoy())
            feeling.begin(EmotionCourse.Kind.JOY, RUB_JOY, player.getUUID(), entity.blockPosition());
        if (owned && beat.warmLift()) {
            warmedUntil = entity.level().getGameTime() + WARM_LIFT_TICKS;
            warmedBy = player.getUUID();
        }
        if (owned && beat.melted() && !meltAwarded) {
            entity.life().personality().experienced(YukkuriPersonality.Trait.ATTACHMENT, 1, "owner_rub_melt");
            meltAwarded = true;
        }
        rubFollow = null;
        if (carried) {
            String line = !fitsInHand() || mouthFull ? beat.line() : beat.welcome() >= .35f ? "kneaded_glad" : beat.welcome() <= -.3f ? "kneaded_squeal" : beat.line();
            // The gladness just begun shows itself, and would keep the answer to the hand back: that comes first, but for pain, fright and loss.
            boolean shown = !entity.strongMoment();
            if (shown) entity.forceReaction(beat.face(), line, FaceRules.Tier.MEDIUM, player);
            else shown = entity.showReaction(beat.face(), line, FaceRules.Tier.MEDIUM, player);
            if (shown) entity.beat("pet_rub_" + beat.branch(), line);
        } else if (beat.hasWarning()) {
            // It holds until the answer takes over: a gap between the two would show the plain smile of a stroke.
            if (entity.showReaction(beat.warnClip(), beat.warnFace(), "", beat.warnTicks() + WARN_HOLDS, FaceRules.Tier.MEDIUM, player)) {
                rubFollow = beat;
                entity.beat("pet_rub_warn_" + beat.branch(), "");
            }
        } else {
            if (entity.showReaction(beat.clip(), beat.face(), beat.line(), beat.clipTicks(), FaceRules.Tier.MEDIUM, player))
                entity.beat("pet_rub_" + beat.branch(), beat.line());
        }
        GameplayLog.event(entity, "interaction",
                "rub beat branch={} face={} clip={} warn={} f={} factor={} dread={} att={} bold={} crouch={} can_melt={} melted={} beauty_hat={} mouth_full={} player={}",
                beat.branch(), beat.face(), beat.clip().id(),
                beat.hasWarning() ? beat.warnClip().id() + ":" + beat.warnFace() : "none",
                round2(damp.fBefore()), round2(damp.factor()), round2(stats.dread()),
                stats.attachment(), stats.boldness(), crouching, canMelt, beat.melted(), beautyHat, mouthFull, player.getUUID());
        return beat;
    }
    /** Plain praise that lands (not already soothed, E02): range-shifted pet_praised beat, clip and repeat deepening. */
    private void praiseKindness(Player player, float fBefore){
        if(entity.mind().feeling().soothed(EmotionCourse.Kindness.PRAISE)!=null)return;
        var beat=WheelAnswers.praised(player,entity,fBefore);
        if(WheelAnswers.show(entity,beat,player))entity.beat("pet_praised_"+beat.variant(),WheelAnswers.lineFor(beat));
    }
    private static float round2(double value){return Math.round(value*100)/100f;}
    private void stroked(Player player){
        entity.life().personality().petted(player.getUUID());
        entity.pet().care().affection(player);
        entity.dailyLife().comfort(25);
    }
    private void message(Player player,String result){
        player.displayClientMessage(Component.translatable("operation.mcyukkuri.result."+result),true);
    }
    void finishHanging(Player player,InteractionHand hand){
        cooldown=20;
        player.swing(hand);
        entity.pet().contact(player.getUUID(),true);
        GameplayLog.event(entity,"interaction","accessory hung; player={}",player.getUUID());
    }
    private DamageSource attack(LivingEntity actor) {
        return actor instanceof Player player ? entity.damageSources().playerAttack(player)
                : entity.damageSources().mobAttack(actor);
    }
    private boolean strike(LivingEntity actor,float amount,WoundShape shape){
        return strike(actor,amount,shape,false);
    }
    private boolean strike(LivingEntity actor,float amount,WoundShape shape,boolean flick){
        return strikeAt(actor,amount,shape,flick,null);
    }
    private boolean strikeAt(LivingEntity actor,float amount,WoundShape shape,BodyWound.Site site){
        return strikeAt(actor,amount,shape,false,site);
    }
    private boolean strikeAt(LivingEntity actor,float amount,WoundShape shape,boolean flick,BodyWound.Site site){
        ownDamage=true;settlingShape=shape;settlingFlick=flick;settlingSite=site;
        try{return entity.hurt(attack(actor),amount);}finally{ownDamage=false;settlingShape=WoundShape.NONE;settlingFlick=false;settlingSite=null;}
    }
    private boolean punctureAndBind(LivingEntity actor,Pose next,int duration,Tool tool,BlockPos support){
        if(next==Pose.HOOK&&support==null&&table==null)return false;
        float before = entity.getHealth();
        var source = attack(actor);
        BodyWound wound;
        ownDamage=true;settlingShape=WoundShape.PUNCTURE;
        try {
            wound=entity.hurtForAttachment(source,1);
        } finally {
            ownDamage=false;settlingShape=WoundShape.NONE;
        }
        boolean bound = wound != null && !entity.body().dying() && begin(actor,next,duration,tool,support,wound);
        if (entity.getHealth() < before)
            entity.status().reactions().threat().struck(source, before - entity.getHealth(), BodyHit.Kind.ATTACHMENT,
                    bound ? CareAction.forTool(tool).key() : "hurt");
        return bound;
    }
    private boolean begin(LivingEntity actor,Pose next,int duration,Tool binding){
        return begin(actor,next,duration,binding,null,null);
    }
    private boolean begin(LivingEntity actor,Pose next,int duration,Tool binding,BlockPos support,BodyWound wound){
        if(rubbing()&&next!=Pose.NONE){end("interrupted");entity.cancelReaction();}
        if(!entity.isAlive()||pose!=Pose.NONE)return false;
        if((next==Pose.WRAPPED||next==Pose.HOOK)&&support==null&&table==null)return false;
        boolean rough = next == Pose.WRAPPED || next == Pose.VIBRATE || next == Pose.BOX || next == Pose.HOOK;
        stopForContact(actor, rough, "contact");
        if (next != Pose.ROLL) entity.component(YukkuriComponents.BODY_ROLL).stop("operation");
        if ((next == Pose.LIFT || next == Pose.GRIP) && !inHand()) takeHold();
        pose=next;operator=actor.getUUID();remaining=duration;elapsed=skyLeft=kneading=0;squeezeTicks=lowering=0;tearStrain=0f;vomitBuildup=0f;gushFaceTicks=0;squeezed=next==Pose.GRIP;setDown=null;turn=abrasion=0;anchor=last=entity.position();anchorYaw=entity.bodyYaw();
        rollAction=null;rollStarted=false;
        ceiling=support;
        attachedWound=wound==null?null:wound.id();
        if(binding!=null&&!(actor instanceof Player player&&player.getAbilities().instabuild))inserted=actor.getMainHandItem().split(1);
        GameplayLog.event(entity,"interaction","operation started; actor={} pose={} duration={} reserved_item={} count={}",
                operator,pose,pinned()||duration==OperationRules.UNTIL_LET_GO?"untimed":duration,inserted.getItem(),inserted.getCount());
        if(wound!=null)GameplayLog.event(entity,"interaction","binding wound; pose={} wound={} triangle={} u={} v={}",
                pose,attachedWound,wound.triangle(),wound.u(),wound.v());
        entity.syncOperation(pose().name(),0);
        entity.syncOperationOperator(actor.getId());
        entity.syncOperationAnchor(table!=null?table:ceiling);
        if(table!=null)entity.syncTableTool(pose.name());
        entity.syncOperationWound(attachedWound);
        if(duration==OperationRules.UNTIL_LET_GO)
            HandHold.tell(entity,operator,next==Pose.SUPINE?HandHold.Lasting.PRESSED:HandHold.Lasting.HELD);
        return true;
    }
    /** Stops ongoing leisure/social/navigation and holds the shared contact pause for a wet-cloth wipe without disturbing passengers. */
    public void stopForWash() {
        if (rubbing()) { end("washed"); entity.cancelReaction(); }
        if (OperationRules.interruptsLifeOnContact(entity.life().drugSleep() > 0)) entity.life().interrupt();
        if (entity.dailyLife().active()) entity.dailyLife().stop();
        entity.social().stop();
        entity.house().stop();
        entity.family().stop();
        entity.getNavigation().stop();
        entity.setPersistenceRequired();
        cooldown = 20;
    }

    private void stopForContact(LivingEntity actor, boolean rough, String reason) {
        // Drug sleep stays limp and uninterrupted through physical handling; a normal sleeper wakes according to the contact.
        if (OperationRules.interruptsLifeOnContact(entity.life().drugSleep() > 0)) {
            if (entity.life().isSleeping()) {
                if (rough) entity.life().wakeForDanger(reason);
                else entity.life().wakeForContact(actor, reason);
            } else entity.life().interrupt();
        }
        entity.social().stop();entity.house().stop();entity.family().stop();
        entity.getNavigation().stop();entity.setPersistenceRequired();
    }
    BlockPos ceiling(){
        for(int dy=2;dy<=4;dy++){
            var pos=entity.blockPosition().above(dy);
            if(!entity.level().getBlockState(pos).getCollisionShape(entity.level(),pos).isEmpty())return pos;
        }
        return null;
    }
    public Entity loadedOperator() {
        var level = (ServerLevel) entity.level();
        var player = level.getPlayerByUUID(operator);
        return player == null ? level.getEntity(operator) : player;
    }
    private boolean anchorSupported() {
        var bounds = entity.getBoundingBox().move(anchor.subtract(entity.position()));
        var feet = new AABB(bounds.minX, anchor.y - .08, bounds.minZ, bounds.maxX, anchor.y, bounds.maxZ);
        return entity.level().getBlockCollisions(entity, feet).iterator().hasNext();
    }
    /** The daze of a flick follows the hit face instead of competing with it; a body that flees or is going under has none. */
    private void daze(){
        dazeWait--;
        if(!entity.isAlive()||entity.body().dying()||entity.isPanicking()
                ||entity.status().reactions().threat().stage()==ThreatReaction.Stage.RETREAT
                ||entity.getNavigation() instanceof YukkuriGroundNavigation ground&&ground.retreating()&&!ground.isDone()){dazeWait=0;return;}
        if(entity.hasReaction()||entity.faceHeld())return;
        dazeWait=0;
        Performances.play(entity,"vacant.flick_stunned",Facts.of(""));
    }
    public void tick(){
        if(!(entity.level() instanceof ServerLevel level))return;
        if(cooldown>0)cooldown--;
        if(dazeWait>0)daze();
        if(takeOperator==null&&hatTicks>0){hatTicks--;entity.syncHatMotion(hatTicks==0?"":hatMotion,(HAT_TICKS-hatTicks)/20f);}
        // The take-off has its own hand: it runs over any hold (a strap with no tool, another player's pin or grip).
        if(takeOperator!=null)tickTakeOff(level);
        if(table!=null){
            var surface=RestraintTableBlock.surface(table);
            var state=level.getBlockState(table);
            if(!state.is(ModBlocks.RESTRAINT.get())
                    ||entity.position().distanceToSqr(surface)>.25||entity.isPassenger()){unstrap("support_lost");return;}
            if(OperationRules.autoUnstraps(pinned())&&(entity.life().hasUrgentNeed()||entity.body().dying())){unstrap("body_need");return;}
            if(OperationRules.autoUnstraps(pinned())&&(entity.isInWaterOrBubble()||entity.isOnFire())){unstrap("danger");return;}
            if(OperationRules.autoUnstraps(pinned())&&staffTable&&(!(level.getEntity(tableOperator) instanceof HumanNpc staff)
                    ||InteractionDispatch.reachRefusal(staff,entity,InteractionDispatch.TOOL_REACH)!=null)){
                unstrap("staff_unreachable");return;
            }
            if(!state.getValue(RestraintTableBlock.OCCUPIED))RestraintTableBlock.setOccupied(level,table,true);
            entity.getNavigation().stop();moveTo(surface);
        }
        if(pose==Pose.NONE){if(!inserted.isEmpty())returnInserted();return;}
        if(pinned()){
            if(entity.isPassenger()||table==null&&!anchorSupported()){end("support_lost");return;}
            // Truly carried away (piston, teleport, vehicle push): the pin tears free instead of snapping the body back.
            if(table==null&&entity.position().distanceToSqr(anchor)>9){end("displaced");return;}
            elapsed++;
            if(table==null)moveTo(anchor);
            return;
        }
        if(!(loadedOperator() instanceof LivingEntity actor)
                ||(inHand()?InteractionDispatch.rangeRefusal(actor,entity,InteractionDispatch.TOOL_REACH)
                        :pose==Pose.ROLL?InteractionDispatch.rangeRefusal(actor,entity,InteractionDispatch.TOOL_REACH*2)
                        :InteractionDispatch.reachRefusal(actor,entity,InteractionDispatch.TOOL_REACH))!=null){end("operator_unreachable");return;}
        // A hand that holds a body carries it through water and fire too: where it goes is the player's doing.
        if(!inHand()&&(entity.isInWaterOrBubble()||entity.isOnFire())){end("danger");return;}
        if(remaining!=OperationRules.UNTIL_LET_GO&&--remaining<=0){
            boolean peeks=pose==Pose.RUB&&peeksAfter;
            end("timeout");
            if(peeks&&entity.showReaction("shy_peek","rub_peek",FaceRules.Tier.MEDIUM,actor)){
                // The hand is gone: it turns to who that was and risks a look up.
                entity.pet().conscience().attend(actor,FaceRules.Tier.SHORT.hi);
                entity.beat("pet_rub_peek","rub_peek");
            }
            return;
        }
        if(attachedWound!=null&&!entity.body().hasWound(attachedWound)){end("wound_closed");return;}
        if ((switch (pose) {
            case WRAPPED, HOOK, BOX, VIBRATE, ASSIST, GRIP, ROLL -> true;
            default -> false;
        }) && (Custody.harmRefusal(actor, entity, entity.blockPosition()) != null || entity.isPassenger())) {
            end("contact_lost");
            return;
        }
        elapsed++;
        if (pose == Pose.BOX && elapsed % BOX_BEAT == 0) {
            boolean calm = calmInBox();
            if (!calm) entity.mind().felt(EmotionEvent.FRIGHTENED);
            if (calm) Performances.play(entity, "body.box_calm", Facts.of("").band(
                    FaceRules.Tier.ofTicks(Math.min(remaining, BOX_BEAT)) == FaceRules.Tier.MEDIUM ? "medium" : "short").to(actor));
            else Performances.play(entity, elapsed / BOX_BEAT % 2 == 0 ? "fear.boxed_shock" : "fear.boxed_cry", Facts.of("boxed_fear").to(actor).reason("boxed").phase("held"));
        }
        if(pose==Pose.ASSIST){
            if(actor.distanceToSqr(entity)>2.25||entity.position().distanceToSqr(anchor)>.04
                    ||!entity.family().readyForAssistance()){end();return;}
            entity.getNavigation().stop();Motor.velocity(entity, entity.getDeltaMovement().multiply(0,1,0), "operation_hold");
            // Show the rear to the caregiver; birth later uses a separate front outlet.
            Motor.face(entity, actor.getYRot());
            if(elapsed==40){
                var brood=FamilyData.get((ServerLevel)entity.level()).assist(entity);
                if(brood!=null){inserted=ItemStack.EMPTY;Performances.play(entity, "joy.await_caress", Facts.of("expecting"));}
                cooldown=40;end();return;
            }
        }
        if(pose==Pose.RUB){
            // The stroke holds within the same hand reach it started at (the operator check above), like every other hand action.
            if(entity.life().hasUrgentNeed()||entity.isPanicking()){end();return;}
            // The answer comes once the face before it has been read, which may take a tick or two longer than the warning itself.
            if(rubFollow!=null&&elapsed>=rubFollow.warnTicks()
                    &&entity.showReaction(rubFollow.clip(),rubFollow.face(),rubFollow.line(),rubFollow.clipTicks(),FaceRules.Tier.MEDIUM,actor)){
                entity.beat("pet_rub_"+rubFollow.branch(),rubFollow.line());
                rubFollow=null;
            }
            if(moreAfter&&elapsed>=HandTouch.Kind.STROKE.reach+HandTouch.Kind.STROKE.stay){
                moreAfter=false;
                if(entity.speakCueTo("rub_more",null,3,actor))entity.beat("pet_rub_more","rub_more");
            }
            if(elapsed==30)stroked((Player)actor);
        }
        if(pose==Pose.WRAPPED||pose==Pose.HOOK){
            if(table==null){
                if(entity.level().getBlockState(ceiling).getCollisionShape(entity.level(),ceiling).isEmpty()){end();return;}
                moveTo(Vec3.atBottomCenterOf(ceiling).add(0,-.9-entity.getBbHeight(),0));
            }
        }else if(setDown!=null){
            lowering++;
            moveTo(entity.position().lerp(setDown,OperationRules.glide(lowering,HAND_TICKS)),CARRY_SPEED);
            if(pose!=Pose.NONE&&(lowering>=LOWER_TICKS||entity.position().distanceToSqr(setDown)<.0025))end("released");
            return;
        }else if(pose==Pose.LIFT||pose==Pose.GRIP){
            var forward=actor.getLookAngle().multiply(1,0,1);
            forward=forward.lengthSqr()<1e-6?Vec3.directionFromRotation(0,actor.getYRot()):forward.normalize();
            var right=new Vec3(-forward.z,0,forward.x);
            boolean leftMain=actor instanceof Player p&&p.getMainArm()==net.minecraft.world.entity.HumanoidArm.LEFT;
            float kg=entity.keptGrip(),kc=entity.keptClamp();
            float kx=Math.max(SqueezeDeform.axisScaleX(kg,kc),SqueezeDeform.axisScaleZ(kg,kc));
            float ky=SqueezeDeform.axisScaleY(kg,kc);
            float restHalfW=entity.getBbWidth()*0.5f/Math.max(0.25f,kx);
            float restHalfH=entity.getBbHeight()*0.5f/Math.max(0.25f,ky);
            var off=HandArmMath.heldBodyOffset(restHalfW,restHalfH,
                    actor.getXRot()*(float)(Math.PI/180.0),entity.growthScale()*entity.getScale(),leftMain,actor.isCrouching());
            var hand=actor.getEyePosition().add(right.scale(off.x())).add(0,off.y()-restHalfH,0).add(forward.scale(off.z()));
            moveTo(entity.position().lerp(hand,OperationRules.glide(elapsed,HAND_TICKS)),CARRY_SPEED);
            // In the hand its face is to the one who holds it, wherever that one turns.
            Motor.face(entity,actor.getYRot()+180);
            if(pose==Pose.NONE)return;
            if(elapsed==1&&pose==Pose.LIFT){
                // A soft hold asks nothing of the bladder: taken into the palm to be kneaded, or lifted by an owner it takes the hand of gladly.
                if(kneading>0||entity.pet().ownedBy(actor.getUUID())&&welcome(actor)>0)entity.mind().startle();
                else entity.mind().senseStimulus(0.72f, 0.90f, false, "sudden_lift", "handling", 120L);
            }
            if(kneading>0&&pose==Pose.LIFT){
                tickKnead((Player)actor);
                if(setDown!=null)return;
            }
            if(skyLeft>0&&--skyLeft==0){
                if(entity.reactingTo("lifted_sky"))entity.cancelReaction();
                // A hand that is squeezing by now has its own answer; otherwise the lift gets the one it is owed.
                if(pose==Pose.LIFT){
                    // What it says now answers the hand: the "flying" line, heard long enough by now, does not swallow it.
                    entity.ownerAction();
                    takenUp((Player)actor);
                    entity.pet().contact(operator,true);
                }
            }
            if (limpInHand) {
                // Burst victim stays limp in hand with its killing shape until put down.
                entity.body().setSqueezeStruggle(0f, 0);
                entity.body().setSqueezeCheekFill(0f);
            } else {
            if (skyLeft == 0 && !entity.life().groggy() && !entity.life().isSleeping()) weighHold(actor);
            // Additive struggle motion driven by fear, pain, temperament, strength and energy (fades out before death).
            {
                var p = entity.life().personality();
                boolean own = entity.pet().ownedBy(actor.getUUID()) && entity.pet().isPet();
                float fear = fearOf(actor);
                float healthRatio = entity.getMaxHealth() <= 0f ? 0f : entity.getHealth() / entity.getMaxHealth();
                float energyRatio = entity.life().energy() / 100f;
                float pain = Math.clamp((1f - healthRatio) + (pose == Pose.GRIP ? SqueezeMarks.pressForce(squeezeTicks) * 0.55f : 0f), 0f, 1f);
                var sm = SqueezeStruggle.compute(new SqueezeStruggle.Inputs(
                        true, pose == Pose.GRIP, entity.isAlive(), entity.body().dying(),
                        entity.life().isSleeping(), entity.coldStiff(),
                        fear, pain, p.boldness(), p.selfControl(), healthRatio, energyRatio));
                entity.body().setSqueezeStruggle(sm.intensity(), SqueezeStruggle.styleFlags(sm));
                if (pose == Pose.GRIP && entity.isAlive() && !entity.body().dying()) {
                    boolean glazing = SqueezeMarks.isSqueezeGlazing(healthRatio, entity.body().wounds());
                    if (squeezeTicks % 16 == 0) {
                        if (glazing) entity.showReaction("glazed_teary", "", FaceRules.Tier.SHORT, actor);
                        else if (sm.active()) entity.showReaction(HeldPain.struggling(sm.gritTeeth(), p.selfControl(), squeezeTicks), "", FaceRules.Tier.SHORT, actor);
                    }
                    if (squeezeTicks >= 12 && squeezeTicks % 48 == 0 && !entity.hasDelayedLine()
                            && entity.level().getGameTime() >= entity.nextSpeech(0)) {
                        String gasp = healthRatio <= 0.35f ? "held_spent"
                                : entity.body().wounds().stream().anyMatch(w -> w.kind() == WoundKind.TEAR) ? "wounded"
                                : own ? "plea_spare" : "gripped_stranger_hold";
                        entity.speakCue(gasp);
                    }
                }
            }
            if (pose == Pose.GRIP) {
                squeezeTicks++;
                float force = SqueezeMarks.pressForce(squeezeTicks);
                if (force >= 1f && squeezeTicks % 4 == 0 && entity.isAlive() && !entity.body().dying())
                    entity.mind().senseSqueeze(force, squeezeTicks, fearOf(actor), entity.level().getGameTime() - elapsed);
                if (gripSites.isEmpty()) resolveGripSites(actor);
                if (gripSites.isEmpty()) {
                    if (squeezeTicks % 40 == 0) strike(actor, 1, WoundShape.BLUNT);
                } else {
                    double ws = entity.growthScale() * entity.getScale();
                    boolean deibu = (entity.subspeciesFlags() & SubspeciesLife.DEIBU_FLAG) != 0;
                    float softness = SqueezeMarks.softness(ws, deibu);
                    var mode = SqueezeDeform.modeFor(ws);
                    for (int i = 0; i < gripSites.size(); i++) {
                        if (gripPending[i]) continue;
                        var step = entity.body().pressSqueezeSite(gripSites.get(i), force, softness);
                        if (step.triggeredBruise()) gripPending[i] = true;
                    }
                    entity.body().addKeptSqueeze(mode, SqueezeMarks.keptGainPerTick(force, softness));
                    if (squeezeTicks == 1 || squeezeTicks % 8 == 0) entity.body().syncSqueezeMarksNow();
                    float keptNow = entity.body().keptDeformTotal();
                    if (keptNow > 0.05f && keptNow < 0.45f && squeezeTicks % 30 == 0
                            && entity.isAlive() && !entity.hasDelayedLine() && entity.level().getGameTime() >= entity.nextSpeech(0)) {
                        entity.speakCue("wounded");
                    }
                    for (int i = 0; i < gripSites.size(); i++) {
                        if (!gripPending[i]) continue;
                        if (entity.getHealth() <= 0.55f) {
                            entity.body().startSqueezeDeath(attack(actor), mode, force);
                            break;
                        }
                        if (!entity.repeatHitIgnored(attack(actor), 0.5f)) {
                            boolean hit = strikeAt(actor, 0.5f, WoundShape.BLUNT, gripSites.get(i));
                            if (hit) {
                                gripPending[i] = false;
                                entity.body().addKeptSqueeze(mode, SqueezeMarks.keptGainPerTick(force, softness));
                                entity.body().syncSqueezeMarksNow();
                                GameplayLog.event(entity, "interaction", "squeeze bruise; actor={} site={} tri={} force={} softness={} kept={}",
                                        operator, i, gripSites.get(i).triangle(), round2(force), round2(softness), round2(entity.body().keptDeformTotal()));
                            }
                            break;
                        }
                    }
                    // After bruises form (and before death), sustained pressure progressively splits high-stretch skin into TEAR cracks.
                    boolean bruised = entity.body().wounds().stream().anyMatch(w -> w.kind() == WoundKind.DENT && w.shape() == WoundShape.BLUNT);
                    if (!limpInHand && bruised && entity.isAlive() && !entity.profile().houseBody()) {
                        tearStrain += SqueezeMarks.tearStrainPerTick(force, softness);
                        if (tearStrain >= 1f) {
                            tearStrain -= 1f;
                            var mesh = WoundSurface.get(entity.subspecies().assetId());
                            var frame = SqueezeMarks.frameFor(mesh);
                            var liveState = new SqueezeDeform.State(mode, force, entity.body().keptGrip(), entity.body().keptClamp());
                            var target = SqueezeMarks.nextTearTarget(mesh, liveState, frame, entity.body().wounds());
                            if (target != null) {
                                var opened = entity.body().openOrDeepenSqueezeTear(target.site(), target.crackAngle(), 0.25f, attack(actor));
                                if (opened != null) {
                                    GameplayLog.event(entity, "interaction", "squeeze tear; actor={} sev={} tri={} angleDeg={} force={} softness={} health={}",
                                            operator, opened.severity(), opened.triangle(), Math.round(Math.toDegrees(opened.crackAngle())),
                                            round2(force), round2(softness), round2(entity.getHealth()));
                                }
                            }
                        }
                        if (!limpInHand && squeezeTicks % 32 == 0 && entity.isAlive()) {
                            entity.body().emitSqueezeLeak(force, attack(actor));
                        }
                    }
                    // Hard pressure pushes filling up into the cheeks, holds back briefly, then gushes out the mouth (repeats while pressed).
                    if (!limpInHand && entity.isAlive() && !entity.profile().houseBody() && squeezeTicks >= 10) {
                        if (gushFaceTicks > 0) gushFaceTicks--;
                        float healthRatio = entity.getMaxHealth() <= 0f ? 0f : entity.getHealth() / entity.getMaxHealth();
                        float vomitTrait = io.github.longshou.mcyukkuri.entity.SpeciesTraits.of(entity.getVariant()).vomit();
                        // Nothing gathers behind a mouth that is still emptying.
                        if (gushFaceTicks == 0) vomitBuildup += SqueezeMarks.vomitBuildupPerTick(force, healthRatio, vomitTrait, softness);
                        float cheekFill = gushFaceTicks > 0 ? 0f : SqueezeMarks.cheekFillFor(vomitBuildup);
                        entity.body().setSqueezeCheekFill(cheekFill);
                        if (vomitBuildup >= 1f) {
                            vomitBuildup -= 1f;
                            float lossUnits = SqueezeMarks.vomitLossUnits(entity.getMaxHealth(), healthRatio, force, vomitTrait);
                            float lost = entity.body().vomit(lossUnits, attack(actor), "squeeze_vomit");
                            if (lost > 0f && !entity.body().dying()) {
                                gushFaceTicks = Gush.OPEN_TICKS + Gush.SLACK_TICKS;
                                entity.body().setSqueezeCheekFill(0f);
                                GameplayLog.event(entity, "interaction", "squeeze vomit; actor={} lost={} health={} trait={} force={}",
                                        operator, round2(lost), round2(entity.getHealth()), round2(vomitTrait), round2(force));
                            }
                        }
                    }
                    if (!limpInHand && entity.isAlive() && !entity.body().dying()
                            && SqueezeMarks.isSqueezeLethal(entity.getHealth(), entity.getMaxHealth(), entity.body().wounds(), force)) {
                        entity.body().startSqueezeDeath(attack(actor), mode, force);
                    }
                }
            }
            }
        }else if(pose==Pose.SUPINE||pose==Pose.BOX||pose==Pose.VIBRATE||pose==Pose.HAT_REMOVE||pose==Pose.HAT_RETURN){
            if(table==null)moveTo(anchor);
            if(pose==Pose.SUPINE)Motor.placementFacing(entity,anchorYaw);
            if(pose==Pose.VIBRATE&&elapsed%20==0){entity.family().stimulate();entity.life().spendNutrition(.5f);
                if(elapsed%40==20)entity.mind().senseStimulus(0.50f,0.40f,false,"vibrate","vibrate",80L);}
            if (pose == Pose.VIBRATE && elapsed == ROTOR_PLEA)
                Performances.play(entity, "sad.rotor_plea", Facts.of("").band(entity.life().personality().temperament().is(Gate.SHARP) ? "sharp" : "calm")
                        .stage(entity.family().adult() ? "adult" : "young"));
        }else if(pose==Pose.ROLL){
            if(rollStarted&&rollAction==null){end("motor_ended");return;}
        }else if(pose==Pose.RUMP){
            Motor.face(entity, actor.getYRot());
        }
        var deltaVec = entity.position().subtract(last);
        double moved = deltaVec.horizontalDistance();
        // Neither still restraint nor suspension causes ground abrasion. Large loads/teleports are excluded.
        if (pose == Pose.ROLL && moved < .5) {
            var bodyRoll = entity.component(YukkuriComponents.BODY_ROLL);
            if (entity.onGround()) {
                double rad = Math.toRadians(rollHeading);
                double signedHoriz = (deltaVec.x * -Math.sin(rad) + deltaVec.z * Math.cos(rad)) * rollSign;
                double arc = BodyRollMath.slopeArcDistance(signedHoriz, deltaVec.y);
                float diam = BodyRollMath.effectiveDiameter(entity.getBbWidth(), entity.getBbHeight());
                float delta = BodyRollMath.signedGroundRollDelta(arc, diam) * rollSign;
                bodyRoll.driveOperationRoll(rollHeading, delta, true);
                var floor = Facilities.floorPosition(entity);
                if (Custody.harmRefusal(actor, entity, floor) != null || InteractionDispatch.contactRefusal(entity) != null) {
                    abrasion = 0;
                } else {
                    abrasion += Math.abs(arc) * Facilities.roughness(entity.level().getBlockState(floor));
                    if (abrasion >= 1.5f) { abrasion -= 1.5f; strike(actor, 1, WoundShape.ABRASION); }
                }
            } else {
                bodyRoll.driveOperationRoll(rollHeading, 0f, false);
            }
            turn = bodyRoll.angle();
        } else if (pose == Pose.SLIDE && entity.onGround() && moved < .5) {
            float delta = BodyRollMath.groundRollDelta(moved, entity.getBbWidth());
            turn += delta;
            var floor = Facilities.floorPosition(entity);
            if (Custody.harmRefusal(actor, entity, floor) != null || InteractionDispatch.contactRefusal(entity) != null) {
                abrasion = 0;
            } else {
                abrasion += moved * Facilities.roughness(entity.level().getBlockState(floor));
                if (abrasion >= 1.5f) { abrasion -= 1.5f; strike(actor, 1, WoundShape.ABRASION); }
            }
        }
        last=entity.position();entity.syncOperation(pose().name(),turn);
    }

    /** A bold one that does not fear this operator and is not already uneasy dozes in the box instead of panicking. */
    public boolean calmInBox() {
        var personality = entity.life().personality();
        return pose == Pose.BOX && personality.temperament().is(Gate.BOLDISH) && personality.fear(operator) <= 30 && entity.mind().unease() < 60;
    }
    private void moveTo(Vec3 desired){moveTo(desired,PLACE_SPEED);}
    private void moveTo(Vec3 desired,double speed){
        var delta=desired.subtract(entity.position());
        if(delta.lengthSqr()>9){end();return;}
        if(delta.lengthSqr()>speed*speed)delta=delta.normalize().scale(speed);
        Motor.velocity(entity, Vec3.ZERO, "operation_place");
        if(delta.lengthSqr()>1e-10)Motor.move(entity,delta,"operation_place");
    }
    /** A failed world insertion leaves the binding in this entity's durable pending-return slot. */
    private boolean returnInserted(){
        if(inserted.isEmpty())return true;
        var item=ModRandom.created(new ItemEntity(entity.level(),entity.getX(),entity.getY(),entity.getZ(),inserted.copy()), entity.getRandom());item.setDefaultPickUpDelay();
        if(!entity.level().addFreshEntity(item)){
            GameplayLog.limited(entity,"interaction","return_pending",200,"binding return deferred; item={} count={}",inserted.getItem(),inserted.getCount());
            return false;
        }
        GameplayLog.event(entity,"interaction","binding returned to world; drop={} item={} count={}",item.getUUID(),inserted.getItem(),inserted.getCount());
        inserted=ItemStack.EMPTY;return true;
    }
    public boolean end(){return !pinned()&&(table!=null?unstrap("interrupted"):end("interrupted"));}

    public void interrupt() { if(!OperationRules.keptThroughInterrupt(restrained()))end("interrupted"); }

    public void died() {
        if(pinned())end("death");
        end();
    }

    private boolean detachPin(Player extractor){
        var wound=entity.body().wounds().stream().filter(w->pinsWound(w.id())).findFirst().orElseThrow();
        var at=WoundPlacement.outlet(entity,wound);
        var outward=WoundPlacement.outward(entity,wound);
        var level=(ServerLevel)entity.level();
        if(!inserted.isEmpty()){
            if(extractor!=null){
                var toGive=inserted.copy();
                if(extractor.getInventory().add(toGive)&&toGive.isEmpty()){
                    GameplayLog.event(entity,"interaction","binding returned to player; actor={} item={} count={} contact={}",
                            extractor.getUUID(),inserted.getItem(),inserted.getCount(),at);
                    inserted=ItemStack.EMPTY;
                }else{
                    int given=inserted.getCount()-toGive.getCount();
                    if(given>0){
                        GameplayLog.event(entity,"interaction","binding returned to player; actor={} item={} count={} contact={}",
                                extractor.getUUID(),inserted.getItem(),given,at);
                        inserted=toGive;
                    }
                    if(!dropPinAt(level,at,outward))return false;
                }
            }else if(!dropPinAt(level,at,outward)){
                return false;
            }
        }
        level.playSound(null,at.x,at.y,at.z,SoundEvents.FISHING_BOBBER_RETRIEVE,SoundSource.NEUTRAL,1,1);
        level.sendParticles(ParticleTypes.CRIT,at.x,at.y,at.z,4,.025,.025,.025,.02);
        return true;
    }

    private boolean dropPinAt(ServerLevel level, Vec3 at, Vec3 outward){
        // Clear the skin before the released item falls under gravity.
        var velocity=outward.scale(.12).add(0,.12,0);
        var drop=ItemContact.release(entity,inserted,at,velocity);
        if(drop==null){
            if(entity.isAlive()){
                GameplayLog.limited(entity,"interaction","pin_drop_refused",200,"pin release refused; wound={} reason=drop_refused",attachedWound);
                return false;
            }
            YukkuriWorldData.get(level).deferDrop(level,at,inserted);
            GameplayLog.event(entity,"interaction","pin return deferred at death; wound={} item={}",attachedWound,inserted.getItem());
        }else{
            GameplayLog.event(entity,"interaction","binding returned to world; drop={} item={} count={} contact={}",
                    drop.getUUID(),inserted.getItem(),inserted.getCount(),at);
        }
        inserted=ItemStack.EMPTY;
        return true;
    }

    /** Builds the shared F16 owner-hand stats snapshot for a pet (still owned by {@code owner}). */
    public static OwnerHandReaction.Subject ownerHandSubject(YukkuriEntity pet, UUID owner, boolean warmed) {
        var p = pet.life().personality();
        int fear = p.fear(owner);
        int closeness = p.trust(owner);
        double dread = SocialDisposition.ownerDread(pet, owner);
        var relation = SpeechAddress.relation(true, fear, closeness, dread, false);
        long seed = pet.getUUID().getMostSignificantBits() ^ pet.getUUID().getLeastSignificantBits();
        return new OwnerHandReaction.Subject(relation, dread, p.attachment(), pet.pet().obedience(),
                p.boldness(), p.friendliness(), p.selfControl(), closeness, warmed, pet.family().adult(), seed);
    }

    /** Plays and logs one owner-hand beat (clip, face, variant-matched voiced line). */
    public static OwnerHandReaction.Beat playOwnerHand(YukkuriEntity pet, OwnerHandReaction.Beat beat, Player listener) {
        pet.showReaction(beat.clip(), beat.face(), "", beat.clipTicks(), FaceRules.Tier.MEDIUM, listener);
        pet.speakCueTo(beat.event(), beat.variant(), listener);
        GameplayLog.event(pet, "interaction", "owner_hand moment={} variant={} face={} clip={} bolt={} chase={} player={}",
                beat.moment().id(), beat.variant(), beat.face(), beat.clip().id(), beat.boltAway(), beat.chaseOwner(),
                listener == null ? "none" : listener.getUUID());
        return beat;
    }

    /** How often the held one weighs the hold, and how long one beat of what it does about it lasts with a breath after. */
    private static final int WEIGH_EVERY = 20, BEAT_EVERY = 56;

    /** A body taken up into a hand: what the last hold left in it has had this long to ease. */
    private void takeHold() {
        long now = entity.level().getGameTime();
        double strength = .4 + .6 * entity.life().energy() / 100 * entity.body().healthRatio();
        if (heldAt < 0) course.seed(0, strength);
        else {
            course.rest(now - heldAt);
            course.seed(course.worry(), Math.min(strength, course.strength()));
        }
        doing = HeldCourse.Own.ASK;
        said.clear();
        weighedAt = now;
        beatAt = now + BEAT_EVERY;
    }

    /** True while this held body is actually making a cry or call sound at this moment. */
    public boolean cryingOut() {
        if (!inHand()) return false;
        return entity.level().getGameTime() < entity.speechEnd() && heldCryEvent(entity.spokenEvent())
                || pose == Pose.GRIP && entity.hurtTime > 0;
    }

    /** Held-distress lines that count as a cry heard by nearby kin. */
    public static boolean heldCryEvent(String event) {
        return switch (event) {
            case "kin_grip_cry", "gripped_stranger_hold", "held_call", "held_spent", "hurt", "lifted_stranger_start" -> true;
            default -> false;
        };
    }

    /** A stroke in the hand: the more it trusts that hand the calmer it gets, and its family sees it done. */
    private void soothed(Player player) {
        double trust = entity.pet().ownedBy(player.getUUID()) ? 1 - SocialDisposition.ownerDread(entity, player.getUUID())
                : known(player) ? .6 : .1;
        course.soothe(trust);
        KinWitness.seen(entity, player, KinWitness.Act.STROKE);
    }

    private boolean known(LivingEntity holder) {
        return entity.life().personality().relation(holder.getUUID()).closeness() >= BondLevels.TRUST_AT_20;
    }

    /**
     * The hold wears on: worry grows with the squeeze, the way from home and the strangeness of the hand, strength is spent by resisting
     * and calling, and what it does follows from the two ({@link HeldCourse}). A pet in the hand of an owner it does not dread feels none
     * of it. Each thing it takes to says its line once a hold.
     */
    private void weighHold(LivingEntity holder) {
        long now = entity.level().getGameTime();
        if (now - weighedAt < WEIGH_EVERY) return;
        int ticks = (int) Math.min(now - weighedAt, 2 * WEIGH_EVERY);
        weighedAt = now;
        var p = entity.life().personality();
        boolean own = entity.pet().ownedBy(holder.getUUID()) && entity.pet().isPet();
        double dread = own ? SocialDisposition.ownerDread(entity, holder.getUUID()) : p.fear(holder.getUUID()) / 100.0;
        double care = own ? SocialDisposition.ramp(dread, .25, .7) : known(holder) ? .35 : .9;
        double temper = Math.clamp(SocialDisposition.disposition(entity, holder).insolence() + .5 * (1 - p.selfControl() / 100.0), 0, 1);
        var nature = new HeldCourse.Nature(p.boldness() / 100.0 * (.35 + .65 * entity.body().healthRatio()), care, temper, dread,
                p.selfControl() / 100.0);
        var home = entity.life().homeStand();
        double far = home == null ? 0 : SocialDisposition.ramp(Math.sqrt(home.distToCenterSqr(entity.position())), 8, 40);
        course.advance(ticks, nature, new HeldCourse.Sight(pose == Pose.GRIP, false, far));
        if (care <= 0) return;
        course.spend(ticks, doing, nature.care());
        if (now < beatAt || entity.isPanicking()) return;
        var next = course.choose(doing, nature, familyBy(), !own && !entity.settlement().society().slave());
        if (next != doing) GameplayLog.event(entity, "interaction", "held step holder={} step={} worry={} strength={}",
                holder.getUUID(), next.name().toLowerCase(java.util.Locale.ROOT), round2(course.worry()), round2(course.strength()));
        doing = next;
        beatAt = now + BEAT_EVERY;
        // A pet that is only a little unsure of its owner shows nothing until the worry is there.
        if (own && course.worry() < .2) return;
        heldBeat(holder, own);
    }

    /** Family it can see from the hand: there is somebody to call (matches {@link KinWitness#watches}). */
    private boolean familyBy() {
        return !entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(12), other -> other != entity
                && other.isAlive() && KinWitness.watches(other, entity) && Senses.sees(entity, other)).isEmpty();
    }

    private void heldBeat(LivingEntity holder, boolean own) {
        boolean known = known(holder);
        var answer = SocialDisposition.disposition(entity, holder);
        String tone = SocialDisposition.tone(entity, holder);
        boolean bold = !own && !entity.settlement().society().slave()
                && (answer.insolence() >= .25 || entity.life().personality().boldness() >= 65);
        boolean fresh = said.add(doing);
        String line = !fresh ? "" : switch (doing) {
            case ASK -> own ? "plea_spare" : pose == Pose.GRIP ? "gripped_stranger_hold"
                    : known ? "lifted_known_hold" : "lifted_stranger_hold";
            case RESIST -> "gripped_stranger_hold";
            case CALL -> entity.family().adult() ? "held_call" : "kin_grip_cry";
            case SPENT -> "held_spent";
        };
        var facts = Facts.of(line).to(holder).reason("held_long").phase("held").tone(tone);
        YukkuriAction clip = switch (doing) {
            case ASK -> {
                if (pose == Pose.GRIP) {
                    Performances.play(entity, bold ? "anger.territory_warn" : "fear.lifted", facts);
                    yield bold ? YukkuriAction.STRUGGLE : YukkuriAction.TREMBLE;
                }
                boolean warm = !own && known && answer.guard() < .45;
                Performances.play(entity, warm ? "joy.human_company" : "fear.human_watch", facts);
                yield warm ? YukkuriAction.NOD : YukkuriAction.LOOK_AROUND;
            }
            case RESIST -> {
                Performances.play(entity, "anger.human_retreat", facts);
                yield YukkuriAction.STRUGGLE;
            }
            case CALL -> {
                Performances.play(entity, "fear.human_retreat", facts);
                yield YukkuriAction.BEG;
            }
            case SPENT -> {
                Performances.play(entity, "fear.cower", facts);
                yield YukkuriAction.TREMBLE;
            }
        };
        entity.fillIdleReactionClip(clip);
    }

    /** The first answer of a body not its holder's own pet, once it has the hand for what it is: known or stranger, and by its tone. */
    private void playNonOwnerLift(LivingEntity holder) {
        boolean known = known(holder);
        String reason = known ? "lifted_known" : "lifted_stranger";
        var answer = SocialDisposition.disposition(entity, holder);
        String tone = SocialDisposition.tone(entity, holder);
        String line = known ? "lifted_known_start" : "lifted_stranger_start";
        var facts = Facts.of(line).to(holder).reason(reason).phase("held").tone(tone);
        String semantic;
        YukkuriAction clip;
        if (known) {
            boolean warm = answer.guard() < .45;
            semantic = warm ? "joy.human_gentle" : "fear.human_watch";
            clip = warm ? YukkuriAction.GREET : YukkuriAction.LOOK_AROUND;
        } else if (answer.insolence() >= .30 || entity.life().personality().boldness() >= 65 && "proud".equals(tone)) {
            semantic = "anger.human_retreat";
            clip = YukkuriAction.STRUGGLE;
        } else if (answer.guard() >= .48 || "timid".equals(tone)) {
            semantic = "fear.lifted";
            clip = YukkuriAction.TREMBLE;
        } else {
            semantic = "fear.human_watch";
            clip = YukkuriAction.LOOK_AROUND;
        }
        Performances.play(entity, semantic, facts);
        entity.fillIdleReactionClip(clip);
        GameplayLog.event(entity, "interaction", "lifted beat=0 holder={} kind={} tone={} semantic={} clip={} guard={} stance={}",
                holder.getUUID(), known ? "known" : "stranger", tone, semantic, clip.id(), round2(answer.guard()), round2(answer.stance()));
    }

    /** Visible end of a non-owned lift when set back down. */
    private void playNonOwnerPutDown(LivingEntity holder, String endReason) {
        var rel = entity.life().personality().relation(holder.getUUID());
        boolean known = rel.closeness() >= BondLevels.TRUST_AT_20;
        var answer = SocialDisposition.disposition(entity, holder);
        String tone = SocialDisposition.tone(entity, holder);
        var facts = Facts.of("lifted_put_down").to(holder).reason("put_down").phase("ended").tone(tone);
        String semantic;
        YukkuriAction clip = YukkuriAction.SHAKE;
        if ("insolent".equals(tone) || "proud".equals(tone) && !known) {
            semantic = "anger.release_puff";
            clip = YukkuriAction.PUFF;
            Performances.play(entity, "anger.release_puff", facts);
        } else if (known && answer.guard() < .45 || "welcoming".equals(tone) || "polite".equals(tone)) {
            semantic = "joy.feel_valued";
            Performances.play(entity, "joy.feel_valued", facts);
        } else if (answer.guard() >= .48 || "timid".equals(tone)) {
            semantic = "fear.human_retreat";
            Performances.play(entity, "fear.human_retreat", facts);
            entity.pet().stepAwayFrom(holder, 3.0, 1.1, 45);
        } else {
            semantic = "fear.human_watch";
            Performances.play(entity, "fear.human_watch", facts);
        }
        entity.fillIdleReactionClip(clip);
        GameplayLog.event(entity, "interaction", "put_down holder={} kind={} tone={} reason={} semantic={} clip={}",
                holder.getUUID(), known ? "known" : "stranger", tone, endReason, semantic, clip.id());
    }

    private boolean end(String reason){return end(reason,null);}

    private boolean end(String reason,Player extractor){
        cancelTake(reason);
        if(pinned()&&!detachPin(extractor))return false;
        boolean recover = switch (pose) { case WRAPPED, HOOK, BOX, VIBRATE -> true; case PIN -> !"released".equals(reason); default -> false; };
        // A hold in which the hand once closed hard ends like a grip, however gently it held on afterwards.
        boolean wasGrip = pose == Pose.GRIP || pose == Pose.LIFT && squeezed;
        boolean wasLift = pose == Pose.LIFT && !squeezed;
        if (remaining == OperationRules.UNTIL_LET_GO && operator != null) HandHold.tell(entity, operator, HandHold.Lasting.NONE);
        boolean wasWarmed = liftWarmed;
        // Still in the air: it never took the hand for what it is, so there is no being put down to answer either.
        boolean midAir = skyLeft > 0;
        endWonder();
        skyLeft = kneading = 0;
        if (inHand()) heldAt = entity.level().getGameTime();
        boolean wasLimp = limpInHand;
        limpInHand = false;
        // A gentle put-down or grip release needs the hand actor before fields are cleared.
        var holder = (wasLift || wasGrip) && !wasLimp && entity.isAlive() ? loadedOperator() : null;
        boolean wasRolling = pose == Pose.ROLL;
        if(pose!=Pose.NONE)GameplayLog.event(entity,"interaction","operation ended; actor={} pose={} elapsed={} remaining={} reason={}",
                operator,pose,elapsed,remaining,reason);
        pose=Pose.NONE;operator=null;ceiling=null;attachedWound=null;remaining=elapsed=0;tearStrain=0f;vomitBuildup=0f;gushFaceTicks=0;rubFollow=null;peeksAfter=false;moreAfter=false;liftWarmed=false;squeezed=false;gripSites=List.of();gripPending=new boolean[0];setDown=null;
        entity.body().setSqueezeCheekFill(0f);
        entity.body().setSqueezeStruggle(0f,0);
        entity.body().syncSqueezeMarksNow();
        rollAction=null;rollStarted=false;
        if (wasRolling) {
            entity.motor().cancel(rollOwner, reason);
            var bodyRoll = entity.component(YukkuriComponents.BODY_ROLL);
            if (entity.isAlive() && !entity.body().dying() && !entity.isInWaterOrBubble() && !entity.isOnFire())
                bodyRoll.beginSettle();
            else
                bodyRoll.stop(reason);
        }
        entity.syncOperation(pose().name(),0);
        entity.syncTableTool(Pose.NONE.name());
        entity.syncOperationWound(null);
        entity.getNavigation().stop();
        if (recover && entity.isAlive() && !entity.isInWaterOrBubble() && !entity.isOnFire() && !entity.isPanicking() && entity.hurtTime == 0)
            Performances.play(entity, "sad.released_from_hand", Facts.of(""));
        // Only a hand setting her down is a put-down; a blow or a capture that ends the carry is not.
        if (wasLift && !"interrupted".equals(reason) && holder instanceof LivingEntity hand
                && entity.isAlive() && !entity.isInWaterOrBubble() && !entity.isOnFire()
                && !entity.life().isSleeping() && !entity.life().groggy() && !entity.isPanicking()) {
            if (midAir) {
                GameplayLog.event(entity, "interaction", "set down mid flight; holder={} reason={}", hand.getUUID(), reason);
            } else if (hand instanceof Player owner && entity.pet().ownedBy(owner.getUUID()) && entity.pet().isPet()) {
                var beat = OwnerHandReaction.decide(OwnerHandReaction.Moment.PUT_DOWN,
                        ownerHandSubject(entity, owner.getUUID(), wasWarmed));
                playOwnerHand(entity, beat, owner);
            } else if ("released".equals(reason) || "timeout".equals(reason)) {
                playNonOwnerPutDown(hand, reason);
            }
            KinWitness.seen(entity, hand, KinWitness.Act.RELEASE);
        }
        if (wasGrip && holder instanceof LivingEntity hand) {
            entity.status().reactions().threat().outOfCrushingHand(hand);
            if (hand instanceof Player owner && entity.pet().ownedBy(owner.getUUID()) && entity.pet().isPet()
                    && entity.isAlive() && !entity.isInWaterOrBubble() && !entity.isOnFire()) {
                var beat = OwnerHandReaction.decide(OwnerHandReaction.Moment.GRIP_RELEASE,
                        ownerHandSubject(entity, owner.getUUID(), false));
                playOwnerHand(entity, beat, owner);
                entity.pet().recordGripRelease(beat.clipTicks());
                if (beat.boltAway()) entity.pet().stepAwayFrom(hand, 4.5, 1.15, 70);
            } else if (entity.isAlive() && !entity.isInWaterOrBubble() && !entity.isOnFire()) {
                var beat = OwnerHandReaction.gripReleased(ownerHandSubject(entity, hand.getUUID(), false));
                entity.showReaction(beat.clip(), beat.face(), "", beat.clipTicks(), FaceRules.Tier.MEDIUM, hand);
                // A young one sobs as it drops from the hand (the cry its parent hears, Cue.RELEASED_CRY).
                if (entity.family().adult()) entity.speakCue(beat.event(), beat.variant());
                else entity.speak("kin_released_sob");
                GameplayLog.event(entity, "interaction", "grip released holder={} variant={} face={} clip={} bolt={}",
                        hand.getUUID(), beat.variant(), beat.face(), beat.clip().id(), beat.boltAway());
                if (beat.boltAway()) entity.pet().stepAwayFrom(hand, 4.5, 1.15, 70);
            }
            KinWitness.seen(entity, hand, KinWitness.Act.RELEASE);
        }
        if (wasLimp && entity.isAlive() && entity.body().dying()) {
            entity.body().finishSqueezeDeath();
            return returnInserted();
        }
        return returnInserted();
    }
    /**
     * One removal of the worn accessory. Under discipline (an own pet paying a penance to this owner, or scolded a moment ago) it is the
     * owner's formal punishment; otherwise an ordinary removal. While gripped, the pet first sees the hand come and shrinks or struggles
     * by its stats, then the ornament lifts off and commits to the owner's inventory on the exact tick it leaves the head (always in one
     * place). Unheld removals lift over {@link #TAKE_LIFT_FREE_TICKS} ticks and commit on the same exit tick.
     */
    private boolean takeAccessory(Player player){
        if (takingAccessory()) return false;
        var custody = entity.life().custody();
        boolean discipline = entity.pet().owned(player)
                && (entity.pet().conscience().payingTo(player) || entity.life().personality().recentlyScolded(player.getUUID())
                        || entity.mind().feeling().chastened());
        if (!discipline && custody.junk() != null) {
            var contact = SocialDisposition.contact(entity, player);
            boolean returned = custody.releaseJunk(variant -> {
                var junk = JunkHeadwear.item();
                return player.getInventory().add(junk) && junk.isEmpty();
            });
            if (!returned && !custody.putDownJunk()) return false;
            JunkHeadwear.removed(entity, contact);
            GameplayLog.event(entity, "headwear", "junk removed player={} band={} esteem={} wariness={} destination={} item={}",
                    player.getUUID(), JunkHeadwear.band(contact).id(), contact.esteem(), contact.wariness(),
                    returned ? "player" : "ground", ModItems.JUNK_HEADWEAR.get());
            return true;
        }
        if (!entity.life().hasAccessory() && !entity.headwear().reassembling()) return false;
        if (pose == Pose.GRIP) {
            var p = entity.life().personality();
            double dread = SocialDisposition.ownerDread(entity, player.getUUID());
            String reaction, face;
            YukkuriAction clip;
            if (dread >= OwnerFear.SHRINK_DREAD || p.boldness() < 45) {
                reaction = "shrink";
                clip = YukkuriAction.SHY;
                face = dread >= OwnerFear.PLEAD_DREAD ? "teary_frown" : "afraid";
            } else if (p.boldness() >= 65 && entity.pet().obedience() < 50 && dread < OwnerFear.SHRINK_DREAD) {
                reaction = "struggle";
                clip = YukkuriAction.STRUGGLE;
                // A puff at the owner is a threat (M1): only the low-quality or arrogant pet makes it.
                face = entity.pet().puffsAtOwner() ? "puff_open" : "angry_stare";
            } else {
                reaction = "startle";
                clip = YukkuriAction.STARTLE;
                face = "surprise";
            }
            takeOperator = player.getUUID();
            takeDiscipline = discipline;
            takeReaction = reaction;
            takeElapsed = 0;
            takeApproach = TAKE_APPROACH_TICKS;
            takeLift = TAKE_LIFT_GRIP_TICKS;
            if (remaining < takeApproach + takeLift + 5) remaining = takeApproach + takeLift + 5;
            entity.showReaction(clip, face, "", takeApproach + takeLift, FaceRules.Tier.MEDIUM, player);
            GameplayLog.event(entity, "headwear", "hat take start stage=approach reaction={} approach={} lift={} hold={} player={}",
                    reaction, takeApproach, takeLift, pose(), player.getUUID());
            return true;
        }
        if (WornHatGeometry.ornament(entity.assetId()) == null) return commitTakeAccessory(player, discipline, "");
        if (pose == Pose.HAT_REMOVE || pose == Pose.HAT_RETURN) end();
        takeOperator = player.getUUID();
        takeDiscipline = discipline;
        takeReaction = "";
        takeElapsed = 0;
        takeApproach = 0;
        takeLift = TAKE_LIFT_FREE_TICKS;
        hatMotion = "HAT_REMOVE";
        hatTicks = takeLift;
        entity.syncHatMotion(hatMotion, 0);
        if (!inHand()) HandHold.touch(entity, player, HandTouch.Kind.DRESS, -.2f, ItemStack.EMPTY);
        if (!active()) begin(player, Pose.HAT_REMOVE, takeLift + 2, null);
        else if (remaining < takeLift + 2) remaining = takeLift + 2;
        GameplayLog.event(entity, "headwear", "hat motion={} player={} hold={} stage=lift", hatMotion, player.getUUID(), pose());
        return true;
    }
    private void tickTakeOff(ServerLevel level) {
        var player = level.getPlayerByUUID(takeOperator);
        if (player == null || !player.isAlive()
                || InteractionDispatch.reachRefusal(player, entity, InteractionDispatch.TOOL_REACH) != null) {
            cancelTake("operator_unreachable");
            return;
        }
        if (entity.isInWaterOrBubble() || entity.isOnFire()) { cancelTake("danger"); return; }
        if (!entity.life().hasAccessory() && !entity.headwear().reassembling()) { cancelTake("already_gone"); return; }
        takeElapsed++;
        if (takeElapsed < takeApproach) return;
        if (takeElapsed == takeApproach) {
            hatMotion = "HAT_REMOVE";
            hatTicks = takeLift;
            entity.syncHatMotion(hatMotion, 0);
            GameplayLog.event(entity, "headwear", "hat motion={} player={} hold={} stage=lift", hatMotion, takeOperator, pose());
            return;
        }
        int lifted = takeElapsed - takeApproach;
        if (lifted < takeLift) {
            entity.syncHatMotion("HAT_REMOVE", (float) lifted / takeLift);
            return;
        }
        boolean discipline = takeDiscipline;
        String reaction = takeReaction;
        clearTakeState();
        commitTakeAccessory(player, discipline, reaction);
        if (pose == Pose.HAT_REMOVE) end("taken");
    }
    private boolean commitTakeAccessory(Player player, boolean discipline, String reaction) {
        var stack = new ItemStack(ModItems.accessoryFor(entity));
        AccessoryItem.markSource(stack, entity);
        // The beat comes before the loss, so the loss that follows belongs to the aftermath it starts or deepens.
        if (discipline) entity.mind().feeling().disciplined(player, EmotionCourse.Discipline.ORNAMENT, EmotionCourse.Discipline.ORNAMENT.power);
        if (entity.life().takeAccessory(player.getUUID()) == null) return false;
        // The hat really came off: its children come down through the motor's interrupt bridge, where they are.
        if (entity.isVehicle()) entity.motor().interrupt("hat_taken");
        if (discipline) {
            entity.life().personality().confiscated(player.getUUID());
            entity.pet().disciplined(player.getUUID(), false, 0);
        }
        // An empty hand that lifted it off holds it from this tick on. With no free slot Inventory.add destroys the stack of a creative
        // player, so it goes to the ground instead.
        if (player.getMainHandItem().isEmpty()) player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        else if (player.getInventory().getFreeSlot() < 0 || !player.getInventory().add(stack)) player.drop(stack, false);
        KinWitness.seen(entity, player, KinWitness.Act.TAKE_ACCESSORY);
        GameplayLog.event(entity, "headwear", "hat take committed reaction={} hold={} player={}",
                reaction.isEmpty() ? "direct" : reaction, pose(), player.getUUID());
        return true;
    }
    private void cancelTake(String reason) {
        if (takeOperator == null) return;
        GameplayLog.event(entity, "headwear", "hat take cancelled reason={} elapsed={} hold={} player={}",
                reason, takeElapsed, pose(), takeOperator);
        clearTakeState();
    }
    private void clearTakeState() {
        takeOperator = null;
        takeDiscipline = false;
        takeReaction = "";
        takeElapsed = takeApproach = takeLift = 0;
        if ("HAT_REMOVE".equals(hatMotion)) {
            hatMotion = "";
            hatTicks = 0;
            entity.syncHatMotion("", 0);
        }
    }
    /**
     * The hand takes the hat off (or sets it back) where the body is: a free one is held still for it, one already held in the hand
     * (carried, gripped, strapped) is unhatted as it hangs, and the hold goes on.
     */
    public void animateHat(Player player,boolean returning){
        if(WornHatGeometry.ornament(entity.assetId())==null)return;
        hatMotion=returning?"HAT_RETURN":"HAT_REMOVE";hatTicks=HAT_TICKS;
        entity.syncHatMotion(hatMotion,0);
        if(!inHand())HandHold.touch(entity,player,HandTouch.Kind.DRESS,returning?.3f:-.2f,returning?new ItemStack(ModItems.accessoryFor(entity)):ItemStack.EMPTY);
        if(pose==Pose.HAT_REMOVE||pose==Pose.HAT_RETURN)end();
        if(!active())begin(player,returning?Pose.HAT_RETURN:Pose.HAT_REMOVE,HAT_TICKS,null);
        GameplayLog.event(entity,"headwear","hat motion={} player={} hold={}",hatMotion,player.getUUID(),pose());
    }
    private boolean cutAccessory(Player player){
        if(!entity.headwear().harm(3,"cut",false))return false;
        ItemContact.shearFeedback(entity,player,WoundPlacement.shearContact(entity,0));
        entity.life().personality().confiscated(player.getUUID());Performances.play(entity, "fear.accessory_cut", Facts.of("accessory_cut"));return true;
    }
    public CompoundTag save(){
        var tag=new CompoundTag();tag.putInt("Version",1);tag.putInt("Cooldown",cooldown);
        if(table!=null){tag.putLong("Table",table.asLong());tag.putUUID("TableOperator",tableOperator);tag.putBoolean("StaffTable",staffTable);}
        if(pinned()){tag.putUUID("PinWound",attachedWound);tag.putUUID("PinOperator",operator);}
        if(!inserted.isEmpty())tag.put("PendingReturn",inserted.save(entity.registryAccess()));return tag;
    }
    public void load(CompoundTag tag){
        clearTakeState();
        pose=Pose.NONE;operator=null;ceiling=null;attachedWound=null;remaining=elapsed=0;rubFollow=null;peeksAfter=false;moreAfter=false;liftWarmed=false;warmedUntil=0;warmedBy=null;meltAwarded=false;cooldown=Math.clamp(tag.getInt("Cooldown"),0,200);
        inserted=tag.contains("PendingReturn")?ItemStack.parseOptional(entity.registryAccess(),tag.getCompound("PendingReturn")):ItemStack.EMPTY;
        table=tag.contains("Table")?BlockPos.of(tag.getLong("Table")):null;
        tableOperator=table==null?null:tag.getUUID("TableOperator");
        staffTable=tag.getBoolean("StaffTable");
        if(tag.hasUUID("PinWound")&&entity.body().hasWound(tag.getUUID("PinWound"))){
            pose=Pose.PIN;attachedWound=tag.getUUID("PinWound");operator=tag.getUUID("PinOperator");
            anchor=entity.position();
        }
        if(table!=null)Motor.placementFacing(entity,RestraintTableBlock.lyingYaw(entity.getYRot()));
        entity.syncOperation(pose().name(),0);
        entity.syncOperationAnchor(table);
        entity.syncTableTool(table!=null?pose.name():Pose.NONE.name());
        entity.syncOperationWound(attachedWound);
    }
}
