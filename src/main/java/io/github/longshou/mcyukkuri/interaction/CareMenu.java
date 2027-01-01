package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.SterilizationSite;
import io.github.longshou.mcyukkuri.registry.ModMenus;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import io.github.longshou.mcyukkuri.shop.ShopTrade;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;

/** The profile window (observe, lineage, house rules), the shop card and the shears' cutter. Sends only the available action IDs; a button request is rechecked against current server state. */
public final class CareMenu extends AbstractContainerMenu {
    private final YukkuriEntity target;
    private final Player player;
    private final boolean cutter;
    private final boolean shop;
    /** Opened from beyond arm's reach for a pet in sight: everything is shown, nothing can be changed (the house rules stay as they are). */
    private final boolean readonly;
    private final CareLineage lineage;
    private final SterilizationSite.Site sterilizeSite;
    private final SimpleContainerData available=new SimpleContainerData(4);
    public static final int RULE_BUTTON = 120;
    public static final int RULE_SYNC_BUTTON = RULE_BUTTON + HouseRule.values().length;
    /** Giving the pet up: in the window of its papers, away from everything done to it by a flick of the wheel. */
    public static final int ABANDON_BUTTON = RULE_SYNC_BUTTON + 1;
    private final SimpleContainerData household = new SimpleContainerData(4);

    public CareMenu(int id,Inventory inventory,int entityId,boolean cutter,boolean shop,boolean readonly,CareLineage lineage){
        this(id,inventory,entityId,cutter,shop,readonly,lineage,SterilizationSite.Site.NONE);
    }
    public CareMenu(int id,Inventory inventory,int entityId,boolean cutter,boolean shop,boolean readonly,CareLineage lineage,SterilizationSite.Site sterilizeSite){
        super(ModMenus.CARE.get(),id);
        player=inventory.player;
        this.cutter=cutter;
        this.shop=shop;
        this.readonly=readonly;
        this.lineage=lineage;
        this.sterilizeSite=sterilizeSite==null?SterilizationSite.Site.NONE:sterilizeSite;
        target=player.level().getEntity(entityId) instanceof YukkuriEntity value?value:null;
        addDataSlots(available);
        addDataSlots(household);
        if(!player.level().isClientSide)updateActions();
    }
    public YukkuriEntity target(){return target;}
    public boolean cutter(){return cutter;}
    public boolean shop(){return shop;}
    public boolean readonly(){return readonly;}
    public CareLineage lineage(){return lineage;}
    public boolean rulesPage() { return household.get(2) > 0; }
    public int rulesMask() { return household.get(0); }
    public boolean told() { return household.get(1) != 0; }
    public int obedienceBand() { return household.get(2); }
    public int spoilBand() { return household.get(3); }
    public long actions(){
        // Vanilla menu data slots carry signed shorts.
        return (available.get(0)&0xffffL)|(available.get(1)&0xffffL)<<16|(available.get(2)&0xffffL)<<32|(available.get(3)&0xffffL)<<48;
    }
    /** Only the shop card and the shears' cutter list actions here; the care actions are the care wheel's (WheelService). */
    private boolean lists(CareAction action){
        return shop ? action.group == CareAction.SHOP : cutter && action.shears();
    }
    private void updateActions(){
        long mask = 0;
        if (shop) {
            mask = ShopTrade.cardActions(player, target);
        } else if (cutter) {
            for(var action:CareAction.values()){
                if(lists(action)&&InteractionDispatch.refusal(player,target,action,sterilizeSite)==null)mask|=1L<<action.id();
            }
        }
        for(int slot=0;slot<available.getCount();slot++)available.set(slot,(short)(mask>>>(slot*16)));
        boolean owner = !shop && !cutter && target != null && target.pet().isPet() && target.pet().owned(player);
        if (owner) {
            var conscience = target.pet().conscience();
            household.set(0, conscience.ruleMask());
            household.set(1, conscience.told() ? 1 : 0);
            int obedience = target.pet().obedience();
            household.set(2, obedience <= 35 ? 1 : obedience >= 65 ? 3 : 2);
            household.set(3, target.pet().spoilStep().ordinal());
        } else {
            household.set(2, 0);
            household.set(3, 0);
        }
    }
    @Override public void broadcastChanges(){
        updateActions();
        super.broadcastChanges();
    }
    @Override public boolean stillValid(Player player){
        // A window read from afar stays open while the pet is in earshot and in sight; the near window while it is within reach.
        boolean near=readonly?InteractionDispatch.reachRefusal(player,target,InteractionDispatch.VOICE_REACH)==null:InteractionDispatch.requireReach(player,target,5);
        return near && shop == (ShopTrade.shopOfStock(target) != null);
    }
    @Override public ItemStack quickMoveStack(Player player,int slot){return ItemStack.EMPTY;}
    @Override public boolean clickMenuButton(Player player,int id){
        if (id >= RULE_BUTTON && id < RULE_BUTTON + HouseRule.values().length) {
            if (cutter || shop || readonly || !stillValid(player) || !target.pet().owned(player) || !target.pet().isPet()) return false;
            target.pet().conscience().toggle(player, HouseRule.values()[id - RULE_BUTTON]);
            broadcastChanges();
            return true;
        }
        if (id == RULE_SYNC_BUTTON) {
            if (cutter || shop || readonly || !stillValid(player) || !target.pet().owned(player) || !target.pet().isPet()) return false;
            int synced = target.pet().conscience().syncNearby(player);
            player.displayClientMessage(synced > 0
                    ? Component.translatable("rules.mcyukkuri.synced", synced)
                    : Component.translatable("rules.mcyukkuri.synced_none"), true);
            broadcastChanges();
            return true;
        }
        if (id == ABANDON_BUTTON) {
            if (cutter || shop || readonly || !stillValid(player) || !target.pet().owned(player) || !target.pet().isPet()) return false;
            boolean gone = InteractionDispatch.perform(player, target, CareAction.ABANDON);
            if (gone) ((ServerPlayer) player).closeContainer();
            return gone;
        }
        var action=CareAction.byId(id);
        if(action==null||!lists(action))return false;
        if (shop) {
            if (!stillValid(player)) return false;
            var server = (ServerPlayer) player;
            boolean done = ShopTrade.card(server, target, action);
            if (action != CareAction.SHOP_ABOUT) server.closeContainer();
            return done;
        }
        if (target != null && ShopTrade.shopOfStock(target) != null) return false;
        boolean done=InteractionDispatch.perform(player,target,action,sterilizeSite);
        if(done)((ServerPlayer)player).closeContainer();
        else broadcastChanges();
        return done;
    }
}
