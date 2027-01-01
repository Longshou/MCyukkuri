package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.MCYukkuri;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.NavigableSet;
import java.util.TreeSet;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * What a led community keeps in common (package 12): its rules, the food check and relief ledger, the levy, the hunt in
 * progress, the record of hunts, offences and deaths, and the migration pressure. One instance per
 * {@link SettlementData.Group}; saved with it.
 *
 * <p>Lecture basis (komicolle 40720 No.11518859): "the group elects a leader, hunts together, and shares out food by the
 * number of yukkuri; to avoid unfairness and self-destruction, group rules forbid eating one's own kind and limit how
 * many are born". No.11518794: without proper rules yukkuri breed self-destructively, use up the stores and break rules.
 * The concrete numbers below are project design.
 */
public final class Commons {
    /** Rule bits (族规). A community only has rules while it keeps a leader office ({@link CommunityRules#ruled}). */
    public static final int NO_THEFT = 1, NO_KIN_KILL = 2, NO_CANNIBAL = 4, OBEY_CALL = 8, NO_HATLESS = 16, BIRTH_LIMIT = 32, SHARE_BY_MOUTH = 64;
    public static final int DEFAULT_RULES = NO_THEFT | NO_KIN_KILL | NO_CANNIBAL | OBEY_CALL | NO_HATLESS | BIRTH_LIMIT | SHARE_BY_MOUTH;
    public static final String[] RULE_NAMES = {"no_theft", "no_kin_kill", "no_cannibal", "obey_call", "no_hatless", "birth_limit", "share_by_mouth"};
    private static final int LOG_SIZE = 32, HUNT_LOG_SIZE = 10;

    public int rules = DEFAULT_RULES;
    /** Young raised at once per household before the birth rule stops further courtship [original 3]. */
    public int birthLimit = 3;
    /** 0 = enough, 1 = short, 2 = famine (rules change, see {@link Rations}); judged at the leader's evening food check. */
    public int famine;
    public long famineSince;
    /** Forced famine level for tests (-1 = judged from the stores). */
    public int famineOverride = -1;

    // ---- the daily food check (Rations.dailyCheck) -------------------------------------------------------------------
    /** Day number of the leader's last evening food check, -1 before the first. */
    public long checkDay = -1;
    /** Food in the community (households + common store) in days of its whole need, at the last check (x100). */
    public int foodDays100;
    /** Households below their minimum at the last check. */
    public int shortHomes;
    /** Consecutive checks in famine (2) and in shortage or worse (&ge;1). */
    public int famineDays, shortDays;
    /** Consecutive checks whose foraging outings (family trips and hunts) all came back empty; checks without outings leave it as it is. */
    public int failDays;
    /** Outings that ended since the last check, and how many brought food. */
    public int outings, fruitful;
    /** Consecutive communal hunts that brought nothing or found no meadow (territory worn out). */
    public int huntFails;
    public long noMeadowDay = -1;

    // ---- levy (公仓上缴) ------------------------------------------------------------------------------------------
    /** Portions paid into the common store and kept by the households, since the last check and in total. */
    public int levyToday, keptToday, levyTotal;

    // ---- migration pressure (Migration.pressure) ----------------------------------------------------------------
    /** Member deaths of the last days, newest last: T (time), C (cause: predator, starve, kin, player, other). */
    public final Deque<CompoundTag> deaths = new ArrayDeque<>();
    /** Last computed pressure (x100) and its main reason; the leader's deliberation reads these. */
    public int pressure100;
    public String pressureMain = "", pressureText = "";
    /** Why the current or last migration was decided (deaths, famine, predators, ...), updated per leg for logs. */
    public String migrateReason = "";
    /** Original departure cause kept unchanged across leg changes until the move finishes or is abandoned. */
    public String migrateCause = "";
    /** No new migration and no pressure from before the move until then (settling in). */
    public long settledUntil;
    /** Household experience counters shared across all non-bandit groups (families, bands, villages, lone ones, strays). */
    public float emptyTrips, hungryDays, bareGround, leakingDays, coldDays, coldTrips;
    /** Transient direction of the last harsh cold turnback so scouting heads away from the cold side (not saved). */
    public BlockPos coldPos;
    public int peakStore;
    public long peakStoreAt;
    public long settledAt;
    /** Transient sampling clock so experience never catches up offline. */
    public long lastSampleAt;
    /** Transient memory of spent or cold places left behind so travellers do not return right away (not saved). */
    public record BadSite(BlockPos pos, long until, double ambient) {}
    public final Deque<BadSite> badSites = new ArrayDeque<>();
    private static final int MAX_BAD_SITES = 6;
    public static final long BAD_SITE_TTL = 72000L;
    private static final double BAD_SITE_RADIUS = 36.0;
    public final Deque<BlockPos> goodSites = new ArrayDeque<>();
    private static final int MAX_GOOD_SITES = 4;
    /** Sites where kin were buried before leaving; persisted so the group never returns to live there. */
    public final Deque<BlockPos> griefSites = new ArrayDeque<>();
    private static final int MAX_GRIEF_SITES = 8;
    public BlockPos buriedGrave;
    public float buriedGrief;
    public long buriedAt;

