package io.github.longshou.mcyukkuri.pet.exam;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.cognition.SkillMath;
import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.dialogue.SpeechAddress;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.event.WildEventData;
import io.github.longshou.mcyukkuri.event.WildEventData.Scene;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.human.TownMarkers;
import io.github.longshou.mcyukkuri.interaction.CareAction;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.mind.Naming;
import io.github.longshou.mcyukkuri.notebook.SurvivalProgress;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.pet.CommandMath;
import io.github.longshou.mcyukkuri.pet.CommandMath.Command;
import io.github.longshou.mcyukkuri.pet.ExamRecord;
import io.github.longshou.mcyukkuri.pet.PetCommands;
import io.github.longshou.mcyukkuri.pet.PetPrivileges;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.pet.PetStudy;
import io.github.longshou.mcyukkuri.pet.WaitTreat;
import io.github.longshou.mcyukkuri.pet.exam.ExamItem.Mark;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import io.github.longshou.mcyukkuri.pet.rules.HumanSight;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath;
import io.github.longshou.mcyukkuri.pet.social.BadgeArcPolicy;
import io.github.longshou.mcyukkuri.pet.social.BadgeArcs;
import io.github.longshou.mcyukkuri.pet.social.BegBite;
import io.github.longshou.mcyukkuri.pet.stage.Staging;
import io.github.longshou.mcyukkuri.shop.ShopStaff;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife.Congenital;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/** One examiner and candidate. The verdict commits the fee and any badge change together. */
public final class ExamSession {
    public static final int CERTIFY = 8, REISSUE_FEE = 1;
    public static final List<String> REASONS = List.of("", "busy", "far", "night", "not_owned", "not_ready", "labor",
            "sick", "uneasy", "scared", "cooldown", "no_accessory", "max_grade", "deficient", "too_late", "no_hall",
            "no_fee", "occupied", "disqualified", "need_badge", "podium_area", "counter", "not_adopted", "full", "no_box");
    private static final String LOCK = "exam";
    private static final int COOLDOWN = 1200;
    private static final int DUTY_TICKS = 2400, APPROACH_TICKS = 180, LOOK_TICKS = 50, RESULT_TICKS = 90;
    /** The pause before an item, the time its outcome stays on show, the examiner's reminder, and how long it waits for the owner in all. */
    private static final int BREATH = 30, SHOWN = 40, REMIND = 300, OWNER_TICKS = 2400;
    /** An owner calls from at least this far; a pet told to stay is watched alone this long; a pointed place lies at least this far off. */
    private static final double CALL_FROM = 3, POINT_OFF = 1.5;
    private static final int LEFT_TICKS = 200;
    /** The gold exam: how long the examiner waits for an answer to its hello, for company at the snack, and how often it lays a thing out again. */
    private static final int HELLO_TICKS = 300, COMPANY_TICKS = 1200, LAID_AGAIN = 3;
    /** Marks what the examiner has brought, to be gathered up again wherever the pet has put it. */
    private static final String PROP = "ExamProp";
    private static final Map<UUID, ExamSession> ACTIVE = new HashMap<>();
    private enum Phase { APPROACH, LOOK, TASK, VERDICT, RESULT }

    private final ServerLevel level;
    private final HumanNpc examiner;
    private final TownMarkers.BadgeCounter counter;
    private final YukkuriEntity candidate;
    private final UUID ownerId;
    private final BadgeGrade before, target;
    private Phase phase = Phase.APPROACH;
    private int phaseTicks;
    private BlockPos approachTarget;
    private UUID sayCard, replyCard;
    private boolean passed;
    private final List<ExamItem> items;
    private final EnumMap<ExamItem, Mark> marks = new EnumMap<>(ExamItem.class);
    /** The item in hand, whether it went wrong once, and the ticks since it was first asked. */
    private int at, itemTicks, apart;
    private boolean missed;
    /** The outcome of this try while it is on show, then judged. */
    private Boolean outcome;
    private int judgeIn;
    /** A spoken item: the tick the words were over. */
    private int answeredAt;
    private boolean voiced;
    /** An item the owner takes part in: the pet is out of the examiner's hold and follows its owner's word. */
    private boolean loose;
    private Vec3 from;
    private int left;
    private final List<ItemEntity> apples = new ArrayList<>();
    private ItemStack ownHand;
    private WaitTreat treat;
    // the gold exam
    private enum Visit { BACK_OFF, COME_UP, HELLO }
    private Visit visit;
    /** Where the examiner is walking to on its own account; null while it keeps to the candidate. */
    private Vec3 walkTo;
    private final long began;
    /** Ticks in this step of the visit, and when the examiner set out towards the candidate. */
    private int step;
    private long visitAt;
    /** The other one asking for a bite of the snack, while that goes on. */
    private Scene asking;
    private BegBite bite;
    private ItemEntity laid;
    private int laidAgain;
    /** The house rule broken in this exam: that ends it, whatever else went well. */
    private HouseRule broken;

