package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.registry.ModSounds;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.EntityBoundSoundInstance;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Audio follows synchronized speech sequences, never render calls. */
public final class DialogueAudio {
    private static final Map<UUID, Integer> SEEN = new HashMap<>();
    private static final Map<UUID, Voice> ACTIVE = new HashMap<>();
    private static final Set<UUID> PRESENT = new HashSet<>();
    private static ClientLevel previousLevel;
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level != previousLevel) {
            ACTIVE.values().forEach(mc.getSoundManager()::stop);
            ACTIVE.clear(); SEEN.clear(); PRESENT.clear(); previousLevel = mc.level;
        }
        if (mc.level == null || mc.isPaused()) return;
        boolean hadEntries = !SEEN.isEmpty() || !ACTIVE.isEmpty();
        try {
            for (var entity : mc.level.entitiesForRendering()) {
                if (!(entity instanceof YukkuriEntity source)) continue;
                YukkuriView y = source;
                UUID id = y.getUUID();
                if (hadEntries) PRESENT.add(id);
                if (EcologyAudio.songHidden(y, mc.player)) {
                    Voice old = ACTIVE.remove(id);
                    if (old != null) mc.getSoundManager().stop(old);
                    continue;
                }
                int seq = y.speechSequence();
                Integer prior = SEEN.put(id, seq);
                if (prior != null && prior == seq) continue;
                Voice old = ACTIVE.remove(id);
                if (old != null) mc.getSoundManager().stop(old);
                long now = mc.level.getGameTime();
                long age = now - y.speechStart();
                var line = NativeDialogue.byKey(y.getDialogueKey());
                if (line == null || !y.isAlive() || y.isSilent() || age < 0 || (prior == null && age > 5)
                        || now >= y.speechEnd()) continue;
                String sound = line.soundFor(y.getVariant().dialogueSpecies(), y.speechVoiceTier());
                if (sound.isEmpty()) continue;
                Voice voice = new Voice(source, sound, (line.events().contains("lifted_sky") || line.events().contains("airborne")) && !source.speechMuffled());
                ACTIVE.put(id, voice); mc.getSoundManager().play(voice);
            }
            if (hadEntries) {
                if (!SEEN.isEmpty()) SEEN.keySet().retainAll(PRESENT);
                if (!ACTIVE.isEmpty()) ACTIVE.entrySet().removeIf(entry -> {
                    if (PRESENT.contains(entry.getKey()) && !entry.getValue().expired()) return false;
                    mc.getSoundManager().stop(entry.getValue()); return true;
                });
            }
        } finally {
            PRESENT.clear();
        }
    }
    private static final class Voice extends EntityBoundSoundInstance {
        private final YukkuriView owner;
        private final int sequence;
        private final long soundEnd;
        Voice(YukkuriEntity source, String sound, boolean loud) {
            super(ModSounds.event(sound), SoundSource.NEUTRAL,
                    (loud ? 1.0f : .75f) * VoiceScale.volume(source)
                            * (source.speechMuffled() ? .45f : underwaterMuffled(source) ? .65f : 1f),
                    VoiceScale.pitch(source)
                            * (source.speechMuffled() ? .88f : underwaterMuffled(source) ? .84f : 1f),
                    source, source.getRandom().nextLong());
            this.owner = source; this.sequence = owner.speechSequence();
            // Lower pitch lengthens a clip; a new speech sequence still interrupts it immediately.
            soundEnd = owner.speechStart() + (long) Math.ceil((owner.speechEnd() - owner.speechStart()) / (double) pitch);
        }
        private static boolean underwaterMuffled(YukkuriEntity source) {
            return source.profile().amphibious() && source.isInWaterOrBubble();
        }
        @Override public void tick() {
            super.tick();
            if (expired()) stop();
        }
        boolean expired() { return isStopped() || !owner.isAlive() || owner.isSilent() || owner.speechSequence()!=sequence
                || owner.level().getGameTime()>=Math.max(owner.speechEnd(), soundEnd); }
    }
    private DialogueAudio() {}
}
