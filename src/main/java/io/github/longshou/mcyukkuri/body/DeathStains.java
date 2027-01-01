package io.github.longshou.mcyukkuri.body;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.network.DeathStainPayload;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.FarewellBalance;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;

/**
 * Persistent server owner of ground stains left where a yukkuri died.
 * Unlike ephemeral client splatters, these stay across reloads until a relative wipes them clean
 * ({@code wipe_ground}: 2/3 -> 1/3 -> gone) or the spot is covered.
 */
public final class DeathStains extends SavedData {
    private static final String NAME = "mcyukkuri_death_stains";
    private static final int MAX_STAINS = 128;

    public static final class Stain {
        public final int id;
        public final Vec3 position;
        public final BlockPos cell;
        public final String model, category;
        public final UUID deadId, partnerId;
        public final float radius;
        public final long createdAt;
        public int wipeStage;

        Stain(int id, Vec3 position, String model, String category, UUID deadId, UUID partnerId,
              float radius, long createdAt, int wipeStage) {
            this.id = id;
            this.position = position;
            this.cell = BlockPos.containing(position.x, position.y + 0.05, position.z);
            this.model = model;
            this.category = category;
            this.deadId = deadId;
            this.partnerId = partnerId;
            this.radius = radius;
            this.createdAt = createdAt;
            this.wipeStage = Math.clamp(wipeStage, 0, 3);
        }

        public float remaining() { return FarewellBalance.stainFraction(wipeStage); }

        CompoundTag save() {
            var tag = new CompoundTag();
            tag.putInt("Id", id);
            tag.putDouble("X", position.x);
            tag.putDouble("Y", position.y);
            tag.putDouble("Z", position.z);
            tag.putString("Model", model);
            tag.putString("Category", category);
            if (deadId != null) tag.putUUID("Dead", deadId);
            if (partnerId != null) tag.putUUID("Partner", partnerId);
            tag.putFloat("Radius", radius);
            tag.putLong("At", createdAt);
            tag.putInt("Wipe", wipeStage);
            return tag;
        }

        static Stain load(CompoundTag tag) {
            return new Stain(
                    tag.getInt("Id"),
                    new Vec3(tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z")),
                    tag.getString("Model"),
                    tag.getString("Category"),
                    tag.hasUUID("Dead") ? tag.getUUID("Dead") : null,
                    tag.hasUUID("Partner") ? tag.getUUID("Partner") : null,
                    tag.contains("Radius") ? tag.getFloat("Radius") : 0.45f,
                    tag.getLong("At"),
                    tag.getInt("Wipe"));
        }
    }

    private final List<Stain> stains = new ArrayList<>();
    private int nextId = 1;

