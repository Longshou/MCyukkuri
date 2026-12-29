package io.github.longshou.mcyukkuri.rare;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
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
import io.github.longshou.mcyukkuri.life.ContestPrizes;
import io.github.longshou.mcyukkuri.life.NeedDesire;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.HopPick;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** A hungry body that sees a ripe stew on somebody's table walks up before it, looks up at the pot and asks for it, or takes it, as its
 *  own temper has it: a hop, a bite out of the pot, and it eats beside. One that cannot get up there can only ask, and is tipped it. */
public final class KotatsuStewGoal extends DriveGoal implements MotorOwner {
    private static final double RANGE = 8;
    /** Ticks it looks at the pot before it takes it, the ask hangs before the answer, she who gives it waits for it to
     *  come and take, and the whole errand may take. */
    private static final int LOOK = 14, ASK = 40, WAITS = 160, GIVE_UP = 400;
    /** Blocks from which it looks at the pot, asks and quarrels; it goes right up to the table only to take. */
    private static final double TALK = 2.2;
    /** Degrees within which it faces the pot. */
    private static final float TURNED = 3;
    private final YukkuriEntity owner;
    private final GoTo.Travel approach = new GoTo.Travel();
    /** The stew each table refused this body, by batch: asked again only for another, or once hunger makes it a taker. */
    private final Map<UUID, Integer> refused = new HashMap<>();
    /** The stew each table this body left alone however hungry it gets: lost the contest over it, or could not get or eat it. */
    private final Map<UUID, Integer> left = new HashMap<>();
    /** The stew of each table it has won, or was given: it goes on to take it, also after the way was barred for a while. */
    private final Map<UUID, Integer> won = new HashMap<>(), granted = new HashMap<>();
    private YukkuriEntity table;
    private HopPick hop;
    private int walked, asked;
    private boolean given, taking, done;

    public KotatsuStewGoal(YukkuriEntity owner) {
        super(owner);
        this.owner = owner;
    }

    /** It takes the stew without asking, if its hop gets it up there. */
    private boolean snatches(YukkuriEntity keeper) { return fierce() && reaches(keeper); }
    private boolean reaches(YukkuriEntity keeper) { return HopPick.tooHigh(owner, keeper.kotatsu().potAt()) <= 0; }
    private boolean fierce() {
        var temper = owner.life().personality().temperament();
        return KotatsuRules.snatches(owner.life().nutrition(), temper.selfish(), temper.timid());
    }

    private boolean able() {
        return !owner.isPassenger() && !owner.isPanicking() && !owner.life().isSleeping() && owner.life().canEat()
                && KotatsuRules.wants(owner.life().nutrition(), owner.life().personality().temperament().selfish())
                && owner.life().acceptsFood(new ItemStack(Items.MUSHROOM_STEW));
    }

    private boolean open(YukkuriEntity other) {
        return other != owner && other.isAlive() && other.kotatsu().ripe()
                && !its(left, other) && (snatches(other) || !its(refused, other));
    }

    private YukkuriEntity find() {
        if (!able()) return null;
        YukkuriEntity nearest = null;
        for (var other : owner.level().getEntitiesOfClass(YukkuriEntity.class, owner.getBoundingBox().inflate(RANGE),
                y -> open(y) && Senses.sees(owner, y))) {
            if (nearest == null || owner.distanceToSqr(other) < owner.distanceToSqr(nearest)) nearest = other;
        }
        return nearest;
    }

    @Override protected boolean eligible() { return table != null ? stillValid() : find() != null; }

    @Override protected List<Desire> wants() {
        var target = table != null ? table : find();
        if (target == null) return List.of();
        double want = Math.max(40, NeedDesire.meal(owner.life().nutrition()));
        return List.of(Desire.offer("life", "kotatsu_stew", target.getUUID(), want, 0, Tier.ORDINARY,
                () -> List.of(owner.blockPosition(), target.blockPosition(), target.getUUID(), target.kotatsu().batch(), snatches(target)),
                () -> "table=" + target.getUUID()).aside(Math.min(1, owner.distanceTo(target) / RANGE)));
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        table = find();
        if (table == null) return false;
        walked = asked = 0;
        given = its(granted, table);
        taking = given || its(won, table);
        done = false;
        hop = null;
        approach.stop();
        return true;
    }

