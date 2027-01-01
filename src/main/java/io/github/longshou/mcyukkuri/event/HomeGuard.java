package io.github.longshou.mcyukkuri.event;

import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.headwear.Recognition;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.life.CareBlock;
import io.github.longshou.mcyukkuri.life.CareBlockEntity;
import io.github.longshou.mcyukkuri.life.ContestPrizes;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.DangerMath;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.pet.social.BadgePraise;
import io.github.longshou.mcyukkuri.settlement.SettlementData;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.ContestOdds;
import io.github.longshou.mcyukkuri.social.Provocation;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Home-guard encounter helper for a kept pet defending her learned home (nest/room) and her master's
 * food bowl (from {@code FixtureBelief}) against perceived intruders (stray, wild, or bandit gang).
 * Driven by {@link HomeTerritoryGoal}; zero separate store, zero passive-clock motor writes.
 */
final class HomeGuard {
    static final double BOWL_GUARD_RADIUS = 3.0;
    static final double BOWL_TOUCH_RADIUS = 2.5;
    static final double ROOM_GUARD_RADIUS = 4.5;
    static final double MASTER_PRESENT_RADIUS = 8.0;
    private static final int REWEIGH_EVERY = 10;
    private static final int CALL_WAIT_TICKS = 120;
    private static final int MAX_GUARD_TICKS = 600;
    private static final int ANSWER_COOLDOWN = 60;
    private static final int SIGN_ALERT_COOLDOWN = 400;
    private static final Map<YukkuriEntity, Long> SIGN_ALERTS = new WeakHashMap<>();

    private final YukkuriEntity body;
    private final BlockPos site;
    private final BlockPos refuge;
    private final BlockPos bowl;
    private final GoTo.Travel refugeTravel;

    private YukkuriEntity lead;
    private HomeGuardMath.Action action;
    private HomeGuardMath.Action lastSpoken;
    private boolean formerlyLost;
    private boolean contested;
    private boolean answered;
    private boolean calledMaster;
    private boolean wasMasterPresent;
    private boolean feedbackOpened;
    private boolean joinedReplan;
    private int elapsed;
    private int callTicks;
    private int nextAnswerAt;
    private boolean done;
    private boolean joined;

    HomeGuard(YukkuriEntity body, BlockPos site, BlockPos refuge, BlockPos bowl, YukkuriEntity lead, GoTo.Travel refugeTravel) {
        this.body = body;
        this.site = site;
        this.refuge = refuge;
        this.bowl = bowl;
        this.lead = lead;
        this.refugeTravel = refugeTravel;
    }

    /** Called via shared hearing when a nearby band scouts, boasts, calls or rustles before rushing in. */
    static void heardBanditSign(YukkuriEntity pet, YukkuriEntity source, BlockPos pos, String kind) {
        if (pet.level().isClientSide || !pet.isAlive() || !pet.pet().isPet() || pet.pet().owner() == null
                || pet.life().isSleeping() || pet.isPanicking() || pet.fleeing() || pet.inert()
                || pet.status().identity().free() || source == pet || Bonds.sameGroupId(pet, source)) return;
        long now = pet.level().getGameTime();
        Long last = SIGN_ALERTS.get(pet);
        if (last != null && now - last < SIGN_ALERT_COOLDOWN) return;
        SIGN_ALERTS.put(pet, now);
        pet.getLookControl().setLookAt(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 30, 30);
        pet.homeTerritory().noticeStand();
        var p = pet.life().personality();
        boolean bold = p.boldness() >= 50 || pet.getVariant() == YukkuriVariant.MYON;
        if (!pet.hasReaction() && pet.life().mealTicks() == 0 && !pet.operations().active()) {
            if (bold) Performances.play(pet, "anger.territory_warn", Facts.of("puff_territory"));
            else Performances.play(pet, "fear.territory_yield", Facts.of("territory_yield_fear"));
        }
        var master = pet.pet().presentOwner();
        boolean ownerNear = master != null && master.isAlive() && Senses.perceives(master, pet, Cue.THREAT_ALARM) != null;
        if (ownerNear && master instanceof Player player) {
            player.displayClientMessage(Component.translatable("pet.mcyukkuri.guard.hear_bandit", pet.getDisplayName()), true);
        }
        GameplayLog.event(pet, "home-guard", "heard bandit sign from={} kind={} at={} ownerNear={} bold={}",
                source.getUUID(), kind, pos.toShortString(), ownerNear, bold);
    }

