package io.github.longshou.mcyukkuri.rare;

import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.body.WoundPlacement;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.headwear.Headwear;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.motor.action.HopPick;
import io.github.longshou.mcyukkuri.motor.action.Pick;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.WeatherReaction;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * The kotatsu a kotatsu Marisa wears: a heater burning her own food, the mushroom stew that grows on its table, and what is
 * left when it breaks. The stew is one vanilla item that exists once: on the table, then in a mouth, a hand or on the ground.
 */
public final class KotatsuLife {
    private final YukkuriEntity entity;
    private boolean fuelled = true, ripe, broke;
    /** Seconds the stew now growing has cooked, and how many have ripened: a refusal is about one stew. */
    private int cooked, batch;
    /** For the eye only: the heater burning high, who eats what was in the pot, and until when the emptied pot stays. */
    private boolean high;
    private YukkuriEntity eater;
    private long emptyUntil;
    /** Who asks for the stew or was given it, and until when she minds it. */
    private YukkuriEntity guest;
    private long guestUntil;
    /** How long she has stayed at her current spot (ticks), and a cold companion she agreed to pause and warm. */
    private static final int WARMTH_STAY_TICKS = 400;
    private BlockPos stillAt;
    private int stillTicks;
    private UUID warmthGuest;
    private long warmthGuestUntil;

    public KotatsuLife(YukkuriEntity entity) { this.entity = entity; }

    public boolean fuelled() { return fuelled; }
    public boolean ripe() { return ripe; }
    public int batch() { return batch; }
    public int cooked() { return cooked; }
    private boolean kind() { return entity.subspecies().kind() == io.github.longshou.mcyukkuri.subspecies.SubspeciesLife.Kind.KOTATSU_MARISA; }
    /** Her table is gone to pieces or burned, and stays broken until it is whole again (taking it off her is not breaking it). */
    public boolean broken() {
        if (!kind()) return false;
        var state = entity.headwear().state();
        return state == Headwear.State.SHATTERED || state == Headwear.State.REASSEMBLING || state == Headwear.State.LOST;
    }
    /** The warmth she gives this second: what she burns for, and what her neighbours get ({@link KotatsuRules#output}). */
    public double output() {
        return RareForms.kotatsu(entity) ? KotatsuRules.output(fuelled, entity.life().kotatsuDeficit(), entity.life().nutritionDemand()) : 0;
    }
    /** Seen from outside: the heater is burning, and whether it burns high. */
    public boolean glowing() { return output() > 0; }
    public boolean burnsHigh() { return high; }
    /** The pot as it is seen on the table ({@link KotatsuRules#POT_FULL}). */
    public int pot() {
        if (!RareForms.kotatsu(entity)) return KotatsuRules.POT_NONE;
        if (ripe) return KotatsuRules.POT_FULL;
        if (eater != null) return KotatsuRules.eaten(eater.life().mealTicks(), MEAL);
        return emptyUntil > 0 ? KotatsuRules.POT_EMPTY : KotatsuRules.growing(cooked);
    }
    /** Ticks an ordinary mouthful takes until it is swallowed: the pot is empty by then. */
    private static final int MEAL = 45;
    /** Middle of the pot in model units: on the board, near the edge over her face (YukkuriModel.KOTATSU_POT draws it there). */
    private static final Vector3f POT = new Vector3f(0, 13.6f, -3.9f);
    /** The edge of the board over her face, in model units. */
    private static final float EDGE = 7.6f;
    public Vec3 potAt() { return entity.position().add(new Vec3(WoundPlacement.transform(entity).transformPosition(new Vector3f(POT)))); }
    /** Where {@code comer} stands to get at the pot: before her face, its own front at the edge of the board. */
    public Vec3 beforePot(YukkuriEntity comer) {
        double edge = EDGE / 16 * entity.growthScale() * entity.getScale();
        return entity.position().add(MouthPlacement.outward(entity).multiply(1, 0, 1).normalize().scale(edge + comer.getBbWidth() / 2));
    }
    /** The quilt left to wrap herself in: the table broke, it did not burn. */
    public boolean wrapped() { return broken() && entity.headwear().state() != Headwear.State.LOST; }