    private static DeathStains get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(DeathStains::new, DeathStains::load, null), NAME);
    }

    public static Stain record(ServerLevel level, Vec3 at, String model, String category,
                               UUID deadId, UUID partnerId, float scale) {
        if (at == null || !Double.isFinite(at.x) || !Double.isFinite(at.y) || !Double.isFinite(at.z)) return null;
        var data = get(level);
        // Deduplicate if the same death records a spot twice.
        if (deadId != null) {
            for (var s : data.stains) if (deadId.equals(s.deadId)) return s;
        }
        while (data.stains.size() >= MAX_STAINS) {
            removeAndBroadcast(level, data.stains.removeFirst());
        }
        float radius = Math.clamp(0.45f * Math.max(0.4f, scale), 0.25f, 1.2f);
        var stain = new Stain(data.nextId++, at, model == null ? "reimu" : model,
                category == null || category.isEmpty() ? RemainsCause.UNKNOWN : category,
                deadId, partnerId, radius, level.getGameTime(), 0);
        data.stains.add(stain);
        data.setDirty();
        sendToWatchers(level, payloadOf(stain), stain.position);
        GameplayLog.world(level, "remains", "stain recorded id={} dead={} at={} category={}",
                stain.id, deadId, GameplayLog.at(at), stain.category);
        return stain;
    }

    public static Stain byId(ServerLevel level, int id) {
        for (var s : get(level).stains) if (s.id == id) return s;
        return null;
    }

    public static Stain findForKin(ServerLevel level, YukkuriEntity observer, double range) {
        double bestSq = range * range;
        Stain best = null;
        var data = get(level);
        for (var s : data.stains) {
            if (s.deadId == null || s.deadId.equals(observer.getUUID()) || s.wipeStage >= 3) continue;
            double dSq = observer.distanceToSqr(s.position);
            if (dSq > bestSq) continue;
            if (!Bonds.corpseKin(observer, s.deadId, s.partnerId)) continue;
            bestSq = dSq;
            best = s;
        }
        return best;
    }

    public static List<Stain> near(ServerLevel level, Vec3 center, double range) {
        double maxSq = range * range;
        var out = new ArrayList<Stain>();
        for (var s : get(level).stains) {
            if (s.wipeStage < 3 && s.position.distanceToSqr(center) <= maxSq) out.add(s);
        }
        return out;
    }

    /** Advances wipe progress (0 -> 1 -> 2 -> 3 removed). Returns true if the stain is now completely gone. */
    public static boolean wipe(ServerLevel level, int id, int stage) {
        var data = get(level);
        for (int i = 0; i < data.stains.size(); i++) {
            var s = data.stains.get(i);
            if (s.id != id) continue;
            int next = Math.clamp(Math.max(s.wipeStage, stage), 0, 3);
            if (next == s.wipeStage) return next >= 3;
            s.wipeStage = next;
            data.setDirty();
            if (next >= 3) {
                data.stains.remove(i);
                removeAndBroadcast(level, s);
                GameplayLog.world(level, "remains", "stain wiped id={} dead={} at={}", s.id, s.deadId, GameplayLog.at(s.position));
                return true;
            }
            sendToWatchers(level, payloadOf(s), s.position);
            return false;
        }
        return true;
    }

    /** Removes any stain covered by a grave at {@code pos}. */
    public static int clearNear(ServerLevel level, BlockPos pos, double radius) {
        var data = get(level);
        double maxSq = radius * radius;
        var center = Vec3.atBottomCenterOf(pos);
        int removed = 0;
        for (int i = data.stains.size() - 1; i >= 0; i--) {
            var s = data.stains.get(i);
            if (s.position.distanceToSqr(center) <= maxSq) {
                data.stains.remove(i);
                removeAndBroadcast(level, s);
                removed++;
            }
        }
        if (removed > 0) data.setDirty();
        return removed;
    }

    public static void onChunkSent(ChunkWatchEvent.Sent event) {
        ServerPlayer player = event.getPlayer();
        if (event.getLevel() != player.serverLevel()) return;
        long chunk = event.getPos().toLong();
        for (var s : get(event.getLevel()).stains) {
            if (s.wipeStage < 3 && chunkOf(s.position) == chunk) {
                player.connection.send(new ClientboundCustomPayloadPacket(payloadOf(s)));
            }
        }
    }

    public static void onChunkUnwatch(ChunkWatchEvent.UnWatch event) {
        ServerPlayer player = event.getPlayer();
        if (event.getLevel() != player.serverLevel()) return;
        long chunk = event.getPos().toLong();
        for (var s : get(event.getLevel()).stains) {
            if (chunkOf(s.position) == chunk) {
                player.connection.send(new ClientboundCustomPayloadPacket(removePayload(s.id)));
            }
        }
    }

    private static long chunkOf(Vec3 at) {
        return ChunkPos.asLong(((int) Math.floor(at.x)) >> 4, ((int) Math.floor(at.z)) >> 4);
    }

    private static DeathStainPayload payloadOf(Stain s) {
        return new DeathStainPayload(s.id, false, s.position.x, s.position.y, s.position.z,
                s.model, s.category, s.radius, s.wipeStage);
    }

    private static DeathStainPayload removePayload(int id) {
        return new DeathStainPayload(id, true, 0, 0, 0, "", "", 0f, 3);
    }

    private static void removeAndBroadcast(ServerLevel level, Stain s) {
        sendToWatchers(level, removePayload(s.id), s.position);
    }

    private static void sendToWatchers(ServerLevel level, DeathStainPayload payload, Vec3 at) {
        var packet = new ClientboundCustomPayloadPacket(payload);
        var chunk = new ChunkPos(BlockPos.containing(at));
        for (ServerPlayer player : level.getChunkSource().chunkMap.getPlayers(chunk, false)) {
            player.connection.send(packet);
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("NextId", nextId);
        var list = new ListTag();
        for (var s : stains) if (s.wipeStage < 3) list.add(s.save());
        tag.put("Stains", list);
        return tag;
    }

    private static DeathStains load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new DeathStains();
        data.nextId = Math.max(1, tag.getInt("NextId"));
        for (Tag raw : tag.getList("Stains", Tag.TAG_COMPOUND)) {
            var stain = Stain.load((CompoundTag) raw);
            if (stain.wipeStage < 3) data.stains.add(stain);
        }
        return data;
    }
}
