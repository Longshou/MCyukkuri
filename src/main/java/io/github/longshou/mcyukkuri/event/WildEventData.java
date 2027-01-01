package io.github.longshou.mcyukkuri.event;

import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.coordination.DeadlineMap;
import io.github.longshou.mcyukkuri.coordination.RegionKey;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.pet.social.BegBite;
import java.util.function.Predicate;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.function.BooleanSupplier;

/** Event progress only. Ancestry, food and ownership remain in their existing authorities. */
public final class WildEventData extends SavedData {
    public enum Kind { ADOPTION, ABANDONMENT, CARD, BADGE_ARC }
    public enum Phase { APPROACH, WAITING, RESPONDING, SEPARATED, COMPLETE, INTERRUPTED, REFUSED }
    public static final class Scene {
        public final UUID id;
        public final Kind kind;
        public final String card;
        public final GlobalPos origin;
        public final List<UUID> members;
        public UUID player;
        public GlobalPos destination;
        public transient BegBite begging;
        public final EventWatchdog.State supervision = new EventWatchdog.State();
        public Phase phase = Phase.APPROACH;
        public int ticks, phaseTicks, responses, sourceCount;
        public String result = "";
        public Scene(UUID id, Kind kind, String card, GlobalPos origin, List<UUID> members) {
            this.id=id; this.kind=kind; this.card=card; this.origin=origin; this.members=List.copyOf(members);
        }
        public boolean active() { return phase != Phase.COMPLETE && phase != Phase.INTERRUPTED && phase != Phase.REFUSED; }
    }
    private record Delay(GlobalPos origin, long until) {}
    private final Map<UUID, Scene> scenes = new LinkedHashMap<>();
    private MinecraftServer server;
    private final DeadlineMap<UUID> cooldowns = new DeadlineMap<>();
    private final List<Delay> regions = new ArrayList<>();
    public static WildEventData get(ServerLevel level) {
        var data = level.getServer().overworld().getDataStorage().computeIfAbsent(
                new Factory<>(WildEventData::new, WildEventData::load), "mcyukkuri_wild_events");
        data.server = level.getServer(); return data;
    }
    public Scene scene(UUID id) { return scenes.get(id); }
    public Scene forMember(UUID id) {
        return forMember(id,scene -> true);
    }
    /** Select by purpose before choosing among conflicting legacy owners. */
    public Scene forMember(UUID id, Predicate<Scene> purpose) {
        for (var scene : scenes.values()) if (scene.active() && scene.members.contains(id) && purpose.test(scene)) return scene;
        return null;
    }
    public Scene controlling(UUID id) { return forMember(id); }
    public List<Scene> scenes() { return List.copyOf(scenes.values()); }
    public boolean membersFree(List<UUID> members) { return members.stream().noneMatch(id -> WildEvents.engaged(server,id)); }
    /** True when no event scene or home claim holds the member; a live badge opportunity may then start. */
    public boolean opportunitySlot(UUID member) { return !WildEvents.engaged(server, member); }
    public boolean canStart(GlobalPos origin, List<UUID> members, long now) {
        if (members.isEmpty() || members.size()>6 || new HashSet<>(members).size()!=members.size()) return false;
        if (!membersFree(members)) return false;
        if (members.stream().anyMatch(id -> cooldowns.active(id, now))) return false;
        if (regions.stream().anyMatch(d -> d.until > now && near(d.origin, origin))) return false;
        return scenes.values().stream().noneMatch(s -> s.active() && near(s.origin, origin));
    }
    private static boolean near(GlobalPos a, GlobalPos b) {
        return RegionKey.within(a,b,32);
    }
    /** Player-initiated scene (e.g. abandoning multiple pets in one yard): only requires the member itself to be free. */
    public Scene startForMember(Kind kind, String card, GlobalPos origin, List<UUID> members, UUID player) {
        return startForMember(kind, card, origin, members, player, () -> true);
    }
    /** {@code prepare} as in {@link #start}. */
    public Scene startForMember(Kind kind, String card, GlobalPos origin, List<UUID> members, UUID player, BooleanSupplier prepare) {
        if (members.isEmpty() || !membersFree(members) || !prepare.getAsBoolean()) return null;
        var level = server.getLevel(origin.dimension());
        Scene scene = new Scene(ModRandom.identity(ModRandom.world(level)), kind, card, origin, members);
        scene.player = player;
        scenes.put(scene.id, scene);
        setDirty();
        log(scene, "started", "direct");
        return scene;
    }

