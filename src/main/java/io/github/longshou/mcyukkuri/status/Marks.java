package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.body.BodyWound;
import io.github.longshou.mcyukkuri.body.WoundTags;
import io.github.longshou.mcyukkuri.body.BodyPart;
import io.github.longshou.mcyukkuri.body.WoundKind;
import io.github.longshou.mcyukkuri.body.WoundShape;
import io.github.longshou.mcyukkuri.body.WoundSurface;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.settlement.SettlementData;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import java.util.Random;

/**
 * Lasting surface marks of a free-living individual: ground-in grime and scars.
 *
 * <p>Sources: a low-probability roll the first time a free individual is simulated; a long life without a home;
 * low hygiene; a deep wound that finished healing. Sinks: rain on bare ground, a real wash (a jump in hygiene).
 * The server owns the numbers and the sites; the client only draws the synced {@link BodyWound} list on the
 * posed skin, the same way it draws wounds (kinds {@code dirt} and {@code scar}).
 */
public final class Marks {
    public static final int MAX_SCARS = 64, MAX_PATCHES = 6;
    /** Odds that a free, non-baby individual starts with grime / a scar. Deliberately uncommon. */
    static final double START_GRIME = .10, START_SCAR = .06;

    private final YukkuriEntity entity;
    private boolean rolled;
    private int grime, soil, rain;
    private float lastHygiene = -1;
    private final List<BodyWound> scars = new ArrayList<>();
    private int shown = -1, shownScars = -1;

    Marks(YukkuriEntity entity) { this.entity = entity; }

    public int grime() { return grime; }
    public int scarCount() { return scars.size(); }
    public List<BodyWound> scars() { return List.copyOf(scars); }
    /** Visible dirt has a floor while the recorded pit-slave role holds. */
    public int dirt() {
        var group = entity.settlement().recordedGroup();
        if (group != null && group.role(entity.getUUID()) == SettlementData.Role.UNUN_SLAVE) return 3;
        float hygiene = entity.life().hygiene();
        int fromHygiene = hygiene < 15 ? 3 : hygiene < 30 ? 2 : hygiene < 45 ? 1 : 0;
        return Math.max(grime, fromHygiene);
    }

    public void washed() {
        grime = Math.max(0, grime - 1);
        soil = 0;
        lastHygiene = entity.life().hygiene();
        entity.syncMarks(write(visible()));
    }

    /** Controlled writes (commands, scenarios). Returns false when the request is out of range. */
    public boolean setGrime(int level) {
        if (level < 0 || level > 3) return false;
        grime = level; soil = rain = 0; rolled = true; return true;
    }
    public boolean addScar() { rolled = true; return addScarAt(site(entity.getRandom().nextLong()), 1); }
    /**
     * A life of brawls and sleeping rough already on the body (a roaming band at its start, settlement.BanditLook): ground-in
     * grime, {@code scars} old scars on the skin and, for a face that took a blow, one more on the outer cheek or lower face.
     * Grime washes off and returns, and the scars stay, by the ordinary rules below; a site the mesh cannot give is simply
     * not added.
     */
    public void roughLife(int grimeLevel, int scars, boolean cheek) {
        setGrime(grimeLevel);
        var random = entity.getRandom();
        for (int i = 0; i < scars; i++) addScarAt(site(random.nextLong()), 1 + random.nextInt(2));
        var mesh = mesh();
        if (cheek && mesh != null && mesh.skinCount >= 3) {
            var hit = BodyPart.FRONT.site(mesh, new Random(random.nextLong()));
            if (hit != null) addScarAt(new BodyWound(ModRandom.identity(random), WoundKind.SCAR, hit.triangle(), hit.u(), hit.v(), 1, 1, 0, 0), 1 + random.nextInt(2));
        }
        entity.syncMarks(write(visible()));
    }
    public void clearScars() {
        scars.clear(); rolled = true;
        entity.syncMarks(write(visible()));
        shown = shownScars = -1;
    }
    /** A random skin site for a new wound (front face and underside excluded). */
    public BodyWound woundSite() { return site(entity.getRandom().nextLong()); }