    /** Passive clock helper: let a pet at home learn stocked bowls she actually sees near her nest. */
    static BlockPos learnAndReadBowl(YukkuriEntity body, BlockPos homeSite) {
        if (!body.pet().isPet() || body.pet().owner() == null) return null;
        var level = body.level();
        var belief = body.component(YukkuriComponents.FIXTURE_BELIEF);
        int r = (int) Math.ceil(DangerMath.HOME_GROUND_RADIUS);
        for (var pos : BlockPos.betweenClosed(homeSite.offset(-r, -2, -r), homeSite.offset(r, 2, r))) {
            if (!level.hasChunkAt(pos)) continue;
            if (level.getBlockEntity(pos) instanceof CareBlockEntity care && care.kind() == CareBlock.Kind.BOWL
                    && Senses.sees(body, pos, Cue.Need.FOOD)) {
                belief.state(care);
            }
        }
        return belief.learnedBowlNear(homeSite, DangerMath.HOME_GROUND_RADIUS, body.pet().owner());
    }

    /** Read-only: whether {@code peer} counts as a perceived intruder against this pet's home or learned bowl. */
    static boolean isIntruder(YukkuriEntity body, BlockPos homeSite, BlockPos bowl, YukkuriEntity peer) {
        if (!body.pet().isPet() || body.pet().owner() == null || peer == body || !peer.isAlive() || peer.isRemoved()
                || peer.profile().dangerToYukkuri() || peer.isPassenger() || !Recognition.recognizes(body, peer)
                || Bonds.careOrMate(body, peer) || Bonds.sameGroupId(body, peer)
                || FamilyNest.sameNest(body, peer) || SocialDisposition.caringContact(body, peer)
                || body.pet().housemate(peer) || body.family().courting(peer)) return false;
        if (peer.fleeing() || visiting(peer)) return false;
        var contact = SocialDisposition.contact(body, peer);
        if (contact.fear() < io.github.longshou.mcyukkuri.social.BondLevels.AFFECTION_FEAR_LIMIT
                && SocialDisposition.toleratesStrangeYoung(body, peer, contact)) return false;
        double dHome = peer.distanceToSqr(Vec3.atCenterOf(homeSite));
        double dBowl = bowl == null ? Double.POSITIVE_INFINITY : peer.distanceToSqr(Vec3.atCenterOf(bowl));
        boolean inside = dHome <= ROOM_GUARD_RADIUS * ROOM_GUARD_RADIUS || dBowl <= BOWL_GUARD_RADIUS * BOWL_GUARD_RADIUS;
        return inside && Senses.sees(body, peer) && body.hasLineOfSight(peer);
    }

    /** Somebody's pet by the look of it: it wears a badge, or its keeper is right there with it. */
    private static boolean visiting(YukkuriEntity peer) {
        if (!peer.pet().isPet()) return false;
        var keeper = peer.pet().presentOwner();
        return peer.pet().visibleGrade() != BadgeGrade.NONE || keeper != null && peer.pet().nearReturningOwner(keeper);
    }

    /** Read-only: nearest perceived intruder around the learned home or bowl, excluding an already-welcomed visitor. */
    static YukkuriEntity findIntruder(YukkuriEntity body, BlockPos homeSite, BlockPos bowl, UUID welcomed) {
        if (!body.pet().isPet() || body.pet().owner() == null) return null;
        var box = new AABB(homeSite).inflate(DangerMath.HOME_GROUND_RADIUS);
        if (bowl != null) box = box.minmax(new AABB(bowl).inflate(BOWL_GUARD_RADIUS + 1.0));
        return body.level().getEntitiesOfClass(YukkuriEntity.class, box,
                        p -> !p.getUUID().equals(welcomed) && isIntruder(body, homeSite, bowl, p))
                .stream().min(Comparator.comparingDouble(body::distanceToSqr)).orElse(null);
    }

    /** General intruder classification so package 3c gang raids share the exact same weighing. */
    static HomeGuardMath.IntruderKind classify(YukkuriEntity peer) {
        var group = peer.settlement().group();
        if (group != null && group.kind == SettlementData.Kind.BANDITS) return HomeGuardMath.IntruderKind.BANDIT;
        return peer.status().identity() == Identity.STRAY ? HomeGuardMath.IntruderKind.STRAY : HomeGuardMath.IntruderKind.WILD;
    }

    private List<YukkuriEntity> perceivedIntruders() {
        var box = new AABB(site).inflate(DangerMath.HOME_GROUND_RADIUS);
        if (bowl != null) box = box.minmax(new AABB(bowl).inflate(BOWL_GUARD_RADIUS + 1.0));
        return body.level().getEntitiesOfClass(YukkuriEntity.class, box, p -> isIntruder(body, site, bowl, p));
    }

