package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.action.Await;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.social.RumpDance;
import io.github.longshou.mcyukkuri.social.RumpDancer;
import io.github.longshou.mcyukkuri.social.RumpShow;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.util.Mth;

/**
 * The rump dance seated in her hat boat (user 12-01: 水生种在戴帽和坐帽船两种形态都能摇臀; 水生摇臀夸张些把脸埋进帽子里，屁股更翘朝外):
 * the captain in the hollow of her own steady hull dances where the ground's session cannot run, by the same leisure, house rule and
 * setting facts (DailyLife.seatedDanceWanted / beginSeatedDance, RumpShow): her boredom picks it or a trusted owner's show-rump asks
 * for it; a child on her body (her head, braid or mouth) keeps her from it, young sitting in the hollow or on the brim do not. Turned
 * away from an owner who asked, she plays {@code boat_rump_dance} (boat_toilet's lean, face down in the hollow, rear up over the brim)
 * once or more by her eagerness, rocking the hull a little (HullAfloat). A body without self-control that lets go mid-dance sits back
 * up and relieves itself over the rim by the boat toilet (BoatToilet.loosened), never into the hollow. A child getting on, a hull
 * that stops lying steady or a shy dancer seeing a stranger end it where it is.
 */
final class BoatDance implements Intent {
    private final YukkuriEntity body;
    private final PlacedHatEntity hat;
    private final long started;
    /** Null when the house rule held her back (the dance ends at once). */
    private final RumpShow show;
    private final int shows;
    private int shown;
    /** The roll let her go: she finishes the clip's sit-back, then the boat toilet (its stool over the rim). */
    private boolean loosening;
    private BoatToilet toilet;
    private String ended;

    private BoatDance(YukkuriEntity body, PlacedHatEntity hat) {
        this.body = body;
        this.hat = hat;
        started = body.level().getGameTime();
        show = body.dailyLife().beginSeatedDance();
        shows = Math.max(1, Math.round(RumpDance.sessionTicks(RumpDancer.eagerness(body)) / (float) YukkuriAction.BOAT_RUMP_DANCE.durationTicks()));
        if (show == null) ended = "held";
        else GameplayLog.event(body, "aquatic", "boat_dance start hat={} shows={} asked={} riders={}", hat.getUUID(), shows,
                show.companion() == null ? null : show.companion().getUUID(), hat.getPassengers().size() - 1);
    }

    /** Where a captain dances seated (DomainHooks.seatedLeisure): the hollow of her own hull lying steady afloat. */
    static boolean seat(YukkuriEntity body) {
        var hat = AquaticLife.hat(body);
        return hat != null && hat.owner() == body && AquaticLife.aboard(body, hat) && AquaticLife.afloat(hat) && hat.steady()
                && "cabin".equals(PlayAboard.place(body, hat));
    }

    /** The want, when her own leisure asks for the dance in her seat and nothing of her body's comes first; a dance under way keeps it
     *  (its start spent the leisure, so the ask itself is gone) until it ends by its own facts. */
    static void offer(List<Desire> out, YukkuriEntity body, PlacedHatEntity hat) {
        var life = body.life();
        boolean dancing = Drive.running(body, AquaticGoal.DOMAIN) instanceof BoatDance;
        if (!dancing && (life.isSleeping() || life.mealTicks() > 0 || life.hasUrgentNeed() || !seat(body)
                || !body.dailyLife().seatedDanceWanted())) return;
        out.add(Desire.of(AquaticGoal.DOMAIN, "boat_dance", AquaticGoal.num("dance_want", 40), () -> List.of(hat.getUUID()),
                () -> String.format(Locale.ROOT, "eagerness=%.2f", RumpDancer.eagerness(body)), () -> new BoatDance(body, hat)));
    }

    @Override public String id() { return "boat_dance"; }
    @Override public long deadline() { return started + (long) AquaticGoal.num("dance_deadline", 1200); }
    @Override public boolean satisfied() { return ended != null; }
    @Override public List<Method> methods() { return List.of(Plan.of(id(), this::derive)); }

    private List<Supplier<Step>> derive() {
        // Over (a play ended it, or the stool went over the rim): one empty tick, so the runner reads it satisfied rather than stuck.
        if (ended != null || toilet != null && toilet.satisfied()) {
            if (ended == null) ended = "loosened";
            return List.of(() -> new Step.Wait(() -> true, 1, "boat_dance_over"));
        }
        if (toilet != null) return null;  // the boat toilet found no way out over the rim: she holds it, the dance is not done
        if (loosening) {
            toilet = BoatToilet.loosened(body, hat);
            return List.of(() -> new Step.Sub(toilet));
        }
        return shown == 0 ? List.of(this::turn, this::dance) : List.of(this::dance);
    }

    /** Her rear to the owner who asked (turning in the hollow, as the boat toilet does); alone she dances as she sits, rear to the stern. */
    private Step turn() {
        var to = show.companion();
        if (to == null || !to.isAlive() || to.level() != body.level()) return null;
        float yaw = RumpDance.presentYaw(SurfaceApproach.yaw(body.position(), to.position()));
        return Math.abs(Mth.wrapDegrees(yaw - body.yBodyRot)) <= Face.FACE_ARRIVED ? null : new Step.Do(new Face(yaw));
    }

    /** One play of the clip, shaking every tick (the audience, the rule, the loosening roll): it ends early for a setting fact. */
    private Step dance() {
        int length = YukkuriAction.BOAT_RUMP_DANCE.durationTicks();
        int[] tick = {0};
        return new Step.Do(new Await(() -> {
            tick[0]++;
            String stop = RumpDancer.facts(body).reason();
            if (stop == null && !hat.steady()) stop = "hull_unsteady";
            if (stop == null && !seat(body)) stop = "left_seat";
            if (stop != null) { ended = stop; return true; }
            if (!loosening) {
                if (!show.shake()) { ended = "shy_stranger"; return true; }
                if (show.loosens()) {
                    loosening = true;
                    GameplayLog.event(body, "aquatic", "boat_dance loosened selfControl={} bowel={} chance={} shakes={}",
                            body.life().personality().selfControl(), Math.round(body.life().bowel()),
                            Math.round(show.loosenChance() * 1000) / 1000.0, show.shakes());
                }
            }
            if (tick[0] < length) return false;
            if (!loosening && ++shown >= shows) {
                show.finished();
                ended = "done";
            }
            return true;
        }, length + 10, Behaviors.BOAT_RUMP_DANCE));
    }

    @Override public void ended(IntentRunner.Result result) {
        GameplayLog.event(body, "aquatic", "boat_dance end hat={} result={} reason={} shown={}/{} shakes={}", hat.getUUID(), result, ended,
                shown, shows, show == null ? 0 : show.shakes());
    }
}