    // ---- rations (relief only) ----------------------------------------------------------------------------------
    /** Day number ({@code dayTime / 24000}) of the last relief distribution, -1 before the first. */
    public long rationDay = -1;
    public long rationTime;
    public int rationStock, rationGiven, rationWanted;
    public final Map<Long, Ration> rations = new HashMap<>();
    void clearRations() { rations.clear(); }

    /** One household's share of the last distribution. Key: the household's shelter position. */
    public static final class Ration {
        public int mouths, allotted, left, own;
        public float weight;
        public String note = "";
    }

    // ---- hunt ----------------------------------------------------------------------------------------------------
    public enum HuntPhase { IDLE, MUSTER, OUT, RETURN }
    /** The hunt in progress. Transient (not saved): a restart cancels it, the members' trips end on their own. */
    public static final class Hunt {
        public HuntPhase phase = HuntPhase.IDLE;
        /** Only a party that actually departed counts as an outing, even if it later loses its chief. */
        public boolean departed;
        public UUID chief;
        public BlockPos muster, dest;
        public long calledAt, departAt, deadline;
        public final Set<UUID> party = new LinkedHashSet<>(), defied = new LinkedHashSet<>(), done = new HashSet<>();
        /** Party members that have announced they stand at the gathering point (each writes only its own id). */
        public final Set<UUID> mustered = new HashSet<>();
        /** Portions paid into the common store (the levy) and taken home by the hunters. */
        public int delivered, kept, radius;
        public long day = -1;
        public int today;
        public String outcome = "";
    }
    public final Hunt hunt = new Hunt();
    /** Finished hunts, newest last: "day d party n delivered k outcome". */
    public final Deque<CompoundTag> hunts = new ArrayDeque<>();

    // ---- standing of individuals (members and strangers) --------------------------------------------------------
    public static final class Standing {
        public long lastIntrusion, illicitCourtship, lastBlocked;
        public int intrusions;
    }
    public final Map<UUID, Standing> standing = new HashMap<>();
    private final NavigableSet<UUID> cleanupStanding = new TreeSet<>();
    private UUID cleanupCursor;
    private Consumer<UUID> retain = id -> {};
    void retainWith(Consumer<UUID> retention) { retain=retention; }
    public Standing standing(UUID id) {
        Standing value=standing.computeIfAbsent(id,k->new Standing());cleanupStanding.add(id);retain.accept(id);return value;
    }
    public Standing existing(UUID id) { return id == null ? null : standing.get(id); }

