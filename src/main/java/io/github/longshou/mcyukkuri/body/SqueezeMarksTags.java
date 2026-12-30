package io.github.longshou.mcyukkuri.body;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** NBT encoding for {@link SqueezeMarks.Mark}, mirroring {@link WoundTags}. */
public final class SqueezeMarksTags {
    private static final String LIST = "SqueezeMarks";

    private SqueezeMarksTags() {}

    public static CompoundTag save(SqueezeMarks.Mark m) {
        var t = new CompoundTag();
        t.putUUID("Id", m.id());
        t.putInt("Triangle", m.triangle());
        t.putFloat("U", m.u());
        t.putFloat("V", m.v());
        t.putFloat("Intensity", m.intensity());
        t.putInt("Remaining", m.remainingTicks());
        t.putInt("Total", m.totalTicks());
        t.putFloat("Strain", m.strain());
        return t;
    }

    public static CompoundTag write(List<SqueezeMarks.Mark> marks) {
        return write(marks, 0f, 0f);
    }

    public static CompoundTag write(List<SqueezeMarks.Mark> marks, float keptGrip, float keptClamp) {
        return write(marks, keptGrip, keptClamp, 0f);
    }

    public static CompoundTag write(List<SqueezeMarks.Mark> marks, float keptGrip, float keptClamp, float cheekFill) {
        return write(marks, keptGrip, keptClamp, cheekFill, 0f, 0);
    }

    public static CompoundTag write(List<SqueezeMarks.Mark> marks, float keptGrip, float keptClamp, float cheekFill,
                                    float struggle, int struggleFlags) {
        return write(marks, keptGrip, keptClamp, cheekFill, struggle, struggleFlags, 0f);
    }

    public static CompoundTag write(List<SqueezeMarks.Mark> marks, float keptGrip, float keptClamp, float cheekFill,
                                    float struggle, int struggleFlags, float mouthSmear) {
        var t = new CompoundTag();
        var list = new ListTag();
        for (var m : marks) if (!m.expired()) list.add(save(m));
        t.put(LIST, list);
        if (keptGrip > 0.001f) t.putFloat("KeptGrip", Math.clamp(keptGrip, 0f, SqueezeMarks.MAX_KEPT));
        if (keptClamp > 0.001f) t.putFloat("KeptClamp", Math.clamp(keptClamp, 0f, SqueezeMarks.MAX_KEPT));
        if (cheekFill > 0.01f) t.putFloat("CheekFill", Math.clamp(cheekFill, 0f, 1f));
        if (struggle > 0.01f) t.putFloat("Struggle", Math.clamp(struggle, 0f, 1f));
        if (struggleFlags != 0) t.putByte("StruggleFlags", (byte) struggleFlags);
        if (mouthSmear > 0.01f) t.putFloat("MouthSmear", Math.clamp(mouthSmear, 0f, 1f));
        return t;
    }

    public static float readMouthSmear(CompoundTag tag) {
        return tag != null && tag.contains("MouthSmear") && Float.isFinite(tag.getFloat("MouthSmear"))
                ? Math.clamp(tag.getFloat("MouthSmear"), 0f, 1f) : 0f;
    }

    public static float readCheekFill(CompoundTag tag) {
        return tag != null && tag.contains("CheekFill") && Float.isFinite(tag.getFloat("CheekFill"))
                ? Math.clamp(tag.getFloat("CheekFill"), 0f, 1f) : 0f;
    }

    public static float readStruggle(CompoundTag tag) {
        return tag != null && tag.contains("Struggle") && Float.isFinite(tag.getFloat("Struggle"))
                ? Math.clamp(tag.getFloat("Struggle"), 0f, 1f) : 0f;
    }

    public static int readStruggleFlags(CompoundTag tag) {
        return tag != null && tag.contains("StruggleFlags") ? tag.getByte("StruggleFlags") & 0xFF : 0;
    }

    public static float readKeptGrip(CompoundTag tag) {
        return tag != null && tag.contains("KeptGrip") && Float.isFinite(tag.getFloat("KeptGrip"))
                ? Math.clamp(tag.getFloat("KeptGrip"), 0f, SqueezeMarks.MAX_KEPT) : 0f;
    }

    public static float readKeptClamp(CompoundTag tag) {
        return tag != null && tag.contains("KeptClamp") && Float.isFinite(tag.getFloat("KeptClamp"))
                ? Math.clamp(tag.getFloat("KeptClamp"), 0f, SqueezeMarks.MAX_KEPT) : 0f;
    }

    public static List<SqueezeMarks.Mark> read(CompoundTag tag) {
        if (tag == null || !tag.contains(LIST, Tag.TAG_LIST)) return List.of();
        var result = new ArrayList<SqueezeMarks.Mark>();
        for (var raw : tag.getList(LIST, Tag.TAG_COMPOUND)) {
            var m = (CompoundTag) raw;
            if (!m.hasUUID("Id") || result.size() >= SqueezeMarks.MAX_MARKS) continue;
            var mark = new SqueezeMarks.Mark(
                    m.getUUID("Id"),
                    m.getInt("Triangle"),
                    m.getFloat("U"),
                    m.getFloat("V"),
                    m.getFloat("Intensity"),
                    m.getInt("Remaining"),
                    m.getInt("Total"),
                    m.getFloat("Strain"));
            if (!mark.expired()) result.add(mark);
        }
        return List.copyOf(result);
    }
}