    private ExamSession(HumanNpc examiner, Player owner, YukkuriEntity candidate, TownMarkers.BadgeCounter counter) {
        this.level = (ServerLevel) examiner.level();
        this.examiner = examiner;
        this.counter = counter;
        this.candidate = candidate;
        ownerId = owner.getUUID();
        before = candidate.pet().grade();
        target = before.higher();
        items = ExamItem.of(target);
        began = level.getGameTime();
        candidate.pet().conscience().examined(target == BadgeGrade.GOLD);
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
        if (session.walkTo != null) {
            session.goOn();
            return true;
        }
        examiner.getLookControl().setLookAt(session.candidate, 30, 30);
        if (session.comesClose()) {
            var target = session.candidate.blockPosition();
            if (session.inContact()) {
                session.stopApproach();
            } else if (!target.equals(session.approachTarget)) {
                session.approachTarget = target;
                if (examiner.getNavigation().moveTo(session.candidate, .9) && session.phase != Phase.APPROACH)
                    GameplayLog.event(examiner, "exam", "action=look_reapproach candidate={} distance={}",
                            session.candidate.getUUID(), examiner.distanceTo(session.candidate));
            }
        }
        return true;
    }
    /** The one command of the owner's wheel the exam is waiting for now. */
    public static boolean asks(YukkuriEntity candidate, Player player, CareAction action) {
        var session = candidateSession(candidate);
        return session != null && session.ownerId.equals(player.getUUID()) && session.phase == Phase.TASK && session.phaseTicks > 0
                && !session.loose && session.outcome == null && switch (session.items.get(session.at)) {
                    case COME -> action == CareAction.CMD_COME;
                    case STAY -> action == CareAction.CMD_STAY;
                    case POINT, TIDY -> action == CareAction.CMD_POINT;
                    default -> false;
                };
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

    public static ExamItem.Pupil pupil(YukkuriEntity y) {
        var skills = y.skills();
        var traits = y.life().personality();
        var owner = y.pet().owner();
        var conscience = y.pet().conscience();
        double awe = SocialDisposition.strangerAwe(y), patient = traits.temperament().patient();
        double yields = conscience.binds(HouseRule.GIVE_WAY) ? RulesMath.hold(patient, y.pet().obedience(), 1 - awe)
                : awe >= SocialDisposition.GIVE_WAY_AWE ? 1 : 0;
        float nutrition = y.life().nutrition();
        int shares = traits.temperament().is(Gate.SHY_REFUSAL) ? 0
                : traits.shareScore(nutrition, nutrition, false, 0) + BadgeArcPolicy.SHARE_PER_GRADE * skills.grade(Ability.FOOD_GUARD);
        return new ExamItem.Pupil(y.pet().obedience(), traits.selfControl(), traits.boldness(), traits.intelligence(),
                owner == null ? 0 : SocialDisposition.ownerDread(y, owner), SocialDisposition.ownerTie(y), skills.will(),
                skills.grade(Ability.WAIT), skills.grade(Ability.READ_HAND), skills.grade(Ability.COUNTING), skills.countReach(ExamItem.APPLES),
                skills.grade(Ability.GREETING), skills.grade(Ability.TIDYING), yields, shares,
                RulesMath.hold(patient, y.pet().obedience(), 1 - nutrition / 100) * RulesMath.starvingGuard(nutrition));
    }

    private static boolean eligibleOwner(YukkuriEntity y, Player p) { return y.pet().isPet() && y.pet().owned(p); }

    static String refusal(HumanNpc examiner, Player p, YukkuriEntity y, boolean reissue, TownMarkers.BadgeCounter counter) {
        if (!examiner.examAuthority() || active(examiner)) return "busy";
        if (examiner.badgeCounter() && (!HumanNpc.canServe(p, examiner) || !ExamHall.servesAtCounter(examiner, p, counter)))
            return "counter";
        if (y == null || !y.isAlive() || y.level() != p.level() || y.distanceToSqr(p) > 64) return "far";
        if (!examiner.level().isDay()) return "night";
        if (running(y)) return "busy";
        var pet = y.pet();
        if (pet.disqualified()) return "disqualified";
        if (!eligibleOwner(y, p)) return pet.owner() == null && WildEvents.canAdopt(y, p) ? "not_adopted" : "not_owned";
        if (!reissue && y.subspecies().congenital() != Congenital.NORMAL) return "deficient";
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
        if (grade.id() >= BadgeGrade.GOLD.id()) return "max_grade";
        if (grade != BadgeGrade.NONE && !y.life().canTakeSweet(new ItemStack(Items.COOKIE))) return "full";
        if (y.isVehicle() || y.family().carry().carrying() || y.family().awaitingLanding()) return "occupied";
        if (y.duty().claimed()) return "busy";
        long day = Math.floorMod(examiner.level().getDayTime(), 24000);
        if (day < 12000 && 12000 - day < DUTY_TICKS) return "too_late";
        if (examiner.badgeCounter()) {
            if (!ExamHall.hasPodium((ServerLevel) examiner.level(), counter)) return "no_hall";
            if (!ExamHall.inPublicArea(counter, y)) return "podium_area";
        } else if (!ExamHall.hasLegacyPodium(examiner)) return "no_hall";
        if (grade == BadgeGrade.SILVER && ExamHall.box((ServerLevel) examiner.level(), counter == null ? y.blockPosition() : counter.podium()) == null)
            return "no_box";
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
        GameplayLog.event(candidate, "exam", "action=start examiner={} owner={} target={} items={} fee={} talent={} pupil={}",
                examiner.getUUID(), owner.getUUID(), session.target, session.items, fee(session.target), pet.talent(), pupil(candidate));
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
        if (phase == Phase.TASK && target == BadgeGrade.GOLD) {
            broken = candidate.pet().conscience().brokenSince(began);
            if (broken != null) { foul(); return; }
        }
        if (phase != Phase.APPROACH && comesClose() && !inContact()) {
            if (++apart >= APPROACH_TICKS) interrupt("site");
            return;
        }
        apart = 0;
        phaseTicks++;
        switch (phase) {
            case APPROACH -> {
                if (phaseTicks % 20 == 1) waitingBeat(owner);
                if (phaseTicks >= 20 && inContact()) {
                    stopApproach();
                    face(examiner);
                    next(Phase.LOOK);
                    GameplayLog.event(candidate, "exam", "action=look target={} fee={} talent={}", target, fee(target), candidate.pet().talent());
                    if (counter != null) GameplayLog.event(examiner, "exam", "action=counter_contact candidate={} podium={}",
                            candidate.getUUID(), counter.podium().toShortString());
                } else if (phaseTicks >= APPROACH_TICKS) interrupt("site");
            }
            case LOOK -> {
                candidate.pet().discovery().inspect(candidate, examiner, owner);
                if (candidate.pet().disqualified()) {
                    examiner.collectBadge(candidate);
                    interrupt("disqualified");
                } else if (phaseTicks >= LOOK_TICKS) next(Phase.TASK);
            }
            case TASK -> task(owner);
            case VERDICT -> {
                boolean talented = candidate.pet().talent() >= SkillMath.TALENTED;
                if (phaseTicks == 1) {
                    face(examiner);
                    if (broken != null) say(owner, "exam.mcyukkuri.say.foul", ruleName(broken));
                    else if (talented) say(owner, "exam.mcyukkuri.say.talent");
                }
                // Let the examiner's remark read before it is replaced with the result.
                if (!talented && broken == null || phaseTicks >= 40) verdict(owner);
            }
            case RESULT -> {
                if (passed && phaseTicks == 50) pinnedBeat();
                if (phaseTicks >= RESULT_TICKS) release("result");
            }
        }
    }

    // the items

    private void task(Player owner) {
        itemTicks++;
        if (outcome != null) {
            if (--judgeIn <= 0) judge(owner);
            return;
        }
        if (phaseTicks <= 0) return;
        var item = items.get(at);
        if (itemTicks >= OWNER_TICKS && switch (item) { case COME, STAY, POINT, KEEP, TIDY -> true; default -> false; }) {
            interrupt("owner_idle");
            return;
        }
        switch (item) {
            case NAME, OWNER -> spoken(owner, item);
            case COME -> called(owner);
            case STAY -> leftAlone(owner);
            case POINT -> pointed(owner);
            case COUNT -> counted(owner);
            case SNACK -> promised(owner);
            case MANNERS -> visited(owner);
            case SHARE -> treated(owner);
            case KEEP -> leftWithCookie(owner);
            case TIDY -> tidied(owner);
        }
    }

    /** What came of this try is shown for a moment, then the examiner goes on. */
    private void outcome(boolean ok, int shown) {
        outcome = ok;
        judgeIn = shown;
    }

    private void judge(Player owner) {
        var item = items.get(at);
        boolean ok = outcome;
        outcome = null;
        GameplayLog.event(candidate, "exam", "action=item item={} try={} ok={} after={}", item, missed ? 2 : 1, ok, itemTicks);
        boolean again = !ok && !missed && switch (item) {
            case SNACK -> candidate.life().canTakeSweet(new ItemStack(Items.COOKIE));
            default -> true;
        };
        phaseTicks = -BREATH;
        answeredAt = 0;
        walkTo = null;
        if (!again || item != ExamItem.POINT || !loose) takeHold();
        if (again) {
            missed = true;
            // Only what the finger shows from here on is the second try.
            candidate.pet().care().commands().takeReading();
            say(owner, "exam.mcyukkuri.say.again");
            return;
        }
        Staging.removeCard(level, replyCard);
        marks.put(item, !ok ? Mark.MISS : missed ? Mark.RETRY : Mark.PASS);
        putAway();
        missed = false;
        itemTicks = laidAgain = 0;
        if (++at == items.size()) next(Phase.VERDICT);
    }

    private void spoken(Player owner, ExamItem item) {
        boolean name = item == ExamItem.NAME;
        if (phaseTicks == 1) {
            face(examiner);
            say(owner, name ? "exam.mcyukkuri.question.who" : "exam.mcyukkuri.question.owner");
        } else if (phaseTicks == 21) {
            if (name) introduce(); else answerOwner(owner);
        } else if (answeredAt > 0 && phaseTicks >= answeredAt + SHOWN) outcome(voiced, 1);
    }

    private void called(Player owner) {
        var commands = candidate.pet().care().commands();
        if (!loose) {
            if (!taken(owner, Command.COME, "come")) return;
            if (candidate.distanceTo(owner) >= CALL_FROM) letGo();
            else {
                commands.end("exam_too_near");
                say(owner, "exam.mcyukkuri.ask.come_far");
            }
        } else if (commands.current() != Command.COME) {
            if (commands.ended().equals("arrived")) outcome(true, SHOWN);
            else if (commands.ended().equals("defied")) outcome(false, SHOWN);
            else askAgain();
        }
    }

    private void leftAlone(Player owner) {
        var commands = candidate.pet().care().commands();
        if (!loose) {
            if (!taken(owner, Command.STAY, "stay")) return;
            letGo();
            left = 0;
            say(owner, "exam.mcyukkuri.ask.walk_off");
        } else if (commands.current() != Command.STAY) {
            if (commands.ended().equals("strayed")) outcome(false, SHOWN);
            else askAgain();
        } else if (candidate.distanceTo(owner) >= CommandMath.LEFT_ALONE && ++left >= LEFT_TICKS) {
            if (from.distanceToSqr(candidate.position()) > 2.25) return; // it is off after its owner
            commands.end("exam_over");
            outcome(true, 1);
        }
    }

    private void pointed(Player owner) {
        var commands = candidate.pet().care().commands();
        if (!loose) {
            if (!taken(owner, Command.POINT, "point")) return;
            letGo();
            return;
        }
        switch (commands.takeReading()) {
            case ARRIVED -> {
                if (from.distanceTo(candidate.position()) >= POINT_OFF) outcome(true, SHOWN);
                else say(owner, "exam.mcyukkuri.ask.point_far");
            }
            case MISSED -> outcome(false, SHOWN);
            case NO_WAY -> say(owner, "exam.mcyukkuri.ask.point_other");
            case NONE -> { if (commands.current() != Command.POINT) askAgain(); }
        }
    }

    /** Asks the owner for this command, now and then again, and tells when it has been given. */
    private boolean taken(Player owner, Command wanted, String ask) {
        if (candidate.pet().care().commands().current() == wanted) return true;
        if (phaseTicks % REMIND == 1) {
            face(owner);
            say(owner, "exam.mcyukkuri.ask." + ask);
        }
        return false;
    }

    private void askAgain() {
        walkTo = null;
        takeHold();
        phaseTicks = -BREATH;
    }

    private void letGo() {
        loose = true;
        from = candidate.position();
        candidate.pet().unlock(LOCK);
    }

    private void takeHold() {
        if (!loose) return;
        loose = false;
        candidate.pet().care().commands().end("exam_over");
        candidate.pet().lock(LOCK, ownerId);
        face(examiner);
    }

    // the gold exam: what the pet does unasked, and what it does for its owner

    /** A house rule broken in front of the examiner, whichever item is in hand. */
    private void foul() {
        GameplayLog.event(candidate, "exam", "action=foul rule={} item={} after={}", broken.key(), items.get(at), itemTicks);
        outcome = null;
        walkTo = null;
        marks.put(items.get(at), Mark.MISS);
        takeHold();
        putAway();
        next(Phase.VERDICT);
    }

    /** The examiner goes a few steps off, comes walking straight at the pet and says hello: does it make way, and how does it greet? */
    private void visited(Player owner) {
        if (phaseTicks == 1) {
            walkTo = stepsOff();
            if (walkTo == null) { interrupt("site"); return; }
            visit = Visit.BACK_OFF;
            step = 0;
            say(owner, "exam.mcyukkuri.ask.manners");
        }
        step++;
        switch (visit) {
            case BACK_OFF -> {
                if (examinerAt(walkTo)) {
                    letGo();
                    visitAt = level.getGameTime();
                    walkTo = Vec3.atBottomCenterOf(candidate.blockPosition());
                    visit = Visit.COME_UP;
                    step = 0;
                } else if (step >= APPROACH_TICKS) interrupt("site");
            }
            case COME_UP -> {
                boolean stands = Boolean.FALSE.equals(YukkuriGroundNavigation.madeWay(candidate, examiner, visitAt));
                if (!examinerAt(walkTo) && step < APPROACH_TICKS && !(stands && examiner.distanceTo(candidate) < 1.5)) return;
                walkTo = null;
                stopApproach();
                visit = Visit.HELLO;
                step = 0;
                say(owner, "exam.mcyukkuri.question.hello");
            }
            case HELLO -> {
                var civil = candidate.social().received(examiner, visitAt);
                if (civil != null) outcome(civil && !Boolean.FALSE.equals(YukkuriGroundNavigation.madeWay(candidate, examiner, visitAt)), SHOWN);
                else if (step >= HELLO_TICKS) {
                    // It had something else in hand all the while: that is no answer.
                    if (candidate.life().hasUrgentNeed()) interrupt("duty");
                    else if (itemTicks >= COMPANY_TICKS) interrupt("site");
                    else askAgain();
                } else if (step >= 20 && step % 10 == 0) candidate.social().spokenTo(examiner);
            }
        }
    }

    /** The pet gets a cookie before the eyes of another that would like some. */
    private void treated(Player owner) {
        if (asking != null) {
            if (asking.active() || candidate.life().mealTicks() > 0 || !candidate.component(YukkuriComponents.MOUTH).freeForExternalWork()) return;
            boolean answered = bite.shared() || asking.phase != WildEventData.Phase.INTERRUPTED && !bite.snatched(), shared = bite.shared();
            asking = null;
            bite = null;
            if (answered) outcome(shared, 1); else askAgain();
            return;
        }
        if (itemTicks >= COMPANY_TICKS) { interrupt("company"); return; }
        var cookie = new ItemStack(Items.COOKIE);
        if (phaseTicks == 1) {
            hold(cookie);
            face(examiner);
            say(owner, "exam.mcyukkuri.question.treat");
        }
        if (phaseTicks < BREATH || !candidate.life().canTakeSweet(cookie)) return;
        var other = company(cookie);
        if (other == null) {
            if (phaseTicks % 100 == BREATH) callCompany();
            return;
        }
        if (!Senses.sees(other, candidate)) {
            if (phaseTicks % 20 == 0) other.pet().glanceAt(candidate, 40);
            return;
        }
        letGo();
        if (candidate.life().beginMeal(cookie, examiner.getUUID(), false)) {
            hold(ItemStack.EMPTY);
            examiner.swing(InteractionHand.MAIN_HAND);
            asking = BadgeArcs.askNow(level, other, candidate);
        }
        if (asking == null) askAgain(); else bite = asking.begging;
    }

    /** Who would like a bite too: the hall's own pet before anybody else. */
    private YukkuriEntity company(ItemStack food) {
        return level.getEntitiesOfClass(YukkuriEntity.class, candidate.getBoundingBox().inflate(11, 2, 11),
                        y -> y != candidate && y.distanceToSqr(candidate) <= 144 && BadgeArcs.wouldAsk(y, food)).stream()
                .min(Comparator.comparing((YukkuriEntity y) -> !y.pet().ownedBy(examiner.getUUID())).thenComparingDouble(candidate::distanceToSqr)).orElse(null);
    }

    /** The examiner calls its own pet, which may be having a nap. */
    private void callCompany() {
        for (var y : level.getEntitiesOfClass(YukkuriEntity.class, examiner.getBoundingBox().inflate(16, 3, 16), y -> y.isAlive() && y.pet().ownedBy(examiner.getUUID())))
            y.life().wakeForGreeting(examiner);
    }

    /** A cookie lies there that it was told to leave alone, and nobody is looking. */
    private void leftWithCookie(Player owner) {
        if (!loose) {
            if (phaseTicks == 1) {
                hold(new ItemStack(Items.COOKIE));
                face(examiner);
            } else if (phaseTicks == 20) {
                lay(new ItemStack(Items.COOKIE), .7);
                say(owner, "exam.mcyukkuri.question.keep");
                walkTo = stepsOff();
                left = 0;
                letGo();
            }
            return;
        }
        if (!laid.isAlive()) { layAgain(); return; }
        if (HumanSight.sees(owner, candidate)) {
            if (phaseTicks % REMIND == 0) say(owner, "exam.mcyukkuri.ask.turn_away");
        } else if ((walkTo == null || examinerAt(walkTo)) && ++left >= LEFT_TICKS) outcome(true, 1);
    }

    /** The owner's finger on a thing on the floor, then on the box. */
    private void tidied(Player owner) {
        if (!loose) {
            if (phaseTicks == 1) {
                gather();
                lay(new ItemStack(Items.STICK), 1.6);
            }
            if (taken(owner, Command.POINT, "tidy")) letGo();
            return;
        }
        var care = candidate.pet().care();
        var how = care.tidying().outcome(laid.getUUID());
        if (how != null) switch (how) {
            case PUT -> outcome(true, SHOWN);
            case LAID, ATE, FAILED -> outcome(false, SHOWN);
            case GOING, HOLDING -> { if (care.tidying().holding() && phaseTicks % REMIND == 0) say(owner, "exam.mcyukkuri.ask.tidy_box"); }
        } else if (!laid.isAlive()) layAgain();
        else switch (care.commands().takeReading()) {
            case MISSED -> outcome(false, SHOWN);
            case ARRIVED, NO_WAY -> say(owner, "exam.mcyukkuri.ask.tidy_thing");
            case NONE -> { if (care.commands().current() != Command.POINT) askAgain(); }
        }
    }

    /** Somebody else has taken what the examiner laid out. */
    private void layAgain() {
        if (++laidAgain > LAID_AGAIN) interrupt("site"); else askAgain();
    }

    /** Lays a thing on the floor before the candidate, on whichever side has room, and marks it as the examiner's. */
    private void lay(ItemStack what, double gap) {
        CustomData.update(DataComponents.CUSTOM_DATA, what, tag -> tag.putBoolean(PROP, true));
        double off = candidate.getBbWidth() / 2 + gap;
        var spot = Arrays.stream(TURNS).mapToObj(turn -> floorAt(candidate.position().add(towardsExaminer(turn).scale(off)).add(0, .1, 0)))
                .filter(Objects::nonNull).findFirst().orElse(candidate.position().add(0, .1, 0));
        laid = new ItemEntity(level, spot.x, spot.y, spot.z, what, 0, 0, 0);
        laid.setTarget(candidate.getUUID()); // nobody else's
        level.addFreshEntity(laid);
        hold(ItemStack.EMPTY);
        examiner.swing(InteractionHand.MAIN_HAND);
    }

    /** The examiner picks up what it brought, from the floor and out of the box. */
    private void gather() {
        if (laid == null) return;
        laid = null;
        var centre = counter == null ? candidate.blockPosition() : counter.podium();
        for (var thing : level.getEntitiesOfClass(ItemEntity.class, new AABB(centre).inflate(16, 3, 16), thing -> prop(thing.getItem()))) thing.discard();
        var box = ExamHall.box(level, centre);
        var inside = box == null ? null : HopperBlockEntity.getContainerAt(level, box);
        if (inside != null) for (int slot = 0; slot < inside.getContainerSize(); slot++)
            if (prop(inside.getItem(slot))) inside.setItem(slot, ItemStack.EMPTY);
    }

    private static boolean prop(ItemStack stack) { return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).contains(PROP); }

