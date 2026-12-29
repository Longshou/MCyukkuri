package io.github.longshou.mcyukkuri.pet.exam;

import io.github.longshou.mcyukkuri.badge.BadgeRequirements;
import io.github.longshou.mcyukkuri.badge.BadgeRequirements.Need;
import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.dialogue.SpeechAddress;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.human.TownMarkers;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.mind.Naming;
import io.github.longshou.mcyukkuri.notebook.SurvivalProgress;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.pet.ExamRecord;
import io.github.longshou.mcyukkuri.pet.PetPrivileges;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.pet.stage.Staging;
import io.github.longshou.mcyukkuri.shop.ShopStaff;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife.Congenital;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/** One examiner and candidate. The verdict commits the fee and any badge change together. */
public final class ExamSession {
    public static final int CERTIFY = 8, REISSUE_FEE = 1;
    public static final List<String> REASONS = List.of("", "busy", "far", "night", "not_owned", "not_ready", "labor",
            "sick", "uneasy", "scared", "cooldown", "no_accessory", "max_grade", "deficient", "too_late", "no_hall",
            "no_fee", "occupied", "disqualified", "need_badge", "podium_area", "counter");
    private static final String LOCK = "exam";
    private static final int COOLDOWN = 1200;
    private static final int DUTY_TICKS = 600, APPROACH_TICKS = 180, LOOK_TICKS = 80, RESULT_TICKS = 90;
    private static final Map<UUID, ExamSession> ACTIVE = new HashMap<>();
    private enum Phase { APPROACH, LOOK, VERDICT, RESULT }

    private final ServerLevel level;
    private final HumanNpc examiner;
    private final TownMarkers.BadgeCounter counter;
    private final YukkuriEntity candidate;
    private final UUID ownerId;
    private final FakePlayer fixtureOwner;
    private final BadgeGrade before, target;
    private Phase phase = Phase.APPROACH;
    private int phaseTicks;
    private BlockPos approachTarget;
    private UUID sayCard, nameCard, ownerCard;
    private boolean passed, askedOwner, ownerAnswering;
    /** The tick of the look at which the candidate's introduction ended and owner question ran (0 until then). */
    private int introducedAt, ownerAskedAt, ownerAnsweredAt;

    private ExamSession(HumanNpc examiner, Player owner, YukkuriEntity candidate, TownMarkers.BadgeCounter counter) {
        this.level = (ServerLevel) examiner.level();
        this.examiner = examiner;
        this.counter = counter;
        this.candidate = candidate;
        ownerId = owner.getUUID();
        fixtureOwner = owner instanceof FakePlayer fake ? fake : null;
        before = candidate.pet().grade();
        target = before.higher();
    }

    public static void reset() { ACTIVE.clear(); }
    public static void stopping(ServerStoppingEvent event) {
        for (var session : List.copyOf(ACTIVE.values()))
            if (session.level.getServer() == event.getServer()) session.interrupt("unload");
    }
    public static void forget(Set<UUID> ids) {
        for (var session : List.copyOf(ACTIVE.values()))
            if (ids.contains(session.examiner.getUUID()) || ids.contains(session.candidate.getUUID()) || ids.contains(session.ownerId))
                session.interrupt("unload");
    }
    private static ExamSession candidateSession(YukkuriEntity candidate) {
        for (var session : ACTIVE.values()) if (session.candidate == candidate) return session;
        return null;
    }
    public static boolean running(YukkuriEntity candidate) { return candidateSession(candidate) != null; }
    public static boolean active(HumanNpc examiner) { return ACTIVE.containsKey(examiner.getUUID()); }
    public static boolean examines(HumanNpc examiner, YukkuriEntity candidate) {
        var session = ACTIVE.get(examiner.getUUID());
        return session != null && session.candidate == candidate;
    }
    /** Run after the examiner's routine has taken MOVE and LOOK from its previous goal. */
    public static boolean steer(HumanNpc examiner) {
        var session = ACTIVE.get(examiner.getUUID());
        if (session == null) return false;
        examiner.getLookControl().setLookAt(session.candidate, 30, 30);
        if (session.phase == Phase.APPROACH || session.phase == Phase.LOOK) {
            var target = session.candidate.blockPosition();
            if (session.inContact()) {
                session.stopApproach();
            } else if (!target.equals(session.approachTarget)) {
                session.approachTarget = target;
                if (examiner.getNavigation().moveTo(session.candidate, .9) && session.phase == Phase.LOOK)
                    GameplayLog.event(examiner, "exam", "action=look_reapproach candidate={} distance={}",
                            session.candidate.getUUID(), examiner.distanceTo(session.candidate));
            }
        }
        return true;
    }
    public static boolean ownerPresent(YukkuriEntity candidate, UUID id) {
        var session = candidateSession(candidate);
        return session != null && session.ownerId.equals(id) && session.owner() != null;
    }