    private static boolean elapsed(long now,long then,long window) { return then>=0&&now>=then&&now-then>window; }
    private static boolean expired(Standing s,long now) {
        return s.lastIntrusion>=0&&s.lastIntrusion<=now
                &&s.illicitCourtship>=0&&s.illicitCourtship<=now&&s.lastBlocked>=0&&s.lastBlocked<=now
                &&(s.intrusions==0?now-s.lastIntrusion>=CommunityRules.INTRUSION_GAP:elapsed(now,s.lastIntrusion,24000))
                &&(s.illicitCourtship==0||elapsed(now,s.illicitCourtship,CommunityRules.COURTSHIP_MEMORY))
                &&(s.lastBlocked==0||elapsed(now,s.lastBlocked,2400));
    }
    private boolean occupied(SettlementData.Group group,UUID id) {
        return id.equals(group.leader)||id.equals(group.successor)||id.equals(group.successionWitness)
                ||hunt.phase!=HuntPhase.IDLE&&(id.equals(hunt.chief)||hunt.party.contains(id)||hunt.defied.contains(id)||hunt.done.contains(id));
    }
    /** One standing row. Current protection indexes avoid cross-slice scans and unrelated dirty restarts. */
    boolean cleanupStep(SettlementData data,SettlementData.Group group,long now) {
        UUID id=cleanupCursor==null?(cleanupStanding.isEmpty()?null:cleanupStanding.first()):cleanupStanding.higher(cleanupCursor);
        cleanupCursor=id;if(id==null)return false;
        Standing value=standing.get(id);if(value==null) { cleanupStanding.remove(id);return false; }
        if(!expired(value,now)||occupied(group,id)
                ||data.assignmentProtects(group,id,now))return false;
        standing.remove(id);cleanupStanding.remove(id);return true;
    }

    /** Recent events (offences, rations, famine), newest last. */
    public final Deque<CompoundTag> log = new ArrayDeque<>();
    // Runtime log context only: it neither owns settlement state nor changes the saved event ledger.
    private String logDimension;
    private UUID logGroup;
    private final Map<String, long[]> logWaits = new HashMap<>();
    void logContext(String dimension, UUID group) { logDimension=dimension;logGroup=group; }

    public boolean has(int rule) { return (rules & rule) != 0; }
    public String rulesText() {
        var text = new StringBuilder();
        for (int i = 0; i < RULE_NAMES.length; i++) if ((rules & (1 << i)) != 0) text.append(text.length() == 0 ? "" : ",").append(RULE_NAMES[i]);
        return text.length() == 0 ? "none" : text.toString();
    }

