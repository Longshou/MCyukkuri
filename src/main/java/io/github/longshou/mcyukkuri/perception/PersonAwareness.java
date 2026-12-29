package io.github.longshou.mcyukkuri.perception;

import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.life.HungryBeg;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.perception.DangerMath;
import io.github.longshou.mcyukkuri.perception.DangerMath.SourceKind;
import io.github.longshou.mcyukkuri.settlement.HomeGround;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.ContactMath;
import io.github.longshou.mcyukkuri.social.Disposition;
import io.github.longshou.mcyukkuri.social.PersonMath;
import io.github.longshou.mcyukkuri.social.PersonMath.Attitude;
import io.github.longshou.mcyukkuri.social.PersonMath.Stage;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.status.PunishmentReaction;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;

import static io.github.longshou.mcyukkuri.social.SocialDisposition.ramp;

/**
 * The person this body has in mind: who it is, where it saw or heard them last ({@link ThreatEvidence}), how used to them it has grown
 * and the attitude it takes ({@link PersonMath}). It judges again at every look, so a person who comes near, rushes, strikes, holds food
 * out or goes changes it. Fear and trust themselves stay in the relation; a pet's own owner is no such person (its owner-fear weight
 * answers them). Read by {@code social/PersonGoal}, which shows it, and by every other want through {@code intent/Drive}.
 */
public final class PersonAwareness {
    /** Out of sight and hearing a person is kept in mind this long at most; a wary body makes sure sooner that they are gone. */
    private static final int MEMORY = 2400;
    /** Ticks between two looks for whom to mind (faster while actively perceiving a nearby person so a short sprint is never missed). */
    private static final int LOOK = 10, ACTIVE_LOOK = 5;
    /** A person coming on faster than a walk (blocks a second) this near is no longer one that does nothing. */
    private static final double RUSH_NEAR = 7;
    /** What is left of its wariness of a person it is angry with. */
    private static final double ANGRY = .5;
    /** Its young count as near the person within this distance (blocks), tapering out by {@link #YOUNG_FADE}. */
    private static final double YOUNG_NEAR = 8, YOUNG_FADE = 12;
    /** Repeat window (ticks) before warning kin again about the same unharmed passer-by in home ground. */
    private static final int HOME_WARN_COOLDOWN = 2400;
    /** A person was perceived a moment ago: the scan's own period and a little slack. */
    private static final int LIVE = LOOK + ThreatEvidence.LIVE_TICKS;
    /** Sent away by somebody it steps back this far (blocks), if it gets to it this soon (ticks). */
    private static final double SENT_ROOM = 5;
    private static final int SENT = 60;
    /** Gone this long (ticks) from talking distance, a person coming near is a new approach. */
    private static final int AWAY = 200;
    /** A person met longer ago than this (ticks) is met whole again; sooner, a small sign does. */
    private static final int AGAIN = 2400;

    /** What an approach still asks of the body: a whole meeting, or only a small sign. */
    public enum Greeting { NONE, MEET, SIGN }
    /** Perceived player who needs a rare 「慢慢来」 comfort and the visible reason ({@code player_tired} or {@code player_angry}). */
    public record ComfortTarget(Player player, String reason) {}

    private final YukkuriEntity body;
    private final ThreatEvidence evidence = new ThreatEvidence();
    private Attitude attitude = Attitude.EASY, rawAttitude = Attitude.EASY;
    private Stage stage = Stage.NOTICED;
    private String reason = "stranger_near";
    private double wary, wish, alert, minded, prevClosing, begCourage = -1;
    private long lookAt, lastLookAt = -1, stirredAt, stageAt = -1, seenAt, quietTicks, quietAt = -1, followingTicks, personAttackReadyAt, rushAt = Long.MIN_VALUE / 2;
    private Greeting greeting = Greeting.NONE;
    private UUID nearId, metId;
    private long nearAt, metAt;
    /** Per-person memories persisted in {@code YukkuriPerson} (cooldown, once-a-day comfort, witnessed mistreatment) plus short runtime fight memory. */
    private final Map<UUID, Long> askCooldowns = new HashMap<>();
    private final Map<UUID, Long> comfortedAt = new HashMap<>();
    private final Map<UUID, Long> sawYukkuriHarmAt = new HashMap<>();
    private final Map<UUID, Long> witnessedFightAt = new HashMap<>();
    private UUID askingFor, pushedBy;
    /** Where this body and the one behind it were at the last look, and whether being followed has been answered. */
    private Vec3 trailSelf, trailOther;
    private boolean trailed, trailAnswered;
    private boolean lastScanFound;
    private YukkuriEntity ward;
    private LivingEntity sentBy;
    private long sentUntil;
    private record HomeSeen(long ticks, long lastAt) {}
    private final Map<UUID, Long> homeWarned = new HashMap<>();
    private final Map<UUID, HomeSeen> homePeacefulSeen = new HashMap<>();

    public PersonAwareness(YukkuriEntity body) { this.body = body; }

    private long now() { return body.level().getGameTime(); }

