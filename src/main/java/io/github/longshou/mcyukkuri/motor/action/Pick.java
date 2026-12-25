package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Held;
import io.github.longshou.mcyukkuri.motor.HeldMove;
import io.github.longshou.mcyukkuri.motor.MotionPose;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.function.Predicate;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Pick one item up with the mouth, from a loose stack or a {@link Source} a host keeps: at the clip's {@code bite} marker it is handed to {@code into}, then leaves where it lay.
 *  A stick she holds in her mouth is moved out of it first; one bitten into her kit is in her mouth until her free braid takes it ({@link Stow}). */
public final class Pick implements Action {
    public static final String ID = "pick";
    private static final String CLIP = "boat_cargo_fetch";

    /** Where one item is taken from: what it is (empty once gone), how far past the mouth's reach it lies, and its removal. */
    public interface Source {
        ItemStack item();
        /** Blocks beyond the mouth's reach (0 or less: in reach). */
        double gap(YukkuriEntity body);
        /** Takes the one away from where it lies, once {@code into} kept it. */
        void take();
        Vec3 at();
    }

    private final Source source;
    private final Predicate<ItemStack> into;
    private final String clip;
    private long startTick;
    private boolean begun, bitten;
    private String taken = "";
    private final StowStep stow = new StowStep();

    public Pick(ItemEntity item, Predicate<ItemStack> into) { this(ItemContact.lying(item), into, YukkuriAction.MOUTH_ITEM_PICK.id()); }

    public Pick(Source source, Predicate<ItemStack> into) { this(source, into, CLIP); }

    /** The same pick played with another clip: a keepsake in reach is taken with the mouth's own pick, like a loose item. */
    public Pick(Source source, Predicate<ItemStack> into, String clip) {
        this.source = source;
        this.into = into;
        this.clip = clip;
    }

    @Override public String id() { return ID; }

    @Override public Feasibility check(YukkuriEntity body) {
        if (source.item().isEmpty()) return Feasibility.of(Reason.TARGET_GONE, 0, "item_gone");
        double gap = source.gap(body);
        return gap > 0 ? Feasibility.of(Reason.NO_CONTACT, gap, "item_out_of_reach") : Feasibility.pass();
    }

    @Override public void start(YukkuriEntity body) {
        begun = bitten = false;
        if (stow.start(body, Stow.freeMouth(body, "pick"))) return;
        begun = true;
        startTick = body.level().getGameTime();
    }

    @Override public Progress tick(YukkuriEntity body) {
        if (bitten) {
            var back = stow.tick(body);
            return back instanceof Running running ? running : new Outcome.Done(taken + " into=braid");
        }
        if (!begun) {
            var cleared = stow.tick(body);
            if (cleared instanceof Running running) return new Running(running.metric() + ClipMarkers.of(clip).length(), TravelMode.PASS);
            if (cleared instanceof Outcome outcome && outcome.reason() != null) return outcome;
            begun = true;
            startTick = body.level().getGameTime();
        }
        int bite = ClipMarkers.of(clip).ticks("bite", 10);
        long elapsed = body.level().getGameTime() - startTick;
        var still = check(body);
        if (!still.ok()) return Outcome.of(still.reason(), still.shortfall(), still.detail());
        var one = source.item().copyWithCount(1);
        boolean kept = !body.hatKit().isEmpty();
        // A tall body goes down while its clip opens the lips: the bite falls when both are there.
        switch (ItemContact.take(body, source, Math.max(0, bite - MouthPlacement.bowTicks(body, source.at().y)), into)) {
            case WAITING -> { return new Running(Math.max(1, bite - elapsed), TravelMode.PASS); }
            case GONE -> { return Outcome.of(Reason.NO_ROOM, 0, "not_taken item=" + one.getItem()); }
            case TAKEN -> { }
        }
        if (!kept && !body.hatKit().isEmpty()) {
            // Bitten into her kit: it is in her mouth now, and her free braid takes it from there.
            body.life().custody().placeKit(ContactGeometry.braided(body) ? Held.Place.MOUTH : Held.Place.GRIP, null, null, "bitten");
            var back = Stow.regrip(body, "pick");
            if (stow.start(body, back)) {
                bitten = true;
                taken = "item=" + one.getItem() + " from=" + GameplayLog.at(source.at());
                return new Running(back.length(), TravelMode.PASS, true);
            }
        }
        return new Outcome.Done("item=" + one.getItem() + " from=" + GameplayLog.at(source.at()));
    }

    @Override public HeldMove heldMove() { return stow.move(); }

    @Override public MotionPose pose() { return begun && !bitten ? new MotionPose(clip, startTick, false) : MotionPose.NONE; }

    @Override public String startDetail() { return "item=" + source.item().getItem() + " at=" + GameplayLog.at(source.at()); }
}