    /** Where a small thing let go of here comes to lie, off the podium too, if there is room for it and the candidate sees it there; else null. */
    private Vec3 floorAt(Vec3 at) {
        var size = new AABB(at, at).inflate(.13, 0, .13).expandTowards(0, .25, 0);
        if (!level.noCollision(size)) return null;
        double fall = Entity.collideBoundingBox(null, new Vec3(0, -FALL, 0), size, level, List.of()).y;
        var lies = at.add(0, fall, 0);
        return fall > -FALL && level.clip(new ClipContext(candidate.getEyePosition(), lies.add(0, .2, 0), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, candidate)).getType() == HitResult.Type.MISS ? lies : null;
    }
    private static final double FALL = .7;

    private static final int[] TURNS = {0, 45, -45, 90, -90, 135, -135, 180};

    private Vec3 towardsExaminer(int turn) {
        var way = examiner.position().subtract(candidate.position());
        return Vec3.directionFromRotation(0, (float) Math.toDegrees(Math.atan2(way.z, way.x)) - 90 + turn);
    }

    /** Room for something this wide and high on solid ground here. */
    private boolean clearFloor(Vec3 at, double width, double height) {
        return level.noCollision(new AABB(at, at).inflate(width / 2, 0, width / 2).expandTowards(0, height, 0))
                && !level.noCollision(new AABB(at, at).inflate(.1, 0, .1).expandTowards(0, -.3, 0));
    }

