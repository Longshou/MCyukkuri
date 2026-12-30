package io.github.longshou.mcyukkuri.event;

import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.life.Expulsion;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.settlement.ForagePileBlockEntity;
import io.github.longshou.mcyukkuri.social.Provocation;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * One keeper at its own food heap from the moment somebody takes from it until it has looked at what is left; {@link HomeTerritoryGoal}
 * gives it the body. It starts at what it sees, turns to the thief and answers by its own courage ({@link TerritoryResponse}). A bold
 * one shouts, comes nearer a stretch at a time, puffs, presses and drives the thief out, scolds after it and looks its heap over; a
 * thief that will not go it keeps in its eye and presses again from time to time. A
 * timid one wavers between the heap and the thief, pleads, gives ground a step at a time with its face to the thief, and mourns the
 * heap once the thief is gone; only one that is pressed with no ground left runs. A friend hears one complaint. A clever one calls the
 * heap's other keepers first.
 */
final class PileStand {
    private enum Beat { LISTEN, START, TURN, CALL, SHOUT, CLOSE_IN, PUFF, PRESS, DRIVE_OUT, SCOLD, WAVER, PLEAD, WATCH, GIVE_WAY, COMPLAIN, RETURN, LOOK, OVER }

    /** The thief has left once it is this far from the heap or was not seen for a while; the whole matter is forgotten after a time. */
    private static final double GONE = 5;
    private static final int UNSEEN = 100, PATIENCE = 400, LASTS = 2400;
    /** The longest one drive at a thief that gives no way (ticks). */
    private static final int DRIVES = 200;
    /** How long a wavering one looks at the heap or the thief before its eyes go to the other, and the longest a beat waits for its words. */
    private static final int GLANCE = 18, WORDS = 120;
    /** A timid one gives ground to whoever comes this near, one short step each time. */
    private static final double GIVES_WAY = 2.6, STEP_BACK = 1.1, PRESSED = 1.5;

    private final HomeTerritoryGoal goal;
    private final YukkuriEntity body;
    private final BlockPos site;
    /** Called here by another keeper: it does not call in turn. */
    private final boolean called;
    private final long begun;
    private LivingEntity thief;
    private Vec3 lastAt;
    private long seenAt;
    private Beat beat;
    private int ticks, length, watched, away, pleas;
    /** It has seen who is at its heap and weighed itself against it; before that it is neither bold nor timid. */
    private boolean judged;
    private boolean bold, familiar, person, pressing, whimpered, looked;
    private double courage, stopAt;
    private Vec3 back;

    PileStand(HomeTerritoryGoal goal, YukkuriEntity body, BlockPos site, LivingEntity thief, boolean called) {
        this.goal = goal;
        this.body = body;
        this.site = site.immutable();
        this.called = called;
        begun = now();
        about(thief);
        beat = Beat.LISTEN;
    }

    private long now() { return body.level().getGameTime(); }

    private void about(LivingEntity actor) {
        thief = actor;
        person = !(actor instanceof YukkuriEntity);
        seenAt = now();
        lastAt = Vec3.atCenterOf(site);
    }

    boolean over() { return beat == Beat.OVER || now() - begun > LASTS; }
    UUID thief() { return thief.getUUID(); }
    BlockPos site() { return site; }

    /** The same heap is robbed again while it still stands there: a bold one goes on where it left off, a timid one pleads once more. */
    void again(LivingEntity actor) {
        about(actor);
        switch (beat) {
            case WATCH, GIVE_WAY, SCOLD, RETURN, LOOK -> {
                if (familiar) return;
                looked = false;
                if (!judged) enter(Beat.LISTEN);
                else if (bold) { pressing = true; enter(Beat.CLOSE_IN); }
                else if (pleas < 2) enter(Beat.PLEAD);
            }
            default -> { }
        }
    }

    /** The face between two beats: the glare of one that stands, the fright of one that wavers, the worry on the way back to the heap. */
    String activityFace() {
        return switch (beat) {
            case LISTEN -> StateOverrides.activity("pile.listen");
            case TURN, CLOSE_IN, DRIVE_OUT, WATCH, GIVE_WAY, WAVER -> StateOverrides.activity("pile.guard", bold ? "bold" : "");
            case RETURN, LOOK -> StateOverrides.activity("pile.return", bold ? "bold" : "");
            default -> "";
        };
    }