    public Scene start(Kind kind, String card, GlobalPos origin, List<UUID> members, UUID player, long now) {
        return start(kind,card,origin,members,player,now,() -> true);
    }
    /** {@code prepare} runs before the scene is committed; a null or false result starts nothing. */
    public Scene start(Kind kind, String card, GlobalPos origin, List<UUID> members, UUID player, long now,
                       BooleanSupplier prepare) {
        if (!canStart(origin, members, now)) return null;
        var level = server.getLevel(origin.dimension());
        if (WildEvents.optionalPerformance(kind, card) && members.stream().anyMatch(id ->
                level.getEntity(id) instanceof YukkuriEntity pet && !pet.outing().permitsPerformance(true))) return null;
        Scene scene=new Scene(ModRandom.identity(ModRandom.world(level)),kind,card,origin,members); scene.player=player;
        if (!prepare.getAsBoolean()) return null;
        scenes.put(scene.id,scene); setDirty();
        log(scene, "started", "admitted"); return scene;
    }
    public void phase(Scene scene, Phase phase) {
        Phase previous = scene.phase;
        scene.phase=phase; scene.phaseTicks=0; setDirty();
        if (previous != phase) log(scene, "phase", previous.name());
    }
    private void log(Scene scene, String event, String detail) {
        if (server == null) return;
        ServerLevel level = server.getLevel(scene.origin.dimension());
        GameplayLog.world(level == null ? server.overworld() : level, "wild-event",
                "event={} scene={} kind={} card={} origin={} members={} player={} phase={} elapsed={} detail={}",
                event, scene.id, scene.kind, scene.card, scene.origin, scene.members, scene.player, scene.phase, scene.ticks, detail);
    }
    public void finish(Scene scene, Phase phase, String result, long now) { finish(scene,phase,result,now,1200); }
    /** Badge arcs hold their participants out of new scenes for as long as the arc kind asks (pet/social/BadgeArcs.cooldown). */
    public void finish(Scene scene, Phase phase, String result, long now, int cooldownTicks) {
        if (!scene.active() || scenes.get(scene.id)!=scene) return;
        phase(scene,phase); scene.result=result;
        log(scene, "ended", result);
        if (cooldownTicks > 0) {
            for(UUID member:scene.members) cooldowns.put(member,DeadlineMap.after(now,cooldownTicks));
            regions.add(new Delay(scene.origin,DeadlineMap.after(now,400)));
        }
        regions.removeIf(d -> d.until<=now); cooldowns.prune(now);
        while(scenes.size()>256) {
            UUID old=scenes.values().stream().filter(s -> !s.active()).map(s -> s.id).findFirst().orElse(null);
            if(old==null)break; scenes.remove(old);
        }
        setDirty();
    }
    static boolean touches(Scene scene, ResourceKey<Level> dimension, AABB box, Set<UUID> members) {
        return scene.members.stream().anyMatch(members::contains)
                || scene.origin.dimension().equals(dimension) && box.contains(Vec3.atCenterOf(scene.origin.pos()));
    }
    /** Playground field clear only, after {@link WildEvents#forget} interrupted the active scenes: no record or delay of the box remains. */
    void forget(ResourceKey<Level> dimension, AABB box, Set<UUID> members) {
        var origins = scenes.values().stream().filter(s -> !s.active() && touches(s,dimension,box,members)).map(s -> s.origin).toList();
        regions.removeIf(delay -> origins.contains(delay.origin));
        scenes.values().removeIf(s -> !s.active() && touches(s,dimension,box,members));
        for(UUID id:members) cooldowns.remove(id);
        // A delay blocks new scenes within 32 blocks of its origin, so the band around the box goes too.
        var reach=box.inflate(32);
        regions.removeIf(d -> d.origin.dimension().equals(dimension) && reach.contains(Vec3.atCenterOf(d.origin.pos())));
        setDirty();
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Version",2); ListTag list=new ListTag();
        for(Scene s:scenes.values()) {
            CompoundTag n=new CompoundTag(); n.putUUID("Id",s.id);n.putString("Kind",s.kind.name());n.putString("Card",s.card);
            s.supervision.save(n);
            FamilyData.putPosition(n,"Origin",s.origin);n.putString("Phase",s.phase.name());n.putInt("Ticks",s.ticks);
            n.putInt("PhaseTicks",s.phaseTicks);n.putInt("Responses",s.responses);n.putInt("SourceCount",s.sourceCount);n.putString("Result",s.result);
            if(s.player!=null)n.putUUID("Player",s.player);
            FamilyData.putPosition(n,"Destination",s.destination);
            ListTag members=new ListTag();for(UUID id:s.members){CompoundTag m=new CompoundTag();m.putUUID("Id",id);members.add(m);}
            n.put("Members",members);list.add(n);
        }
        tag.put("Scenes",list);
        tag.put("Cooldowns", saveCooldowns(cooldowns));
        list=new ListTag();for(var d:regions){CompoundTag n=new CompoundTag();FamilyData.putPosition(n,"Origin",d.origin);n.putLong("Until",d.until);list.add(n);}tag.put("Regions",list);
        return tag;
    }
    private static ListTag saveCooldowns(DeadlineMap<UUID> deadlines) {
        var list = new ListTag();
        for (var e : deadlines.snapshot().entrySet()) {
            var entry = new CompoundTag();
            entry.putUUID("Id", e.getKey());
            entry.putLong("Until", e.getValue());
            list.add(entry);
        }
        return list;
    }
    private static void loadCooldowns(ListTag entries, DeadlineMap<UUID> deadlines) {
        for (var tag : entries) {
            var entry = (CompoundTag)tag;
            if (entry.hasUUID("Id")) deadlines.put(entry.getUUID("Id"), entry.getLong("Until"));
        }
    }
    public static WildEventData load(CompoundTag tag, HolderLookup.Provider registries) {
        WildEventData data=new WildEventData();
        for(Tag entry:tag.getList("Scenes",Tag.TAG_COMPOUND)) {
            CompoundTag n=(CompoundTag)entry; GlobalPos origin=FamilyData.position(n,"Origin");
            if(!n.hasUUID("Id")||origin==null)continue;
            try {
                List<UUID> ids=new ArrayList<>();
                for(Tag member:n.getList("Members",Tag.TAG_COMPOUND)){CompoundTag m=(CompoundTag)member;if(m.hasUUID("Id"))ids.add(m.getUUID("Id"));}
                if(ids.isEmpty()||ids.size()>6||new HashSet<>(ids).size()!=ids.size())continue;
                Scene s=new Scene(n.getUUID("Id"),Kind.valueOf(n.getString("Kind")),n.getString("Card"),origin,ids);
                s.supervision.load(n);
                s.phase=Phase.valueOf(n.getString("Phase"));s.ticks=Math.clamp(n.getInt("Ticks"),0,2400);s.phaseTicks=Math.clamp(n.getInt("PhaseTicks"),0,2400);
                s.responses=Math.max(0,n.getInt("Responses"));s.sourceCount=Math.max(0,n.getInt("SourceCount"));s.result=n.getString("Result");
                s.player=n.hasUUID("Player")?n.getUUID("Player"):null;
                s.destination=FamilyData.position(n,"Destination");
                data.scenes.putIfAbsent(s.id,s); // Retain all old sessions even when their members overlap.
            } catch(IllegalArgumentException ignored) { /* Unknown kinds must not fabricate encounters. */ }
        }
        loadCooldowns(tag.getList("Cooldowns",Tag.TAG_COMPOUND), data.cooldowns);
        for(Tag entry:tag.getList("Regions",Tag.TAG_COMPOUND)){CompoundTag n=(CompoundTag)entry;GlobalPos p=FamilyData.position(n,"Origin");if(p!=null)data.regions.add(new Delay(p,
                n.getLong("Until")));}
        return data;
    }
}
