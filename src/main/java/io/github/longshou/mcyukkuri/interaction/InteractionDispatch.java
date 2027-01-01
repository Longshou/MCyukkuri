package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.shop.ShopTrade;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.family.DetachedStemBlockEntity;
import io.github.longshou.mcyukkuri.family.SterilizationSite;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.human.HumanCommerce;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.item.AccessoryItem;
import io.github.longshou.mcyukkuri.item.CarrierItem;
import io.github.longshou.mcyukkuri.item.NotebookItem;
import io.github.longshou.mcyukkuri.item.OperationToolItem;
import io.github.longshou.mcyukkuri.item.RaincoatItem;
import io.github.longshou.mcyukkuri.item.SwaddleItem;
import io.github.longshou.mcyukkuri.rare.KotatsuRules;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.DailyLife;
import io.github.longshou.mcyukkuri.social.OwnerFear;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.pet.CommandMath;
import io.github.longshou.mcyukkuri.pet.PetCommands;
import io.github.longshou.mcyukkuri.pet.exam.ExamSession;
import io.github.longshou.mcyukkuri.status.Identity;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Shared server checks for player interaction. Care buttons use the same refusal as execution. */
public final class InteractionDispatch {
    static final double TOOL_REACH = 5;
    /** How far (feet to feet) the bare hand gets to a body to stroke it, as with a bite or a cloth in it. */
    private static final double HAND_REACH = 3.2;
    private InteractionDispatch() {}