    void tick() {
        boolean seen = Senses.sees(body, thief);
        if (seen) { seenAt = now(); lastAt = thief.position(); }
        ticks++;
        // Its nerve has broken since (a blow it did not stand up to): the act goes with the face.
        if (bold && body.mind().feeling().fears(thief.getUUID())) { bold = pressing = false; enter(Beat.WAVER); }
        // Before declaring a missing thief gone, turn to where it was last seen and sweep behind.
        if (!seen && now() - seenAt > UNSEEN / 2 && checksBehind(beat)) {
            float yaw = SurfaceApproach.yaw(body.position(), lastAt) + (now() - seenAt > UNSEEN * 3 / 4 ? 140 : 0);
            SurfaceApproach.face(body, yaw);
        }
        switch (beat) {
            case LISTEN -> listen(seen);
            case START -> { if (ended()) enter(Beat.TURN); }
            case TURN -> { if (faced(lastAt)) enter(familiar ? Beat.COMPLAIN : !called && others().size() > 0 && clever() ? Beat.CALL : answer()); }
            case CALL -> {
                faced(lastAt);
                if (!ended()) return;
                for (var keeper : others()) keeper.homeTerritory().foodTaken(site, thief, true);
                enter(answer());
            }
            case SHOUT -> { faced(lastAt); if (ended()) enter(gone() ? Beat.SCOLD : Beat.CLOSE_IN); }
            case CLOSE_IN -> closeIn();
            case PUFF -> {
                faced(lastAt);
                // It stays puffed up until it has breath for its next words, so that they come with the stamping and not after it.
                if (!ended() || ticks <= WORDS && body.nextSpeech(2) > now()) return;
                driveOff();
                pressing = true;
                enter(gone() ? Beat.SCOLD : Beat.CLOSE_IN);
            }
            case PRESS -> {
                faced(lastAt);
                if (!ended()) return;
                driveOff();
                enter(gone() ? Beat.SCOLD : Beat.DRIVE_OUT);
            }
            case DRIVE_OUT -> {
                look(lastAt.add(0, thief.getBbHeight() * .7, 0));
                if (gone()) enter(Beat.SCOLD);
                else if (goal.driveOut(thief, courage) || ticks > DRIVES) enter(Beat.WATCH);
            }
            case SCOLD -> { faced(lastAt); if (ended()) enter(Beat.RETURN); }
            case WAVER -> {
                // Its eyes go from the heap to the thief and back while the body is still held by the fright.
                look(ticks / GLANCE % 2 == 0 ? Vec3.atCenterOf(site) : lastAt.add(0, thief.getBbHeight() * .7, 0));
                if (ended()) enter(gone() ? Beat.RETURN : Beat.PLEAD);
            }
            case PLEAD -> { faced(lastAt); if (ended()) enter(Beat.WATCH); }
            case WATCH -> watch();
            case GIVE_WAY -> {
                faced(lastAt);
                if (ticks > 25 || body.position().subtract(back).horizontalDistanceSqr() < .02
                        || !SurfaceApproach.tryStraightStepKeepingFace(body, back, .6)) enter(Beat.WATCH);
            }
            case COMPLAIN -> { faced(lastAt); if (ended()) enter(Beat.OVER); }
            case RETURN -> goBack();
            case LOOK -> lookOver();
            case OVER -> { }
        }
    }

    /** It only heard a noise at the heap: it turns that way, and one with the nerve for it goes to see. */
    private void listen(boolean seen) {
        if (seen) {
            var contact = goal.contact(thief);
            courage = goal.courage(thief);
            familiar = HomeTerritoryGoal.familiar(contact);
            bold = TerritoryResponse.respond(true, false, goal.yieldsTo(courage, thief), person) != TerritoryResponse.Response.YIELD;
            judged = true;
            enter(Beat.START);
            return;
        }
        var heap = heap();
        boolean faced = faced(Vec3.atCenterOf(site));
        if (ticks > PATIENCE || heap == null) { enter(Beat.OVER); return; }
        if (!faced || ticks < 30) return;
        if (body.life().personality().temperament().is(Gate.TIMID) ? ticks > 100 : reached(heap, 1)) enter(Beat.LOOK);
    }

    private Beat answer() { return bold ? Beat.SHOUT : Beat.WAVER; }
    private boolean clever() { return body.life().personality().temperament().is(Gate.CLEVER); }

