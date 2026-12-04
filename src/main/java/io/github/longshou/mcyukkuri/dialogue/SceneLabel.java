package io.github.longshou.mcyukkuri.dialogue;

import net.minecraft.network.chat.Component;

/**
 * Distinguishes display-only museum scene labels from player-given custom names.
 * Scene actors carry {@link #MARKER} in their {@code CustomName} component's style {@code insertion}
 * field (synced by vanilla without a new entity data slot and invisible on overhead labels).
 * Both server and client dialogue {@code {self}} paths call {@link #selfName(Component)} so marked
 * labels fall back to the species self-name, while a vanilla name tag overwrites {@code CustomName}
 * without the marker and keeps working as the pet's self-name.
 */
public final class SceneLabel {
    public static final String MARKER = "mcyukkuri:scene_label";

    /** True when a component style insertion value marks a display-only museum scene label. */
    public static boolean isMarker(String insertion) {
        return MARKER.equals(insertion);
    }

    /** Returns {@code text} for {@code {self}} unless absent, empty, or carrying {@link #MARKER}. */
    public static String selfName(String text, String insertion) {
        if (text == null || text.isEmpty() || isMarker(insertion)) return null;
        return text;
    }

    /** True when {@code component} or any of its siblings carries {@link #MARKER}. */
    public static boolean isSceneLabel(Component component) {
        if (component == null) return false;
        if (isMarker(component.getStyle().getInsertion())) return true;
        for (Component sibling : component.getSiblings()) {
            if (isSceneLabel(sibling)) return true;
        }
        return false;
    }

    /**
     * Player-given custom name text for dialogue {@code {self}}, or {@code null} when absent, empty,
     * or carrying the display-only scene-label marker.
     */
    public static String selfName(Component customName) {
        if (customName == null || isSceneLabel(customName)) return null;
        return selfName(customName.getString(), null);
    }

    private SceneLabel() {}
}