    /** The person in mind, or null; {@link ThreatEvidence.Fix#live()} only while perceived. */
    public ThreatEvidence.Fix fix() {
        var fix = evidence.fix(now());
        if (fix == null) return null;
        if (fix.perceived() && (fix.live().isRemoved() || fix.live().level() != body.level()))
            return new ThreatEvidence.Fix(fix.id(), fix.at(), fix.seenAt(), null, fix.human(), fix.predator());
        // This record is renewed every LOOK ticks: between two looks the person is still before its eyes if the last scan found them valid.
        var last = evidence.lastPerceived();
        return !fix.perceived() && lastScanFound && last != null
                && last.isAlive() && !last.isRemoved() && last.level() == body.level()
                && !last.isSpectator() && !last.isInvisible() && !body.pet().ownedBy(last.getUUID())
                && now() - seenAt <= LIVE
                ? ThreatEvidence.Fix.of(last, now(), last instanceof HumanNpc, false) : fix;
    }
    public boolean knows(UUID person) { return fix() != null && evidence.knows(person); }
    /** The person is before its eyes or in its ears right now. */
    public boolean perceives(UUID person) { var fix = fix(); return fix != null && fix.perceived() && fix.id().equals(person); }
    public Attitude attitude() { return fix() == null ? Attitude.EASY : attitude; }
    public Stage stage() { return fix() == null ? Stage.NOTICED : stage; }
    public String reason() { return fix() == null ? "stranger_near" : reason; }
    public String harmedKind(UUID person) { return body.danger().offenseOf(person).victimKind(); }
    public boolean canStrikePerson() { return now() >= personAttackReadyAt; }
    public void recordPersonStrike(int cooldownTicks) { personAttackReadyAt = now() + Math.max(1, cooldownTicks); }
    public double wariness() { return wary; }
    /** Wish for contact with the person in mind (0..1), separate from wariness. */
    public double wish() { return fix() == null ? 0 : wish; }
    /** Wariness softened by quiet time beside this person: the single figure read by both {@link PersonMath} and {@link io.github.longshou.mcyukkuri.life.HungryBeg}. */
    public double feltWariness() { return fix() == null ? 0 : wary * (1 - .55 * quiet()); }
    /** How much a person is on its mind, 0-1; every want that needs peace is worth that much less ({@link PersonMath#ease}). */
    public double alert() { return fix() == null ? 0 : alert; }
    /** The most a person was on its mind since it noticed them, 0-1: how much it matters to it whether they are gone. */
    public double minded() { return fix() == null ? 0 : minded; }
    public double room() { return PersonMath.room(wary, quiet(), Disposition.marginScale(knowsHarm(), body.life().personality().temperament())); }
    /** The single settled tone id for the person currently in mind. */
    public String tone() {
        var fix = fix();
        return SocialDisposition.tone(body, fix == null ? null : fix.live(), Disposition.Target.PERSON, false);
    }
    /** How strongly hunger overcomes fear of the person in mind ({@link HungryBeg#weigh}); positive iff begging is warranted. */
    public double begCourage() { return fix() == null ? -1 : begCourage; }
    /** True while very hungry with no food found itself, unharmed, and hunger outweighs fear of this person. */
    public boolean begs() { return fix() != null && !knowsHarm() && begCourage > 0; }
    /** The young it would stand by, or null. */
    public YukkuriEntity ward() { return ward != null && ward.isAlive() ? ward : null; }
    /** Since when the person has done nothing that matters to it. */
    public long stirredAt() { return stirredAt; }
    public double quiet() {
        if (fix() == null) return 0;
        return ramp(quietTicks, 0, settling());
    }
    private int settling() { return PersonMath.settling(body.life().personality().boldness() / 100.0, SocialDisposition.group(body)); }

    private boolean minds() {
        return !body.profile().houseBody() && body.status().identity() != Identity.STOCK
                && !body.settlement().society().slave() && !body.mind().nonYukkuri();
    }

    /** Called on the perception clock while awake. */
    public void look() {
        long now = now();
        if (now < lookAt) return;
        long step = lastLookAt < 0 ? LOOK : Math.clamp(now - lastLookAt, 1, LOOK);
        lastLookAt = now;
        if (!minds()) { lookAt = now + LOOK; evidence.clear(); return; }
        var held = evidence.lastPerceived();
        if (held != null && (held.isSpectator() || held.isInvisible() || body.pet().ownedBy(held.getUUID()))) {
            lookAt = now + LOOK;
            believeGone();
            return;
        }
        var person = noticed(held);
        lookAt = now + (person != null ? ACTIVE_LOOK : LOOK);
        if (person != null) {
            perceive(person, person != held || now - seenAt > MEMORY / 2);
            if (person instanceof Player player) observePlayerCombat(player, now);
        } else {
            lastScanFound = false;
            if (quietAt >= 0) {
                quietTicks = PersonMath.advanceQuiet(quietTicks, now - quietAt, false, settling());
                quietAt = now;
            }
        }
        observeOwnerCombat(now);
        trail(step);
        judge();
        approach(now);
    }

    /** Witness principle: record a player's combat (non-yukkuri) or mistreatment of a yukkuri via shared sight/hearing. */
    public static void playerStruck(AttackEntityEvent event) {
        if (event.isCanceled() || !(event.getEntity().level() instanceof ServerLevel level)) return;
        Player player = event.getEntity();
        if (player.isSpectator() || player.isInvisible() || !(event.getTarget() instanceof LivingEntity target) || !target.isAlive()) return;
        if (target instanceof YukkuriEntity victim) {
            noteSawMistreatment(victim, player.getUUID(), Cue.BLOW);
            return;
        }
        Vec3 blowAt = target.getEyePosition();
        for (var other : level.getEntitiesOfClass(YukkuriEntity.class, player.getBoundingBox().inflate(ContactMath.COMFORT_RANGE))) {
            if (!Senses.awake(other) || !other.person().minds()) continue;
            if (Senses.sees(other, player) || Senses.perceives(other, blowAt, null, Cue.BLOW) != null)
                other.person().noteWitnessedFight(player.getUUID());
        }
    }

    /** Records that {@code playerId} blew, squeezed, or scolded {@code victim} for the victim and every awake witness seeing or hearing it. */
    public static void noteSawMistreatment(YukkuriEntity victim, UUID playerId, Cue cue) {
        if (victim == null || playerId == null || !(victim.level() instanceof ServerLevel level)) return;
        victim.person().noteSawYukkuriHarm(playerId);
        Vec3 at = victim.getEyePosition();
        for (var other : level.getEntitiesOfClass(YukkuriEntity.class, victim.getBoundingBox().inflate(ContactMath.COMFORT_RANGE))) {
            if (other == victim || !Senses.awake(other) || !other.person().minds()) continue;
            if (Senses.sees(other, victim) || Senses.perceives(other, at, null, cue) != null)
                other.person().noteSawYukkuriHarm(playerId);
        }
    }