    private void enter(Beat next) {
        beat = next;
        ticks = length = 0;
        if (next != Beat.CLOSE_IN && next != Beat.RETURN && next != Beat.DRIVE_OUT && next != Beat.GIVE_WAY) SurfaceApproach.halt(body);
        GameplayLog.event(body, "home-claim", "pile stand beat={} target={} site={} bold={} resolve={} distance={}",
                next, thief.getUUID(), site, bold, courage, Math.sqrt(body.distanceToSqr(thief)));
        switch (next) {
            case START -> acted(Performances.play(body, "fear.pile_thief_seen", say("pile_thief_seen")));
            case CALL -> acted(Performances.play(body, bold ? "anger.pile_call_others" : "fear.pile_call_others", say("pile_call_others")));
            case SHOUT -> {
                if (!body.mind().feeling().standsUpTo(thief.getUUID(), body.blockPosition())) {
                    bold = false;
                    enter(Beat.WAVER);
                    return;
                }
                // Food stashed in its cheeks goes out before it opens its mouth.
                body.component(YukkuriComponents.MOUTH).spitForAlarm("pile_guard");
                acted(Performances.play(body, "anger.pile_shout", say(person ? "pile_shout_human" : "pile_shout_yukkuri")));
            }
            // The first stretch takes half of the way, the next one all of it.
            case CLOSE_IN -> stopAt = pressing ? 0 : gap() * .5;
            case PUFF -> {
                if (!Senses.sees(body, thief)) { enter(gone() ? Beat.SCOLD : Beat.WATCH); return; }
                acted(Performances.play(body, "anger.territory_puff", say("")));
                Provocation.puffAt(body, thief);
            }
            case PRESS -> acted(Performances.play(body, "anger.pile_press", say(person ? "pile_press_human" : "pile_press_yukkuri")));
            case SCOLD -> acted(Performances.play(body, "anger.pile_scold_away", say("pile_scold_away")));
            case WAVER -> {
                body.mind().felt(EmotionEvent.FRIGHTENED);
                acted(Performances.play(body, "fear.pile_waver", say("")));
                length = Math.max(length, 3 * GLANCE);
            }
            case PLEAD -> { pleas++; acted(Performances.play(body, "sad.pile_plead", say(person ? "pile_plead_human" : "pile_plead_yukkuri"))); }
            // Driven back from its heap the thief is still about: it stands its ground and stares.
            case WATCH -> { if (bold) acted(Performances.play(body, "anger.pile_watch", say(""))); }
            case GIVE_WAY -> {
                if (!whimpered) body.speakTo("pile_whimper", thief);
                whimpered = true;
            }
            case COMPLAIN -> acted(Performances.play(body, "anger.pile_friend_took", say("pile_friend_took")));
            default -> { }
        }
    }

    private Facts say(String line) { return Facts.of(line).to(thief); }

    /** The beat lasts as long as the clip that was shown for it, a breath when none was. */
    private void acted(boolean shown) { length = shown ? Moments.ticks(body.reactionMoment()) : 20; }

    /** The beat has played: its clip ran out and, for all but the first start, its words have been said. */
    private boolean ended() {
        return ticks >= length && (beat == Beat.START || ticks > WORDS || !body.hasDelayedLine() && now() >= body.speechEnd());
    }

    private void closeIn() {
        body.getLookControl().setLookAt(thief, 30, 30);
        if (gone()) { enter(Beat.SCOLD); return; }
        double near = (body.getBbWidth() + thief.getBbWidth()) * .5 + 1.2;
        var aside = body.position().subtract(lastAt).multiply(1, 0, 1);
        var stand = lastAt.add(aside.lengthSqr() < 1e-4 ? Vec3.ZERO : aside.normalize().scale(near));
        if (gap() <= Math.max(near + .2, stopAt) || ticks > 80
                || SurfaceApproach.walkResult(body, stand, thief, 1) == SurfaceApproach.Result.BLOCKED) enter(pressing ? Beat.PRESS : Beat.PUFF);
    }

    private void watch() {
        boolean faced = faced(lastAt);
        away = gone() ? away + 1 : 0;
        if (away > 30) { enter(bold ? Beat.SCOLD : Beat.RETURN); return; }
        if (!faced || ticks < 15) return;
        if (bold) {
            if (ticks > warnsAgain()) warnAgain();
            return;
        }
        if (++watched > PATIENCE) { enter(Beat.OVER); return; }
        if (gap() < GIVES_WAY) {
            back = behind();
            if (back != null) enter(Beat.GIVE_WAY);
            else if (gap() < PRESSED) {
                GameplayLog.event(body, "home-claim", "pile stand pressed target={} distance={}", thief.getUUID(), gap());
                body.fleeFrom(thief);
            }
        } else if (ticks > 60 && !whimpered) {
            whimpered = true;
            acted(Performances.play(body, "fear.pile_whimper", say("pile_whimper")));
        }
    }

    /** A thief that stands there still is pressed again after 8 to 18 seconds, by how well this one keeps its temper. */
    private int warnsAgain() { return 160 + 2 * body.life().personality().selfControl(); }

    /** The thief will not go: it presses it once more, unless its nerve has left it since. */
    private void warnAgain() {
        courage = goal.courage(thief);
        bold = !goal.yieldsTo(courage, thief);
        pressing = true;
        enter(bold ? Beat.CLOSE_IN : Beat.PLEAD);
    }