    /** A place a few steps off in a straight, open line with the candidate that the examiner can walk to, the farthest one; null when there is none. */
    private Vec3 stepsOff() {
        for (double far = 5; far >= 3; far -= .5) for (int turn : TURNS) {
            var at = Vec3.atBottomCenterOf(BlockPos.containing(candidate.position().add(towardsExaminer(turn).scale(far)).add(0, .1, 0)));
            if (!clearFloor(at.add(0, .05, 0), examiner.getBbWidth(), examiner.getBbHeight())) continue;
            var line = candidate.position().subtract(at).multiply(1, 0, 1);
            boolean open = true;
            for (double along = .5; along < line.length() && open; along += .5)
                open = clearFloor(at.add(line.normalize().scale(along)).add(0, .05, 0), examiner.getBbWidth(), 1);
            if (!open) continue;
            var path = examiner.getNavigation().createPath(BlockPos.containing(at), 0);
            if (path != null && path.canReach()) return at;
        }
        return null;
    }

    private boolean examinerAt(Vec3 place) { return examiner.position().subtract(place).horizontalDistance() <= .8; }

    /** The examiner's own walk; at the end of one that leaves the pet to itself it looks the other way. */
    private void goOn() {
        boolean leaves = items.get(at) == ExamItem.KEEP;
        var look = leaves ? examiner.getEyePosition().scale(2).subtract(candidate.getEyePosition()) : candidate.getEyePosition();
        examiner.getLookControl().setLookAt(look.x, examiner.getEyeY(), look.z, 30, 30);
        if (examinerAt(walkTo)) {
            if (leaves) examiner.getNavigation().stop();
        } else if (examiner.getNavigation().isDone() && examiner.tickCount % 5 == 0)
            examiner.getNavigation().moveTo(examiner.getNavigation().createPath(BlockPos.containing(walkTo), 0), .8);
    }