    private WoundSurface mesh() {
        try { return WoundSurface.get(entity.subspecies().assetId()); } catch (RuntimeException ex) { return null; }
    }
    /** A skin site that is not the face or the underside. Null when the mesh is unavailable. */
    private BodyWound site(long seed) {
        var mesh = mesh();
        if (mesh == null || mesh.skinCount < 3) return null;
        var random = new Random(seed);
        if (entity.body().faceMarks()) {
            var hit = BodyPart.FRONT.site(mesh,random);
            return hit == null ? null : new BodyWound(new UUID(seed,0),WoundKind.SCAR,hit.triangle(),hit.u(),hit.v(),1,1,0,0);
        }
        for (int attempt = 0; attempt < 48; attempt++) {
            int triangle = random.nextInt(mesh.skinCount / 3) * 3;
            var n = mesh.normal(triangle);
            if (!n.isFinite() || n.z < -.6f || n.y < -.5f) continue;
            float u = random.nextFloat(), v = random.nextFloat() * (1 - u);
            return new BodyWound(new UUID(seed, attempt), WoundKind.SCAR, triangle, u, v, 1, 1, 0, 0);
        }
        return null;
    }
    /**
     * Where dirt sits: anywhere a scar may, and also where bare skin shows in front, under the mouth and out on the cheeks, clear of the face.
     * {@code front}: there, so that one of every two is to be seen from before it.
     */
    private BodyWound dirtSite(long seed, boolean front) {
        var mesh = mesh();
        if (!front || mesh == null || mesh.skinCount < 3 || entity.body().faceMarks()) return site(seed);
        float wide = 0, high = 0;
        for (int i = 0; i < mesh.skinCount; i++) { wide = Math.max(wide, Math.abs(mesh.points[i * 3])); high = Math.max(high, mesh.points[i * 3 + 1]); }
        var random = new Random(seed);
        for (int attempt = 0; attempt < 400; attempt++) {
            int triangle = random.nextInt(mesh.skinCount / 3) * 3;
            var n = mesh.normal(triangle);
            float x = Math.abs(mesh.points[triangle * 3]) / wide, y = mesh.points[triangle * 3 + 1] / high;
            if (!n.isFinite() || n.z > -.25f || n.y < -.5f || !(y > .06f && y < .15f || x > .74f && y < .42f)) continue;
            float u = random.nextFloat(), v = random.nextFloat() * (1 - u);
            return new BodyWound(new UUID(seed, attempt), WoundKind.SCAR, triangle, u, v, 1, 1, 0, 0);
        }
        return site(seed);
    }
    private boolean addScarAt(BodyWound site, int severity) {
        if (site == null || scars.size() >= MAX_SCARS) return false;
        scars.add(new BodyWound(ModRandom.identity(entity.getRandom()), WoundKind.SCAR, site.triangle(), site.u(), site.v(), Math.clamp(severity, 1, 3),
                .8f + entity.getRandom().nextFloat() * .6f, 0, 0));
        return true;
    }

    /** Called every 20 ticks on the server. Returns true when the drawn marks changed. */
    boolean tick(Identity identity) {
        if (!rolled && entity.tickCount > 40) {
            rolled = true;
            if (identity.free() && entity.family().stage() != FamilyLife.Stage.BABY) {
                var random = entity.getRandom();
                if (random.nextDouble() < START_GRIME) grime = random.nextDouble() < .7 ? 1 : random.nextDouble() < .85 ? 2 : 3;
                if (random.nextDouble() < START_SCAR) addScarAt(site(random.nextLong()), 1 + random.nextInt(2));
            }
        }
        float hygiene = entity.life().hygiene();
        if (lastHygiene >= 0 && hygiene - lastHygiene >= 10 && grime > 0) { grime--; soil = 0; }   // a real wash
        lastHygiene = hygiene;
        if (identity.free() && entity.habitat().vagrant() && grime < 2 && hygiene < 80 && ++soil >= 360) { grime++; soil = 0; }  // ~6 min wandering
        if (Sky.at(entity.level(), entity.blockPosition()).wet()) {
            if (grime > 0 && ++rain >= 40) { grime--; rain = 0; }  // ~40 s in the rain
        } else rain = 0;
        int level = dirt();
        boolean changed = level != shown || scars.size() != shownScars;
        shown = level; shownScars = scars.size();
        return changed;
    }