    /** Once it is off the ground for it, the hop ends the errand, not the hunger it has just stilled. */
    @Override public boolean stillValid() { return table != null && !done && (hop != null || able() && open(table)); }

    @Override public void end(String reason) {
        approach.stop();
        SurfaceApproach.stopWalking(owner);
        owner.motor().cancel(this, reason);
        table = null;
        hop = null;
    }

    @Override public String ownerId() { return "kotatsu_stew"; }
    @Override public boolean active() { return table != null; }

    @Override public Step advance() {
        var keeper = table;
        if (hop != null) return hopping(keeper);
        if (walked >= GIVE_UP) return giveUp("too_long");
        Vec3 pot = keeper.kotatsu().potAt();
        owner.getLookControl().setLookAt(pot.x, pot.y, pot.z);
        boolean awake = !keeper.life().isSleeping(), near = owner.distanceTo(keeper) < TALK && Senses.sees(owner, keeper);
        // She sees it come and, unless she is on her way somewhere or busy with another, turns to it, table and all.
        if (awake && near && !keeper.groupInteraction().active() && keeper.getNavigation().isDone() && Senses.sees(keeper, owner)) {
            keeper.getLookControl().setLookAt(owner, 30, 30);
            SurfaceApproach.face(keeper, SurfaceApproach.yaw(keeper.position(), owner.position()));
        }
        if (taking) return reachFor(keeper, pot);
        if (!near) return walk(keeper, keeper.position(), () -> owner.distanceTo(keeper) < TALK && Senses.sees(owner, keeper));
        stand(pot);
        if (keeper.groupInteraction().inEarnest()) {
            // Somebody else quarrels with her over it: it looks on until that is settled.
            walked++;
            return Step.RUNNING;
        }
        return snatches(keeper) ? claim(keeper, awake) : ask(keeper, awake);
    }

    private void stand(Vec3 pot) {
        approach.stop();
        SurfaceApproach.stopWalking(owner);
        SurfaceApproach.face(owner, SurfaceApproach.yaw(owner.position(), pot));
    }

    /** One step of the walk to her, who may walk on herself. Where no way leads now it lets go, and looks again once one of them stands elsewhere. */
    private Step walk(YukkuriEntity keeper, Vec3 stand, BooleanSupplier there) {
        walked++;
        var result = approach.admits(owner, stand) ? approach.tickAgainst("kotatsu_stew", owner, stand, 1.1, there, keeper) : IntentRunner.Result.EXHAUSTED;
        if (result != IntentRunner.Result.EXHAUSTED && result != IntentRunner.Result.LOST) return Step.RUNNING;
        GameplayLog.limited(owner, "kotatsu", "stew_no_way", 100, "stew out of the way table={} taking={}", keeper.getUUID(), taking);
        return Step.FAILED;
    }

    /** Right up to the table under the pot, turned to it, and up for it. */
    private Step reachFor(YukkuriEntity keeper, Vec3 pot) {
        if (atPot(keeper)) return take(keeper);
        Vec3 before = keeper.kotatsu().beforePot(owner);
        walked++;
        if (!SurfaceApproach.arrived(owner, before)) {
            // From farther off it is a walk like any other; the last bit is a stand against her body, where a quarrel or a turn of hers bars the way for a moment.
            if (owner.distanceTo(keeper) >= TALK) return walk(keeper, before, () -> owner.distanceTo(keeper) < TALK);
            approach.stop();
            if (SurfaceApproach.walkAgainst(owner, before, keeper, 1) == SurfaceApproach.Result.BLOCKED) SurfaceApproach.halt(owner);
            return Step.RUNNING;
        }
        stand(pot);
        float off = Mth.wrapDegrees(SurfaceApproach.yaw(owner.position(), pot) - owner.bodyYaw());
        return Math.abs(off) > TURNED ? Step.RUNNING : Step.FAILED;
    }

    /** Whether the stew now on this table is the one noted. */
    private static boolean its(Map<UUID, Integer> noted, YukkuriEntity keeper) {
        return Integer.valueOf(keeper.kotatsu().batch()).equals(noted.get(keeper.getUUID()));
    }

