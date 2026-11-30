package io.github.longshou.mcyukkuri.plant;

import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

/** A machine's output as a hopper sees it: items can be taken out, none can be put in. */
final class ExtractOnly implements IItemHandler {
    private final IItemHandler inner;

    ExtractOnly(IItemHandler inner) { this.inner = inner; }

    @Override public int getSlots() { return inner.getSlots(); }
    @Override public ItemStack getStackInSlot(int slot) { return inner.getStackInSlot(slot); }
    @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { return stack; }
    @Override public ItemStack extractItem(int slot, int amount, boolean simulate) { return inner.extractItem(slot, amount, simulate); }
    @Override public int getSlotLimit(int slot) { return inner.getSlotLimit(slot); }
    @Override public boolean isItemValid(int slot, ItemStack stack) { return false; }
}