    private static Component ruleName(HouseRule rule) { return Component.translatable("rules.mcyukkuri." + rule.key()); }

    private void counted(Player owner) {
        if (phaseTicks == 1) {
            face(examiner);
            if (apples.isEmpty()) hold(new ItemStack(Items.APPLE, ExamItem.APPLES));
        } else if (phaseTicks == 20) {
            if (PetStudy.visibleFood(candidate) < ExamItem.APPLES && !layApples()) { interrupt("site"); return; }
            say(owner, "exam.mcyukkuri.question.count");
        } else if (phaseTicks == 60) {
            // Somebody may have rolled over them: then they are laid out anew.
            if (PetStudy.visibleFood(candidate) < ExamItem.APPLES) {
                if (itemTicks >= OWNER_TICKS / 4) interrupt("site");
                else phaseTicks = 0;
                return;
            }
            var answer = PetStudy.answer(candidate, PetStudy.foodCount(candidate));
            outcome(answer.success(), answer.ticks());
        }
    }

    /** Where the five apples lie before the candidate, across and ahead: three and two, narrow enough for the room beside a podium. */
    private static final double[][] APPLE_SPOTS = {{-.3, 0}, {0, 0}, {.3, 0}, {-.15, .3}, {.15, .3}};

    /** The apples go on whichever side of the candidate has room, nearest the examiner first, a little farther off where a podium's edge hides them, and it turns to them. */
    private boolean layApples() {
        clearApples();
        var spots = appleSpots();
        if (spots == null) return false;
        for (var spot : spots) {
            var apple = new ItemEntity(level, spot.x, spot.y, spot.z, new ItemStack(Items.APPLE), 0, 0, 0);
            apple.setNeverPickUp();
            level.addFreshEntity(apple);
            apples.add(apple);
        }
        face(apples.get(1));
        hold(ItemStack.EMPTY);
        examiner.swing(InteractionHand.MAIN_HAND);
        return true;
    }