    public static int fee(BadgeGrade target) { return target == BadgeGrade.BRONZE ? 0 : 4; }
    public static int emeralds(Player p) {
        return p.getInventory().items.stream().filter(s -> s.is(Items.EMERALD)).mapToInt(ItemStack::getCount).sum();
    }
    public static void debit(Player p, int amount) {
        for (ItemStack stack : p.getInventory().items) if (stack.is(Items.EMERALD)) {
            int used = Math.min(amount, stack.getCount());
            stack.shrink(used);
            amount -= used;
            if (amount == 0) return;
        }
    }
    public static void giveTo(Player p, ItemStack stack) { if (!p.getInventory().add(stack)) p.drop(stack, false); }

    public static Need firstMissing(BadgeGrade target, YukkuriEntity y) {
        var s = y.skills();
        var t = y.life().personality().temperament();
        return BadgeRequirements.firstMissing(target.id(), new BadgeRequirements.Candidate(
                s.grade(Ability.WAIT), s.grade(Ability.TOILET), s.grade(Ability.FOOD_GUARD), s.grade(Ability.MANNERS),
                s.grade(Ability.GREETING), s.cap(), t.is(Gate.WARM), t.is(Gate.DEVOTED), y.pet().talent(), t.is(Gate.KINDLY)));
    }

    private static boolean eligibleOwner(YukkuriEntity y, Player p) {
        var pet = y.pet();
        return pet.owner() != null ? pet.isPet() && pet.owned(p)
                : pet.grade() == BadgeGrade.NONE
                && y.status().identity() != Identity.WILD_SETTLEMENT && WildEvents.canAdopt(y, p);
    }

    static String refusal(HumanNpc examiner, Player p, YukkuriEntity y, boolean reissue, TownMarkers.BadgeCounter counter) {
        if (!examiner.examAuthority() || active(examiner)) return "busy";
        if (examiner.badgeCounter() && (!HumanNpc.canServe(p, examiner) || !ExamHall.servesAtCounter(examiner, p, counter)))
            return "counter";
        if (y == null || !y.isAlive() || y.level() != p.level() || y.distanceToSqr(p) > 64) return "far";
        if (!examiner.level().isDay()) return "night";
        if (running(y)) return "busy";
        var pet = y.pet();
        if (pet.disqualified()) return "disqualified";
        if (!eligibleOwner(y, p) || reissue && !pet.owned(p)) return "not_owned";
        if (y.isPassenger() || pet.busy() || y.inert()) return "not_ready";
        var grade = pet.grade();
        if (reissue) return grade == BadgeGrade.NONE ? "need_badge" : emeralds(p) < REISSUE_FEE ? "no_fee" : null;
        if (pet.effectiveGrade() != grade) return "not_owned";
        if (y.profile().aquatic() || y.profile().dangerToYukkuri() || !y.profile().petable()) return "not_ready";
        if (y.family().laboring() || y.family().birthDuty()) return "labor";
        if (y.body().mold() > 0 || y.body().toxin() > 0 || y.mind().nonYukkuri()
                || y.getHealth() <= y.getMaxHealth() * .3f) return "sick";
        if (y.mind().unease() >= 60) return "uneasy";
        if (y.life().personality().fear(examiner.getUUID()) >= 50) return "scared";
        if (y.isPanicking() || y.hurtTime > 0 || y.isCommandPlaying() || y.operations().active() || y.life().isSleeping()
                || y.life().mealTicks() > 0 || y.isInWaterOrBubble() || y.isOnFire() || y.life().hasUrgentNeed()) return "not_ready";
        if (pet.cooldown() > 0) return "cooldown";
        if (!y.life().hasAccessory()) return "no_accessory";
        if (grade == BadgeGrade.PLATINUM) return "max_grade";
        if (grade != BadgeGrade.NONE && y.subspecies().congenital() != Congenital.NORMAL) return "deficient";
        if (y.isVehicle() || y.family().carry().carrying() || y.family().awaitingLanding()) return "occupied";
        if (y.duty().claimed()) return "busy";
        long day = Math.floorMod(examiner.level().getDayTime(), 24000);
        if (day < 12000 && 12000 - day < DUTY_TICKS) return "too_late";
        if (examiner.badgeCounter()) {
            if (!ExamHall.hasPodium((ServerLevel) examiner.level(), counter)) return "no_hall";
            if (!ExamHall.inPublicArea(counter, y)) return "podium_area";
        } else if (!ExamHall.hasLegacyPodium(examiner)) return "no_hall";
        if (emeralds(p) < fee(grade.higher())) return "no_fee";
        return null;
    }