    public void noteSawYukkuriHarm(UUID playerId) {
        if (playerId == null) return;
        long now = now();
        sawYukkuriHarmAt.put(playerId, now);
        witnessedFightAt.remove(playerId);
        pruneMaps(now);
    }

    public boolean sawYukkuriHarm(UUID playerId) {
        if (playerId == null) return false;
        Long at = sawYukkuriHarmAt.get(playerId);
        return at != null && now() - at < ContactMath.DAY_TICKS;
    }

    public void noteWitnessedFight(UUID playerId) {
        if (playerId == null || sawYukkuriHarm(playerId)) return;
        long now = now();
        witnessedFightAt.put(playerId, now);
        pruneMaps(now);
        if (comfortReady(playerId)) body.drive().urgent();
    }

    /** Witness principle: record real combat against a non-yukkuri (never falls/fire/environment damage). */
    private void observePlayerCombat(Player player, long now) {
        if (!Senses.sees(body, player)) return;
        int hurtMob = player.getLastHurtMobTimestamp();
        int hurtBy = player.getLastHurtByMobTimestamp();
        LivingEntity struck = player.getLastHurtMob();
        LivingEntity attacker = player.getLastHurtByMob();
        boolean hitOther = struck != null && !(struck instanceof YukkuriEntity) && hurtMob > 0 && player.tickCount - hurtMob <= 15;
        boolean hitByOther = attacker != null && !(attacker instanceof YukkuriEntity) && hurtBy > 0 && player.tickCount - hurtBy <= 15;
        if (hitOther || hitByOther) noteWitnessedFight(player.getUUID());
    }

    /** Also watch an own pet's owner for visible combat without adding the owner to stranger {@code fix()}. */
    private void observeOwnerCombat(long now) {
        if (!body.pet().isPet() || body.pet().owner() == null) return;
        Player owner = body.level().getPlayerByUUID(body.pet().owner());
        if (owner == null || !owner.isAlive() || owner.isSpectator() || owner.isInvisible()) return;
        if (body.distanceToSqr(owner) <= ContactMath.COMFORT_RANGE * ContactMath.COMFORT_RANGE)
            observePlayerCombat(owner, now);
    }

    private void pruneMaps(long now) {
        if (askCooldowns.size() > 16) askCooldowns.values().removeIf(until -> now >= until);
        if (comfortedAt.size() > 16) comfortedAt.values().removeIf(at -> now - at >= ContactMath.DAY_TICKS);
        if (sawYukkuriHarmAt.size() > 16) sawYukkuriHarmAt.values().removeIf(at -> now - at >= ContactMath.DAY_TICKS);
        if (witnessedFightAt.size() > 16) witnessedFightAt.values().removeIf(at -> now - at > ContactMath.WITNESS_FIGHT_MEMORY);
    }

    // ---- persistence -------------------------------------------------------------------------------------------------------------

    public void save(CompoundTag root) {
        long now = now();
        askCooldowns.values().removeIf(until -> now >= until);
        comfortedAt.values().removeIf(at -> now - at >= ContactMath.DAY_TICKS);
        sawYukkuriHarmAt.values().removeIf(at -> now - at >= ContactMath.DAY_TICKS);
        if (askCooldowns.isEmpty() && comfortedAt.isEmpty() && sawYukkuriHarmAt.isEmpty()) return;
        CompoundTag tag = new CompoundTag();
        writeMap(tag, "AskCooldowns", "Until", askCooldowns);
        writeMap(tag, "ComfortedAt", "At", comfortedAt);
        writeMap(tag, "SawYukkuriHarm", "At", sawYukkuriHarmAt);
        root.put("YukkuriPerson", tag);
    }

    public void load(CompoundTag root) {
        askCooldowns.clear();
        comfortedAt.clear();
        sawYukkuriHarmAt.clear();
        if (!root.contains("YukkuriPerson", Tag.TAG_COMPOUND)) return;
        CompoundTag tag = root.getCompound("YukkuriPerson");
        readMap(tag, "AskCooldowns", "Until", askCooldowns);
        readMap(tag, "ComfortedAt", "At", comfortedAt);
        readMap(tag, "SawYukkuriHarm", "At", sawYukkuriHarmAt);
    }

    private static void writeMap(CompoundTag tag, String listKey, String timeKey, Map<UUID, Long> map) {
        if (map.isEmpty()) return;
        ListTag list = new ListTag();
        for (var e : map.entrySet()) {
            CompoundTag item = new CompoundTag();
            item.putUUID("Id", e.getKey());
            item.putLong(timeKey, e.getValue());
            list.add(item);
        }
        tag.put(listKey, list);
    }

    private static void readMap(CompoundTag tag, String listKey, String timeKey, Map<UUID, Long> map) {
        for (Tag raw : tag.getList(listKey, Tag.TAG_COMPOUND)) {
            CompoundTag item = (CompoundTag) raw;
            if (item.hasUUID("Id")) map.put(item.getUUID("Id"), item.getLong(timeKey));
        }
    }

    // ---- stray contact requests & once-a-day 「慢慢来」 comfort -----------------------------------------------------------------

    public boolean isAsking(UUID playerId) { return playerId != null && playerId.equals(askingFor); }
    public void setAsking(UUID playerId) { askingFor = playerId; }
    public void clearAsking() { askingFor = null; pushedBy = null; }
    public boolean canAsk(UUID playerId) { return playerId != null && now() >= askCooldowns.getOrDefault(playerId, 0L); }
    public long askReadyAt(UUID playerId) { return playerId == null ? 0L : askCooldowns.getOrDefault(playerId, 0L); }