    public void note(long time, String kind, UUID who, String detail) {
        if(who!=null)retain.accept(who);
        var entry = new CompoundTag();
        entry.putLong("T", time);
        entry.putString("K", kind);
        if (who != null) entry.putUUID("W", who);
        entry.putString("D", detail == null ? "" : detail);
        log.addLast(entry);
        while (log.size() > LOG_SIZE) log.removeFirst();
        if(logDimension==null)return;
        long suppressed=0;
        if(kind.equals("migrate_wait_baby")||kind.equals("sanction_deferred")
                ||kind.equals("birth_refrained")) {
            String key=kind+":"+who;
            var previous=logWaits.get(key);
            if(previous!=null&&time>=previous[0]&&time-previous[0]<200){previous[1]++;return;}
            if(previous!=null)suppressed=previous[1];
            if(previous==null&&logWaits.size()>=64)logWaits.clear();
            logWaits.put(key,new long[]{time,0});
        }
        MCYukkuri.LOGGER.info("[settlement] t={} dim={} group={} event={} actor={} detail={} suppressed={}",
                time,logDimension,logGroup,kind,who,detail==null?"":detail,suppressed);
    }
    /** A foraging outing (family trip or communal hunt) ended; {@code fruitful} when it brought food back. */
    public void outing(boolean fruitful) { outings++; if (fruitful) this.fruitful++; }
    public void death(long time, String cause) {
        var entry = new CompoundTag();
        entry.putLong("T", time);
        entry.putString("C", cause);
        deaths.addLast(entry);
        while (deaths.size() > 24) deaths.removeFirst();
    }
    public void huntRecord(CompoundTag record) {
        if(record.hasUUID("Chief"))retain.accept(record.getUUID("Chief"));
        hunts.addLast(record);
        while (hunts.size() > HUNT_LOG_SIZE) hunts.removeFirst();
    }
    public void recordEmptyTrip() { emptyTrips = Math.min(8f, emptyTrips + 1f); }
    public void recordEmptyTrip(float weight) { emptyTrips = Math.min(8f, emptyTrips + Math.max(0f, weight)); }
    public void recordFruitfulTrip() {
        emptyTrips = Math.max(0f, emptyTrips - 1.0f);
        bareGround = Math.max(0f, bareGround - 0.5f);
    }
    public void recordBareGround(float amount) { bareGround = Math.min(1f, bareGround + Math.max(0f, amount)); }
    public void recordColdTrip(float weight, BlockPos at) {
        coldTrips = Math.min(6f, coldTrips + Math.max(0f, weight));
        if (at != null) coldPos = at.immutable();
    }
    public void updatePeakStore(int currentFood, long now) {
        if (currentFood >= peakStore) {
            peakStore = currentFood;
            peakStoreAt = now;
        } else if (peakStoreAt == 0L) {
            peakStoreAt = now;
        } else if (now - peakStoreAt >= 6000L) {
            int steps = (int) Math.min(peakStore - currentFood, (now - peakStoreAt) / 6000L);
            peakStore -= steps;
            peakStoreAt += steps * 6000L;
        }
    }
    public void rememberGoodSite(BlockPos pos) {
        if (pos == null) return;
        BlockPos immutable = pos.immutable();
        goodSites.removeIf(existing -> existing.closerThan(immutable, 16));
        goodSites.addLast(immutable);
        while (goodSites.size() > MAX_GOOD_SITES) goodSites.removeFirst();
    }
    public void rememberBadSite(BlockPos pos, long now, double ambient) {
        if (pos == null) return;
        BlockPos immutable = pos.immutable();
        badSites.removeIf(b -> now >= b.until() || b.pos().closerThan(immutable, 16));
        badSites.addLast(new BadSite(immutable, now + BAD_SITE_TTL, ambient));
        while (badSites.size() > MAX_BAD_SITES) badSites.removeFirst();
        goodSites.removeIf(site -> site.closerThan(immutable, 48));
    }
    public void recordBurial(BlockPos pos, long now, float griefPush) {
        if (pos == null) return;
        BlockPos immutable = pos.immutable();
        buriedGrave = immutable;
        buriedAt = now;
        buriedGrief = Math.max(buriedGrief, Math.clamp(griefPush, 0f, 2.2f));
        griefSites.removeIf(existing -> existing.closerThan(immutable, 16));
        griefSites.addLast(immutable);
        while (griefSites.size() > MAX_GRIEF_SITES) griefSites.removeFirst();
        goodSites.removeIf(site -> site.closerThan(immutable, 48));
    }
    public boolean isBadSite(BlockPos pos, long now) {
        if (pos == null) return false;
        badSites.removeIf(b -> now >= b.until());
        for (var b : badSites) if (b.pos().closerThan(pos, BAD_SITE_RADIUS)) return true;
        for (var g : griefSites) if (g.closerThan(pos, BAD_SITE_RADIUS)) return true;
        return false;
    }
    public void clearHouseholdExperience(BlockPos oldCenter) {
        emptyTrips = hungryDays = bareGround = leakingDays = coldDays = coldTrips = 0f;
        coldPos = null;
        peakStore = 0;
        peakStoreAt = 0L;
        lastSampleAt = 0;
        if (oldCenter != null) goodSites.removeIf(site -> site.closerThan(oldCenter, 48));
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("Rules", rules);
        tag.putInt("BirthLimit", birthLimit);
        tag.putInt("Famine", famine);
        tag.putLong("FamineSince", famineSince);
        tag.putInt("FamineOverride", famineOverride);
        tag.putLong("CheckDay", checkDay);
        tag.putInt("FoodDays", foodDays100);
        tag.putInt("ShortHomes", shortHomes);
        tag.putInt("FamineDays", famineDays);
        tag.putInt("ShortDays", shortDays);
        tag.putInt("FailDays", failDays);
        tag.putInt("Outings", outings);
        tag.putInt("Fruitful", fruitful);
        tag.putInt("HuntFails", huntFails);
        tag.putLong("NoMeadowDay", noMeadowDay);
        tag.putInt("LevyToday", levyToday);
        tag.putInt("KeptToday", keptToday);
        tag.putInt("LevyTotal", levyTotal);
        var deathList = new ListTag(); deathList.addAll(deaths); tag.put("Deaths", deathList);
        tag.putInt("Pressure", pressure100);
        tag.putString("PressureMain", pressureMain);
        tag.putString("PressureText", pressureText);
        tag.putString("MigrateReason", migrateReason);
        if (!migrateCause.isEmpty()) tag.putString("MigrateCause", migrateCause);
        tag.putLong("SettledUntil", settledUntil);
        if (emptyTrips > 0f) tag.putFloat("EmptyTrips", emptyTrips);
        if (hungryDays > 0f) tag.putFloat("HungryDays", hungryDays);
        if (bareGround > 0f) tag.putFloat("BareGround", bareGround);
        if (leakingDays > 0f) tag.putFloat("LeakingDays", leakingDays);
        if (coldDays > 0f) tag.putFloat("ColdDays", coldDays);
        if (coldTrips > 0f) tag.putFloat("ColdTrips", coldTrips);
        if (peakStore > 0) tag.putInt("PeakStore", peakStore);
        if (peakStoreAt > 0L) tag.putLong("PeakStoreAt", peakStoreAt);
        if (settledAt > 0L) tag.putLong("SettledAt", settledAt);
        if (!goodSites.isEmpty()) {
            tag.putLongArray("GoodSites", goodSites.stream().mapToLong(BlockPos::asLong).toArray());
        }
        if (!griefSites.isEmpty()) {
            tag.putLongArray("GriefSites", griefSites.stream().mapToLong(BlockPos::asLong).toArray());
        }
        if (buriedGrave != null) {
            tag.putLong("BuriedGrave", buriedGrave.asLong());
            tag.putFloat("BuriedGrief", buriedGrief);
            tag.putLong("BuriedAt", buriedAt);
        }
        tag.putLong("RationDay", rationDay);
        tag.putLong("RationTime", rationTime);
        tag.putInt("RationStock", rationStock);
        tag.putInt("RationGiven", rationGiven);
        tag.putInt("RationWanted", rationWanted);
        var rationList = new ListTag();
        rations.forEach((key, r) -> {
            var e = new CompoundTag();
            e.putLong("Home", key); e.putInt("Mouths", r.mouths); e.putFloat("Weight", r.weight); e.putInt("Allotted", r.allotted);
            e.putInt("Left", r.left); e.putInt("Own", r.own); e.putString("Note", r.note);
            rationList.add(e);
        });
        tag.put("Rations", rationList);
        var standingList = new ListTag();
        standing.forEach((id, s) -> {
            var e = new CompoundTag();
            e.putUUID("Id", id);
            e.putLong("LastIntrusion", s.lastIntrusion);
            e.putInt("Intrusions", s.intrusions); e.putLong("IllicitCourtship", s.illicitCourtship);
            standingList.add(e);
        });
        tag.put("Standing", standingList);
        var logList = new ListTag(); logList.addAll(log); tag.put("Log", logList);
        var huntList = new ListTag(); huntList.addAll(hunts); tag.put("Hunts", huntList);
        return tag;
    }