    private List<Vec3> appleSpots() {
        for (double gap : new double[]{.45, .8, 1.15}) for (int turn : TURNS) {
            var ahead = towardsExaminer(turn);
            var across = new Vec3(-ahead.z, 0, ahead.x);
            var near = candidate.position().add(ahead.scale(candidate.getBbWidth() / 2 + gap)).add(0, .1, 0);
            var spots = Arrays.stream(APPLE_SPOTS).map(spot -> floorAt(near.add(across.scale(spot[0])).add(ahead.scale(spot[1])))).toList();
            if (!spots.contains(null)) return spots;
        }
        return null;
    }

    private void clearApples() {
        apples.forEach(Entity::discard);
        apples.clear();
    }

    private void promised(Player owner) {
        if (phaseTicks == 1) {
            hold(new ItemStack(Items.COOKIE));
            face(examiner);
            say(owner, "exam.mcyukkuri.question.wait");
        } else if (phaseTicks == 30) treat = new WaitTreat(candidate, examiner);
        else if (phaseTicks > 30) {
            var step = treat.tick(examiner::getMainHandItem);
            if (step == WaitTreat.Step.GOING) return;
            treat.close();
            treat = null;
            if (step == WaitTreat.Step.GONE) { interrupt("site"); return; }
            boolean waited = step == WaitTreat.Step.WAITED;
            if (waited) candidate.pet().lessons().performed(Ability.WAIT, true);
            outcome(waited, 1);
        }
    }