    public static String rangeRefusal(LivingEntity actor,YukkuriEntity target,double range){
        if(target==null||!target.isAlive()||!actor.isAlive()||actor.isSpectator()||actor.level()!=target.level())return "target";
        return actor.distanceToSqr(target)>range*range?"reach":null;
    }
    public static String reachRefusal(LivingEntity actor,YukkuriEntity target,double range){
        var reason=rangeRefusal(actor,target,range);
        if(reason!=null)return reason;
        return actor.hasLineOfSight(target)?null:"sight";
    }
    public static boolean requireReach(Player player,YukkuriEntity target,double range){
        var reason=reachRefusal(player,target,range);
        if(reason==null)return true;
        refuse(player,target,"reach",reason);
        return false;
    }
    /** A badly frightened pet can still take care from a nearby keeper who approaches gently. */
    public static boolean gentleOwnerContact(Player player,YukkuriEntity target){
        if(!target.pet().isPet()||!target.pet().owned(player)||SocialDisposition.ownerDread(target,player.getUUID())<OwnerFear.PLEAD_DREAD)return true;
        return reachRefusal(player,target,1.5)==null
                && (player.isSecondaryUseActive() || player.getKnownMovement().horizontalDistanceSqr()<=.0025);
    }
    public static void refuse(Player player,YukkuriEntity target,String action,String reason){
        if(target!=null)GameplayLog.limited(target,"interaction",action+":"+reason,20,
                "interaction refused; player={} action={} reason={}",player.getUUID(),action,reason);
        player.displayClientMessage(Component.translatable("operation.mcyukkuri.refuse."+reason),true);
    }
    public static boolean ownsPet(Player player,YukkuriEntity target){
        return target.status().identity()==Identity.PET&&target.pet().owned(player);
    }
    /** Taking the stew off her table: one path for empty main hand aimed at the pot and for a bowl from the pot or her body. */
    public static InteractionResult takeStew(Player player, YukkuriEntity target, InteractionHand hand, boolean aimedAtPot) {
        if (target.level().isClientSide || !player.isAlive() || player.isSpectator() || !target.isAlive() || target.level() != player.level())
            return InteractionResult.PASS;
        ItemStack held = player.getItemInHand(hand);
        boolean withBowl = held.is(Items.BOWL);
        boolean emptyMainBothFree = hand == InteractionHand.MAIN_HAND && held.isEmpty() && player.getOffhandItem().isEmpty();
        if (!withBowl && !(emptyMainBothFree && aimedAtPot)) return InteractionResult.PASS;
        if (aimedAtPot) {
            if (!requireReach(player, target, Math.max(5, player.entityInteractionRange()))) return InteractionResult.FAIL;
            if (ExamSession.running(target)) {
                refuse(player, target, "exam", "busy");
                return InteractionResult.FAIL;
            }
            if (target.coldStiff()) {
                refuse(player, target, "interact", STIFF);
                return InteractionResult.FAIL;
            }
        }
        boolean blockedPose = target.operations().pinned() || target.operations().table() != null
                || target.isPassenger() || target.operations().pose() == OperationLife.Pose.LIFT
                || target.operations().pose() == OperationLife.Pose.GRIP;
        var decision = KotatsuRules.decideTake(withBowl, emptyMainBothFree, aimedAtPot, blockedPose,
                target.kotatsu().pot(), target.kotatsu().ripe(),
                ShopTrade.shopOfStock(target) != null,
                target.pet().isPet() && !target.pet().owned(player),
                gentleOwnerContact(player, target));
        return switch (decision.action()) {
            case SKIP -> InteractionResult.PASS;
            case NOT_READY -> {
                target.kotatsu().notReady(player);
                yield InteractionResult.CONSUME;
            }
            case REFUSE -> {
                refuse(player, target, "stew", decision.refusal());
                yield InteractionResult.FAIL;
            }
            case TAKE_HAND, TAKE_BOWL -> {
                boolean taken = target.kotatsu().scoop(player, hand);
                if (taken && aimedAtPot && player instanceof ServerPlayer server) server.swing(hand, true);
                yield taken ? InteractionResult.CONSUME : InteractionResult.PASS;
            }
        };
    }
    /** A player leads its own pets and unowned individuals; a house body and another owner's pet refuse. */
    public static String leashRefusal(Player player,YukkuriEntity target){
        if(!target.profile().petable())return "house";
        if(!(ownsPet(player,target)||target.status().identity().free()))return "owner";
        if(target.pet().busy())return "busy";
        return target.isPassenger()?"carried":null;
    }
    /** The swaddle cloth in hand puts it on; taking a swaddle off, the leaf of a wild young included, is the wheel's one item (脱下襁褓). */
    public static boolean fitWear(Player player,YukkuriEntity target,ItemStack stack){
        if(!requireReach(player,target,3))return false;
        if(!ownsPet(player,target)){
            refuse(player,target,CareAction.UNWRAP.key(),"owner");
            return false;
        }
        return stack.getItem() instanceof RaincoatItem
                ? target.pet().care().putOnRaincoat(player,stack)
                : target.pet().care().putOnSwaddle(player,stack);
    }
    public static boolean hangAccessory(Player player,YukkuriEntity target,InteractionHand hand){
        if(!requireReach(player,target,5))return false;
        var stack=player.getItemInHand(hand);
        var reason=operationRefusal(target);
        if(reason==null&&!AccessoryItem.matches(target,stack))reason="accessory_fit";
        var support=target.operations().ceiling();
        if(reason==null&&support==null)reason="ceiling";
        if(reason==null&&AccessoryItem.suspend(player,stack,support)){
            target.operations().finishHanging(player,hand);
            return true;
        }
        refuse(player,target,"hang_accessory",reason==null?"condition":reason);
        return false;
    }
    public static boolean allowCapture(Player player,YukkuriEntity target){
        if(!requireReach(player,target,4))return false;
        if (ExamSession.running(target)||target.operations().table()!=null) { refuse(player, target, "capture", "busy"); return false; }
        if(!target.profile().petable()){refuse(player,target,"capture","house");return false;}
        if(!HumanCommerce.mayCapture(player,target)){refuse(player,target,"capture","custody");return false;}
        if(target.operations().pinned()){refuse(player,target,"capture","pinned");return false;}
        return true;
    }
    public static boolean assist(Player player,YukkuriEntity target,InteractionHand hand){
        if(!requireHarmContact(player,target,1.5,"assist"))return false;
        var reason=operationRefusal(target);
        if(reason==null&&target.operations().beginAssistance(player,hand))return true;
        refuse(player,target,"assist",reason==null?"condition":reason);
        return false;
    }
    /** A spyglass scopes through the body instead of caring for it; an empty main hand still lets an offhand spyglass be used. */
    public static void spyglassScoping(PlayerInteractEvent.EntityInteract event){
        if(!(event.getTarget() instanceof YukkuriEntity))return;
        var stack=event.getItemStack();
        if(stack.is(Items.SPYGLASS)||event.getHand()==InteractionHand.MAIN_HAND&&stack.isEmpty()
                &&event.getEntity().getOffhandItem().is(Items.SPYGLASS)){
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.PASS);
        }
    }
    /** What may still be done to a body frozen stiff: carry it to warmth in the basket, wrap it (warmth), read its card. */
    private static boolean tendsStiffBody(ItemStack stack){
        return stack.getItem() instanceof CarrierItem||stack.getItem() instanceof SwaddleItem||stack.getItem() instanceof NotebookItem;
    }
    /** Vanilla naming and leashing, as well as held-item interactions, enter through this event. */
    public static void interact(PlayerInteractEvent.EntityInteract event){
        if(event.getLevel().isClientSide()||!(event.getTarget() instanceof YukkuriEntity target))return;
        var player=event.getEntity();
        if(!requireReach(player,target,Math.max(5,player.entityInteractionRange()))){
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        } else if (ExamSession.running(target)) {
            refuse(player, target, "exam", "busy");
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        } else if (target.coldStiff() && !tendsStiffBody(event.getItemStack())
                && !(event.getItemStack().is(ModItems.MARISA_KOTATSU.get()) && target.kotatsu().broken() && !player.isSecondaryUseActive())) {
            // The one refusal for a body frozen stiff: hands, food, drink, medicine, tools and the care menu all take nothing until it thaws.
            refuse(player, target, "interact", STIFF);
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        }else if(event.getItemStack().is(Items.LEAD)&&!target.isLeashed()){
            String reason=leashRefusal(player,target);
            if(reason!=null){
                refuse(player,target,"leash",reason);
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.FAIL);
            }
        }
    }
    /**
     * A player's melee on a body frozen stiff is chisel progress, never a blow (the shop guard has already had its say at HIGH priority).
     * Tool speed is the item's mining speed on ice; a tool that cuts nothing special still beats a bare hand. The server's attack
     * cooldown is spent here, since the cancelled attack would otherwise leave it full for the next swing.
     */
    public static void chisel(AttackEntityEvent event){
        var player=event.getEntity();
        if(player.level().isClientSide()||!(event.getTarget() instanceof YukkuriEntity target)||!target.coldStiff())return;
        event.setCanceled(true);
        var held=player.getMainHandItem();
        double speed=held.getDestroySpeed(Blocks.ICE.defaultBlockState());
        if(speed<=1&&held.has(DataComponents.TOOL))speed=1.5;
        float cooldown=player.getAttackStrengthScale(.5f);
        player.resetAttackStrengthTicker();
        target.life().temperature().chiselled(player,speed,cooldown);
    }
    public static void openCare(ServerPlayer player,YukkuriEntity target){
        if (!requireReach(player, target, 5)) return;
        boolean shop = ShopTrade.shopOfStock(target) != null;
        if (!shop && target.pet().isPet()) target.pet().conscience().tell(player);
        if (open(player, target, false, shop, false) && shop)
            GameplayLog.event(target, "shop", "action=card result=opened player={}", player.getUUID());
    }
    public static boolean openCutter(ServerPlayer player,YukkuriEntity target){
        if(!requireHarmContact(player,target,5,"cutter"))return false;
        var reason=ExamSession.running(target)||!target.operations().toolReady(false)?"busy":null;
        if(reason==null&&!player.getMainHandItem().is(Tags.Items.TOOLS_SHEAR))reason="tool";
        if(reason!=null) {
            refuse(player,target,"cutter",reason);
            return false;
        }
        open(player,target,true,false,false,SterilizationTarget.pick(player,target));
        return true;
    }
    /** The profile window of an own pet seen from beyond arm's reach: observe, lineage and the house rules to read, nothing to change. */
    public static void openProfileFromAfar(ServerPlayer player,YukkuriEntity target){
        open(player, target, false, false, true);
    }
    private static boolean open(ServerPlayer player,YukkuriEntity target,boolean cutter,boolean shop,boolean readonly){
        return open(player,target,cutter,shop,readonly,SterilizationSite.Site.NONE);
    }
    private static boolean open(ServerPlayer player,YukkuriEntity target,boolean cutter,boolean shop,boolean readonly,SterilizationSite.Site site){
        var lineage=cutter||shop?null:CareLineage.of(player.serverLevel(),target);
        return player.openMenu(new SimpleMenuProvider((id,inventory,owner)->new CareMenu(id,inventory,target.getId(),cutter,shop,readonly,lineage,site),
                cutter?Component.translatable("item.minecraft.shears"):target.getDisplayName()),buffer->{
            buffer.writeVarInt(target.getId());
            buffer.writeBoolean(cutter);
            buffer.writeBoolean(shop);
            buffer.writeBoolean(readonly);
            if(lineage!=null)lineage.write(buffer);
        }).isPresent();
    }

    public static String operationRefusal(YukkuriEntity target){
        return target.operations().ready() ? null : "busy";
    }

    public static String contactRefusal(YukkuriEntity target) {
        if (target.isInWaterOrBubble()) return "water";
        if (target.vehicleHat() != null) return "hat";
        return target.isPassenger() || target.operations().pose() == OperationLife.Pose.LIFT
                || target.operations().pose() == OperationLife.Pose.GRIP ? "carried" : null;
    }

    static String harmContactRefusal(LivingEntity actor, YukkuriEntity target) {
        var reason = Custody.harmRefusal(actor, target, target.blockPosition());
        return reason == null ? contactRefusal(target) : reason;
    }

    private static String toolRefusal(LivingEntity actor, YukkuriEntity target, CareAction action) {
        return ToolContactRules.refusal(() -> reachRefusal(actor, target, TOOL_REACH), () -> ExamSession.running(target),
                () -> harmContactRefusal(actor, target), () -> target.operations().toolReady(action.tool.inserted),
                () -> actor.getMainHandItem().is(action.tool.item()), () -> {
                    if (actor instanceof HumanNpc && (!actor.onGround() || actor.isPassenger())) return "space";
                    var operation = target.operations();
                    return switch (action) {
                        case ENCLOSE -> operation.table()!=null || target.onGround() && operation.hasRoom() ? null : "space";
                        case PIN -> operation.table()!=null || target.onGround() ? null : "space";
                        case BURN -> OperationToolItem.isHot(actor.getMainHandItem(), target.level()) ? null : "heat";
                        case WRAP_HANG, HOOK_HANG -> operation.table()==null && operation.ceiling()==null ? "ceiling" : null;
                        case VIBRATE -> target.family().adult() && !target.family().sterile() ? null : "condition";
                        case PIERCE -> null;
                        default -> throw new IllegalArgumentException(action.name());
                    };
                });
    }

    private static String performTool(LivingEntity actor, YukkuriEntity target, CareAction action) {
        var reason = toolRefusal(actor, target, action);
        if (reason != null) return reason;
        return target.operations().performTool(actor, action) ? null : "condition";
    }

    public static boolean useHeldTool(HumanNpc actor, YukkuriEntity target) {
        var stack = actor.getMainHandItem();
        if (!(stack.getItem() instanceof OperationToolItem tool) || !tool.tool().staffUse())
            return staffRefusal(actor, target, "use", "tool");
        var action = tool.heldAction(stack, actor.level());
        var reason = performTool(actor, target, action);
        return reason == null || staffRefusal(actor, target, action.key(), reason);
    }

    public static boolean releaseTool(HumanNpc actor, YukkuriEntity target) {
        var reason = reachRefusal(actor, target, TOOL_REACH);
        if (reason == null && ExamSession.running(target)) reason = "busy";
        if (reason == null && !target.operations().staffBinding(actor)) reason = "no_operation";
        if (reason != null) return staffRefusal(actor, target, "release", reason);
        if (target.operations().releaseStaffBinding(actor)) return true;
        return staffRefusal(actor, target, "release", "condition");
    }

    private static boolean staffRefusal(HumanNpc actor, YukkuriEntity target, String action, String reason) {
        GameplayLog.limited(actor, "interaction", action + ":" + reason, 20,
                "tool refused; target={} action={} reason={}", target.getUUID(), action, reason);
        return false;
    }

    public static boolean requireHarmContact(Player player, YukkuriEntity target, double range, String action) {
        var reason = reachRefusal(player, target, range);
        if (reason == null) reason = harmContactRefusal(player, target);
        if (reason == null) return true;
        refuse(player, target, action, reason);
        return false;
    }

    /** The reason every hand, food and care action on a body frozen stiff is refused with (lang {@code operation.mcyukkuri.refuse.stiff}). */
    public static final String STIFF="stiff";
    /** The pet's own state keeps it from answering now (asleep, eating, urgent need, a spoiled mood): never a greyed button, the pet answers visibly. */
    public static final String OCCUPIED="occupied";
    /** Bolting in panic when asked or questioned: it cannot answer, but flinches and looks at its owner (never a greyed button or a message). */
    public static final String PANIC="panic";
    /** The call did not reach the pet's ears (too far, a wall, asleep): never a greyed button, the pet just gives no sign. */
    public static final String UNHEARD="unheard";
    /** How far the owner's voice carries to a pet it calls (the call cue's open-air reach; the pet's own ears still decide). */
    public static final double VOICE_REACH=CommandMath.VOICE;
    static String refusal(Player player,YukkuriEntity target,CareAction action){
        return refusal(player,target,action,action.sterilizes()?SterilizationTarget.pick(player,target):SterilizationSite.Site.NONE);
    }
    static String refusal(Player player,YukkuriEntity target,CareAction action,SterilizationSite.Site site){
        if(target.coldStiff())return STIFF;
        if(action.tool!=null)return toolRefusal(player,target,action);
        double range=switch(action){
            case ADOPT, ABANDON, DECLINE_EVENT, SING, EXERCISE -> 4;
            case RUB -> HAND_REACH;
            default -> 5;
        };
        // A command, or a scold or question from beyond arm's reach, is said aloud: the voice carries (the pet then has to hear it), no line of sight needed.
        boolean voiced=action.command()||action.voice()&&player.distanceToSqr(target)>range*range;
        String reason=voiced?rangeRefusal(player,target,VOICE_REACH):reachRefusal(player,target,range);
        if(reason!=null)return reason;
        boolean examAsks=ExamSession.asks(target,player,action);
        if(ExamSession.running(target)&&!examAsks)return "busy";
        var operation=target.operations();
        if(action==CareAction.RELEASE){
            if(!operation.canRelease())return "no_operation";
            return operation.pinned()||operation.table()!=null?Custody.harmRefusal(player,target,target.blockPosition()):null;
        }
        // A held body (gripped, carried, restrained) is still scolded, flicked and stripped of an ornament from the situation wheels: the hold goes on.
        boolean held = operation.restrained() && operation.allowsWhileHeld(action);
        if (action.harmful()) {
            reason = held ? Custody.harmRefusal(player, target, target.blockPosition()) : harmContactRefusal(player, target);
            if (reason != null) return reason;
        } else if (action == CareAction.LIFT || action == CareAction.LAY_DOWN || action == CareAction.SHOW_RUMP || action == CareAction.LIE_COMMAND) {
            reason = contactRefusal(target);
            if (reason != null) return reason;
        }
        // A roll or a lift takes over this player's own supine hold (OperationLife.laidOutBy) after the same contact pause, instead of waiting for it to end.
        boolean handover=(action==CareAction.ROLL||action==CareAction.LIFT)&&operation.laidOutBy(player);
        reason=action.shears()?(operation.toolReady(false)?null:"busy"):held||handover?operation.heldRefusal(action):operation.startRefusal();
        if(reason!=null)return reason;
        if(action.shears()&&!player.getMainHandItem().is(Tags.Items.TOOLS_SHEAR))return "tool";
        if(action==CareAction.ASK||action==CareAction.ASK_GOOD||action==CareAction.QUESTION||action==CareAction.ABANDON||action==CareAction.UNWRAP&&!target.leafSwaddle().worn()||action==CareAction.REMOVE_RAINCOAT||action==CareAction.PRAISE||action==CareAction.ALLOW_EAT||action==CareAction.CMD_POINT||action.command()){
            if(!ownsPet(player,target))return "owner";
        }
        if(voiced&&!ownsPet(player,target))return "owner";
        if((action==CareAction.ASK||action==CareAction.ASK_GOOD||action==CareAction.QUESTION||action==CareAction.CMD_POINT||action.command())&&target.pet().busy()&&!examAsks)return OCCUPIED;
        // The call is a mild sound: a wall softens it, a sleeper or a distant ear misses it, and the pet then gives no sign it was called.
        // A scold is loud: a sleeper hears it (it wakes), within its shorter carry and through a wall as softly as any sound.
        // A body in drugged sleep cannot be woken by voice and must not be scolded while sleeping on.
        if(action==CareAction.COLD&&target.life().isSleeping()&&!target.life().wakeableByVoice())return UNHEARD;
        boolean sleeper=action==CareAction.COLD&&target.life().wakeableByVoice();
        if(action==CareAction.COLD?(voiced||sleeper)&&!PetCommands.heardScold(target,player):voiced&&!PetCommands.heard(target,player))return UNHEARD;

        var life=target.life();
        var personality=life.personality();
        return switch(action){
            case RUB -> target.isPanicking()||!gentleOwnerContact(player,target)
                    ||!target.pet().owned(player)&&personality.fear(player.getUUID())>=BondLevels.AFFECTION_FEAR_LIMIT?"fear"
                    : life.hasUrgentNeed()||life.isSleeping()||life.mealTicks()>0?OCCUPIED:null;
            // A scold always gets through and breaks off leisure, sleep or eating (physical holds are checked above).
            case COLD -> null;
            case PRAISE -> target.social().busyForTalk()&&!target.pet().care().habitWindow()&&!target.pet().lessons().awaitingFeedback()?OCCUPIED:null;
            case ALLOW_EAT -> target.life().waitingForServing()?null:"condition";
            // A body held on its back where it was laid (the roll's handover) is pinned to that ground spot, not free-standing on it.
            case ROLL, LAY_DOWN -> (target.onGround()||handover)&&operation.hasRoom()?null:"space";
            case SHOW_RUMP, LIE_COMMAND -> !personality.knowsWait()||personality.trust(player.getUUID())<BondLevels.TRUST_FAMILIAR?"command"
                    : target.isPanicking()?"fear":life.isSleeping()||life.sedated()?OCCUPIED:!operation.hasRoom()&&action==CareAction.LIE_COMMAND?"space":null;
            case TAKE_ACCESSORY -> life.hasAccessory() || target.headwear().reassembling() || life.custody().junk() != null ? null : "accessory";
            case CUT_ACCESSORY -> life.hasAccessory()||target.headwear().reassembling()?null:"accessory";
            case CMD_COME, CMD_FOLLOW, CMD_STAY, CMD_NEST, CMD_POINT -> null;
            case CMD_FREE -> target.pet().care().commands().active()?null:"no_command";
            case ASK -> target.pet().care().canAsk()?null:target.isPanicking()?PANIC:OCCUPIED;
            case ASK_GOOD, QUESTION -> target.pet().care().canAsk()||target.pet().conscience().secretActBy(player)?null
                    :target.isPanicking()?PANIC:OCCUPIED;
            case ADOPT -> !target.status().identity().free()?"identity":!WildEvents.canAdoptHere(target,player)?"adopt":null;
            case ABANDON -> WildEvents.canAbandon(target,player)?null:"busy";
            case DECLINE_EVENT -> target.pet().care().requests().canDeclineDemand(player) || target.social().canDismissFoodRequest(player) || WildEvents.canDecline(target,player) ? null : "request";
            case SING, EXERCISE -> target.dailyLife().canInvite(player,action==CareAction.SING?DailyLife.Kind.SING:DailyLife.Kind.EXERCISE)?null:"leisure";
            case REMOVE_BADGE -> target.pet().busy() ? OCCUPIED
                    : target.pet().visibleGrade() == BadgeGrade.NONE ? "badge"
                    : !(ownsPet(player, target) || target.pet().collectible()) ? "owner" : null;
            case UNWRAP -> target.leafSwaddle().worn()||target.pet().care().swaddled()?null:"swaddle";
            case REMOVE_RAINCOAT -> target.pet().care().raincoated()?null:"raincoat";
            case TRIM_HAIR, CUT_LEFT, CUT_RIGHT -> (~target.body().hairLoss()&action.hairParts())!=0?null:"hair";
            case STERILIZE_STALK -> site!=SterilizationSite.Site.STALK||!target.family().canCutStalk()||target.family().stimulation()==0?"condition":null;
            case STERILIZE_BELLY -> site!=SterilizationSite.Site.BELLY||!target.family().canCutBelly()||target.family().stimulation()==0?"condition":null;
            case CUT_STEM, BOTTLE_STEM -> DetachedStemBlockEntity.cutRefusal(target, player, action == CareAction.BOTTLE_STEM);
            default -> null;
        };
    }
    /**
     * The empty-hand click on an own pet, within the hand-action reach like every other hand verb: a stroke when nothing refuses it. A
     * refusal from the pet's own state is answered by the pet on screen (as from the wheel), one from the world with its message; true only for a stroke.
     */
    public static boolean stroke(Player player,YukkuriEntity target){
        target.pet().conscience().wheelWait().endFor(player.getUUID(),"action");
        if(target.pet().ownedBy(player.getUUID()))target.ownerAction();
        String reason=refusal(player,target,CareAction.RUB);
        if(reason==null)return perform(player,target,CareAction.RUB);
        if(CareWheel.petState(reason))WheelService.answer(player,target,CareAction.RUB,reason);
        else refuse(player,target,CareAction.RUB.key(),reason);
        return false;
    }
    public static boolean perform(Player player,YukkuriEntity target,CareAction action){
        return perform(player,target,action,action.sterilizes()?SterilizationTarget.pick(player,target):SterilizationSite.Site.NONE);
    }
    public static boolean perform(Player player,YukkuriEntity target,CareAction action,SterilizationSite.Site site){
        target.pet().conscience().wheelWait().endFor(player.getUUID(),"action");
        if(target.pet().ownedBy(player.getUUID()))target.ownerAction();
        if (action == CareAction.LIFT && reachRefusal(player, target, 5) == null) target.homeTerritory().offended(player);
        var reason=target.coldStiff()?STIFF:action.tool!=null?performTool(player,target,action):refusal(player,target,action,site);
        if(reason==null){
            if(action.tool!=null||target.operations().perform(player,action))return true;
            reason="condition";
        }
        if(reason.equals("cut_too_early")||reason.equals("cut_birth_started"))
            Performances.play(target, "fear.cut_too_early", Facts.of(""));
        if(reason.equals(PANIC))WheelService.answer(player,target,action,reason);
        else refuse(player,target,action.key(),reason);
        return false;
    }
}