    public void load(CompoundTag tag) {
        if (tag == null || tag.isEmpty()) return;
        rules = tag.contains("Rules", Tag.TAG_INT) ? tag.getInt("Rules") & DEFAULT_RULES : DEFAULT_RULES;
        birthLimit = tag.contains("BirthLimit", Tag.TAG_INT) ? Math.clamp(tag.getInt("BirthLimit"), 1, 8) : 3;
        famine = Math.clamp(tag.getInt("Famine"), 0, 2);
        famineSince = tag.getLong("FamineSince");
        famineOverride = tag.contains("FamineOverride", Tag.TAG_INT) ? Math.clamp(tag.getInt("FamineOverride"), -1, 2) : -1;
        checkDay = tag.contains("CheckDay", Tag.TAG_LONG) ? tag.getLong("CheckDay") : -1;
        foodDays100 = Math.max(0, tag.getInt("FoodDays"));
        shortHomes = Math.max(0, tag.getInt("ShortHomes"));
        famineDays = Math.max(0, tag.getInt("FamineDays"));
        shortDays = Math.max(0, tag.getInt("ShortDays"));
        failDays = Math.max(0, tag.getInt("FailDays"));
        outings = Math.max(0, tag.getInt("Outings"));
        fruitful = Math.max(0, tag.getInt("Fruitful"));
        huntFails = Math.max(0, tag.getInt("HuntFails"));
        noMeadowDay = tag.contains("NoMeadowDay", Tag.TAG_LONG) ? tag.getLong("NoMeadowDay") : -1;
        levyToday = Math.max(0, tag.getInt("LevyToday"));
        keptToday = Math.max(0, tag.getInt("KeptToday"));
        levyTotal = Math.max(0, tag.getInt("LevyTotal"));
        deaths.clear();
        for (Tag raw : tag.getList("Deaths", Tag.TAG_COMPOUND)) deaths.addLast((CompoundTag)raw);
        while (deaths.size() > 24) deaths.removeFirst();
        pressure100 = Math.max(0, tag.getInt("Pressure"));
        pressureMain = tag.getString("PressureMain");
        pressureText = tag.getString("PressureText");
        migrateReason = tag.getString("MigrateReason");
        migrateCause = tag.getString("MigrateCause");
        settledUntil = tag.getLong("SettledUntil");
        emptyTrips = Math.max(0f, tag.getFloat("EmptyTrips"));
        hungryDays = Math.max(0f, tag.getFloat("HungryDays"));
        bareGround = Math.clamp(tag.getFloat("BareGround"), 0f, 1f);
        leakingDays = Math.max(0f, tag.getFloat("LeakingDays"));
        coldDays = Math.max(0f, tag.getFloat("ColdDays"));
        coldTrips = Math.max(0f, tag.getFloat("ColdTrips"));
        coldPos = null;
        peakStore = Math.max(0, tag.getInt("PeakStore"));
        peakStoreAt = Math.max(0L, tag.getLong("PeakStoreAt"));
        settledAt = Math.max(0L, tag.getLong("SettledAt"));
        lastSampleAt = 0L;
        goodSites.clear();
        for (long packed : tag.getLongArray("GoodSites")) goodSites.addLast(BlockPos.of(packed));
        while (goodSites.size() > MAX_GOOD_SITES) goodSites.removeFirst();
        griefSites.clear();
        for (long packed : tag.getLongArray("GriefSites")) griefSites.addLast(BlockPos.of(packed));
        while (griefSites.size() > MAX_GRIEF_SITES) griefSites.removeFirst();
        buriedGrave = tag.contains("BuriedGrave", Tag.TAG_LONG) ? BlockPos.of(tag.getLong("BuriedGrave")) : null;
        buriedGrief = Math.max(0f, tag.getFloat("BuriedGrief"));
        buriedAt = Math.max(0L, tag.getLong("BuriedAt"));
        rationDay = tag.contains("RationDay", Tag.TAG_LONG) ? tag.getLong("RationDay") : -1;
        rationTime = tag.getLong("RationTime");
        rationStock = tag.getInt("RationStock"); rationGiven = tag.getInt("RationGiven"); rationWanted = tag.getInt("RationWanted");
        clearRations();
        for (Tag raw : tag.getList("Rations", Tag.TAG_COMPOUND)) {
            var e = (CompoundTag)raw; var r = new Ration();
            r.mouths = e.getInt("Mouths"); r.weight = e.getFloat("Weight"); r.allotted = e.getInt("Allotted");
            r.left = Math.max(0, e.getInt("Left")); r.own = e.getInt("Own"); r.note = e.getString("Note");
            rations.put(e.getLong("Home"), r);
        }
        standing.clear();cleanupStanding.clear();cleanupCursor=null;
        for (Tag raw : tag.getList("Standing", Tag.TAG_COMPOUND)) {
            var e = (CompoundTag)raw;
            if (!e.hasUUID("Id")) continue;
            var s = new Standing();
            s.lastIntrusion = e.getLong("LastIntrusion"); s.intrusions = Math.max(0, e.getInt("Intrusions"));
            s.illicitCourtship = e.getLong("IllicitCourtship");
            standing.put(e.getUUID("Id"), s);
            cleanupStanding.add(e.getUUID("Id"));retain.accept(e.getUUID("Id"));
        }
        log.clear();
        for (Tag raw : tag.getList("Log", Tag.TAG_COMPOUND)) {
            var value=(CompoundTag)raw;log.addLast(value);if(value.hasUUID("W"))retain.accept(value.getUUID("W"));
        }
        while (log.size() > LOG_SIZE) log.removeFirst();
        hunts.clear();
        for (Tag raw : tag.getList("Hunts", Tag.TAG_COMPOUND)) {
            var value=(CompoundTag)raw;hunts.addLast(value);if(value.hasUUID("Chief"))retain.accept(value.getUUID("Chief"));
        }
        while (hunts.size() > HUNT_LOG_SIZE) hunts.removeFirst();
    }
}
