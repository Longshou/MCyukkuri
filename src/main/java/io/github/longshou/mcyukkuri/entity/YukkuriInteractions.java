package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.interaction.CareAction;
import io.github.longshou.mcyukkuri.interaction.FoodAnswer;
import io.github.longshou.mcyukkuri.interaction.HandHold;
import io.github.longshou.mcyukkuri.interaction.InteractionDispatch;
import io.github.longshou.mcyukkuri.life.Consumables;
import io.github.longshou.mcyukkuri.life.FeedingResponse;
import io.github.longshou.mcyukkuri.life.FoodTable;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.life.InfantFood;
import io.github.longshou.mcyukkuri.life.Sweets;
import io.github.longshou.mcyukkuri.life.Toxins;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pose.HandTouch;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.shop.ShopTrade;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import io.github.longshou.mcyukkuri.headwear.Headwear;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;

/** Player interaction and leash handling; exact server decisions stay in the existing components. */
final class YukkuriInteractions {
    /** The young a parent has in mind when it is offered food stands this near. */
    private static final double YOUNG_NEAR = 8;

    private final YukkuriEntity owner;
    YukkuriInteractions(YukkuriEntity owner) { this.owner = owner; }
    InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (stack.isEmpty()) {
            if (hand == InteractionHand.MAIN_HAND && player instanceof ServerPlayer server && ShopTrade.shopOfStock(owner) != null) {
                InteractionDispatch.openCare(server, owner);
                return InteractionResult.CONSUME;
            }
            if(!player.getItemInHand(hand==InteractionHand.MAIN_HAND?InteractionHand.OFF_HAND:InteractionHand.MAIN_HAND).isEmpty()){
                return owner.mobInteractBase(player,hand);
            }
            if (player instanceof ServerPlayer server) {
                // The empty hand is the everyday gentle action; the care wheel (interaction key) carries everything else.
                if(owner.operations().pinned() || owner.operations().table()!=null)InteractionDispatch.perform(server,owner,CareAction.RELEASE);
                else owner.social().clickedTalk(player);
            }
            return InteractionResult.sidedSuccess(owner.level().isClientSide);
        }
        if(Consumables.water(stack))return Consumables.feed(owner,player,hand);
        if (stack.is(Items.BOWL) && (owner.visibleHeadwear() & Headwear.KOTATSU_STEW) != 0) {
            if (owner.level().isClientSide) return InteractionResult.SUCCESS;
            if (owner.kotatsu().ripe()) return InteractionDispatch.takeStew(player, owner, hand, false);
        }
        // Vanilla shears carry every cut (hair, accessory, stem, sterilizing); the menu offers only the cuts that apply now.
        if(stack.is(Tags.Items.TOOLS_SHEAR)){
            if(hand!=InteractionHand.MAIN_HAND)return InteractionResult.PASS;
            if(player instanceof ServerPlayer server)
                return InteractionDispatch.openCutter(server,owner)?InteractionResult.CONSUME:InteractionResult.FAIL;
            return InteractionResult.sidedSuccess(owner.level().isClientSide);
        }
        boolean food = FoodTable.feedableTo(stack, owner);
        if(!food)return owner.mobInteractBase(player,hand);
        if(owner.level().isClientSide)return InteractionResult.SUCCESS;
        // A broken mind takes no food by hand and shows no refusal: the face is held and the item stays in the hand.
        if (owner.mind().nonYukkuri()) {
            GameplayLog.limited(owner,"interaction","food_broken",20,"food refused; player={} item={} reason=non_yukkuri",player.getUUID(),stack.getItem());
            return InteractionResult.CONSUME;
        }
        if (Consumables.kind(stack) == Consumables.Kind.SPICY
                && !InteractionDispatch.requireHarmContact(player, owner, 3, "spicy_feed")) return InteractionResult.FAIL;
        if(!InteractionDispatch.gentleOwnerContact(player,owner)){
            // The owner it dreads comes at it too quickly or from too far off: it shrinks from the hand, whatever is in it.
            HandHold.touch(owner, player, HandTouch.Kind.FEED, -.9f, stack);
            Performances.play(owner, "fear.food_dreaded", Facts.of("food_dreaded").to(player));
            InteractionDispatch.refuse(player,owner,"food","fear");
            return InteractionResult.FAIL;
        }
        if (!owner.pet().ownedBy(player.getUUID())) {
            var offense = owner.danger().offenseOf(player.getUUID());
            if (offense.active() && offense.strength() >= io.github.longshou.mcyukkuri.perception.DangerMath.HAND_REFUSE_FLOOR
                    && owner.life().nutrition() >= 15f) {
                HandHold.touch(owner, player, HandTouch.Kind.FEED, -.7f, stack);
                Performances.play(owner, "fear.food_dreaded", Facts.of("food_dreaded").to(player));
                GameplayLog.event(owner, "interaction", "food refused; player={} reason=harmed_memory strength={} blows={}",
                        player.getUUID(), Math.round(offense.strength() * 100) / 100f, offense.blows());
                return InteractionResult.FAIL;
            }
        }

