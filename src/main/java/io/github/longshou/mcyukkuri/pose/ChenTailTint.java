package io.github.longshou.mcyukkuri.pose;

/** Chen's tails share their texture with her brown hair. The last two segments already have white tips. */
public final class ChenTailTint {
    private ChenTailTint() {}

    public static int apply(String part, int surface) {
        if (!part.startsWith("chen_tail_") || part.endsWith("5") || part.endsWith("6")) return surface;
        int fur = part.endsWith("4") ? 0x4a79ac : 0x406998;
        if (surface == 0xffffff) return fur;
        // Preserve the shading of burns on the fur.
        int r = (fur >> 16 & 255) * (surface >> 16 & 255) / 255;
        int g = (fur >> 8 & 255) * (surface >> 8 & 255) / 255;
        int b = (fur & 255) * (surface & 255) / 255;
        return r << 16 | g << 8 | b;
    }
}