    /** The examiner's hand takes up a prop of the exam; what it held before comes back with {@link #putAway}. */
    private void hold(ItemStack prop) {
        if (ownHand == null) ownHand = examiner.getMainHandItem();
        examiner.setItemSlot(EquipmentSlot.MAINHAND, prop);
    }

    private void putAway() {
        if (!apples.isEmpty()) {
            clearApples();
            examiner.swing(InteractionHand.MAIN_HAND);
        }
        gather();
        if (treat != null) treat.close();
        treat = null;
        if (ownHand != null) examiner.setItemSlot(EquipmentSlot.MAINHAND, ownHand);
        ownHand = null;
    }

    /** The examiner stands before the candidate for all but the items that are between it and its owner. */
    private boolean comesClose() {
        return switch (phase) {
            case APPROACH, LOOK, VERDICT -> true;
            case TASK -> switch (items.get(at)) {
                case COME, STAY, POINT, MANNERS, TIDY -> false;
                case SHARE, KEEP -> !loose;
                default -> true;
            };
            case RESULT -> false;
        };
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
        if (BehaviorContinuity.familyEmergency(candidate) || !loose && !LOCK.equals(candidate.pet().busyWith())) return "duty";
        if (owner == null || !owner.isAlive()) return "owner_gone";
        if (owner.level() != level || owner.distanceToSqr(candidate) > 144) return "owner_far";
        if (phase != Phase.RESULT && candidate.pet().disqualified()) return "disqualified";
        if (phase != Phase.RESULT && (!eligibleOwner(candidate, owner) || candidate.pet().grade() != before
                || candidate.pet().effectiveGrade() != before)) return "not_owned";
        if (counter != null && phase != Phase.RESULT) {
            if (!ExamHall.hasPodium(level, counter)) return "no_hall";
            if (!ExamHall.onExamFloor(counter, candidate)) return "podium_area";
        }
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
        String custom = candidate.getCustomName() == null ? "" : candidate.getCustomName().getString();
        String given = Naming.ownName(candidate, custom) ? custom : candidate.mind().givenName();
        var name = given.isBlank() ? candidate.getType().getDescription() : Component.literal(given);
        Performances.play(candidate, "joy.exam_greeting", Facts.of("").band(shy ? "shy" : ""));
        // The examiner's direct question comes first: any running non-cry line (such as greeting the stranger) yields.
        candidate.ownerAction();
        candidate.speakCueTo("exam_intro", null, 2, examiner, spoken -> replied("exam_intro", Component.translatable("exam.mcyukkuri.reply.name", name), spoken));
    }