    public static String start(HumanNpc examiner, Player owner, YukkuriEntity candidate) {
        return start(examiner, owner, candidate, examiner.badgeCounter() ? ExamHall.counter(examiner) : null);
    }

    static String start(HumanNpc examiner, Player owner, YukkuriEntity candidate, TownMarkers.BadgeCounter counter) {
        var why = refusal(examiner, owner, candidate, false, counter);
        if (why != null) return why;
        var pet = candidate.pet();
        pet.lock(LOCK, owner.getUUID());
        var session = new ExamSession(examiner, owner, candidate, counter);
        ACTIVE.put(examiner.getUUID(), session);
        candidate.setPersistenceRequired();
        GameplayLog.event(candidate, "exam", "action=start examiner={} owner={} target={} need={} fee={} talent={}",
                examiner.getUUID(), owner.getUUID(), session.target, firstMissing(session.target, candidate), fee(session.target), pet.talent());
        if (counter != null) GameplayLog.event(examiner, "exam", "action=counter_depart candidate={} podium={}",
                candidate.getUUID(), counter.podium().toShortString());
        owner.displayClientMessage(Component.translatable("exam.mcyukkuri.started", candidate.getDisplayName()), true);
        return null;
    }

    public static void tick(ServerTickEvent.Post event) {
        for (var session : List.copyOf(ACTIVE.values()))
            if (session.level.getServer() == event.getServer()) session.tick();
    }

    private void tick() {
        var owner = owner();
        var reason = interruption(owner);
        if (reason != null) { interrupt(reason); return; }
        if (phase == Phase.LOOK && !inContact()) {
            if (approachTarget != null && examiner.getNavigation().isDone()) interrupt("site");
            return;
        }
        phaseTicks++;
        switch (phase) {
            case APPROACH -> {
                if (phaseTicks % 20 == 1) {
                    waitingBeat(owner);
                }
                if (phaseTicks >= 20 && inContact()) {
                    stopApproach();
                    face(examiner);
                    next(Phase.LOOK);
                    var need = firstMissing(target, candidate);
                    GameplayLog.event(candidate, "exam", "action=look target={} need={} fee={} talent={}",
                            target, need, fee(target), candidate.pet().talent());
                    if (counter != null) GameplayLog.event(examiner, "exam", "action=counter_contact candidate={} podium={}",
                            candidate.getUUID(), counter.podium().toShortString());
                } else if (phaseTicks >= APPROACH_TICKS) interrupt("site");
            }
            case LOOK -> {
                candidate.pet().discovery().inspect(candidate, examiner, owner);
                if (candidate.pet().disqualified()) {
                    examiner.collectBadge(candidate);
                    interrupt("disqualified");
                    return;
                }
                if (phaseTicks == 10) say(owner, "exam.mcyukkuri.question.who");
                if (phaseTicks == 20) introduce();
                if (phaseTicks == 40) examiner.swing(InteractionHand.MAIN_HAND);
                if (target == BadgeGrade.BRONZE) {
                    if (!askedOwner && introducedAt > 0 && phaseTicks >= Math.max(LOOK_TICKS, introducedAt + 40)) {
                        askedOwner = true;
                        ownerAskedAt = phaseTicks;
                        say(owner, "exam.mcyukkuri.question.owner");
                    } else if (askedOwner && !ownerAnswering && phaseTicks >= ownerAskedAt + 20) {
                        answerOwner(owner);
                    } else if (ownerAnsweredAt > 0 && phaseTicks >= ownerAnsweredAt + 40) {
                        if (candidate.pet().talent() >= BadgeRequirements.TALENT) say(owner, "exam.mcyukkuri.say.talent");
                        next(Phase.VERDICT);
                    }
                } else if (introducedAt > 0 && phaseTicks >= Math.max(LOOK_TICKS, introducedAt + 40)) {
                    if (candidate.pet().talent() >= BadgeRequirements.TALENT) say(owner, "exam.mcyukkuri.say.talent");
                    next(Phase.VERDICT);
                }
            }
            case VERDICT -> {
                // Let the examiner's talent remark read before it is replaced with the result.
                if (candidate.pet().talent() < BadgeRequirements.TALENT || phaseTicks >= 40) verdict(owner);
            }
            case RESULT -> {
                if (passed && phaseTicks == 50) pinnedBeat();
                if (phaseTicks >= RESULT_TICKS) release("result");
            }
        }
    }

