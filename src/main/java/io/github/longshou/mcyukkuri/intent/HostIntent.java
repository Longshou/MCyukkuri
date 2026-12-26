package io.github.longshou.mcyukkuri.intent;

import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import java.util.UUID;

/** An intent that works on one {@link SurfaceHost}. The host derives {@code unloadRequested(YukkuriEntity)} (and {@code attended()}) from the intent a body near it is running, so these accessors are the whole contract. */
public interface HostIntent extends Intent {
    SurfaceHost host();

    /** Which young this intent asks to leave the host now, or null when it asks nobody off (attending or lifting first). */
    default UUID unloadTarget() { return null; }
}