    /** Records that {@code playerId} refused this stray's request, starting a character-shifted ~1-day cooldown. */
    public void noteRefused(UUID playerId, ContactMath.Refusal refusal) {
        if (playerId == null || body.status().identity() != Identity.STRAY) return;
        long now = now();
        int cooldown = ContactMath.refusalCooldown(refusal, body.life().personality().temperament());
        long next = now + cooldown;
        askCooldowns.merge(playerId, next, Math::max);
        pruneMaps(now);
    }

    /** Called when a moving player physically pushes an asking stray away. */
    public void notePushedBy(Player player) {
        if (player == null || !isAsking(player.getUUID()) || pushedBy != null) return;
        pushedBy = player.getUUID();
        noteRefused(player.getUUID(), ContactMath.Refusal.PUSHED_AWAY);
    }

    public boolean consumePushedRefusal(UUID playerId) {
        if (playerId == null || !playerId.equals(pushedBy)) return false;
        pushedBy = null;
        return true;
    }

    /** Witness-based count of other strays this body can currently see asking {@code playerId}. */
    public int visibleAskers(UUID playerId) {
        if (playerId == null) return 0;
        int count = 0;
        for (var other : body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(12))) {
            if (other != body && other.isAlive() && other.person().isAsking(playerId) && Senses.sees(body, other))
                count++;
        }
        return count;
    }

    public boolean comfortReady(UUID playerId) {
        if (playerId == null) return false;
        Long at = comfortedAt.get(playerId);
        return at == null || now() - at >= ContactMath.DAY_TICKS;
    }

    public void markComforted(UUID playerId) {
        if (playerId == null) return;
        long now = now();
        comfortedAt.put(playerId, now);
        pruneMaps(now);
    }

    /** Visible tired/angry reason for {@code player}, or null. Respects witness principle and never comforts after mistreating yukkuri. */
    public String comfortReason(Player player) {
        if (player == null || !player.isAlive() || player.isSpectator() || player.isInvisible()) return null;
        long now = now();
        Long fought = witnessedFightAt.get(player.getUUID());
        boolean foughtNonYukkuri = fought != null && now - fought <= ContactMath.WITNESS_FIGHT_MEMORY;
        float healthRatio = player.getHealth() / Math.max(1f, player.getMaxHealth());
        int food = player.getFoodData().getFoodLevel();
        return ContactMath.comfortReason(sawYukkuriHarm(player.getUUID()), foughtNonYukkuri, healthRatio, food);
    }

    /** Returns a perceived player (own owner or {@code fix()}) eligible for the rare once-a-day 「慢慢来」 comfort. */
    public ComfortTarget comfortTarget() {
        if (!minds() || body.isPassenger() || body.life().begging()) return null;
        var p = body.life().personality();
        var group = SocialDisposition.group(body);
        if (body.pet().isPet() && body.pet().owner() != null) {
            UUID ownerId = body.pet().owner();
            Player owner = body.level().getPlayerByUUID(ownerId);
            if (owner != null && owner.isAlive() && !owner.isSpectator() && !owner.isInvisible()
                    && body.distanceToSqr(owner) <= ContactMath.COMFORT_RANGE * ContactMath.COMFORT_RANGE
                    && comfortReady(ownerId) && !sawYukkuriHarm(ownerId)
                    && !body.danger().isHostile(ownerId) && !body.mind().feeling().fears(ownerId)
                    && !body.mind().feeling().ragesAt(ownerId) && !body.mind().feeling().disciplined()) {
                String why = comfortReason(owner);
                boolean noticed = "player_angry".equals(why) ? body.hasLineOfSight(owner) : Senses.sees(body, owner);
                double dread = SocialDisposition.ownerDread(body, ownerId);
                if (why != null && noticed && ContactMath.comfortEligible(p.temperament(), group, dread, false, true, dread))
                    return new ComfortTarget(owner, why);
            }
        }
        var fix = fix();
        if (fix == null || !fix.perceived() || !(fix.live() instanceof Player player)) return null;
        UUID pid = player.getUUID();
        if (fix.distance(body) > ContactMath.COMFORT_RANGE || knowsHarm() || !comfortReady(pid) || sawYukkuriHarm(pid)
                || body.mind().feeling().fears(pid) || body.mind().feeling().ragesAt(pid)) return null;
        String why = comfortReason(player);
        if (why == null) return null;
        if (!("player_angry".equals(why) ? body.hasLineOfSight(player) : Senses.sees(body, player))) return null;
        if (!ContactMath.comfortEligible(p.temperament(), group, wary, false, false, 0)) return null;
        return new ComfortTarget(player, why);
    }

    /** A person coming up to talking distance is an approach to answer. One who rushes in or has done harm is answered as that. */
    private void approach(long now) {
        var fix = fix();
        if (fix == null || !fix.perceived() || !Senses.awake(body)) return;
        boolean stayed = fix.id().equals(nearId) && now - nearAt <= AWAY;
        if (fix.distance(body) > (stayed ? PersonMath.NEAR + 2 : PersonMath.NEAR)) return;
        if (!stayed) {
            greeting = fix.id().equals(metId) && now - metAt <= AGAIN ? Greeting.SIGN : Greeting.MEET;
            body.drive().urgent();
        }
        nearId = fix.id();
        nearAt = now;
        if (answeredOtherwise()) greeted();
    }

    /** One who rushes in or has done harm is met by the wariness that calls for, not by a meeting. */
    private boolean answeredOtherwise() { return knowsHarm() || "came_running".equals(reason()); }

    /** The approach still to be answered, while the person is at talking distance. */
    public Greeting greeting() { return now() - nearAt > LIVE || answeredOtherwise() ? Greeting.NONE : greeting; }

    public void greeted() {
        greeting = Greeting.NONE;
        metId = nearId;
        metAt = now();
    }

    /**
     * Following is judged by time: it keeps moving away and they stay close behind, for as long as its temper bears. Standing about,
     * walking past or coming up once adds up to nothing.
     */
    private void trail(long step) {
        var person = lastScanFound ? evidence.lastPerceived() : null;
        var self = body.position();
        var other = person == null ? null : person.position();
        boolean follows = false;
        if (person != null && trailSelf != null
                && body.life().personality().relation(person.getUUID()).closeness() < BondLevels.TRUST_AT_20) {
            var away = self.subtract(other).multiply(1, 0, 1).normalize();
            double pace = 20.0 / step;
            follows = PersonMath.trails(body.distanceTo(person), self.subtract(trailSelf).dot(away) * pace,
                    other.subtract(trailOther).dot(away) * pace);
        }
        trailSelf = person == null ? null : self;
        trailOther = other;
        followingTicks = follows ? followingTicks + step : Math.max(0, followingTicks - step / 2);
        if (followingTicks >= PersonMath.followPatience(body.life().personality().boldness() / 100.0)) trailed = true;
    }

    /** It has been followed long enough to say so, and has not yet. */
    public boolean followed() { return trailed && !trailAnswered && "keeps_following".equals(reason()); }

    public void answerFollowing() { trailAnswered = true; }

    private void forgetTrail() {
        followingTicks = 0;
        trailed = trailAnswered = false;
        trailSelf = trailOther = null;
    }

    /** The one that matters most among those it sees or hears walk: the fear of them against how far they are. */
    private LivingEntity noticed(LivingEntity held) {
        double range = Math.max(Senses.sightRange(body, null), 20.0);
        var persons = new ArrayList<LivingEntity>(body.level().getEntitiesOfClass(HumanNpc.class, body.getBoundingBox().inflate(range, 6, range)));
        for (var player : body.level().players()) if (body.distanceToSqr(player) <= range * range) persons.add(player);
        persons.removeIf(p -> !p.isAlive() || p.isSpectator() || p.isInvisible() || body.pet().ownedBy(p.getUUID()));
        double normalRange = Senses.sightRange(body, null);
        persons.removeIf(p -> body.distanceToSqr(p) > normalRange * normalRange
                && !(HomeGround.inside(body, p.position()) && !HomeGround.isTrustedVisitor(body, p)));
        persons.sort(Comparator.comparingDouble(p -> -(concern(p) + (p == held ? .10 : 0))));
        for (int i = 0; i < Math.min(3, persons.size()); i++) if (perceivesNow(persons.get(i))) return persons.get(i);
        return null;
    }

    private double concern(LivingEntity person) {
        double homeBoost = HomeGround.inside(body, person.position()) && !HomeGround.isTrustedVisitor(body, person) ? .35 : 0;
        double harmBoost = body.danger().offenseOf(person.getUUID()).strength() * .6;
        return (.2 + homeBoost + harmBoost + SocialDisposition.humanAwe(body, person, body.life().personality().relation(person.getUUID()))) / (4 + body.distanceTo(person));
    }

    private boolean perceivesNow(LivingEntity person) {
        double speed = 20 * person.getKnownMovement().horizontalDistance();
        boolean insideHome = HomeGround.inside(body, person.position()) && !HomeGround.isTrustedVisitor(body, person);
        if (insideHome && body.hasLineOfSight(person)) return true;
        // Steps that are not sneaked are heard from about talking distance (wider inside their own home ground).
        double volume = insideHome ? 2.4 : 1.6;
        return Senses.sees(body, person) || !person.isShiftKeyDown() && speed > .63
                && Senses.hears(body, Senses.soundPoint(person), null, Cue.OWNER_STEP, volume);
    }

    private void perceive(LivingEntity person, boolean fresh) {
        long now = now();
        boolean awake = Senses.awake(body);
        var prev = fix();
        boolean same = prev != null && prev.id().equals(person.getUUID());
        boolean continuous = awake && same && lastScanFound && prev.perceived() && now - seenAt <= LIVE;
        if (prev != null && !same) {
            minded = 0;
            rawAttitude = Attitude.EASY;
            stage = Stage.NOTICED;
            stageAt = now;
            prevClosing = 0;
            forgetTrail();
            rushAt = Long.MIN_VALUE / 2;
            reason = body.life().personality().relation(person.getUUID()).closeness() >= BondLevels.TRUST_AT_20
                    && !body.danger().isHostile(person.getUUID()) ? "known_near" : "stranger_near";
        } else if (prev == null) {
            rawAttitude = Attitude.EASY;
            stage = Stage.NOTICED;
            stageAt = now;
            prevClosing = 0;
            forgetTrail();
            rushAt = Long.MIN_VALUE / 2;
            reason = body.life().personality().relation(person.getUUID()).closeness() >= BondLevels.TRUST_AT_20
                    && !body.danger().isHostile(person.getUUID()) ? "known_near" : "stranger_near";
        }
        evidence.perceive(person, now, MEMORY, person instanceof HumanNpc, false, false);
        // Harmless passers-by live in PersonAwareness only; DangerMemory only tracks already-known threats/harmers.
        if (body.danger().knows(person.getUUID()))
            body.danger().recordSighting(person, SourceKind.HUMAN, ThreatEvidence.LIVE_TICKS, awake);
        seenAt = now;
        lastScanFound = awake;
        if (fresh) stir("seen", person);
        else if (awake) {
            long step = quietAt < 0 ? 0 : continuous ? Math.min(now - quietAt, LIVE) : now - quietAt;
            quietTicks = quietAt < 0 ? 0 : PersonMath.advanceQuiet(quietTicks, step, continuous, settling());
            if (continuous && step > 0 && !body.mind().feeling().ragesAt(person.getUUID())
                    && now - body.danger().lastHarmAt(person.getUUID()) >= 200)
                body.danger().easedByQuiet(person.getUUID(), step);
            quietAt = now;
        }
    }

    /** The person did something to be reckoned with: whatever it had grown used to is gone. */
    private void stir(String why, LivingEntity person) {
        stirredAt = now();
        quietTicks = 0;
        quietAt = stirredAt;
        GameplayLog.limited(body, "person", "stir_" + why, 100, "person stirs why={} person={} distance={}", () -> new Object[]{
                why, person.getUUID(), body.distanceTo(person)});
    }

    /** A blow or another harm by {@code person} to {@code victim} (self, kin, friend, known, or stranger): writes into DangerMemory. */
    public void harmed(LivingEntity person, YukkuriEntity victim) {
        harmed(person, victim, 0.5f);
    }

    public void harmed(LivingEntity person, YukkuriEntity victim, float loss) {
        if (!PunishmentReaction.isHuman(person) || body.pet().ownedBy(person.getUUID()) || !minds() || victim == null) return;
        String kind = classifyHarm(victim);
        boolean direct = victim == body;
        if (direct && body.status().identity() == Identity.STRAY) noteRefused(person.getUUID(), ContactMath.Refusal.STRUCK);
        boolean saw = direct || Senses.sees(body, person);
        body.danger().recordHarm(person, SourceKind.HUMAN, loss, kind, direct, saw);
        if (HomeGround.harmAtHome(body, victim.blockPosition())) {
            body.danger().recordHomeHarm(victim.blockPosition(), loss, false);
            if (direct) HomeGround.reportSettlementHarm(body, victim.blockPosition(), loss >= 1.5f ? 2 : 1);
        }
        perceive(person, true);
        String effective = harmedKind(person.getUUID());
        if (!effective.isEmpty()) reason = effective;
        // Strangers watching a blow start wary (calm ones watch or step aside) without downgrading an ongoing retreat.
        stage = "struck_peer".equals(effective) || "struck_known".equals(effective)
                ? (stage.ordinal() > Stage.WARY.ordinal() ? stage : Stage.WARY)
                : Stage.DRAW_BACK;
        stageAt = now();
        judge();
    }

    private String classifyHarm(YukkuriEntity victim) {
        if (victim == body) return "struck_me";
        if (!body.life().canRecognize(victim)) return "struck_peer";
        if (Bonds.careOrMate(body, victim)) return "struck_kin";
        if (body.level() instanceof ServerLevel sl
                && YukkuriWorldData.get(sl).affinity(body.getUUID(), victim.getUUID()) >= BondLevels.AFFINITY_ATTACHED)
            return "struck_friend";
        if (body.life().personality().relation(victim.getUUID()).closeness() >= BondLevels.TRUST_AT_20
                || body.component(YukkuriComponents.COMPANION_MEMORY).together(victim))
            return "struck_known";
        return "struck_peer";
    }

    /** True while this body still remembers harm from the person currently in mind (read from DangerMemory). */
    public boolean knowsHarm() {
        var fix = fix();
        return fix != null && body.danger().isHostile(fix.id());
    }

    /** Warns nearby kin in earshot once per person when an unhabituated stranger stands inside the household or settlement ground. */
    private void warnHomeIntruder(LivingEntity person) {
        long now = now();
        homeWarned.values().removeIf(at -> now - at >= HOME_WARN_COOLDOWN);
        Long last = homeWarned.get(person.getUUID());
        if (last != null && now - last < HOME_WARN_COOLDOWN) return;
        if (homeWarned.size() >= 8) homeWarned.clear();
        homeWarned.put(person.getUUID(), now);
        if (!(body.level() instanceof ServerLevel level)) return;
        GameplayLog.event(body, "person", "stranger in home ground person={} distance={}", person.getUUID(), round(body.distanceTo(person)));
        for (var witness : Senses.witnesses(level, body.getEyePosition(), null, Cue.THREAT_ALARM, body)) {
            var z = witness.body();
            if (z == body || !z.isAlive() || z.pet().ownedBy(person.getUUID())) continue;
            if (!HomeGround.inside(z, person.position())) continue;
            z.person().noteHomeAlert(person);
        }
    }

    /** Heard a kin's warning about a stranger standing in their home or settlement ground. */
    public void noteHomeAlert(LivingEntity person) {
        if (!PunishmentReaction.isHuman(person) || body.pet().ownedBy(person.getUUID()) || !minds()) return;
        if (body.life().isSleeping()) body.life().wakeForAlarm(person, "home_intruder");
        long now = now();
        homeWarned.values().removeIf(at -> now - at >= HOME_WARN_COOLDOWN);
        boolean alreadyWarned = homeWarned.containsKey(person.getUUID());
        homeWarned.put(person.getUUID(), now);
        if (!knows(person.getUUID())) {
            perceive(person, true);
            judge();
        } else if (!alreadyWarned || body.danger().isHostile(person.getUUID())) {
            stir("home_alert", person);
            judge();
        }
    }

    /** Records a sleeper's perception of an approaching person so habituation stays solely in {@link #quiet()}. */
    public void noteApproach(LivingEntity person, boolean startled) {
        if (!PunishmentReaction.isHuman(person) || body.pet().ownedBy(person.getUUID()) || !minds()) return;
        perceive(person, startled || !knows(person.getUUID()));
        judge();
    }

    /** {@code who} (a stranger or its own owner) sent it off: it steps back from them, whatever it thinks of them otherwise. */
    public void sentAway(LivingEntity who) {
        if (!minds()) return;
        if (who != null && body.status().identity() == Identity.STRAY && !body.pet().ownedBy(who.getUUID())) {
            if (isAsking(who.getUUID())) pushedBy = who.getUUID();
            noteRefused(who.getUUID(), ContactMath.Refusal.PUSHED_AWAY);
        }
        sentBy = who;
        sentUntil = now() + SENT;
        body.drive().urgent();
    }
    /** Clears a consumed send-away request without waking the drive again. */
    public void clearSender() { sentBy = null; sentUntil = 0; }
    /** Whoever sent it off a moment ago and is still near it, or null. */
    public LivingEntity sender() {
        return sentBy != null && now() < sentUntil && sentBy.isAlive() && sentBy.level() == body.level() && body.distanceTo(sentBy) < SENT_ROOM ? sentBy : null;
    }

    /** How far the person is inside the room this body wants, 0-1; 0 while it has room enough or takes no such attitude. */
    public double press() {
        var fix = fix();
        double room = room();
        if (fix == null || !fix.perceived() || room <= 0
                || attitude != Attitude.KEEP_OFF && attitude != Attitude.WARY && attitude != Attitude.HESITATE) return 0;
        if (body.life().begging() && !knowsHarm() && !"came_running".equals(reason())) return 0;
        double press = Math.clamp((room - fix.distance(body)) / room, 0, 1);
        // Wary or hesitating bodies stand/hesitate until the person presses well inside their room.
        return (attitude == Attitude.WARY || attitude == Attitude.HESITATE) && press < PersonMath.URGENT_PRESS ? 0 : press;
    }
    /** It wants nothing to do with this person now (including hesitant bodies that still fear them). */
    public boolean shuns(LivingEntity person) {
        return (attitude() == Attitude.KEEP_OFF || attitude() == Attitude.HESITATE) && knows(person.getUUID());
    }
    /** True while this body is keeping off or hesitating fearfully from a person it perceives right now. */
    public boolean shunsPerceived() {
        var fix = fix();
        return fix != null && fix.perceived() && (attitude() == Attitude.KEEP_OFF || attitude() == Attitude.HESITATE);
    }
    /** True while this body is actively afraid of the person it has in mind. */
    public boolean afraid() { return PersonMath.afraid(attitude(), wary, quiet(), press()); }

    /** It looked and listened and found nobody standing right here (lasting harm memory in DangerMemory is never wiped). */
    public void believeGone() {
        evidence.clear();
        reason = "stranger_near";
        lastScanFound = false;
        wary = wish = alert = minded = prevClosing = 0;
        begCourage = -1;
        forgetTrail();
        greeting = Greeting.NONE;
        rushAt = Long.MIN_VALUE / 2;
        quietTicks = 0;
        quietAt = -1;
        stage = Stage.NOTICED;
        stageAt = -1;
        attitude = Attitude.EASY;
        rawAttitude = Attitude.EASY;
    }

    private void judge() {
        var fix = fix();
        if (fix == null) { believeGone(); return; }
        long now = now();
        var p = body.life().personality();
        var relation = p.relation(fix.id());
        double distance = fix.distance(body);
        var person = fix.live();
        boolean urgent = knowsHarm() || body.mind().feeling().ragesAt(fix.id());
        boolean rushing = false;
        if (person != null) {
            double closing = SocialDisposition.closingSpeed(body, person);
            double personSpeed = 20 * person.getKnownMovement().horizontalDistance();
            rushing = distance < RUSH_NEAR && Disposition.isApproachRush(closing, prevClosing, personSpeed);
            // One that stood up to them does not cringe from them the moment after.
            wary = SocialDisposition.humanWariness(body, person, relation, prevClosing) * (body.mind().feeling().ragesAt(fix.id()) ? ANGRY : 1);
            var offense = body.danger().offenseOf(fix.id());
            if (offense.active() && !body.mind().feeling().ragesAt(fix.id())) {
                String hk = offense.victimKind();
                double harmFloor = switch (hk) {
                    case "killed_kin" -> .98;
                    case "struck_me" -> .65 + .30 * offense.strength();
                    case "struck_kin" -> .55 + .30 * offense.strength();
                    case "struck_friend" -> .48 + .25 * offense.strength();
                    case "struck_known" -> .38 + .20 * offense.strength();
                    case "struck_peer" -> .28 + .15 * offense.strength();
                    default -> .50 * offense.strength();
                };
                if (harmFloor > wary) wary = harmFloor;
            }
            prevClosing = closing;
            if (rushing) {
                boolean sudden = quiet() > .1;
                stir("rush", person);
                rushAt = now;
                reason = "came_running";
                urgent = true;
                if (sudden && wary > .6) body.mind().feltBy(EmotionEvent.FRIGHTENED, person.getUUID());
            }
            // Hold brief startle caution (~4 s) after a sprint stops so a startled curious body does not snap back to CURIOUS at once.
            if (rushAt > Long.MIN_VALUE / 4) {
                double rushFloor = .48 * (1 - ramp(now - rushAt, 20, 80));
                if (rushFloor > wary) wary = rushFloor;
            }
        }
        double nearestYoung = Double.POSITIVE_INFINITY;
        ward = null;
        if (body.family().adult()) {
            for (var young : body.family().headcount().perceivedNow()) {
                if (!body.family().caresFor(young)) continue;
                double d = fix.at().distanceTo(young.position());
                if (d < nearestYoung) {
                    nearestYoung = d;
                    if (d < YOUNG_NEAR) ward = young;
                }
            }
        }
        double wardKeep = PersonMath.wardKeep(nearestYoung, YOUNG_NEAR, YOUNG_FADE);
        var home = body.life().homeStand();
        boolean untrusted = !HomeGround.isTrustedVisitor(body, fix.id());
        boolean inNest = untrusted && HomeGround.inNest(body, fix.at());
        boolean inHomeGround = untrusted && HomeGround.inside(body, fix.at());
        homePeacefulSeen.entrySet().removeIf(e -> now - e.getValue().lastAt() >= e.getValue().ticks() && !e.getKey().equals(fix.id()));
        if (person != null && inHomeGround && !inNest && !knowsHarm() && !rushing) {
            if (homePeacefulSeen.size() >= 8 && !homePeacefulSeen.containsKey(fix.id())) homePeacefulSeen.clear();
            var prev = homePeacefulSeen.get(fix.id());
            long updated = PersonMath.advanceNeighborQuiet(prev == null ? 0L : prev.ticks(), prev == null ? -1L : prev.lastAt(),
                    now, LOOK, settling());
            homePeacefulSeen.put(fix.id(), new HomeSeen(updated, now));
        } else if (knowsHarm() || rushing || inNest) {
            homePeacefulSeen.remove(fix.id());
        }
        var seenNeighbor = homePeacefulSeen.get(fix.id());
        long cooledNeighbor = seenNeighbor == null ? 0L
                : PersonMath.advanceQuiet(seenNeighbor.ticks(), Math.max(0L, now - seenNeighbor.lastAt()), false, settling());
        double neighborQuiet = Math.max(quiet(), Math.clamp((double) cooledNeighbor / Math.max(1, settling()), 0.0, 1.0));
        boolean strangerInHome = inNest || (inHomeGround && PersonMath.homeIntruderAlarm(neighborQuiet, knowsHarm()));
        if (person != null && strangerInHome && !knowsHarm()) warnHomeIntruder(person);
        double keeps = Math.max(wardKeep, (inHomeGround || inNest) ? 1 : home != null && Vec3.atBottomCenterOf(home).distanceTo(fix.at()) < 5 ? .5 : 0);
        boolean offers = person != null && body.life().seeksOfferedFood(person);
        boolean activeRush = "came_running".equals(reason) && (rushing || rushAt > Long.MIN_VALUE / 4 && now - rushAt < 80);
        if (!knowsHarm() && !rushing && !activeRush) {
            if (trailed && followingTicks > 0) reason = "keeps_following";
            else if (strangerInHome) reason = "stranger_in_home";
            else if (ward != null) reason = "young_beside";
            else if (offers) reason = "food_in_hand";
            else reason = relation.closeness() >= BondLevels.TRUST_AT_20 ? "known_near" : "stranger_near";
        } else if (knowsHarm()) {
            String hk = body.danger().offenseOf(fix.id()).victimKind();
            if (!hk.isEmpty()) reason = hk;
        }
        var t = p.temperament();
        var group = SocialDisposition.group(body);
        var disp = SocialDisposition.disposition(body, person, relation, Disposition.Target.PERSON, false);
        wish = SocialDisposition.contactWish(body, person, relation);
        boolean harmed = knowsHarm() || body.mind().feeling().ragesAt(fix.id());
        float effectiveNut = Math.max(0f, body.life().nutrition() - body.conditions().effects().hungerBonus());
        boolean hasFood = person != null && effectiveNut < HungerDrive.URGENT && body.life().hasLooseFoodNear();
        begCourage = person == null ? -1 : HungryBeg.weigh(effectiveNut, feltWariness(), t.boldness(),
                offers, hasFood, harmed);
        var raw = PersonMath.attitude(new PersonMath.Reading(wary, quiet(),
                ramp(relation.closeness(), 0, Disposition.settleCloseness(group)),
                t.boldness() / 100.0, t.curious(),
                keeps * (.3 + .7 * t.attached()), distance,
                disp.insolence(), begCourage, harmed, group == Disposition.Group.OWNED, group == Disposition.Group.STRAY, wish), rawAttitude);
        // Insolent unharmed bodies stand their ground rather than jumping into wary fear when a stranger enters.
        boolean homeAlarm = strangerInHome && (knowsHarm() || raw != Attitude.INSOLENT);
        if (homeAlarm && !knowsHarm()) {
            wary = Math.max(wary, .62);
            raw = PersonMath.attitude(new PersonMath.Reading(wary, quiet(),
                    ramp(relation.closeness(), 0, Disposition.settleCloseness(group)),
                    t.boldness() / 100.0, t.curious(),
                    keeps * (.3 + .7 * t.attached()), distance,
                    disp.insolence(), begCourage, harmed, group == Disposition.Group.OWNED, group == Disposition.Group.STRAY, wish), rawAttitude);
        }
        rawAttitude = raw;
        double pressRaw = Math.clamp((room() - distance) / Math.max(.01, room()), 0, 1);
        var nextStage = PersonMath.advanceStage(stage, raw, room() > 0 && raw == Attitude.KEEP_OFF ? pressRaw : 0,
                urgent || homeAlarm || (person != null && rushing), stageAt < 0 ? 0 : now - stageAt);
        if (nextStage != stage) {
            stage = nextStage;
            stageAt = now;
        }
        var next = PersonMath.stagedAttitude(raw, stage);
        alert = next == Attitude.EASY ? .3 * PersonMath.alert(wary, quiet(), distance) : PersonMath.alert(wary, quiet(), distance);
        if (homeAlarm) alert = Math.max(alert, .78 * (1 - .75 * quiet()));
        if (knowsHarm()) alert = Math.max(alert, body.danger().acuteAlert());
        if (person != null) minded = Math.max(minded, alert);
        if (next == attitude) return;
        GameplayLog.event(body, "person", "attitude {} -> {} person={} wary={} wish={} quiet={} room={} distance={} stage={} reason={} ward={} perceived={}",
                attitude, next, fix.id(), round(wary), round(wish), round(quiet()), round(room()), round(distance), stage.id(), reason,
                ward == null ? "none" : ward.getId(), person != null);
        attitude = next;
        body.drive().urgent();
    }

    private static double round(double v) { return Math.round(v * 100) / 100.0; }

    public String describe() {
        var fix = fix();
        return fix == null ? "none" : attitude.name().toLowerCase(java.util.Locale.ROOT) + " stage=" + stage.id() + " reason=" + reason
                + " person=" + fix.id() + " d=" + round(fix.distance(body))
                + " perceived=" + fix.perceived() + " wary=" + round(wary) + " wish=" + round(wish) + " quiet=" + round(quiet()) + " alert=" + round(alert);
    }
}