    private void stopApproach() {
        examiner.getNavigation().stop();
        approachTarget = null;
    }

    private boolean inContact() {
        return ShopStaff.reaches(examiner, candidate.getEyePosition(), null) && candidate.hasLineOfSight(examiner);
    }

    private String interruption(Player owner) {
        if (candidate.isDeadOrDying()) return "lost";
        if (candidate.level() != level || candidate.isPassenger() || candidate.operations().active()) return "held";
        if (level.getEntity(candidate.getUUID()) != candidate) return "unload";
        if (!examiner.isAlive() || level.getEntity(examiner.getUUID()) != examiner
                || examiner.distanceToSqr(Vec3.atCenterOf(examiner.home())) > 576) return "examiner";
        if (!level.isDay()) return "night";
        if (!candidate.life().hasAccessory()) return "accessory";
        if (candidate.isInWaterOrBubble()) return "water";
        if (candidate.isOnFire()) return "fire";
        if (candidate.hurtTime > 0) return "hurt";
        if (candidate.isPanicking()) return "panic";
        // A family obligation or emergency ends the exam through the shared control decision; the pet lock is the exam's own hold.
        if (BehaviorContinuity.familyEmergency(candidate) || !LOCK.equals(candidate.pet().busyWith())) return "duty";
        if (owner == null || !owner.isAlive()) return "owner_gone";
        if (owner.level() != level || owner.distanceToSqr(candidate) > 144) return "owner_far";
        if (phase != Phase.RESULT && candidate.pet().disqualified()) return "disqualified";
        if (phase != Phase.RESULT && (!eligibleOwner(candidate, owner) || candidate.pet().grade() != before
                || candidate.pet().effectiveGrade() != before)) return "not_owned";
        if (counter != null && phase != Phase.RESULT) {
            if (!ExamHall.hasPodium(level, counter)) return "no_hall";
            if (!ExamHall.inPublicArea(counter, candidate)) return "podium_area";
        }
        if ((phase == Phase.VERDICT || phase == Phase.RESULT) && !inContact()) return "site";
        return null;
    }

    private void waitingBeat(Player owner) {
        var t = candidate.life().personality().temperament();
        Entity look = examiner;
        if (t.is(Gate.TIMID))
            PetScenes.act(candidate, YukkuriAction.TREMBLE, "afraid", phaseTicks == 1 ? "exam_nervous" : "", 20);
        else if (t.is(Gate.BOLD)) PetScenes.act(candidate, YukkuriAction.PROUD, "smug", "", 20);
        else if (t.is(Gate.ATTACHED) && candidate.hasLineOfSight(owner)) {
            look = owner;
            PetScenes.act(candidate, YukkuriAction.IDLE, "teary", "", 20);
        } else PetScenes.act(candidate, YukkuriAction.LOOK_AROUND, "surprise", "", 20);
        face(look);
    }

    private void face(Entity subject) {
        candidate.pet().direct(body -> {
            body.getNavigation().stop();
            body.getLookControl().setLookAt(subject, 30, 30);
        });
    }

    private void introduce() {
        int fear = candidate.life().personality().fear(examiner.getUUID());
        boolean shy = fear > 20 || candidate.mind().unease() >= 50;
        boolean deficient = candidate.subspecies().congenital() != Congenital.NORMAL;
        String custom = candidate.getCustomName() == null ? "" : candidate.getCustomName().getString();
        String given = Naming.ownName(candidate, custom) ? custom : candidate.mind().givenName();
        var name = given.isBlank() ? candidate.getType().getDescription() : Component.literal(given);
        Performances.play(candidate, "joy.exam_greeting", Facts.of("").band(shy ? "shy" : ""));
        // The examiner's direct question comes first: any running non-cry line (such as greeting the stranger) yields.
        candidate.ownerAction();
        candidate.speakCueTo("exam_intro", null, 2, examiner, spoken -> introduced(name, deficient, spoken));
    }

