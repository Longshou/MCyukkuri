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

/** A hungry body that sees a ripe stew on somebody's table walks up and asks for it, or takes it, as its own temper has it. */
public final class KotatsuStewGoal extends DriveGoal {
    private static final double RANGE = 8;
    /** Ticks the ask hangs before the answer, and the whole errand may take. */
    private static final int ASK = 40, GIVE_UP = 400;
    private final YukkuriEntity owner;
    private final GoTo.Travel approach = new GoTo.Travel();
    /** The stew each table refused this body, by batch: asked again only for another, or once hunger makes it a taker. */
    private final Map<UUID, Integer> refused = new HashMap<>();
    /** The stew each table this body left alone however hungry it gets: lost the contest over it, or could not get or eat it. */
    private final Map<UUID, Integer> left = new HashMap<>();
    private YukkuriEntity table;
    private int walked, asked;
    private boolean done;

    public KotatsuStewGoal(YukkuriEntity owner) {
        super(owner);
        this.owner = owner;
    }

    private boolean snatches() {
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
                && (snatches() || !Integer.valueOf(other.kotatsu().batch()).equals(refused.get(other.getUUID())));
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
                () -> List.of(owner.blockPosition(), target.getUUID(), target.kotatsu().batch(), snatches()),
                () -> "table=" + target.getUUID()).aside(Math.min(1, owner.distanceTo(target) / RANGE)));
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        table = find();
        if (table == null) return false;
        walked = asked = 0;
        done = false;
        approach.stop();
        return true;
    }

    @Override public boolean stillValid() { return table != null && !done && walked < GIVE_UP && able() && open(table); }

    @Override public void end(String reason) {
        approach.stop();
        owner.getNavigation().stop();
        table = null;
    }

    @Override public Step advance() {
        owner.getLookControl().setLookAt(table, 30, 30);
        double contact = (owner.getBbWidth() + table.getBbWidth()) / 2 + .6;
        if (owner.distanceTo(table) > contact) {
            walked++;
            Vec3 stand = table.position();
            var target = table;
            if (!approach.admits(owner, stand)) return giveUp("no_way");
            var result = approach.tick("kotatsu_stew", owner, stand, 1.1, () -> owner.distanceTo(target) <= contact);
            return result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST ? giveUp("lost") : Step.RUNNING;
        }
        approach.stop();
        owner.getNavigation().stop();
        if (snatches()) return snatch();
        if (asked++ == 0) {
            owner.speakCueTo("kotatsu_stew_ask", "", table);
            GameplayLog.event(owner, "kotatsu", "stew asked table={} nutrition={}", table.getUUID(), owner.life().nutrition());
        }
        if (asked < ASK) return Step.RUNNING;
        var keeper = table;
        boolean family = Bonds.careOrMate(keeper, owner);
        if (!keeper.life().isSleeping() && KotatsuRules.gives(keeper.life().personality().temperament().caring(), family,
                keeper.life().nutrition(), owner.life().looksHungry())) {
            if (!keeper.kotatsu().serve(owner)) return giveUp("cannot_eat");
            keeper.speakCueTo("share", "", owner);
            GameplayLog.event(owner, "kotatsu", "stew shared table={} family={}", keeper.getUUID(), family);
        } else {
            refused.put(keeper.getUUID(), keeper.kotatsu().batch());
            if (!keeper.life().isSleeping()) keeper.speakCueTo("beg_refuse", "", owner);
            GameplayLog.event(owner, "kotatsu", "stew refused table={} family={}", keeper.getUUID(), family);
        }
        done = true;
        return Step.DONE;
    }

    /** A keeper awake to it puffs up for it where the two can stage that; otherwise the stew is simply taken. */
    private Step snatch() {
        var keeper = table;
        boolean awake = !keeper.life().isSleeping();
        int batch = keeper.kotatsu().batch();
        if (awake && owner.groupInteraction().contest(keeper, ContestPrizes.stew(keeper, why -> {
            left.put(keeper.getUUID(), batch);
            GameplayLog.event(owner, "kotatsu", "stew left table={} reason={}", keeper.getUUID(), why);
        }))) {
            done = true;
            return Step.DONE;
        }
        if (!keeper.kotatsu().serve(owner)) return giveUp("cannot_eat");
        if (awake) keeper.speakCueQueued("kotatsu_stew_robbed", "", 100, owner, () -> {});
        GameplayLog.event(owner, "kotatsu", "stew snatched table={} awake={}", keeper.getUUID(), awake);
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
