package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.SterilizationSite;
import io.github.longshou.mcyukkuri.registry.ModMenus;
import io.github.longshou.mcyukkuri.shop.ShopTrade;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;

/** The shop card and the shears' cutter. Sends only the available action IDs; a button request is rechecked against current server state. */
public final class CareMenu extends AbstractContainerMenu {
    private final YukkuriEntity target;
    private final Player player;
    private final boolean cutter;
    private final boolean shop;
    private final SterilizationSite.Site sterilizeSite;
    private final SimpleContainerData available=new SimpleContainerData(4);

    public CareMenu(int id,Inventory inventory,int entityId,boolean cutter,boolean shop){
        this(id,inventory,entityId,cutter,shop,SterilizationSite.Site.NONE);
    }
    public CareMenu(int id,Inventory inventory,int entityId,boolean cutter,boolean shop,SterilizationSite.Site sterilizeSite){
        super(ModMenus.CARE.get(),id);
        player=inventory.player;
        this.cutter=cutter;
        this.shop=shop;
        this.sterilizeSite=sterilizeSite==null?SterilizationSite.Site.NONE:sterilizeSite;
        target=player.level().getEntity(entityId) instanceof YukkuriEntity value?value:null;
        addDataSlots(available);
        if(!player.level().isClientSide)updateActions();
    }
    public YukkuriEntity target(){return target;}
    public boolean cutter(){return cutter;}
    public boolean shop(){return shop;}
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
    }
    @Override public void broadcastChanges(){
        updateActions();
        super.broadcastChanges();
    }
    @Override public boolean stillValid(Player player){
        return InteractionDispatch.requireReach(player,target,5) && shop == (ShopTrade.shopOfStock(target) != null);
    }
    @Override public ItemStack quickMoveStack(Player player,int slot){return ItemStack.EMPTY;}
    @Override public boolean clickMenuButton(Player player,int id){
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