    private boolean atPot(YukkuriEntity keeper) { return HopPick.gap(owner, keeper.kotatsu().potAt()) <= 0; }

    private Step ask(YukkuriEntity keeper, boolean awake) {
        if (asked++ == 0) {
            owner.speakCueTo("kotatsu_stew_ask", "", keeper);
            if (awake) keeper.kotatsu().minds(owner, ASK + 10);
            GameplayLog.event(owner, "kotatsu", "stew asked table={} nutrition={}", keeper.getUUID(), owner.life().nutrition());
        }
        if (asked < ASK) return Step.RUNNING;
        boolean family = Bonds.careOrMate(keeper, owner);
        if (!awake || !KotatsuRules.gives(keeper.life().personality().temperament().caring(), family,
                keeper.life().nutrition(), owner.life().looksHungry())) {
            refused.put(keeper.getUUID(), keeper.kotatsu().batch());
            keeper.kotatsu().letGo(owner);
            if (awake) keeper.speakCueTo("kotatsu_stew_refuse", "", owner);
            GameplayLog.event(owner, "kotatsu", "stew refused table={} family={}", keeper.getUUID(), family);
            done = true;
            return Step.DONE;
        }
        Performances.play(keeper, "joy.ration_give", Facts.of("share_stew").to(owner));
        boolean up = reaches(keeper);
        GameplayLog.event(owner, "kotatsu", "stew shared table={} family={} by={}", keeper.getUUID(), family, up ? "hop" : "tipped");
        if (up) {
            granted.put(keeper.getUUID(), keeper.kotatsu().batch());
            keeper.kotatsu().minds(owner, WAITS);
            given = taking = true;
            return Step.RUNNING;
        }
        if (!keeper.kotatsu().tip(owner)) return giveUp("not_tipped");
        done = true;
        return Step.DONE;
    }

    /** A keeper awake to it puffs up for it where the two can stage that, and whoever wins has it; otherwise it is simply taken. */
    private Step claim(YukkuriEntity keeper, boolean awake) {
        if (asked++ < LOOK) return Step.RUNNING;
        int batch = keeper.kotatsu().batch();
        if (awake && owner.groupInteraction().contest(keeper, ContestPrizes.stew(keeper, mine -> {
                    (mine ? won : left).put(keeper.getUUID(), batch);
                    GameplayLog.event(owner, "kotatsu", "stew {} table={}", mine ? "won" : "left reason=contest_lost", keeper.getUUID());
                }))) {
            done = true;
            return Step.DONE;
        }
        taking = true;
        return Step.RUNNING;
    }

    private Step take(YukkuriEntity keeper) {
        stand(keeper.kotatsu().potAt());
        var next = new HopPick(keeper.kotatsu().pot(owner), one -> owner.life().beginMeal(one, null, false));
        if (owner.motor().run(this, next)) {
            hop = next;
            return Step.RUNNING;
        }
        // Out of reach again by the turn of one of them, or its body still at something else: it goes on trying for a while.
        walked++;
        return Step.RUNNING;
    }

    private Step hopping(YukkuriEntity keeper) {
        if (owner.motor().current() == hop) return Step.RUNNING;
        if (!hop.taken()) {
            if (hop.refused()) return giveUp("cannot_eat");
            // She shifted while it crouched or leapt: it steps up again.
            hop = null;
            walked += ClipMarkers.of(YukkuriAction.HOP_LEG.id()).length();
            return Step.RUNNING;
        }
        boolean awake = !keeper.life().isSleeping();
        if (!given) {
            if (awake) keeper.speakCueQueued("kotatsu_stew_robbed", "", 100, owner, () -> {});
            GameplayLog.event(owner, "kotatsu", "stew snatched table={} awake={}", keeper.getUUID(), awake);
        }
        done = true;
        return Step.DONE;
    }

    private Step giveUp(String why) {
        left.put(table.getUUID(), table.kotatsu().batch());
        GameplayLog.event(owner, "kotatsu", "stew given up table={} reason={}", table.getUUID(), why);
        done = true;
        return Step.DONE;
    }
}
