package io.github.longshou.mcyukkuri.rare;

import io.github.longshou.mcyukkuri.dialogue.SpeechQuirk;
import io.github.longshou.mcyukkuri.entity.SpeciesProfile;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.life.CombatCourage;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.CloseIn;
import io.github.longshou.mcyukkuri.social.PeerDefense;
import io.github.longshou.mcyukkuri.social.PersonAttack;
import io.github.longshou.mcyukkuri.status.PunishmentReaction;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.MouthReach.Take;
import java.util.EnumSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import java.util.List;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.DriveWeights;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Per-individual traits of the Myon (Youmu) kind, komicolle 40720 No.11518905: "身體素質僅次於攻击魔，勇敢但智能也比較低",
 * one of two mutually exclusive tics, and a stick carried as a weapon called 觀樓劍 (Kanroken).
 *
 * <ul>
 *   <li>The tic is chosen once, when the individual first ticks on the server (spawn egg, natural spawn, birth or
 *       summon), and saved; a Myon born to a Myon parent takes that parent's tic three times in four [project rule].
 *   <li>The Kanroken is a real stick: adults start with one, the young and anyone who lost theirs pick up a dropped stick
 *       (consuming the item) or walk to a tree and pull a twig off it (StickGoal). It drops as an ordinary stick on death or when a
 *       hard blow knocks it out of the mouth. It is shown in the mouth whenever the mouth is free (client).
 *   <li>Bravery: a healthy Myon does not bolt when hit or when a predator or attacker comes; it turns on the attacker and
 *       strikes with the stick (1.5 damage, 1 bare-mouthed), protecting kin, until the other gives up or is after nobody any more. Its
 *       courage sets willingness and the retreat health fraction.
 * </ul>
 * Physique (14 health, 0.20 speed) is in {@link #attributes}; quicker foraging is applied by
 * {@code settlement/ForageGoal} through {@link #forageScale}.
 */
public final class MyonLife {
    /** Forage searches come this much sooner and reach this much farther (plan 4.2 "采集效率更高"; project number). */
    public static final double FORAGE_SCALE = 1.5;
    // Real contact and attack recovery leave room for both combatants to respond.
    private static final int STRIKE_COOLDOWN = 32, FOE_MEMORY = 200, STICK_SEARCH = 200, TWIG_REACH = 12;
    private static final float STICK_DAMAGE = 1.5f, BARE_DAMAGE = 1f;
    /** A person this far off (blocks) after it turned on them has backed off: the fight is over. */
    private static final double BACKED_OFF = 4;
    /** It fights what is within this (squared) distance. */
    private static final double FOE_RANGE_SQR = 256;
    private final YukkuriEntity entity;
    private String quirk;
    private boolean kanroken, initialized;
    private int searchCooldown, foeTicks, pulling;
    private final CloseIn closeIn;
    private UUID foe;
    /** Blows landed on the person it is fighting. */
    private int struck;
    /** The foe has given up: it is only watched now. */
    private boolean drivenOff;
    private record Twig(BlockPos stand, BlockPos branch) {}
    private Twig twig;

    public MyonLife(YukkuriEntity entity) { this.entity = entity; closeIn = new CloseIn(entity); }

    public static AttributeSupplier.Builder attributes(YukkuriVariant variant) {
        var builder = YukkuriEntity.createAttributes();
        if (SpeciesProfile.of(variant).dangerToYukkuri()) builder.add(Attributes.FOLLOW_RANGE, 32.0);
        if (variant == YukkuriVariant.MYON) builder.add(Attributes.MAX_HEALTH, 14.0).add(Attributes.MOVEMENT_SPEED, .20);
        return builder;
    }
    public static double forageScale(YukkuriEntity entity) { return entity.getVariant() == YukkuriVariant.MYON ? FORAGE_SCALE : 1; }

    private boolean myon() { return entity.getVariant() == YukkuriVariant.MYON; }
    /** The saved tic of a species with tics; null otherwise. Never derived from the UUID once saved. */
    public String quirk() {
        if (quirk == null && !entity.level().isClientSide) initialize();
        return quirk;
    }
    public boolean hasKanroken() { return kanroken; }
    public void setKanroken(boolean value) { kanroken = value && myon(); }
    public boolean setQuirk(String value) {
        if (!SpeechQuirk.valid(entity.getVariant().dialogueSpecies(), value)) return false;
        quirk = value; initialized = true; return true;
    }
    public boolean fighting() { return foe != null && foeTicks > 0; }
    public UUID foe() { return fighting() ? foe : null; }

    private void initialize() {
        if (initialized) return;
        initialized = true;
        String species = entity.getVariant().dialogueSpecies();
        if (SpeechQuirk.has(species) && quirk == null) {
            String inherited = parentQuirk(species);
            quirk = inherited != null && entity.getRandom().nextInt(4) != 0 ? inherited : SpeechQuirk.choose(species, entity.getRandom());
        }
        // Adults arrive armed; the young find their first stick themselves.
        if (myon() && entity.family().adult()) kanroken = true;
    }
    private String parentQuirk(String species) {
        if (!(entity.level() instanceof ServerLevel level)) return null;
        var person = FamilyData.get(level).person(entity.getUUID());
        if (person == null) return null;
        for (UUID parent : new UUID[] {person.mother, person.father})
            if (parent != null && level.getEntity(parent) instanceof YukkuriEntity p && p.getVariant().dialogueSpecies().equals(species))
                return p.myon().quirk();
        return null;
    }

    public void tick() {
        if (entity.level().isClientSide || !entity.isAlive()) return;
        if (!initialized) initialize();
        if (!myon()) return;
        if (foeTicks > 0 && --foeTicks == 0) foe = null;
        if (searchCooldown > 0) searchCooldown--;
        // The clip (a command, which sends the goals away) owns the body; the twig is in the mouth at its pull marker.
        if (pulling > 0 && ++pulling == ClipMarkers.of("snatch_pull").ticks("pull", 7)) { pulling = 0; armed(); }
        // The look for a tree to pull a twig from is the passive clock's memory only; walking there and pulling is the stick goal's.
        if (searchCooldown == 0 && !kanroken && free()) { searchCooldown = STICK_SEARCH; twig = findTwig(); }
    }

    private boolean free() {
        return !entity.inert() && !entity.life().isSleeping() && !entity.isPanicking() && entity.life().mouth().isEmpty()
                && !entity.family().stage().equals(FamilyLife.Stage.BABY);
    }
    /** A dropped stick within reach, or null. */
    private ItemEntity droppedStick() {
        return entity.level().getEntitiesOfClass(ItemEntity.class, entity.getBoundingBox().inflate(1.2),
                item -> item.isAlive() && !item.hasPickUpDelay() && item.getItem().is(Items.STICK) && !stickStand.refused(entity, item)).stream().findFirst().orElse(null);
    }
    private final ItemContact.Stand stickStand = new ItemContact.Stand();
    /** The nearest leaf or log with a free, supported cell beside it at a height the Myon can pull at, and a way there; null when none. */
    private Twig findTwig() {
        var level = entity.level();
        var here = entity.blockPosition();
        BlockPos best = null, bestBranch = null;
        double bestDistance = Double.MAX_VALUE;
        for (var p : BlockPos.betweenClosed(here.offset(-TWIG_REACH, 0, -TWIG_REACH), here.offset(TWIG_REACH, 2, TWIG_REACH))) {
            var state = level.getBlockState(p);
            if (!state.is(BlockTags.LEAVES) && !state.is(BlockTags.LOGS)) continue;
            for (var side : Direction.Plane.HORIZONTAL) {
                var cell = p.relative(side);
                double distance = cell.distSqr(here);
                if (distance >= bestDistance || !level.getBlockState(cell).isAir()
                        || !level.getBlockState(cell.below()).isFaceSturdy(level, cell.below(), Direction.UP)) continue;
                best = cell.immutable(); bestBranch = p.immutable(); bestDistance = distance;
            }
        }
        return best == null || !entity.life().reachable(best, false) ? null : new Twig(best, bestBranch);
    }
    private void armed() {
        kanroken = true;
        GameplayLog.event(entity,"myon","kanroken acquired; received item={} count=1 holder=kanroken",Items.STICK);
        Performances.play(entity, "joy.sweet_found", Facts.of("kanroken_found"));
        entity.setPersistenceRequired();
    }

    /** A hit: a healthy Myon turns on a living attacker instead of bolting. Returns true when the panic is cancelled. */
    public boolean standGround(DamageSource source) {
        if (!myon() || !(source.getEntity() instanceof LivingEntity attacker) || attacker == entity || !brave()) return false;
        if (kanroken && entity.getRandom().nextInt(8) == 0 && source.getEntity() instanceof Player) { drop(); return false; }
        if (PunishmentReaction.isHuman(attacker) && !PersonAttack.dares(entity.life().personality().boldness(), youngBeside())) return false;
        engage(attacker);
        return true;
    }
    private boolean youngBeside() {
        return !entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(6), entity.family()::caresFor).isEmpty();
    }
    /** A predator or attacker frightens the group: a healthy Myon confronts it instead, and stands its ground before one that is no threat now. */
    public boolean confront(YukkuriEntity threat) {
        if (threat == null || !brave()) return false;
        if (comesOn(threat) && !engage(threat)) return false;
        return true;
    }
    /** What it fights for is the threat gone, not the other's death: one that gives up, or a predator after nobody, it neither strikes nor runs after. */
    private boolean comesOn(LivingEntity other) {
        return !(other instanceof YukkuriEntity y) || !y.yields() && (!y.profile().dangerToYukkuri() || y.predator().pursuing());
    }
    /** A Myon that, as it is now, runs from no predator. */
    public boolean brave() {
        return myon() && CombatCourage.willing(entity) && !entity.isOnFire() && !entity.isInWaterOrBubble()
                && entity.family().stage() != FamilyLife.Stage.BABY && !entity.body().dying();
    }
    private boolean engage(LivingEntity attacker) {
        boolean fresh = foe == null || drivenOff || !foe.equals(attacker.getUUID());
        if (fresh && !entity.mind().feeling().fightBack(attacker.getUUID(), EmotionCourse.FIRM_FRIGHT)) return false;
        foe = attacker.getUUID(); foeTicks = FOE_MEMORY; drivenOff = false;
        if (fresh) {
            struck = 0;
            GameplayLog.event(entity,"myon","foe selected #{} uuid={}; armed={} health={}/{} memory={}",
                    attacker.getId(),attacker.getUUID(),kanroken,entity.getHealth(),entity.getMaxHealth(),foeTicks);
            if (kanroken) Performances.play(entity, "anger.myon_draw", Facts.of("kanroken_draw"));
            else Performances.play(entity, "anger.puff_answer", Facts.of("puff"));
        }
        return true;
    }
    /** The predator it has had its eye on, however long, goes for somebody near: it takes up the fight at that moment. */
    private void takeUp() {
        if (entity.status().reactions().threat().perceived() instanceof YukkuriEntity seen && seen.profile().dangerToYukkuri()
                && comesOn(seen) && seen.distanceToSqr(entity) < FOE_RANGE_SQR && Senses.sees(entity, seen)) engage(seen);
    }
    /** The aim is met: puffed up where it stands, it looks after the other for as long as the puff lasts. */
    private void standDown(LivingEntity other) {
        drivenOff = true;
        foeTicks = YukkuriAction.PUFF.durationTicks();
        closeIn.stop();
        SurfaceApproach.halt(entity);
        if (other instanceof YukkuriEntity y) PeerDefense.over(entity, y, true);
        Performances.play(entity, "anger.puff_answer", Facts.of("puff"));
        GameplayLog.event(entity,"myon","foe driven off #{} uuid={}; health={}/{} foeHealth={} distance={}",
                other.getId(),other.getUUID(),entity.getHealth(),entity.getMaxHealth(),other.getHealth(),entity.distanceTo(other));
    }
    private LivingEntity foeEntity() {
        if (foe == null || !(entity.level() instanceof ServerLevel level)) return null;
        var found = level.getEntity(foe);
        return found instanceof LivingEntity living && living.isAlive() && living.distanceToSqr(entity) < FOE_RANGE_SQR ? living : null;
    }
    /** Rejected hits do not push the foe out of retaliation range. */
    private void strike(LivingEntity target) {
        boolean human = PunishmentReaction.isHuman(target);
        if (human && !entity.person().canStrikePerson()) return;
        float damage = human ? PersonAttack.DAMAGE : kanroken ? STICK_DAMAGE : BARE_DAMAGE;
        int cooldown = human ? PersonAttack.cooldownTicks(entity.life().personality().temperament()) : STRIKE_COOLDOWN;
        closeIn.breathe(cooldown);
        if (human) {
            entity.person().recordPersonStrike(cooldown);
            struck++;
        }
        entity.lookAt(target, 30, 30);
        float before=target.getHealth();
        boolean accepted=target.hurt(entity.damageSources().mobAttack(entity),damage);
        GameplayLog.event(entity,"myon","strike target=#{} uuid={} accepted={} armed={} damage={} cooldown={} health={} -> {} alive={}",
                target.getId(),target.getUUID(),accepted,kanroken,damage,cooldown,before,target.getHealth(),target.isAlive());
        if (!accepted) return;
        double dx = target.getX() - entity.getX(), dz = target.getZ() - entity.getZ(), d = Math.max(.1, Math.sqrt(dx * dx + dz * dz));
        target.knockback(.25, -dx / d, -dz / d);
        if (entity.getRandom().nextInt(3) == 0) entity.speak("kanroken_draw");
    }
    public void drop() {
        if (!kanroken) return;
        kanroken = false;
        var dropped = entity.spawnAtLocation(new ItemStack(Items.STICK));
        if (dropped != null) GameplayLog.event(entity,"myon","kanroken dropped; drop item={} count=1 drop={}",
                Items.STICK,dropped.getUUID());
        else GameplayLog.event(entity,"myon","kanroken drop failed item={} count=1",Items.STICK);
        Performances.play(entity, "sad.kanroken_lost", Facts.of("kanroken_lost"));
        searchCooldown = STICK_SEARCH * 3;
    }
    public void died() {
        if (kanroken && entity.level() instanceof ServerLevel) {
            kanroken = false;
            var dropped = entity.spawnAtLocation(new ItemStack(Items.STICK));
            if (dropped != null) GameplayLog.event(entity,"myon","kanroken dropped cause=death; drop item={} count=1 drop={}",
                    Items.STICK,dropped.getUUID());
            else GameplayLog.event(entity,"myon","kanroken drop failed cause=death item={} count=1",Items.STICK);
        }
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        if (quirk != null) tag.putString("SpeechQuirk", quirk);
        tag.putBoolean("Kanroken", kanroken); tag.putBoolean("Initialized", initialized);
        return tag;
    }
    public void load(CompoundTag tag) {
        String saved = tag.getString("SpeechQuirk");
        quirk = SpeechQuirk.valid(entity.getVariant().dialogueSpecies(), saved) ? saved : null;
        kanroken = tag.getBoolean("Kanroken") && myon();
        initialized = tag.getBoolean("Initialized");
    }

    public Goal goal() { return new FightGoal(); }
    public DriveGoal stickGoal() { return new StickGoal(); }

    /**
     * An unarmed Myon with a stick to take: a dropped stick at its feet goes into its mouth, and a tree it has seen (the clock's memory)
     * is walked to, a twig pulled off (snatch_pull) and held as its Kanroken at the clip's pull marker (counted in tick, since the clip
     * takes the body from every goal). The look for the tree is the clock's; this goal only offers, walks, pulls and picks up.
     */
    private final class StickGoal extends DriveGoal {
        private static final int GIVE_UP = 400;
        private static final String DOMAIN = "myon";
        private int ticks;
        private boolean blocked;
        /** The tree chosen at begin: the clock's later looks may replace or clear {@code twig} while this walk runs. */
        private Twig going;
        private ItemEntity stick;
        private final GoTo.Travel walk = new GoTo.Travel();
        StickGoal() { super(entity); setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        private boolean ready() { return myon() && !kanroken && free() && !entity.life().hasUrgentNeed() && !entity.isInWaterOrBubble() && entity.onGround(); }
        @Override protected boolean eligible() { return ready(); }
        @Override protected List<Desire> wants() {
            if (pulling > 0) return List.of();
            if (droppedStick() != null)
                return List.of(Desire.offer(DOMAIN, "stick_pickup", null, DriveWeights.of(DOMAIN, "stick_want", 45), 0, Tier.ORDINARY,
                        () -> List.of(entity.blockPosition()), () -> "dropped stick at hand"));
            var known = twig;
            if (known == null) return List.of();
            return List.of(Desire.offer(DOMAIN, "stick_twig", known.branch(), DriveWeights.of(DOMAIN, "stick_want", 45),
                    known.stand().distSqr(entity.blockPosition()), Tier.ORDINARY,
                    () -> List.of(entity.blockPosition(), known.branch()), () -> "twig at " + known.branch()));
        }
        @Override public boolean stillValid() { return pulling > 0 || ready() && ticks < GIVE_UP; }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
            stick = offer.desire().intentId().equals("stick_pickup") ? droppedStick() : null;
            going = twig;
            ticks = 0; blocked = false;
            return stick != null || going != null;
        }
        @Override public ExecutorGate.Step advance() {
            if (kanroken) return ExecutorGate.Step.DONE;
            if (pulling > 0) return ExecutorGate.Step.RUNNING;
            if (blocked || ++ticks >= GIVE_UP) return ExecutorGate.Step.FAILED;
            if (stick != null) return pickUp();
            var stand = going.stand();
            double dx = stand.getX() + .5 - entity.getX(), dz = stand.getZ() + .5 - entity.getZ();
            if (dx * dx + dz * dz > .25) {
                blocked = SurfaceApproach.walkResult(entity, Vec3.atBottomCenterOf(stand), null, .9) == SurfaceApproach.Result.BLOCKED;
                return ExecutorGate.Step.RUNNING;
            }
            entity.getNavigation().stop();
            entity.playAction("snatch_pull");
            pulling = 1;
            GameplayLog.event(entity, "myon", "twig pull at={} branch={}", stand, going.branch());
            return ExecutorGate.Step.RUNNING;
        }
        private ExecutorGate.Step pickUp() {
            var took = stickStand.fetch("myon_stick", entity, stick, .9, walk, 0, one -> { armed(); return true; });
            if (took == Take.TAKEN) GameplayLog.event(entity, "myon", "pickup item={} count=1 source={} remaining={} holder=kanroken",
                    Items.STICK, stick.getUUID(), stick.getItem().getCount());
            return took == Take.WAITING ? ExecutorGate.Step.RUNNING : took == Take.TAKEN ? ExecutorGate.Step.DONE : ExecutorGate.Step.FAILED;
        }
        @Override public void end(String reason) {
            walk.stop();
            SurfaceApproach.halt(entity);
            twig = null;
        }
    }

    /** Take up the fight with a hunter in sight or the remembered foe, walk at it and strike; ends when the foe gives up or is gone, the memory fades or courage fails. */
    private final class FightGoal extends Goal {
        FightGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() {
            if (!brave() || entity.inert()) return false;
            if (drivenOff || !seesFoe()) takeUp();
            return seesFoe();
        }
        private boolean seesFoe() {
            var target = foeEntity();
            return target != null && Senses.sees(entity, target);
        }
        /** It goes on while it has the foe in mind: on its way to the prey's side its eyes are off a hunter in the air. */
        @Override public boolean canContinueToUse() {
            if (!brave() || entity.inert()) return false;
            var target = foeEntity();
            return target != null && closeIn.see(target) != null;
        }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void start() {
            entity.life().interrupt();
            GameplayLog.event(entity,"myon","fight goal started; foe={} health={}",foe,entity.getHealth());
        }
        @Override public void tick() {
            var target = foeEntity();
            if (target == null) return;
            var fix = closeIn.watch(target);
            // Out of view it is what it was when last seen. A person is let be once its blow or two are dealt or they step back.
            boolean on = fix != null && fix.perceived() && !PunishmentReaction.isHuman(target) ? comesOn(target) : !drivenOff;
            if (on && PunishmentReaction.isHuman(target)
                    && (struck >= PersonAttack.blows(entity.life().personality().boldness()) || entity.distanceTo(target) > BACKED_OFF))
                on = false;
            if (!on) {
                if (drivenOff) takeUp(); // another may come while it looks after this one
                else standDown(target);
                return;
            }
            if (drivenOff) engage(target);
            var chase = closeIn.tick(fix, 1.5, preyOf(target));
            if (chase == CloseIn.Result.READY) strike(target);
            // In sight, but in the air or behind a fence: it stands its ground, beside the prey if the hunter is after another, until a way opens
            // or a need of its own presses harder.
            else if (chase == CloseIn.Result.NO_WAY && !entity.life().hasUrgentNeed()) foeTicks = FOE_MEMORY;
        }
        /** Whom the hunter is after, if that is another it can see. Eyes on the hunter in the air do not un-see the prey. */
        private YukkuriEntity preyOf(LivingEntity target) {
            var prey = target instanceof YukkuriEntity hunter ? hunter.predator().prey() : null;
            return prey != null && prey != entity && entity.hasLineOfSight(prey) ? prey : null;
        }
        @Override public void stop() {
            GameplayLog.event(entity,"myon","fight goal stopped; foe={} memory={} brave={} health={}/{}",foe,foeTicks,brave(),entity.getHealth(),entity.getMaxHealth());
            closeIn.stop();
        }
    }

    /** Kept for the status register and tests: who the Myon is fighting, or "none". */
    public String foeDescription() {
        Entity found = foeEntity();
        return found == null ? "none" : found.getType().builtInRegistryHolder().key().location().getPath();
    }
    /** Combat inputs only; reading status never attacks or advances the combat clock. */
    public String combatDescription() {
        if (!myon()) return "not_myon";
        LivingEntity target = foeEntity();
        boolean humanTarget = target != null && PunishmentReaction.isHuman(target);
        float dmg = humanTarget ? PersonAttack.DAMAGE : (kanroken ? STICK_DAMAGE : BARE_DAMAGE);
        int cd = humanTarget ? PersonAttack.cooldownTicks(entity.life().personality().temperament()) : STRIKE_COOLDOWN;
        return "target=" + (target == null ? "none" : "#" + target.getId())
                + " brave=" + brave() + " boldness=" + entity.life().personality().boldness() + " retreatRatio=" + CombatCourage.retreatRatio(entity) + " damage=" + dmg
                + " cooldown=" + closeIn.breath() + "/" + cd
                + (target == null ? "" : " distance=" + Math.round(entity.distanceTo(target) * 100) / 100f
                        + " reach=" + Math.round(closeIn.reach(target) * 100) / 100f
                        + " sight=" + entity.hasLineOfSight(target));
    }
}
