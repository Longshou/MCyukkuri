package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.LearnedFear;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * A free stray sees a player holding food in the open from as far as hunger and nerve carry it ({@link HungerDrive#noticeRange}),
 * stops for the warning beat, then walks to the hand. Within reach the spoken ask is {@code YukkuriSocial.takeFoodApproach}'s;
 * where that cannot ask (too hungry or too fed) the stray waits at the hand drooling for {@link #GIVE_UP} ticks, and the
 * begging latch keeps it from starting again until something has changed. When two others already ring the holder it watches
 * from {@link #HANG_BACK} blocks. Replaces the vanilla tempt scan for these bodies only (a fixed ten blocks through walls);
 * a pane between them is the life plan's window begging, not this goal's.
 */
public final class FoodNoticeGoal extends DriveGoal {
    private static final double CONTACT = 2.25, RING = 3.5, HANG_BACK = 4;
    private static final int GIVE_UP = 400;
    private final YukkuriEntity owner;
    private final GoTo.Travel approach = new GoTo.Travel();
    private Player holder;
    private int waited;
    private boolean crowded, reached, gaveUpPath;

    public FoodNoticeGoal(YukkuriEntity owner) {
        super(owner);
        this.owner = owner;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    /** True while actively pursuing or waiting at a perceived food holder. */
    public boolean active() { return holder != null; }

    private FeedingResponse.Approach approachFor(Player player) {
        var contact = io.github.longshou.mcyukkuri.social.SocialDisposition.contact(owner, player);
        return FeedingResponse.approach(owner.pet().owned(player), owner.life().nutrition() < HungerDrive.STARVING,
                contact.closeness(), contact.wariness(), owner.life().personality().temperament());
    }

    private boolean holds(Player player, double range) {
        var life = owner.life();
        return player.isAlive() && !player.isSpectator() && owner.distanceToSqr(player) <= range * range
                && life.seeksOfferedFood(player) && owner.hasLineOfSight(player)
                && (LearnedFear.hungerOverrides(owner) || !LearnedFear.waryOf(owner, player))
                && approachFor(player) != FeedingResponse.Approach.SHY_BACK;
    }

    private boolean able() {
        var life = owner.life();
        return life.widensFoodNotice() && !owner.forage().givenUp() && !owner.isPassenger() && !owner.isPanicking() && !life.isSleeping() && life.canEat();
    }

    private Player findHolder() {
        if (!able()) return null;
        double range = owner.life().foodNoticeRange();
        long now = owner.level().getGameTime();
        Player nearest = null;
        for (var player : owner.level().players()) {
            if (holds(player, range) && owner.social().begs().allows(now, owner.life().nutrition(), key(player))
                    && (nearest == null || owner.distanceToSqr(player) < owner.distanceToSqr(nearest))) nearest = player;
        }
        return nearest;
    }

    @Override protected boolean eligible() {
        if (owner.pet().care().walk().towed()) return false;
        if (owner.drive().activeGoal() != this && owner.duty().claimed()) return false;
        return holder != null ? stillValid() : findHolder() != null;
    }

    @Override protected List<Desire> wants() {
        Player p = holder != null ? holder : findHolder();
        if (p == null) return List.of();
        double want = Math.max(40, NeedDesire.meal(owner.life().nutrition()) - 2);
        return List.of(Desire.offer("life", "food_notice", p.getUUID(), want, 0, Tier.ORDINARY,
                () -> List.of(owner.blockPosition(), p.getUUID(), (int) (owner.life().nutrition() / 10)),
                () -> "holder=" + p.getUUID()));
    }

    /** What the latch tells one holder from another by: a different hand is a changed condition. */
    public static long key(Player player) { return player.getUUID().getLeastSignificantBits(); }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        Player nearest = findHolder();
        if (nearest == null || owner.social().takeFoodApproach(nearest)) return false;
        holder = nearest;
        waited = 0;
        crowded = reached = gaveUpPath = false;
        approach.stop();
        owner.speakCue("food_found"); // the first sight of a serving it wants
        return true;
    }

    @Override public boolean stillValid() {
        // The keen range keeps its hand through a step or two of margin so a stray at the edge does not flicker in and out.
        return able() && !gaveUpPath && waited < GIVE_UP && holder != null && holds(holder, owner.life().foodNoticeRange() + 2);
    }

    @Override public void end(String reason) {
        if (holder != null && waited >= 20 && holder.isAlive() && !owner.life().holdsFoodFor(holder)
                && !owner.life().hasMouthFood() && owner.life().mealTicks() == 0
                && owner.isAlive() && !owner.life().isSleeping() && !owner.isPanicking()
                && io.github.longshou.mcyukkuri.perception.Senses.sees(owner, holder)) {
            var t = owner.life().personality().temperament();
            String face = t.selfish() >= 0.55 ? "hmph" : t.timid() >= 0.55 ? "teary" : "confused_small";
            owner.showAmbient(face, "food_withdrawn", 40);
            GameplayLog.event(owner, "tease", "food_withdrawn player={} ticks={} face={}", holder.getUUID(), waited, face);
        }
        if ((waited >= GIVE_UP || gaveUpPath) && holder != null) {
            owner.social().begs().ended(owner.level().getGameTime(), owner.life().nutrition(), key(holder));
            GameplayLog.limited(owner, "meal", "food_wait_gave_up", 400, "gave up waiting at a held serving player={} nutrition={}",
                    holder.getUUID(), owner.life().nutrition());
        }
        approach.stop();
        holder = null;
        gaveUpPath = false;
        owner.getNavigation().stop();
    }

    @Override public Step advance() {
        if (owner.social().takeFoodApproach(holder)) return Step.DONE;
        double distance = owner.distanceTo(holder);
        owner.getLookControl().setLookAt(holder, 30, 30);
        if (!reached && distance <= CONTACT) {
            reached = true;
            GameplayLog.event(owner, "meal", "food_hand_reached", "reached the hand of a held serving player={} nutrition={}",
                    holder.getUUID(), owner.life().nutrition());
        }
        if (distance > CONTACT && owner.life().noticing(holder)) {
            approach.stop();
            owner.getNavigation().stop();
            return Step.RUNNING;
        }
        if (owner.tickCount % 10 == 0) crowded = ringed();
        boolean cautious = approachFor(holder) == FeedingResponse.Approach.CAUTIOUS;
        double stopAt = cautious ? 2.4 : CONTACT;
        if (distance > stopAt && !(crowded && distance <= HANG_BACK)) {
            Vec3 stand = holder.position();
            Player target = holder;
            if (!approach.admits(owner, stand)) { gaveUpPath = true; return Step.DONE; }
            var res = approach.tick("food_notice", owner, stand, cautious ? 0.9 : 1.15,
                    () -> owner.distanceTo(target) <= stopAt || crowded && owner.distanceTo(target) <= HANG_BACK);
            if (res == IntentRunner.Result.EXHAUSTED || res == IntentRunner.Result.LOST) { gaveUpPath = true; return Step.DONE; }
            return Step.RUNNING;
        }
        approach.stop();
        owner.getNavigation().stop();
        if (waited++ % 60 == 0) {
            if (cautious) owner.showAmbient("confused_small", "", 40);
            else Performances.play(owner, "body.food_wait_drool", Facts.of("").band(owner.life().faintForFood() ? "starved" : ""));
        }
        return Step.RUNNING;
    }

    /** Two or more other bodies, nearer to the holder than this one, already stand at the holder's feet. */
    private boolean ringed() {
        double mine = owner.distanceToSqr(holder);
        return holder.level().getEntitiesOfClass(YukkuriEntity.class, holder.getBoundingBox().inflate(RING),
                other -> other != owner && other.distanceToSqr(holder) < mine).size() >= 2;
    }
}
