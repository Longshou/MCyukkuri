package io.github.longshou.mcyukkuri.entity.component;

import java.util.Objects;

/** Typed identity; instances are owned by one entity, never constructed by lookup. */
public final class ComponentKey<C> {
    private static int nextSlot;

    private final String id;
    private final Class<C> type;
    private final int slot;

    public ComponentKey(String id, Class<C> type) {
        this.id = Objects.requireNonNull(id);
        this.type = Objects.requireNonNull(type);
        this.slot = allocateSlot();
    }

    private static synchronized int allocateSlot() {
        return nextSlot++;
    }

    public String id() { return id; }
    public Class<C> type() { return type; }
    public int slot() { return slot; }

    @Override public boolean equals(Object other) {
        return this == other || other instanceof ComponentKey<?> key
                && id.equals(key.id) && type.equals(key.type);
    }

    @Override public int hashCode() { return Objects.hash(id, type); }

    @Override public String toString() { return "ComponentKey[id=" + id + ", type=" + type + "]"; }
}
