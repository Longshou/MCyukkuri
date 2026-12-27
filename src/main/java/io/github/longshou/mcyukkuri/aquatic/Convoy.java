package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.HatProp;
import io.github.longshou.mcyukkuri.headwear.HullBounds;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.motor.AbilityModifier;
import io.github.longshou.mcyukkuri.motor.action.Paddle;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import net.minecraft.world.phys.Vec3;

/**
 * A young that already sails but still belongs to its family (it is not independent: {@link AquaticLife#selfReliant}) goes out with its
 * parent as it chooses from its own stats for each outing (the parent's hat that is set down): it paddles its own hat
 * alongside ({@link ConvoyChoice.Choice#CONVOY}: this intent, which sets its hat on the water beside the parent's and keeps within a leash of her hull), or
 * it squeezes onto her hat like a young that cannot sail yet ({@link ConvoyChoice.Choice#SQUEEZE}, the ordinary {@code board_parent} under her load rule),
 * or it stays on the bank ({@link ConvoyChoice.Choice#STAY}) and counts like any child her hull left. The choice is held for the outing. A convoy breaks off
 * (the young then comes ashore by itself, in her sight) when it is hungry, tired, or the weather or the day turns, and ends with her
 * landing; it follows her ashore through the ordinary {@code come_ashore}.
 */
final class Convoy implements Intent {
    /** The choice held for one outing: the parent hat it was made for, and (for a refused squeeze) the refusal fact that caused it. */
    private record Pick(UUID hat, ConvoyChoice.Choice choice, ConvoyChoice.Refusal refusal, int riders) {}

    private static final Map<YukkuriEntity, Pick> PICKS = Collections.synchronizedMap(new WeakHashMap<>());

    /** The whole outing at most (ticks); how long a wait beside her lasts before the leash is read again. */
    private static final int DEADLINE = 6000, WAIT = 100;
    private static final double ARRIVE = .8;
    /** The least a young must have to paddle its own hat: nutrition (a hungry young eats first) and energy (the voyage's own limit). */
    private static final double NUTRITION = 40, ENERGY = 30;
    /** A young counts as needy for the choice below these (the hunger line of the day and the middle of the energy ramp). */
    private static final double HUNGRY = 55, TIRED = 50;

    private final YukkuriEntity young, parent;
    private final long started;
    private boolean begun;

    Convoy(YukkuriEntity young, YukkuriEntity parent) {
        this.young = young;
        this.parent = parent;
        this.started = young.level().getGameTime();
    }

    // ---------------------------------------------------------------- the held choice

    /** The young can paddle its own hat out now: fed, rested, a day with no rain or dusk, a floating hat to put on the water. */
    static boolean able(YukkuriEntity young) { return able(young, false); }

    static boolean able(YukkuriEntity young, boolean alreadyAfloat) {
        var life = young.life();
        return ConvoyChoice.canStayAfloat(AbilityModifier.flag(young, AbilityModifier.HAT_BOAT),
                HatProp.usable(young) && (life.custody().worn() || AquaticLife.hat(young) != null),
                AquaticLife.rain(young), AquaticLife.dusk(young.level()), alreadyAfloat,
                life.energy(), life.nutrition(), ENERGY, NUTRITION);
    }

    /** The choice this young holds for this parent hat, or null when it has made none for it. */
    static ConvoyChoice.Choice picked(YukkuriEntity young, PlacedHatEntity parentHat) {
        var held = PICKS.get(young);
        return held != null && held.hat().equals(parentHat.getUUID()) ? held.choice() : null;
    }

    /** The choice for this outing: made once for her hat from the young's own stats, then held (a {@code STAY} caused by a squeeze refusal
     *  reopens once the refusing fact changes, e.g. a young that was mid-hop lands back on the bank). */
    static ConvoyChoice.Choice decide(YukkuriEntity young, PlacedHatEntity parentHat) {
        boolean onBank = AquaticLife.ashore(young) && AquaticLife.jumper(young);
        String refusal = onBank ? parentHat.boardingRefusal(young) : "not_on_the_bank";
        var refusalKind = !onBank ? ConvoyChoice.Refusal.NOT_ON_BANK
                : refusal != null ? ConvoyChoice.Refusal.HULL_REFUSED : ConvoyChoice.Refusal.NONE;
        int riders = parentHat.getPassengers().size();
        var held = PICKS.get(young);
        if (held != null && held.hat().equals(parentHat.getUUID())
                && !ConvoyChoice.reopen(held.choice(), held.refusal(), held.riders(), refusalKind, riders))
            return held.choice();
        var p = young.life().personality();
        var life = young.life();
        double size = young.growthScale() * young.getScale() / HullBounds.youngLimit(parentHat.hullScale() / HullBounds.SCALE);
        boolean needy = life.nutrition() < HUNGRY || life.energy() < TIRED;
        boolean convoyOk = able(young);
        var choice = ConvoyChoice.choose(p.boldness(), p.attachment(), life.energy(), size, needy, convoyOk, refusal == null,
                held == null ? null : held.choice());
        PICKS.put(young, new Pick(parentHat.getUUID(), choice, refusalKind, riders));
        GameplayLog.event(young, "aquatic", "convoy choice choice={} convoy={} squeeze={} convoy_ok={} squeeze_refusal={} boldness={} attachment={} energy={} hat={}",
                choice, String.format(Locale.ROOT, "%.2f", ConvoyChoice.convoyScore(p.boldness(), p.attachment(), life.energy(), size)),
                String.format(Locale.ROOT, "%.2f", ConvoyChoice.squeezeScore(p.boldness(), p.attachment(), life.energy(), needy)), convoyOk,
                refusal, p.boldness(), p.attachment(), Math.round(life.energy()), parentHat.getUUID());
        return choice;
    }