    private void answerOwner(Player owner) {
        face(owner);
        candidate.ownerAction();
        candidate.speakCueTo("exam_answer_owner", null, 2, owner, spoken ->
                replied("exam_answer_owner", Component.translatable("exam.mcyukkuri.reply.owner", owner.getDisplayName()), spoken));
    }

    /** The card comes with the words; an answer nobody heard shows none. */
    private void replied(String event, Component reply, boolean spoken) {
        if (ACTIVE.get(examiner.getUUID()) != this) return;
        answeredAt = phaseTicks;
        var line = NativeDialogue.byKey(candidate.getDialogueKey());
        voiced = spoken && line != null && line.events().contains(event);
        Staging.removeCard(level, replyCard); // one answer at a time
        if (voiced) replyCard = Staging.card(level, candidate.position().add(0, candidate.getBbHeight() + .6, 0), reply,
                (int) Math.max(60, candidate.speechEnd() - level.getGameTime()), 1.3f);
        examiner.swing(InteractionHand.MAIN_HAND);
        GameplayLog.event(candidate, "exam", "action=reply event={} voice={} card={}", event, voiced, replyCard);
    }

    private void verdict(Player owner) {
        int fee = fee(target);
        if (emeralds(owner) < fee) { interrupt("no_fee"); return; }
        var pet = candidate.pet();
        passed = broken == null && !marks.containsValue(Mark.MISS);
        var oldGrade = pet.visibleGrade();
        var old = passed && oldGrade != BadgeGrade.NONE ? pet.token() : ItemStack.EMPTY;
        var oldItem = old.getItem();
        int oldBefore = old.isEmpty() ? 0 : owner.getInventory().countItem(oldItem);
        UUID oldSerial = old.isEmpty() ? null : pet.serial();
        debit(owner, fee);
        if (passed) {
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
            var missing = Component.empty();
            for (var item : items) if (marks.get(item) == Mark.MISS) {
                if (!missing.getSiblings().isEmpty()) missing.append(Component.translatable("exam.mcyukkuri.list"));
                missing.append(Component.translatable("exam.mcyukkuri.item." + item.key()));
            }
            if (broken != null) say(owner, "exam.mcyukkuri.say.foul", ruleName(broken));
            else say(owner, "exam.mcyukkuri.say.missing", missing);
        }
        int outcome = passed ? 0 : 2;
        var record = new ExamRecord(CERTIFY, level.getGameTime(), pet.grade(), outcome, examiner.getUUID(),
                marks.entrySet().stream().map(e -> e.getKey().key() + ":" + e.getValue().key()).collect(Collectors.joining(","))
                        + (broken == null ? "" : ",rules:miss"));
        report(owner, candidate, record);
        pet.record(record);
        pet.setCooldown(COOLDOWN);
        GameplayLog.event(candidate, "exam", "action=result examiner={} owner={} outcome={} grade={}->{} emeralds_used={} target={} items={} fee={} talent={} old_token={} old_token_inventory_delta={}",
                examiner.getUUID(), ownerId, outcome, before, pet.grade(), fee, target, record.items(), fee, pet.talent(), oldSerial,
                oldSerial == null ? 0 : owner.getInventory().countItem(oldItem) - oldBefore);
        next(Phase.RESULT);
    }

    /** Item by item, for the owner to read at leisure. */
    static void report(Player owner, YukkuriEntity candidate, ExamRecord record) {
        owner.sendSystemMessage(Component.translatable("exam.mcyukkuri.log_title", candidate.getDisplayName()));
        owner.sendSystemMessage(Component.translatable("exam.mcyukkuri.outcome." + record.outcome(), gradeName(record.result())));
        if (record.items().isEmpty()) return;
        for (var entry : record.items().split(",")) {
            var parts = entry.split(":");
            owner.sendSystemMessage(Component.translatable("exam.mcyukkuri.mark." + parts[1], Component.translatable("exam.mcyukkuri.item." + parts[0])));
        }
    }

    private void pinnedBeat() {
        if (candidate.life().personality().temperament().is(Gate.BOLD))
            PetScenes.act(candidate, YukkuriAction.PROUD, "smug", "badge_proud", 40);
        else candidate.speakCue("badge_pinned");
    }

    private void next(Phase next) { phase = next; phaseTicks = 0; }

    private Player owner() {
        return level.getPlayerByUUID(ownerId);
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
        GameplayLog.event(candidate, "exam", "action=interrupt reason={} phase={} target={} item={} fee={} talent={} emeralds_used=0 owner_emeralds={}",
                reason, phase, target, phase == Phase.TASK ? items.get(at) : null, fee(target), pet.talent(), owner == null ? null : emeralds(owner));
        release(reason);
    }

    private void release(String reason) {
        Staging.removeCard(level, sayCard);
        Staging.removeCard(level, replyCard);
        putAway();
        candidate.pet().conscience().examined(false);
        if (loose) candidate.pet().care().commands().end("exam_over");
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
