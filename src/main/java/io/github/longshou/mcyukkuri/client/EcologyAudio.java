package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.registry.ModSounds;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.EntityBoundSoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Starts once at the synchronized singing phase; stops on interruption or loss of tracking. */
public final class EcologyAudio {
    private static ClientLevel previous;
    private static final Map<UUID,Long> SEEN=new HashMap<>();
    private static final Map<UUID,Song> ACTIVE=new HashMap<>();
    private static final Set<UUID> PRESENT=new HashSet<>();
    /** True when the viewer is the owner behind a wall during a forbidden secret song (holds back real song/voice/bubble/notes). */
    public static boolean songHidden(YukkuriView e, Player viewer) {
        if (viewer == null || !e.getBehaviorId().equals(Behaviors.SING) || e.silencedOwnerId() != viewer.getId()) return false;
        return !(e instanceof Entity raw) || !viewer.hasLineOfSight(raw);
    }
    public static void tick(ClientTickEvent.Post event) {
        var mc=Minecraft.getInstance();
        if(mc.level!=previous){ACTIVE.values().forEach(mc.getSoundManager()::stop);ACTIVE.clear();SEEN.clear();PRESENT.clear();previous=mc.level;}
        if(mc.level==null||mc.isPaused())return;
        boolean hadEntries=!SEEN.isEmpty()||!ACTIVE.isEmpty();
        try{
            for(var visible:mc.level.entitiesForRendering())if(visible instanceof YukkuriEntity source){
                YukkuriView e=source;
                UUID id=e.getUUID();
                if(hadEntries)PRESENT.add(id);
                if(!e.getBehaviorId().equals(Behaviors.SING)||songHidden(e,mc.player)){
                    var prior=ACTIVE.remove(id);
                    if(prior!=null)mc.getSoundManager().stop(prior);
                    continue;
                }
                long start=e.getBehaviorStartTick();
                Long old=SEEN.put(id,start);
                if(old!=null&&old==start)continue;
                long age=e.level().getGameTime()-start;
                if(age<0||age>5||e.isSilent()||!e.isAlive())continue;
                Song song=new Song(source);var prior=ACTIVE.put(id,song);
                if(prior!=null)mc.getSoundManager().stop(prior);mc.getSoundManager().play(song);
            }
            if(hadEntries){
                if(!SEEN.isEmpty())SEEN.keySet().retainAll(PRESENT);
                if(!ACTIVE.isEmpty())ACTIVE.entrySet().removeIf(entry->{
                    if(PRESENT.contains(entry.getKey())&&!entry.getValue().expired())return false;
                    mc.getSoundManager().stop(entry.getValue());return true;
                });
            }
        }finally{
            PRESENT.clear();
        }
    }
    private static final class Song extends EntityBoundSoundInstance {
        private final YukkuriView owner;
        private final long start;
        Song(YukkuriEntity e){
            super(ModSounds.event("ecology.song."+(e.getVariant().assetId().contains("marisa")?"marisa":"reimu")),
                    SoundSource.NEUTRAL,.65f*VoiceScale.volume(e),VoiceScale.pitch(e),e,e.getUUID().getLeastSignificantBits());
            owner=e;start=owner.getBehaviorStartTick();
        }
        boolean expired(){return isStopped()||!owner.isAlive()||owner.isRemoved()||owner.isSilent()
                ||!owner.getBehaviorId().equals(Behaviors.SING)||owner.getBehaviorStartTick()!=start;}
        @Override public void tick(){super.tick();if(expired())stop();}
    }
    private EcologyAudio(){}
}
