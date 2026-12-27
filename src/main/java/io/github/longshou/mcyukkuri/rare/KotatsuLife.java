package io.github.longshou.mcyukkuri.rare;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.headwear.Headwear;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;

/**
 * The kotatsu a kotatsu Marisa wears: a heater burning her own food, the mushroom stew that grows on its table, and what is
 * left when it breaks. The stew is one vanilla item that exists once: on the table, then in a mouth, a hand or on the ground.
 */
public final class KotatsuLife {
    private final YukkuriEntity entity;
    private boolean fuelled = true, ripe, broke;
    /** Seconds the stew now growing has cooked, and how many have ripened: a refusal is about one stew. */
    private int cooked, batch;

    public KotatsuLife(YukkuriEntity entity) { this.entity = entity; }

    public boolean fuelled() { return fuelled; }
    public boolean ripe() { return ripe; }
    public int batch() { return batch; }
    public int cooked() { return cooked; }
    private boolean kind() { return entity.subspecies().kind() == io.github.longshou.mcyukkuri.subspecies.SubspeciesLife.Kind.KOTATSU_MARISA; }
    /** Her table is gone to pieces or burned (taking it off her is not breaking it). */
    public boolean broken() {
        if (!kind()) return false;
        var state = entity.headwear().state();
        return state == Headwear.State.SHATTERED || state == Headwear.State.LOST;
    }
    /** Seen from outside: the heater is burning. */
    public boolean glowing() { return RareForms.kotatsu(entity) && fuelled && entity.life().kotatsuDeficit() > 0; }
    /** The quilt left to wrap herself in: the table broke, it did not burn. */
    public boolean wrapped() { return broken() && entity.headwear().state() == Headwear.State.SHATTERED; }

    public void tick() {
        if (entity.level().isClientSide || !entity.isAlive() || entity.tickCount % 20 != 0 || !kind()) return;
        if (!RareForms.kotatsu(entity)) {
            spill("table_gone");
            cooked = 0;
            // Marked once it is heard: a line still in her mouth does not swallow the cry.
            if (broken() && !broke && entity.life().coldNow() && entity.speakCue("kotatsu_broken")) {
                broke = true;
                GameplayLog.event(entity, "kotatsu", "broken and cold wrapped={} felt={}", wrapped(), entity.life().feltTemperature());
            }
            return;
        }
        broke = false;
        var temper = entity.life().personality().temperament();
        boolean was = fuelled;
        fuelled = KotatsuRules.fuelled(fuelled, entity.life().nutrition(), temper.patient());
        if (was != fuelled)
            GameplayLog.event(entity, "kotatsu", "heater {} nutrition={}", fuelled ? "on" : "off", entity.life().nutrition());
        float burn = KotatsuRules.burn(fuelled, entity.life().kotatsuDeficit(), entity.life().nutritionDemand());
        if (burn > 0) entity.life().burnNutrition(burn);
        if (ripe) {
            if (KotatsuRules.eatsOwn(entity.life().nutrition(), temper.patient()) && !entity.life().isSleeping()) serve(entity);
        } else if (KotatsuRules.cooks(cooked > 0, entity.life().nutrition(), temper.selfish())) {
            entity.life().burnNutrition(KotatsuRules.STEW_COST / KotatsuRules.GROW_SECONDS);
            if (++cooked >= KotatsuRules.GROW_SECONDS) {
                cooked = 0;
                ripe = true;
                batch++;
                Performances.play(entity, "joy.supply_found", Facts.of("kotatsu_stew_ripe"));
                GameplayLog.event(entity, "kotatsu", "stew ripe batch={} nutrition={}", batch, entity.life().nutrition());
            }
        }
    }

    /** The stew leaves the table into {@code eater}'s mouth; false when it cannot start eating now. */
    public boolean serve(YukkuriEntity eater) {
        if (!ripe || !eater.life().canEat() || !eater.life().beginMeal(new ItemStack(Items.MUSHROOM_STEW), null, false)) return false;
        ripe = false;
        GameplayLog.event(entity, "kotatsu", "stew eaten batch={} by={}", batch, eater.getUUID());
        return true;
    }

    /** A person scoops it into a bowl, as from a mooshroom. */
    public void scoop(Player player, InteractionHand hand) {
        if (!ripe) return;
        ripe = false;
        player.setItemInHand(hand, ItemUtils.createFilledResult(player.getItemInHand(hand), player,
                new ItemStack(Items.MUSHROOM_STEW), false));
        boolean gladly = entity.life().personality().temperament().caring() >= .5;
        if (gladly) Performances.play(entity, "joy.ration_give", Facts.of("share").to(player));
        else Performances.play(entity, "sad.accessory_lost", Facts.of("kotatsu_stew_robbed").to(player));
        GameplayLog.event(entity, "kotatsu", "stew taken batch={} player={} gladly={}", batch, player.getUUID(), gladly);
    }

    /** A table that is no longer on her head, or a body that dies, leaves the stew on the ground. */
    public void spill(String why) {
        if (!ripe || entity.level().isClientSide) return;
        if (ItemContact.release(entity, new ItemStack(Items.MUSHROOM_STEW), 10) == null) return;
        ripe = false;
        GameplayLog.event(entity, "kotatsu", "stew spilled batch={} reason={}", batch, why);
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putBoolean("Fuelled", fuelled);
        tag.putBoolean("Ripe", ripe);
        tag.putInt("Cooked", cooked);
        tag.putInt("Batch", batch);
        return tag;
    }
    public void load(CompoundTag tag) {
        fuelled = !tag.contains("Fuelled") || tag.getBoolean("Fuelled");
        ripe = tag.getBoolean("Ripe");
        cooked = tag.getInt("Cooked");
        batch = tag.getInt("Batch");
    }
}