    /** The name card comes with the words, or alone when they could not be said. */
    private void introduced(Component name, boolean deficient, boolean spoken) {
        if (ACTIVE.get(examiner.getUUID()) != this) return;
        introducedAt = phaseTicks;
        var line = NativeDialogue.byKey(candidate.getDialogueKey());
        boolean voice = spoken && (deficient ? candidate.getDialogueKey().equals("dialogue.mcyukkuri.deficient.babble")
                : line != null && line.events().contains("exam_intro"));
        int hold = voice ? (int) Math.max(60, candidate.speechEnd() - level.getGameTime()) : 60;
        var reply = deficient ? Component.translatable("exam.mcyukkuri.reply.sound") : Component.translatable("exam.mcyukkuri.reply.name", name);
        nameCard = Staging.card(level, candidate.position().add(0, candidate.getBbHeight() + .6, 0), reply, hold, 1.3f);
        GameplayLog.event(candidate, "exam", "action=introduce voice={} name_card={}", voice, nameCard);
    }

    private void answerOwner(Player owner) {
        ownerAnswering = true;
        boolean hasOwner = candidate.pet().owner() != null;
        boolean deficient = candidate.subspecies().congenital() != Congenital.NORMAL;
        String event = hasOwner ? "exam_answer_owner" : "exam_answer_owner_becoming";
        SpeechAddress.OwnerTerm term = hasOwner ? SpeechAddress.ownerTerm(candidate.getUUID(), owner.getUUID()) : null;
        face(owner);
        candidate.ownerAction();
        candidate.speakCueTo(event, null, 2, owner, spoken -> ownerAnswered(owner, hasOwner, deficient, event, term, spoken));
    }

    private void ownerAnswered(Player owner, boolean hasOwner, boolean deficient, String event, SpeechAddress.OwnerTerm term, boolean spoken) {
        if (ACTIVE.get(examiner.getUUID()) != this) return;
        ownerAnsweredAt = phaseTicks;
        var line = NativeDialogue.byKey(candidate.getDialogueKey());
        boolean voice = spoken && (deficient ? candidate.getDialogueKey().equals("dialogue.mcyukkuri.deficient.babble")
                : line != null && line.events().contains(event));
        int hold = voice ? (int) Math.max(60, candidate.speechEnd() - level.getGameTime()) : 60;
        var reply = deficient ? Component.translatable("exam.mcyukkuri.reply.sound")
                : Component.translatable(hasOwner ? "exam.mcyukkuri.reply.owner" : "exam.mcyukkuri.reply.owner_becoming", owner.getDisplayName());
        ownerCard = Staging.card(level, candidate.position().add(0, candidate.getBbHeight() + .6, 0), reply, hold, 1.3f);
        examiner.swing(InteractionHand.MAIN_HAND);
        face(owner);
        GameplayLog.event(candidate, "exam", "action=owner_answer owned={} voice={} term={} owner={} owner_card={}",
                hasOwner, voice, term == null ? "none" : term.name().toLowerCase(java.util.Locale.ROOT), owner.getUUID(), ownerCard);
    }