    /** It is going out with her on its own hat and she is afloat aboard hers: what keeps it alongside. */
    static boolean wanted(YukkuriEntity young, YukkuriEntity parent, PlacedHatEntity parentHat) {
        var own = AquaticLife.hat(young);
        boolean ownAfloat = own != null && AquaticLife.aboard(young, own) && AquaticLife.afloat(own);
        return AquaticLife.afloat(parentHat) && AquaticLife.aboard(parent, parentHat)
                && picked(young, parentHat) == ConvoyChoice.Choice.CONVOY && able(young, ownAfloat);
    }

    /** A young of hers she can see paddling its own hat that has fallen behind the furthest leash, or null. */
    static YukkuriEntity straggler(YukkuriEntity parent, PlacedHatEntity parentHat) {
        for (var child : parent.family().headcount().perceivedNow())
            if (alongside(child, parentHat) && behind(child, parentHat)) return child;
        return null;
    }

    static boolean behind(YukkuriEntity young, PlacedHatEntity parentHat) {
        var own = AquaticLife.hat(young);
        return own != null && own.distanceTo(parentHat) > ConvoyChoice.LEASH_MIN + ConvoyChoice.LEASH_SPAN + 1;
    }

    /** What the parent sees: the young riding its own hat afloat alongside her (never reads its private pick). */
    static boolean alongside(YukkuriEntity young, PlacedHatEntity parentHat) {
        var own = AquaticLife.hat(young);
        return own != null && own != parentHat && AquaticLife.aboard(young, own) && AquaticLife.afloat(own);
    }

    // ---------------------------------------------------------------- the intent

    @Override public String id() { return "convoy"; }
    @Override public long deadline() { return started + DEADLINE; }
    @Override public Commitment commitment() { return Commitment.SOFT; }

    @Override public boolean satisfied() {
        var hat = AquaticLife.hat(parent);
        return hat == null || !wanted(young, parent, hat);
    }

    @Override public List<Method> methods() { return List.of(Plan.of("alongside", this::derive)); }

    private List<Supplier<Step>> derive() {
        var parentHat = AquaticLife.hat(parent);
        if (parentHat == null || young.isInWaterOrBubble()) return null;
        var own = AquaticLife.hat(young);
        if (!begun) {
            if (young.nextSpeech(2) > young.level().getGameTime())
                return List.of(() -> new Step.Wait(() -> young.nextSpeech(2) <= young.level().getGameTime(), DEADLINE, null));
            begun = true;
            GameplayLog.event(young, "aquatic", "convoy start mode=convoy parent={} parent_hat={} leash={} from={}", parent.getUUID(), parentHat.getUUID(),
                    String.format(Locale.ROOT, "%.1f", ConvoyChoice.leash(young.life().personality().boldness())), AquaticLife.aboard(young, own) ? "own_hat" : "bank");
            young.speakResolved("convoy_call", 2, spoken -> {
                if (!spoken) return;
                for (var id : young.family().caregiverIds()) {
                    if (id != null && ((net.minecraft.server.level.ServerLevel) young.level()).getEntity(id) instanceof YukkuriEntity listener
                            && Senses.hears(listener, young.getEyePosition(), null, Cue.COMPANION_CALL))
                        listener.component(YukkuriComponents.COMPANION_MEMORY).heard(young, Cue.COMPANION_CALL, parentHat.getUUID());
                }
            });
        }
        if (!AquaticLife.aboard(young, own)) {
            // On the bank: its hat set on the water beside the family's berth and hopped onto, as in its first voyage (SetOut's own launch).
            return AquaticLife.ashore(young) ? List.of(() -> new Step.Sub(new SetOut.Launch(young, deadline(), true))) : null;
        }
        if (!AquaticLife.afloat(own)) return null;
        double limit = ConvoyChoice.leash(young.life().personality().boldness());
        double gap = own.distanceTo(parentHat);
        if (gap > limit + 1) {
            var goal = Waters.around(own, parentHat, 2, (int) Math.floor(limit));
            var route = goal == null ? List.<Vec3>of() : Waters.route(own, goal);
            if (route.isEmpty()) return null;
            Waters.log(own, young, goal, route, id());
            return List.of(() -> new Step.Do(new Paddle(Waters.leg(own, route), ARRIVE)));
        }
        GameplayLog.limited(young, "aquatic", "convoy.leash", 200, "convoy leash distance={} limit={} parent={}",
                () -> new Object[]{String.format(Locale.ROOT, "%.1f", gap), String.format(Locale.ROOT, "%.1f", limit), parent.getUUID()});
        // the wait ends on a condition, never by running out: a spent wait is a failed way (as in Cruise's rest)
        long end = young.level().getGameTime() + WAIT;
        return List.of(() -> new Step.Wait(() -> satisfied() || own.distanceTo(parentHat) > limit + 1 || young.level().getGameTime() >= end, WAIT + 20,
                Behaviors.BOAT_DRIFT));
    }

    @Override public void ended(IntentRunner.Result result) {
        GameplayLog.event(young, "aquatic", "convoy end result={} parent={} ticks={}", result, parent.getUUID(), young.level().getGameTime() - started);
    }
}