    private static double mightOf(YukkuriEntity y) {
        return ContestOdds.might(y.getBbWidth(), y.species().traits().might(), y.body().healthRatio(), y.life().energy());
    }

    private LivingEntity master() {
        return body.pet().presentOwner();
    }

    private boolean masterPresent(LivingEntity m) {
        return m != null && m.isAlive() && body.distanceToSqr(m) <= MASTER_PRESENT_RADIUS * MASTER_PRESENT_RADIUS
                && Senses.sees(body, m);
    }

    private boolean masterHeard(LivingEntity m) {
        return m != null && m.isAlive() && Senses.perceives(m, body, Cue.THREAT_ALARM) != null;
    }

    private HomeGuardMath.Weighing evaluate(List<YukkuriEntity> intruders, LivingEntity m, boolean mPresent) {
        var p = body.life().personality();
        UUID ownerId = body.pet().owner();
        double totalMight = 0.0;
        boolean foodTargeted = false;
        HomeGuardMath.IntruderKind kind = classify(lead);
        for (var peer : intruders) {
            totalMight += mightOf(peer);
            if (bowl != null && peer.distanceToSqr(Vec3.atCenterOf(bowl)) <= BOWL_TOUCH_RADIUS * BOWL_TOUCH_RADIUS) {
                foodTargeted = true;
            }
            if (classify(peer) == HomeGuardMath.IntruderKind.BANDIT) kind = HomeGuardMath.IntruderKind.BANDIT;
        }
        if (bowl != null && lead.distanceToSqr(Vec3.atCenterOf(bowl)) <= BOWL_TOUCH_RADIUS * BOWL_TOUCH_RADIUS) {
            foodTargeted = true;
        }
        var in = new HomeGuardMath.Inputs(
                body.family().adult(),
                body.body().weak() || body.body().mold() > 0,
                body.family().carry().carrying(),
                body.getVariant() == YukkuriVariant.MYON,
                foodTargeted,
                mPresent,
                masterHeard(m),
                formerlyLost,
                body.life().canEat() && body.life().mealTicks() == 0,
                p.boldness(),
                p.friendliness(),
                p.selfControl(),
                p.attachment(),
                body.pet().obedience(),
                p.trust(ownerId),
                SocialDisposition.ownerDread(body, ownerId),
                p.trust(lead.getUUID()),
                p.fear(lead.getUUID()),
                body.life().nutrition(),
                mightOf(body),
                Math.max(0.10, totalMight),
                Math.max(1, intruders.size()),
                kind
        );
        return HomeGuardMath.weigh(in);
    }

    boolean joined() { return joined; }
    YukkuriEntity lead() { return lead; }
    boolean stillValid() {
        return !done && elapsed < MAX_GUARD_TICKS && lead != null && lead.isAlive() && !lead.isRemoved()
                && lead.level() == body.level() && !lead.fleeing()
                && (isIntruder(body, site, bowl, lead) || action == HomeGuardMath.Action.CALL_MASTER && callTicks < CALL_WAIT_TICKS);
    }

    void begin() {
        var m = master();
        wasMasterPresent = masterPresent(m);
        var w = evaluate(perceivedIntruders(), m, wasMasterPresent);
        action = w.choice();
        logWeigh("start", w, perceivedIntruders().size(), wasMasterPresent, masterHeard(m));
        enterAction(action, m);
    }

    void tick() {
        elapsed++;
        var m = master();
        boolean mPresent = masterPresent(m);
        boolean masterJustArrived = mPresent && !wasMasterPresent;
        wasMasterPresent = mPresent;

        if (elapsed % REWEIGH_EVERY == 0 || masterJustArrived) {
            var intruders = perceivedIntruders();
            if (!intruders.isEmpty() && !intruders.contains(lead)) lead = intruders.getFirst();
            var w = evaluate(intruders, m, mPresent);
            if (HomeGuardMath.shouldSwitch(action, w, masterJustArrived, false)) {
                var prev = action;
                action = w.choice();
                GameplayLog.event(body, "home-guard", "mind changed {} -> {} masterArrived={} lost={} fear={} intruder={}",
                        prev, action, masterJustArrived, formerlyLost,
                        body.life().personality().fear(lead.getUUID()), lead.getUUID());
                logWeigh("reweigh", w, intruders.size(), mPresent, masterHeard(m));
                enterAction(action, m);
            }
        }

        switch (action) {
            case BLOCK_PUFF -> tickBlockPuff(m, mPresent);
            case CALL_MASTER -> tickCallMaster(m, mPresent);
            case HIDE -> tickHide();
            case JOIN_MEAL -> tickJoinMeal();
        }
    }