    private void verdict(Player owner) {
        int fee = fee(target);
        if (emeralds(owner) < fee) { interrupt("no_fee"); return; }
        var pet = candidate.pet();
        var need = firstMissing(target, candidate);
        passed = need == null;
        var oldGrade = pet.visibleGrade();
        var old = passed && oldGrade != BadgeGrade.NONE ? pet.token() : ItemStack.EMPTY;
        var oldItem = old.getItem();
        int oldBefore = old.isEmpty() ? 0 : owner.getInventory().countItem(oldItem);
        UUID oldSerial = old.isEmpty() ? null : pet.serial();
        debit(owner, fee);
        if (passed) {
            if (pet.owner() == null) Custody.assign(candidate, owner, Custody.Role.COMPANION);
            pet.issue(target, CERTIFY, examiner.getUUID());
            if (!old.isEmpty()) giveTo(owner, old);
            var families = FamilyData.get(level);
            families.register(candidate);
            families.recordBadge(candidate.getUUID(), target.id(), level.getGameTime());
            switch (target) {
                case BRONZE -> SurvivalProgress.award(owner, "pet_registered");
                case SILVER -> SurvivalProgress.award(owner, "badge_silver");
                case GOLD -> SurvivalProgress.award(owner, "badge_gold");
                case PLATINUM -> SurvivalProgress.award(owner, "badge_platinum");
                case NONE -> throw new IllegalStateException("Certification must award a badge");
            }
            PetPrivileges.note(candidate);
            examiner.swing(InteractionHand.MAIN_HAND);
            Staging.sparkle(level, candidate.position());
            Staging.sound(level, candidate.position(), SoundEvents.EXPERIENCE_ORB_PICKUP, 1.2f);
            PetScenes.act(candidate, YukkuriAction.JOY_JUMP, "sparkle", "exam_pass", 50);
            say(owner, "exam.mcyukkuri.say.pass", gradeName(target));
        } else {
            var t = candidate.life().personality().temperament();
            if (t.is(Gate.TIMID) || t.is(Gate.ATTACHED))
                PetScenes.act(candidate, YukkuriAction.DROOP, "cry", "exam_fail", RESULT_TICKS);
            else if (t.is(Gate.BOLD) || t.is(Gate.HARSH))
                PetScenes.act(candidate, YukkuriAction.PUFF, "puff_open", "request_sulk", RESULT_TICKS);
            else PetScenes.act(candidate, YukkuriAction.DROOP, "teary_frown", "exam_sorry", RESULT_TICKS);
            say(owner, "exam.mcyukkuri.say.missing", Component.translatable("exam.mcyukkuri.need." + need.key()));
        }
        int outcome = passed ? 0 : 2;
        pet.record(new ExamRecord(CERTIFY, level.getGameTime(), pet.grade(), outcome, examiner.getUUID(), passed ? "" : need.key()));
        pet.setCooldown(COOLDOWN);
        GameplayLog.event(candidate, "exam", "action=result examiner={} owner={} outcome={} grade={}->{} emeralds_used={} target={} need={} fee={} talent={} old_token={} old_token_inventory_delta={}",
                examiner.getUUID(), ownerId, outcome, before, pet.grade(), fee, target, need, fee, pet.talent(), oldSerial,
                oldSerial == null ? 0 : owner.getInventory().countItem(oldItem) - oldBefore);
        next(Phase.RESULT);
    }

    private void pinnedBeat() {
        if (candidate.life().personality().temperament().is(Gate.BOLD))
            PetScenes.act(candidate, YukkuriAction.PROUD, "smug", "badge_proud", 40);
        else candidate.speakCue("badge_pinned");
    }

    private void next(Phase next) { phase = next; phaseTicks = 0; }

    private Player owner() {
        return fixtureOwner != null ? fixtureOwner : level.getServer().getPlayerList().getPlayer(ownerId);
    }

    private void interrupt(String reason) {
        if (phase == Phase.RESULT) { release("result"); return; }
        var pet = candidate.pet();
        pet.record(new ExamRecord(CERTIFY, level.getGameTime(), pet.grade(), 4, examiner.getUUID(), ""));
        pet.setCooldown(COOLDOWN);
        var owner = owner();
        if (owner != null) {
            String prefix = REASONS.contains(reason) ? "exam.mcyukkuri.refuse." : "exam.mcyukkuri.interrupt.";
            owner.displayClientMessage(Component.translatable("exam.mcyukkuri.interrupted", Component.translatable(prefix + reason)), false);
        }
        GameplayLog.event(candidate, "exam", "action=interrupt reason={} phase={} target={} need={} fee={} talent={} emeralds_used=0 owner_emeralds={}",
                reason, phase, target, firstMissing(target, candidate), fee(target), pet.talent(), owner == null ? null : emeralds(owner));
        release(reason);
    }

    private void release(String reason) {
        Staging.removeCard(level, sayCard);
        Staging.removeCard(level, nameCard);
        Staging.removeCard(level, ownerCard);
        candidate.pet().unlock(LOCK);
        examiner.getNavigation().stop();
        ACTIVE.remove(examiner.getUUID());
        GameplayLog.event(candidate, "exam", "action=end target={} reason={}", target, reason);
    }

    private void say(Player owner, String key, Object... args) {
        var line = Component.translatable(key, args);
        Staging.removeCard(level, sayCard);
        sayCard = Staging.card(level, examiner.position().add(0, examiner.getBbHeight() + .45, 0), line, 60, 1f);
        owner.displayClientMessage(line, true);
        GameplayLog.event(candidate, "exam", "action=line examiner={} key={}", examiner.getUUID(), key);
    }

    public static Component gradeName(BadgeGrade grade) {
        return Component.translatable("badge.mcyukkuri.profile.grade." + grade.id());
    }
}
