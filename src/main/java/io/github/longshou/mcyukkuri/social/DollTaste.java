package io.github.longshou.mcyukkuri.social;

/** Pure taste-and-mood rules for doll fondness (no Minecraft types). */
public final class DollTaste {
    /**
     * Pure taste-and-mood gate for species without a doll item of their own:
     * attached/timid bodies like dolls unless actively enraged; unattached bodies only when lonely, warm and calm.
     */
    public static boolean likesDoll(int attachment, int friendliness, double timid, int boldness,
                                    double affectionNeed, double affectionThreshold, float unease, boolean angry) {
        if (angry) return false;
        if (attachment >= 30 || timid >= Temperament.TOP35) return true;
        return unease < 60f && affectionNeed >= affectionThreshold && friendliness >= 45 && boldness < 70;
    }

    private DollTaste() {}
}