    private void enterAction(HomeGuardMath.Action next, LivingEntity m) {
        SurfaceApproach.halt(body);
        refugeTravel.stop();
        answered = false;
        if (next == HomeGuardMath.Action.CALL_MASTER) {
            callTicks = 0;
            calledMaster = false;
        }
        if (next == HomeGuardMath.Action.JOIN_MEAL) {
            joinedReplan = false;
            openFeedbackOnce(false);
        }
        if (next == HomeGuardMath.Action.HIDE) {
            boolean hasChild = !body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(3),
                    y -> y.isAlive() && body.family().caresFor(y)).isEmpty();
            Performances.play(body, hasChild ? "sad.protect_child_flee" : "fear.territory_yield",
                    Facts.of(hasChild ? "protect_child_flee" : "territory_yield_fear"));
        }
    }

    private void tickBlockPuff(LivingEntity m, boolean mPresent) {
        body.getLookControl().setLookAt(lead, 30, 30);
        var anchor = bowl != null ? Vec3.atCenterOf(bowl) : Vec3.atCenterOf(site);
        var toward = lead.position().subtract(anchor).multiply(1, 0, 1);
        double dist = toward.length();
        if (dist > 0.1) {
            var guardSpot = anchor.add(toward.normalize().scale(Math.min(1.4, dist * 0.5)));
            if (body.position().subtract(guardSpot).horizontalDistanceSqr() > 0.95 * 0.95 && elapsed < 30) {
                SurfaceApproach.walkResult(body, guardSpot, lead, 1.0);
                return;
            }
        }
        SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), lead.position()));

        // Prefer the real shared puff contest so there is a proper winner and loser.
        if (!contested && !body.groupInteraction().active() && !lead.groupInteraction().active()) {
            var intruders = perceivedIntruders();
            int crew = Math.max(0, intruders.size() - 1);
            int defenderPull = 55 + Math.clamp(body.life().personality().trust(body.pet().owner()) / 2, 0, 25)
                    + (body.getVariant() == YukkuriVariant.MYON ? 15 : 0);
            var prize = ContestPrizes.homeGuard(site, defenderPull, crew, this::onContestSettled);
            if (body.groupInteraction().contest(lead, prize)) {
                contested = true;
                GameplayLog.event(body, "home-guard", "puff contest started intruder={} crew={} bowl={}",
                        lead.getUUID(), crew, bowl);
                return;
            }
        }

        // Fallback when contest cannot start (e.g. intruder eating/busy): directed puff + intruder answer.
        if (elapsed >= nextAnswerAt && !answered) {
            answered = true;
            nextAnswerAt = elapsed + ANSWER_COOLDOWN;
            if (Performances.play(body, "anger.territory_puff", Facts.of(lastSpoken == action ? "" : "puff_territory"))) {
                lastSpoken = action;
            }
            Provocation.puffAt(body, lead);
            answerIntruder(lead, mPresent, false);
        }
    }

    private void onContestSettled(YukkuriEntity actor, boolean won) {
        if (actor == body) {
            if (won) {
                GameplayLog.event(body, "home-guard", "puff contest won intruder={}", lead.getUUID());
                openFeedbackOnce(true);
                done = true;
            } else {
                formerlyLost = true;
                body.life().personality().relationshipChanged(lead.getUUID(), 0, 22);
                GameplayLog.event(body, "home-guard", "puff contest lost intruder={} -> reweigh", lead.getUUID());
                var m = master();
                var w = evaluate(perceivedIntruders(), m, masterPresent(m));
                if (HomeGuardMath.shouldSwitch(action, w, false, true)) {
                    action = w.choice();
                    logWeigh("lost_reweigh", w, perceivedIntruders().size(), masterPresent(m), masterHeard(m));
                    enterAction(action, m);
                }
            }
        } else if (!won && actor.isAlive()) {
            answerIntruder(actor, masterPresent(master()), true);
        }
    }

    private void answerIntruder(YukkuriEntity intruder, boolean mPresent, boolean lostPuff) {
        var p = intruder.life().personality();
        var intruders = perceivedIntruders();
        int crew = Math.max(0, intruders.size() - 1);
        var kind = classify(intruder);
        var ans = HomeGuardMath.intruderAnswer(new HomeGuardMath.IntruderInputs(
                p.boldness(),
                p.friendliness(),
                p.fear(body.getUUID()),
                intruder.life().nutrition(),
                mightOf(intruder),
                mightOf(body),
                crew,
                kind,
                mPresent,
                lostPuff,
                intruder.body().weak() || intruder.body().mold() > 0));
        GameplayLog.event(intruder, "home-guard", "intruder answer={} defender={} kind={} lostPuff={} masterPresent={} crew={} nutrition={}",
                ans, body.getUUID(), kind, lostPuff, mPresent, crew, Math.round(intruder.life().nutrition()));
        switch (ans) {
            case FLEE -> {
                Performances.play(intruder, "fear.territory_yield", Facts.of("territory_yield_fear"));
                intruder.fleeFrom(body);
                if (intruder == lead) done = true;
            }
            case BEG -> {
                Performances.play(intruder, "sad.pile_plead", Facts.of("pile_plead_yukkuri").to(body));
                intruder.getLookControl().setLookAt(body, 30, 30);
            }
            case PUFF_BACK -> {
                Performances.play(intruder, "anger.territory_puff", Facts.of(""));
                Provocation.puffAt(intruder, body);
                body.life().personality().relationshipChanged(intruder.getUUID(), 0, 12);
                answered = false;
            }
        }
    }

    private void tickCallMaster(LivingEntity m, boolean mPresent) {
        callTicks++;
        if (m != null && m.isAlive()) body.getLookControl().setLookAt(m, 30, 30);
        else body.getLookControl().setLookAt(lead, 30, 30);
        if (!calledMaster) {
            calledMaster = true;
            boolean heard = masterHeard(m);
            if (Performances.play(body, "fear.pile_call_others", Facts.of("beg_help"))) {
                lastSpoken = action;
            }
            GameplayLog.event(body, "home-guard", "called master={} heard={} intruder={} bowl={}",
                    m == null ? "none" : m.getUUID(), heard, lead.getUUID(), bowl);
            if (heard) {
                if (m instanceof HumanNpc npc) {
                    npc.helpPet(body, lead);
                } else if (m instanceof Player player) {
                    BadgePraise.start(body, player);
                    player.displayClientMessage(Component.translatable("pet.mcyukkuri.guard.call", body.getDisplayName()), true);
                }
                openFeedbackOnce(true);
            }
        }
        if (mPresent) {
            answerIntruder(lead, true, false);
        }
    }

    private void tickHide() {
        body.getLookControl().setLookAt(lead, 30, 30);
        var result = refugeTravel.tick("home_guard_hide", body, Vec3.atBottomCenterOf(refuge), 1.0,
                () -> body.blockPosition().distSqr(refuge) <= 2);
        if (result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST) {
            if (body.blockPosition().distSqr(refuge) > 2) body.fleeFrom(lead);
        }
    }

    private void tickJoinMeal() {
        if (!joinedReplan) {
            joinedReplan = true;
            Performances.play(body, "joy.home_accepted", Facts.of("home_guard_join"));
            GameplayLog.event(body, "home-guard", "joined meal with intruder={} bowl={} nutrition={}",
                    lead.getUUID(), bowl, Math.round(body.life().nutrition()));
            if (bowl != null) body.getLookControl().setLookAt(bowl.getX() + .5, bowl.getY() + .5, bowl.getZ() + .5);
            body.life().replanNow();
            joined = true;
            done = true;
        }
    }

    private void openFeedbackOnce(boolean praiseWorthy) {
        if (feedbackOpened) return;
        feedbackOpened = true;
        body.pet().care().guardFeedback(praiseWorthy);
    }

    void end() {
        refugeTravel.stop();
        SurfaceApproach.stopWalking(body);
        GameplayLog.event(body, "home-guard", "ended action={} intruder={} elapsed={} lost={} done={}",
                action, lead == null ? "none" : lead.getUUID(), elapsed, formerlyLost, done);
    }

    private void logWeigh(String phase, HomeGuardMath.Weighing w, int count, boolean mPresent, boolean mHeard) {
        GameplayLog.event(body, "home-guard",
                "weigh phase={} choice={} block={} call={} hide={} join={} intruder={} count={} kind={} bowl={} masterPresent={} masterHeard={} lost={}",
                phase, w.choice(), round2(w.blockPuff()), round2(w.callMaster()), round2(w.hide()), round2(w.joinMeal()),
                lead.getUUID(), count, classify(lead), bowl, mPresent, mHeard, formerlyLost);
    }

    private static double round2(double v) { return Math.round(v * 100.0) / 100.0; }
}