    public void tick() {
        if (entity.level().isClientSide || !entity.isAlive() || !kind()) return;
        if (eater != null && (eater.isRemoved() || eater.life().mealTicks() == 0)) emptied();
        if (emptyUntil > 0 && entity.level().getGameTime() >= emptyUntil) emptyUntil = 0;
        if (entity.tickCount % 20 != 0) return;
        BlockPos here = entity.blockPosition();
        if (stillAt == null || here.distSqr(stillAt) > 1) {
            stillAt = here.immutable();
            stillTicks = 0;
        } else {
            stillTicks = Math.min(24000, stillTicks + 20);
        }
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
        double output = output();
        high = KotatsuRules.high(high, output / (RareForms.KOTATSU_WARMTH * entity.life().nutritionDemand()), entity.life().nutrition(), temper.patient());
        float burn = KotatsuRules.burn(output);
        if (burn > 0) entity.life().burnNutrition(burn);
        if (ripe) {
            if (!frightened() && KotatsuRules.eatsOwn(entity.life().nutrition(), temper.patient()) && !entity.life().isSleeping()
                    && entity.life().canEat() && entity.life().beginMeal(stew(KotatsuRules.Way.EATEN), null, false)) pot(entity).take();
        } else if (!entity.coldStiff() && KotatsuRules.cooks(cooked > 0, entity.life().nutrition(), temper.selfish())) {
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

    /** She heard somebody ask for the stew, or gave it: for {@code ticks} she minds it, while it stays near and the stew is there. */
    void minds(YukkuriEntity asker, int ticks) {
        guest = asker;
        guestUntil = entity.level().getGameTime() + ticks;
    }
    void letGo(YukkuriEntity asker) { if (guest == asker) guest = null; }
    public YukkuriEntity guest() {
        return guest != null && ripe && guest.isAlive() && entity.level().getGameTime() < guestUntil && entity.distanceTo(guest) < 4 ? guest : null;
    }

    /** Ticks she has stayed within one block of {@code stillAt}; a walking heater scores below a standing fire or cover. */
    public int stillTicks() { return stillTicks; }

    /** A cold companion asks her to pause and share her warmth; friendly or kin kotatsu stay a while when able. */
    public boolean askWarmth(YukkuriEntity asker) {
        if (asker == null || asker == entity || !asker.isAlive() || !glowing() || !entity.isAlive()
                || entity.life().isSleeping() || entity.isPanicking() || entity.coldStiff()) return false;
        if (!WeatherReaction.welcomesColdHuddle(entity, asker, true, asker.life().temperature().freezing())) return false;
        warmthGuest = asker.getUUID();
        warmthGuestUntil = entity.level().getGameTime() + WARMTH_STAY_TICKS;
        return true;
    }

    /** The cold companion she agreed to stay still and warm, while both remain near and the heater glows. */
    public YukkuriEntity warmthGuest() {
        if (warmthGuest == null || !glowing() || entity.level().getGameTime() >= warmthGuestUntil
                || !(entity.level() instanceof ServerLevel server)) return null;
        return server.getEntity(warmthGuest) instanceof YukkuriEntity g && g.isAlive()
                && g.distanceToSqr(entity) <= 36 && g.life().temperature().cold() ? g : null;
    }

    /** The stew as {@code taker}'s mouth takes it out of the pot. */
    public Pick.Source pot(YukkuriEntity taker) {
        return new Pick.Source() {
            @Override public ItemStack item() { return ripe ? stew(KotatsuRules.Way.EATEN) : ItemStack.EMPTY; }
            @Override public double gap(YukkuriEntity body) { return HopPick.gap(body, potAt()); }
            @Override public void take() {
                ripe = false;
                eater = taker;
                GameplayLog.event(entity, "kotatsu", "stew eaten batch={} by={}", batch, taker.getUUID());
            }
            @Override public Vec3 at() { return potAt(); }
        };
    }
    /** While the fright of something lasts, as of a hand that hurt her, she has no thought for her pot. */
    private boolean frightened() {
        var feeling = entity.mind().feeling();
        return feeling.kind() == EmotionCourse.Kind.TERROR && !feeling.fading();
    }
    private void emptied() {
        eater = null;
        emptyUntil = entity.level().getGameTime() + KotatsuRules.POT_STAYS;
    }

    /** One that cannot get up to the pot is given it: she tips it out before it. */
    public boolean tip(YukkuriEntity asker) {
        Vec3 at = potAt();
        return pour(at, asker.position().subtract(at).multiply(1, 0, 1).normalize().scale(.12), "given");
    }
    private boolean pour(Vec3 at, Vec3 velocity, String why) {
        if (!ripe || entity.level().isClientSide || ItemContact.release(entity, stew(KotatsuRules.Way.SPILT), at, velocity) == null) return false;
        ripe = false;
        emptied();
        GameplayLog.event(entity, "kotatsu", "stew spilled batch={} reason={}", batch, why);
        return true;
    }

    /** The stew as it leaves the table: a person's take (bowl or empty hand) carries a bowl; otherwise it is all food and leaves nothing. */
    private static ItemStack stew(KotatsuRules.Way way) {
        var stew = new ItemStack(Items.MUSHROOM_STEW);
        if (way.bowlsOut() > 0) return stew;
        var food = stew.get(DataComponents.FOOD);
        stew.set(DataComponents.FOOD, new FoodProperties(food.nutrition(), food.saturation(), food.canAlwaysEat(),
                food.eatSeconds(), Optional.empty(), food.effects()));
        return stew;
    }

    /** A person takes the ripe stew into an empty hand (with the table's own bowl) or scoops it into a bowl, as from a mooshroom. */
    public boolean scoop(Player player, InteractionHand hand) {
        if (!ripe) return false;
        ItemStack held = player.getItemInHand(hand);
        boolean withBowl = held.is(Items.BOWL);
        if (!withBowl && (hand != InteractionHand.MAIN_HAND || !held.isEmpty() || !player.getOffhandItem().isEmpty())) return false;
        ripe = false;
        if (withBowl) emptied();
        else {
            eater = null;
            emptyUntil = 0;
        }
        player.setItemInHand(hand, withBowl
                ? ItemUtils.createFilledResult(held, player, stew(KotatsuRules.Way.SCOOPED), false)
                : stew(KotatsuRules.Way.HAND));
        // Asleep or with its mind gone, she does not answer.
        Boolean gladly = KotatsuRules.reaction(entity.life().isSleeping(), entity.mind().nonYukkuri(),
                entity.life().personality().temperament().caring());
        if (Boolean.TRUE.equals(gladly)) Performances.play(entity, "joy.ration_give", Facts.of("share_stew").to(player));
        else if (Boolean.FALSE.equals(gladly)) Performances.play(entity, "sad.accessory_lost", Facts.of("kotatsu_stew_robbed").to(player));
        GameplayLog.event(entity, "kotatsu", "stew taken batch={} player={} bowl={} heeds={} gladly={}",
                batch, player.getUUID(), withBowl, gladly != null, Boolean.TRUE.equals(gladly));
        return true;
    }

    /** A person clicked the visible pot while it holds no ripe stew: she looks at it (when awake and lucid) and the player is told. */
    public void notReady(Player player) {
        int stage = pot();
        if (stage == KotatsuRules.POT_NONE || ripe) return;
        if (!entity.life().isSleeping() && !entity.mind().nonYukkuri()) {
            Vec3 at = potAt();
            entity.getLookControl().setLookAt(at.x, at.y, at.z, 30, 30);
        }
        player.displayClientMessage(Component.translatable(stage < KotatsuRules.POT_FULL ? "stew.mcyukkuri.not_ripe" : "stew.mcyukkuri.empty"), true);
        GameplayLog.limited(entity, "kotatsu", "stew_not_ready", 20, "stew not ready pot={} batch={} player={}", stage, batch, player.getUUID());
    }

    /** A table that is no longer on her head, or a body that dies, leaves the stew on the ground. */
    public void spill(String why) { pour(potAt(), Vec3.ZERO, why); }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putBoolean("Fuelled", fuelled);
        tag.putBoolean("Ripe", ripe);
        tag.putInt("Cooked", cooked);
        tag.putInt("Batch", batch);
        tag.putBoolean("Broke", broke);
        return tag;
    }
    public void load(CompoundTag tag) {
        fuelled = !tag.contains("Fuelled") || tag.getBoolean("Fuelled");
        ripe = tag.getBoolean("Ripe");
        cooked = tag.getInt("Cooked");
        batch = tag.getInt("Batch");
        broke = tag.getBoolean("Broke");
    }
}