        boolean ownerMash = owner.family().needsMash() && !owner.childhood().isNewborn() && owner.pet().owned(player)
                && (stack.is(ModItems.GRAIN_REGULAR.get()) || stack.is(ModItems.GRAIN_BUDGET.get()) || stack.is(ModItems.GRAIN_PREMIUM.get()));
        boolean prepared = owner.family().needsMash() && (ownerMash || InfantFood.isMash(stack));
        if (!prepared && Toxins.dose(stack) > 0 && !owner.life().acceptsFood(stack)) { // bitter or poisonous: refused unless starving
            GameplayLog.limited(owner,"interaction","food_toxic",20,"food refused; player={} item={} reason=toxic nutrition={}",
                    player.getUUID(),stack.getItem(),owner.life().nutrition());
            declines(player, stack);
            return InteractionResult.CONSUME;
        }
        if(prepared&&!InteractionDispatch.requireReach(player,owner,3))return InteractionResult.FAIL;
        boolean weakHand = !prepared && owner.life().isWeakForHandFeed() && FoodTable.easyForWeak(stack) && owner.life().acceptsFood(stack);
        boolean mayFeed = prepared ? owner.life().canReceiveCareFood(stack)
                : weakHand || owner.life().acceptsFood(stack) && (owner.life().canEat() || owner.life().canTakeSweet(stack));
        if (!mayFeed) {
            GameplayLog.limited(owner,"interaction","food_unaccepted",20,"food refused; player={} item={} reason={} nutrition={}",
                    player.getUUID(),stack.getItem(),owner.life().fed(stack)?"full":"cannot_eat",owner.life().nutrition());
            declines(player, stack);
            return InteractionResult.CONSUME;
        }
        int before=stack.getCount();
        ItemStack one = stack.copyWithCount(1);
        boolean harmful = Consumables.kind(one) == Consumables.Kind.SPICY || Toxins.dose(one) > 0;
        YukkuriEntity youngForGift = !prepared && !weakHand && !harmful ? hungryYoungForOffer() : null;
        if (youngForGift != null
                && FeedingResponse.givesToChild(owner.life().nutrition(), youngForGift.life().nutrition(), owner.life().personality().temperament())
                && owner.family().takeGiftForYoung(youngForGift, one)) {
            if (!player.getAbilities().instabuild) stack.shrink(1);
            HandHold.touch(owner, player, HandTouch.Kind.FEED, .5f, one);
            Performances.play(owner, "joy.food_for_child", Facts.of("food_take_for_child").to(player));
            GameplayLog.event(owner, "meal", "feed_response answer=TAKE_HOME item={} feeder={} young={}",
                    one.getItem(), player.getUUID(), youngForGift.getUUID());
            return InteractionResult.CONSUME;
        }
        boolean fed = prepared ? owner.life().beginPreparedMeal(ownerMash ? InfantFood.mash(one, player.getUUID()) : one, player.getUUID())
                : weakHand && (owner.body().dying() || !owner.life().canEat())
                ? owner.life().beginWeakHandMeal(one, player.getUUID())
                : owner.life().beginOfferedMeal(one, player);
        if (fed && !player.getAbilities().instabuild) stack.shrink(1);
        if (fed && !owner.family().adult()) notifyParentsOfFeed(player, one, harmful);
        if (prepared && !fed) declines(player, one);
        else HandHold.touch(owner, player, HandTouch.Kind.FEED, fed ? .6f : -.4f, one);
        GameplayLog.event(owner,"interaction","food offered; player={} item={} meal_started={} item_count={} -> {} prepared={} weak={}",
                player.getUUID(),one.getItem(),fed,before,stack.getCount(),prepared,weakHand);
        return InteractionResult.CONSUME;
    }
    /** It does not take {@code food} from {@code giver}: it looks at what is held out and answers ({@link FoodAnswer}). */
    private void declines(Player giver, ItemStack food) {
        if (owner.fleeing() || owner.life().isSleeping() || owner.inert()) return;
        HandHold.touch(owner, giver, HandTouch.Kind.FEED, -.35f, food);
        boolean own = owner.pet().owned(giver);
        var contact = SocialDisposition.contact(owner, giver);
        var feeling = owner.mind().feeling();
        boolean fed = owner.life().fed(food);
        var answer = FoodAnswer.of(new FoodAnswer.Offer(owner.component(YukkuriComponents.MOUTH).isStashedFull(),
                Toxins.dose(food) > 0 || !owner.life().acceptsFood(food),
                feeling.kind() != null && feeling.kind() != EmotionCourse.Kind.JOY && !feeling.fading(),
                !fed, own, !own && contact.closeness() < BondLevels.TRUST_FAMILIAR, contact.wariness(), fed && hungryYoungNear(),
                Sweets.is(food), owner.life().pickiness()), owner.life().personality().temperament());
        owner.getLookControl().setLookAt(giver, 30, 30);
        String line = answer == FoodAnswer.FULL && own && Sweets.is(food) ? "snack_refuse" : answer.line();
        boolean shown = Performances.play(owner, switch (answer) {
            case MUFFLED -> "neutral.food_muffled";
            case SMELLS_BAD -> "disgust.food_smells_bad";
            case LISTLESS -> "sad.food_untouched";
            case LATER -> "neutral.food_later";
            case SUSPICIOUS -> "fear.food_suspicious";
            case PROUD -> "anger.food_proud";
            case GREEDY -> "body.food_greedy_full";
            case FOR_CHILD -> "joy.food_for_child";
            case SPOILT -> "anger.food_spoilt";
            case FULL -> "joy.food_full";
        }, Facts.of(line).to(giver));
        GameplayLog.limited(owner, "interaction", "food_answer", 20, "food answer={} shown={} giver={} item={} nutrition={} wariness={}",
                answer, shown, giver.getUUID(), food.getItem(), owner.life().nutrition(), contact.wariness());
    }

    private YukkuriEntity hungryYoungForOffer() {
        if (!owner.family().adult()) return null;
        return owner.level().getEntitiesOfClass(YukkuriEntity.class, owner.getBoundingBox().inflate(YOUNG_NEAR),
                young -> young != owner && young.isAlive() && !young.family().adult() && owner.family().caresFor(young)
                        && young.life().needsFood()
                        && (Senses.sees(owner, young) || owner.family().headcount().perceivesNow(young))).stream().findFirst().orElse(null);
    }

    private boolean hungryYoungNear() {
        return hungryYoungForOffer() != null;
    }

    private void notifyParentsOfFeed(Player feeder, ItemStack food, boolean harmful) {
        for (var parent : owner.level().getEntitiesOfClass(YukkuriEntity.class, owner.getBoundingBox().inflate(10),
                p -> p != owner && p.isAlive() && p.family().adult() && p.family().caresFor(owner) && Senses.sees(p, owner))) {
            var contact = SocialDisposition.contact(parent, feeder);
            var mood = parent.danger().isHostile(feeder.getUUID())
                    ? (harmful ? FeedingResponse.ParentMood.ANGRY : FeedingResponse.ParentMood.WARY)
                    : FeedingResponse.parentSawFeed(harmful, parent.pet().owned(feeder), contact.closeness(), contact.wariness());
            parent.getLookControl().setLookAt(feeder, 25, 25);
            switch (mood) {
                case GLAD -> {
                    parent.life().personality().relationshipChanged(feeder.getUUID(), 3, 0);
                    Performances.play(parent, "neutral.human_look", Facts.of("parent_feed_watch").to(feeder));
                    var followUp = FeedingResponse.parentFollowUp(parent.pet().owned(feeder), contact.wariness(),
                            parent.life().personality().temperament());
                    long after = parent.level().getGameTime() + 30;
                    io.github.longshou.mcyukkuri.pet.PetScenes.await(parent, after, after + 20, expired -> {
                        if (!parent.isAlive() || parent.isRemoved() || parent.life().isSleeping() || parent.isPanicking()
                                || !feeder.isAlive() || parent.distanceToSqr(feeder) > 144) return true;
                        parent.getLookControl().setLookAt(feeder, 25, 25);
                        if (followUp == FeedingResponse.ParentMood.WARY)
                            Performances.play(parent, "fear.food_suspicious", Facts.of("parent_feed_wary").to(feeder));
                        else
                            Performances.play(parent, "joy.request_thanks", Facts.of("request_thanks_child_fed").to(feeder));
                        return true;
                    });
                }
                case WARY -> Performances.play(parent, "fear.food_suspicious", Facts.of("parent_feed_wary").to(feeder));
                case ANGRY -> {
                    parent.life().personality().relationshipChanged(feeder.getUUID(), -6, 4);
                    Performances.play(parent, "anger.food_proud", Facts.of("parent_feed_angry").to(feeder));
                }
            }
            GameplayLog.event(parent, "interaction", "parent_saw_feed young={} player={} item={} mood={}",
                    owner.getUUID(), feeder.getUUID(), food.getItem(), mood);
        }
    }

    /** A pet of any owner or an unowned individual takes a lead; a house body never does. Who may attach it is decided in InteractionDispatch. */
    boolean canBeLeashed() { return owner.profile().petable() && (owner.pet().isPet() || owner.status().identity().free()); }
    Vec3 getLeashOffset() { return new Vec3(0, owner.getBbHeight() * .24, -owner.getBbWidth() * .49); }
    boolean shouldStayCloseToLeashHolder() {
        return owner.unoccupied();
    }
    void dropLeash(boolean broadcast, boolean dropItem) {
        var holder = owner.getLeashHolder();
        owner.dropLeashBase(broadcast, false);
        if (dropItem && holder != null && !owner.level().isClientSide) owner.pet().care().returnLead(holder);
    }
}
