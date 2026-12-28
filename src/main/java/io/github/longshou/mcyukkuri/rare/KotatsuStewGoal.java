package io.github.longshou.mcyukkuri.rare;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** A hungry body that sees a ripe stew on somebody's table walks up before it, looks up at the pot and asks for it, or takes it, as its
 *  own temper has it: a hop, a bite out of the pot, and it eats beside. One that cannot get up there can only ask, and is tipped it. */
public final class KotatsuStewGoal extends DriveGoal implements MotorOwner {
    private static final double RANGE = 8;
    /** Ticks it looks at the pot before it takes it, the ask hangs before the answer, and the whole errand may take. */
    private static final int LOOK = 14, ASK = 40, GIVE_UP = 400;
    /** Blocks within which a keeper who sees it come turns to it. */
    private static final double NOTICED = 2.2;
    private final YukkuriEntity owner;
    private final GoTo.Travel approach = new GoTo.Travel();
    /** The stew each table refused this body, by batch: asked again only for another, or once hunger makes it a taker. */
    private final Map<UUID, Integer> refused = new HashMap<>();
    /** The stew each table this body left alone however hungry it gets: lost the contest over it, or could not get or eat it. */
    private final Map<UUID, Integer> left = new HashMap<>();
    /** The stew of each table it has won: it goes on to take it. */
    private final Map<UUID, Integer> won = new HashMap<>();
    private YukkuriEntity table;
    private HopPick hop;
    private int walked, asked;
    private boolean given, done;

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
                && !Integer.valueOf(other.kotatsu().batch()).equals(left.get(other.getUUID()))
                && (snatches(other) || !Integer.valueOf(other.kotatsu().batch()).equals(refused.get(other.getUUID())));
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
                () -> List.of(owner.blockPosition(), target.getUUID(), target.kotatsu().batch(), snatches(target)),
                () -> "table=" + target.getUUID()).aside(Math.min(1, owner.distanceTo(target) / RANGE)));
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        table = find();
        if (table == null) return false;
        walked = asked = 0;
        given = done = false;
        hop = null;
        approach.stop();
        return true;
    }

    /** Once it is off the ground for it, the hop ends the errand, not the hunger it has just stilled. */
    @Override public boolean stillValid() { return table != null && !done && (hop != null || walked < GIVE_UP && able() && open(table)); }

    @Override public void end(String reason) {
        approach.stop();
        owner.getNavigation().stop();
        owner.motor().cancel(this, reason);
        table = null;
        hop = null;
    }

    @Override public String ownerId() { return "kotatsu_stew"; }
    @Override public boolean active() { return table != null; }

    @Override public Step advance() {
        var keeper = table;
        if (hop != null) return hopping(keeper);
        boolean awake = !keeper.life().isSleeping();
        Vec3 pot = keeper.kotatsu().potAt();
        owner.getLookControl().setLookAt(pot.x, pot.y, pot.z);
        // She sees it come and turns to it, table and all.
        if (awake && owner.distanceTo(keeper) < NOTICED && keeper.getNavigation().isDone() && Senses.sees(keeper, owner)) {
            keeper.getLookControl().setLookAt(owner, 30, 30);
            SurfaceApproach.face(keeper, SurfaceApproach.yaw(keeper.position(), owner.position()));
        }
        if (!there(keeper)) {
            walked++;
            // Before the pot when it can hop for it; else, or when nothing stands there, anywhere beside her will do to ask.
            Vec3 before = keeper.kotatsu().beforePot(owner);
            Vec3 stand = reaches(keeper) && approach.admits(owner, before) ? before : keeper.position();
            if (!approach.admits(owner, stand)) return giveUp("no_way");
            var result = approach.tick("kotatsu_stew", owner, stand, 1.1, () -> there(keeper));
            return result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST ? giveUp("lost") : Step.RUNNING;
        }
        approach.stop();
        SurfaceApproach.stopWalking(owner);
        SurfaceApproach.face(owner, SurfaceApproach.yaw(owner.position(), pot));
        return given ? take(keeper) : fierce() && atPot(keeper) ? snatch(keeper, awake) : ask(keeper, awake);
    }

    private boolean atPot(YukkuriEntity keeper) { return HopPick.gap(owner, keeper.kotatsu().potAt()) <= 0; }
    /** At the pot, or beside her when its hop does not get it up there. */
    private boolean there(YukkuriEntity keeper) {
        return atPot(keeper) || !reaches(keeper) && owner.distanceTo(keeper) <= (owner.getBbWidth() + keeper.getBbWidth()) / 2 + .6;
    }

    private Step ask(YukkuriEntity keeper, boolean awake) {
        if (asked++ == 0) {
            owner.speakCueTo("kotatsu_stew_ask", "", keeper);
            GameplayLog.event(owner, "kotatsu", "stew asked table={} nutrition={}", keeper.getUUID(), owner.life().nutrition());
        }
        if (asked < ASK) return Step.RUNNING;
        boolean family = Bonds.careOrMate(keeper, owner);
        if (!awake || !KotatsuRules.gives(keeper.life().personality().temperament().caring(), family,
                keeper.life().nutrition(), owner.life().looksHungry())) {
            refused.put(keeper.getUUID(), keeper.kotatsu().batch());
            if (awake) keeper.speakCueTo("beg_refuse", "", owner);
            GameplayLog.event(owner, "kotatsu", "stew refused table={} family={}", keeper.getUUID(), family);
            done = true;
            return Step.DONE;
        }
        keeper.speakCueTo("share", "", owner);
        given = true;
        boolean up = reaches(keeper);
        GameplayLog.event(owner, "kotatsu", "stew shared table={} family={} by={}", keeper.getUUID(), family, up ? "hop" : "tipped");
        if (up) return Step.RUNNING;
        if (!keeper.kotatsu().tip(owner)) return giveUp("not_tipped");
        done = true;
        return Step.DONE;
    }

    /** A keeper awake to it puffs up for it where the two can stage that; otherwise the stew is simply taken. */
    private Step snatch(YukkuriEntity keeper, boolean awake) {
        if (asked++ < LOOK) return Step.RUNNING;
        int batch = keeper.kotatsu().batch();
        if (awake && !Integer.valueOf(batch).equals(won.get(keeper.getUUID()))
                && owner.groupInteraction().contest(keeper, ContestPrizes.stew(keeper, mine -> {
                    (mine ? won : left).put(keeper.getUUID(), batch);
                    GameplayLog.event(owner, "kotatsu", "stew {} table={}", mine ? "won" : "left reason=contest_lost", keeper.getUUID());
                }))) {
            done = true;
            return Step.DONE;
        }
        return take(keeper);
    }

    private Step take(YukkuriEntity keeper) {
        var next = new HopPick(keeper.kotatsu().pot(owner), one -> owner.life().beginMeal(one, null, false));
        if (owner.motor().run(this, next)) {
            hop = next;
            return Step.RUNNING;
        }
        return owner.motor().refusedBusy() ? Step.RUNNING : giveUp("no_hop");
    }

    private Step hopping(YukkuriEntity keeper) {
        if (owner.motor().current() == hop) return Step.RUNNING;
        if (!hop.taken()) return giveUp("not_taken");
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