    /** Every completed wound treatment retains the original surface site, including orange juice. */
    public void healed(BodyWound wound) {
        if (entity.level().isClientSide || !entity.isAlive()) return;
        double base = switch (wound.kind()) {
            case TEAR -> .6;
            case SCORCH -> .5;
            case DENT -> .25;
            case SCRATCH -> .12;
            default -> 0;
        };
        if (base == 0) return;
        double chance = wound.peakSeverity() >= 3 ? 1 : Math.min(1, base + .2 * (wound.peakSeverity() - 1));
        double roll=entity.getRandom().nextDouble();
        boolean formed = roll < chance;
        if (formed) {
            // Bound the saved/synced history, but never discard the newly healed severe wound's scar.
            if (scars.size() >= MAX_SCARS) {
                var oldest = scars.removeFirst();
                GameplayLog.event(entity,"body","oldest scar retired at capacity; scar={} replacementWound={}",oldest.id(),wound.id());
            }
            scars.add(new BodyWound(wound.id(), WoundKind.SCAR, wound.triangle(), wound.u(), wound.v(),
                    wound.peakSeverity(), wound.size(), 0, 0, wound.peakSeverity(), wound.shape()));
            rolled = true;
            entity.syncMarks(write(visible()));
        }
        GameplayLog.event(entity,"body","scar {} from {}/{} wound (peak {}, chance {}%, roll {}%); wound={} reason={}",
                formed?"formed":"not formed",wound.kind().id(),wound.shape().id(),wound.peakSeverity(),Math.round(chance*100),Math.round(roll*100),
                wound.id(),formed?"added":roll>=chance?"chance":"invalid_site");
    }

    /** The synced list: dirt patches, then scars. Dirt positions are deterministic per individual so they stay put. */
    public List<BodyWound> visible() {
        var result = new ArrayList<BodyWound>();
        int level = dirt();
        for (int i = 0; i < Math.min(MAX_PATCHES, level * 2); i++) {
            var spot = dirtSite(entity.getUUID().getLeastSignificantBits() * 31 + i * 7919L, i % 2 == 1);
            if (spot != null) result.add(new BodyWound(new UUID(entity.getUUID().getMostSignificantBits(), i), WoundKind.DIRT, spot.triangle(),
                    spot.u(), spot.v(), level, 1.1f + (i % 3) * .35f, 0, 0));
        }
        result.addAll(scars);
        return result;
    }
    public static CompoundTag write(List<BodyWound> marks) { return WoundTags.write(marks); }
    /** Unlike {@link WoundTags#read}, the mark list is not capped at the eight-wound limit. */
    public static List<BodyWound> read(CompoundTag tag) {
        var result = new ArrayList<BodyWound>();
        for (Tag raw : tag.getList("Wounds", Tag.TAG_COMPOUND)) {
            var w = (CompoundTag) raw;
            if (!w.hasUUID("Id")) continue;
            var kind = WoundKind.parse(w.getString("Kind"));
            result.add(new BodyWound(w.getUUID("Id"), kind, w.getInt("Triangle"), w.getFloat("U"), w.getFloat("V"),
                    Math.max(1, w.getInt("Severity")), w.getFloat("Size"), 0, 0, Math.max(1, w.getInt("Severity")),
                    WoundShape.parse(w.getString("Shape"), kind)));
            if (result.size() >= MAX_SCARS + MAX_PATCHES) break;
        }
        return List.copyOf(result);
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putBoolean("Rolled", rolled); tag.putInt("Grime", grime); tag.putInt("Soil", soil); tag.putInt("Rain", rain);
        var list = new ListTag();
        scars.forEach(s -> list.add(WoundTags.save(s)));
        tag.put("Scars", list);
        return tag;
    }
    void load(CompoundTag tag) {
        rolled = tag.getBoolean("Rolled"); grime = Math.clamp(tag.getInt("Grime"), 0, 3);
        soil = Math.clamp(tag.getInt("Soil"), 0, 100000); rain = Math.clamp(tag.getInt("Rain"), 0, 1000);
        scars.clear();
        for (Tag raw : tag.getList("Scars", Tag.TAG_COMPOUND)) {
            var w = (CompoundTag) raw;
            if (!w.hasUUID("Id") || scars.size() >= MAX_SCARS) continue;
            scars.add(new BodyWound(w.getUUID("Id"), WoundKind.SCAR, w.getInt("Triangle"), w.getFloat("U"), w.getFloat("V"),
                    Math.max(1, w.getInt("Severity")), w.getFloat("Size"), 0, 0, Math.max(1, w.getInt("Severity")),
                    WoundShape.parse(w.getString("Shape"), WoundKind.SCAR)));
        }
        shown = shownScars = -1; lastHygiene = -1;
    }
}