    /** One short step that leads away from the thief, best where the heap comes to lie between the two. */
    private Vec3 behind() {
        var from = body.position();
        var off = from.subtract(lastAt).multiply(1, 0, 1);
        if (off.lengthSqr() < 1e-4) return null;
        off = off.normalize().scale(STEP_BACK);
        var heap = Vec3.atBottomCenterOf(site);
        Vec3 best = null;
        double most = .3;
        for (int turn : new int[] {0, 40, -40, 75, -75}) {
            var at = SurfaceApproach.floor(body, from.add(off.yRot((float) Math.toRadians(turn))));
            if (at == null || !SurfaceApproach.clearLastStep(body, at)) continue;
            double gained = flat(at, lastAt) - flat(from, lastAt);
            boolean covered = flat(at, lastAt) > flat(heap, lastAt) && flat(at, heap) < 2
                    && at.subtract(heap).multiply(1, 0, 1).normalize().dot(heap.subtract(lastAt).multiply(1, 0, 1).normalize()) > .7;
            if (gained + (covered ? .5 : 0) > most && gained > 0) { most = gained + (covered ? .5 : 0); best = at; }
        }
        return best;
    }

    private void goBack() {
        if (!gone()) { enter(Beat.WATCH); return; }
        var heap = heap();
        if (heap == null || ticks > 240 || reached(heap, bold ? 1 : .8)) enter(Beat.LOOK);
    }

    /** It stands at the heap, or no way leads nearer. */
    private boolean reached(ForagePileBlockEntity heap, double speed) {
        var walk = SurfaceApproach.walkResult(body, heap.standPoint(body), null, speed);
        return walk == SurfaceApproach.Result.ARRIVED || walk == SurfaceApproach.Result.BLOCKED;
    }

    /** What is left: a bold one that kept some of its food is reassured; the timid one, and whoever lost it all, mourns it. */
    private void lookOver() {
        if (!looked) {
            // The thief is back before it has said a word over its heap, or is seen there only now.
            if (seenAt == now() && !gone()) { enter(judged ? Beat.WATCH : Beat.LISTEN); return; }
            if (!faced(Vec3.atCenterOf(site)) && ticks < 60) return;
            looked = true;
            ticks = 0;
            var heap = heap();
            boolean kept = bold && heap != null && heap.food() > 0;
            if (kept) {
                body.mind().feeling().resolve(EmotionEvent.TREASURE_STOLEN);
                acted(Performances.play(body, "joy.pile_look_after", say("pile_look_after")));
            }
            else acted(Performances.play(body, "sad.pile_mourn", say("pile_mourn")));
        } else if (ended()) {
            if (judged && !bold) body.mind().feeling().wronged(thief.getUUID(), .5f, site);
            enter(Beat.OVER);
        }
    }

    private void driveOff() {
        if (thief instanceof YukkuriEntity peer && Senses.sees(body, peer) && Expulsion.perceived(peer, body)) Expulsion.driveOff(peer, body, site);
    }

    private boolean checksBehind(Beat b) {
        return b == Beat.SHOUT || b == Beat.PUFF || b == Beat.PRESS || b == Beat.DRIVE_OUT
                || b == Beat.WAVER || b == Beat.WATCH || b == Beat.CLOSE_IN;
    }

    private boolean gone() {
        if (!thief.isAlive() || thief.isRemoved() || thief.level() != body.level() || now() - seenAt > UNSEEN) return true;
        double from = flat(lastAt, Vec3.atBottomCenterOf(site));
        return from > GONE || from > 2.5 && thief instanceof YukkuriEntity peer && peer.fleeing() && Senses.sees(body, peer);
    }

    private double gap() { return flat(body.position(), lastAt); }
    private static double flat(Vec3 a, Vec3 b) { return a.subtract(b).horizontalDistance(); }

    private void look(Vec3 at) { body.getLookControl().setLookAt(at.x, at.y, at.z); }

    /** Turns on the spot toward {@code at}; true once the body is there. */
    private boolean faced(Vec3 at) {
        look(at.add(0, at == lastAt ? thief.getBbHeight() * .7 : 0, 0));
        float yaw = SurfaceApproach.yaw(body.position(), at);
        SurfaceApproach.face(body, yaw);
        return Math.abs(Mth.wrapDegrees(yaw - body.yBodyRot)) < 12 || beat == Beat.TURN && ticks > 40;
    }

    private ForagePileBlockEntity heap() {
        return body.level().hasChunkAt(site) && body.level().getBlockEntity(site) instanceof ForagePileBlockEntity heap ? heap : null;
    }

    /** The heap's other keepers within earshot of its call who are not at it already. */
    private List<YukkuriEntity> others() {
        var level = (ServerLevel) body.level();
        var heap = heap();
        if (heap == null) return List.of();
        return Senses.withinReach(level, body.getEyePosition(), Cue.THREAT_ALARM, body).stream()
                .filter(keeper -> heap.ownedBy(level, keeper) && !keeper.homeTerritory().guarding()
                        && Senses.hears(keeper, body.getEyePosition(), null, Cue.THREAT_ALARM)).toList();
    }
}
