package com.meprojector.menu;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;

final class EmbeddedWorkstations {
    private final EnumMap<WorkstationMode, List<Slot>> slots = new EnumMap<>(WorkstationMode.class);
    private final EnumMap<WorkstationMode, AbstractContainerMenu> delegates = new EnumMap<>(WorkstationMode.class);
    private final boolean client;
    final AnvilMenu anvil;
    final StonecutterMenu stonecutter;

    EmbeddedWorkstations(Inventory inventory, ContainerLevelAccess access, Supplier<WorkstationMode> active,
            Consumer<Slot> register) {
        client = inventory.player.level().isClientSide();
        anvil = new AnvilMenu(0, inventory, access) {
            private ItemStack nameSource = ItemStack.EMPTY;

            @Override
            public void slotsChanged(Container container) {
                if (!client && container == inputSlots) {
                    ItemStack base = inputSlots.getItem(0);
                    if (!ItemStack.isSameItemSameComponents(base, nameSource)) {
                        nameSource = base.copy();
                        // 更换左侧物品时不能沿用上个物品的名字，也不应自动抹去新物品已有的名字。
                        setItemName(base.has(DataComponents.CUSTOM_NAME) ? base.getHoverName().getString() : "");
                    }
                }
                super.slotsChanged(container);
            }
        };
        stonecutter = new StonecutterMenu(0, inventory, access);
        bind(WorkstationMode.CRAFTING, new CraftingMenu(0, inventory, access) {
            @Override
            public void slotsChanged(Container container) {
                // 原版 CraftingMenu 会直接发「第 0 槽」更新，嵌入终端时只有外层菜单拥有网络槽号。
                if (inventory.player instanceof ServerPlayer player && container instanceof CraftingContainer grid) {
                    var level = player.serverLevel();
                    var input = grid.asCraftInput();
                    var result = (ResultContainer) getSlot(0).container;
                    var output = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level)
                            .filter(recipe -> result.setRecipeUsed(level, player, recipe))
                            .map(recipe -> recipe.value().assemble(input, level.registryAccess()))
                            .filter(stack -> stack.isItemEnabled(level.enabledFeatures())).orElse(ItemStack.EMPTY);
                    result.setItem(0, output);
                }
            }
        }, 10, 0, active, register);
        bind(WorkstationMode.SMITHING, new SmithingMenu(0, inventory, access), 4, 3, active, register);
        bind(WorkstationMode.ANVIL, anvil, 3, 2, active, register);
        bind(WorkstationMode.STONECUTTING, stonecutter, 2, 1, active, register);
    }

    private void bind(WorkstationMode mode, AbstractContainerMenu delegate, int count, int resultIndex,
            Supplier<WorkstationMode> active, Consumer<Slot> register) {
        delegates.put(mode, delegate);
        var outer = new ArrayList<Slot>(count);
        for (int i = 0; i < count; i++) {
            var slot = new WorkSlot(delegate.getSlot(i), mode, i, i == resultIndex, active, client);
            outer.add(slot);
            register.accept(slot);
        }
        slots.put(mode, List.copyOf(outer));
    }

    List<Slot> slots(WorkstationMode mode) {
        return slots.get(mode);
    }

    ItemStack quickMove(Player player, WorkSlot slot) {
        var delegate = delegates.get(slot.mode);
        if (slot.result) {
            // 原版部分快速移动路径会先塞一部分产物再结算全部材料；一批产物必须能完整放入。
            ItemStack result = slot.getItem();
            if (result.isEmpty()) return ItemStack.EMPTY;
            int remaining = result.getCount();
            for (int i = slots(slot.mode).size(); i < delegate.slots.size(); i++) {
                Slot dest = delegate.getSlot(i);
                ItemStack present = dest.getItem();
                if (present.isEmpty() || ItemStack.isSameItemSameComponents(present, result)) {
                    remaining -= Math.max(0, dest.getMaxStackSize(result) - present.getCount());
                    if (remaining <= 0) break;
                }
            }
            if (remaining > 0) return ItemStack.EMPTY;
        }
        return delegate.quickMoveStack(player, slot.localIndex);
    }

    void swapResult(Player player, WorkSlot slot, int button) {
        // 使用原版槽执行数字键换位，保留 ResultSlot 的受保护 onSwapCraft 计数。
        delegates.get(slot.mode).clicked(slot.localIndex, button, ClickType.SWAP, player);
    }

    void release(WorkstationMode mode, Player player) {
        AbstractContainerMenu delegate = delegates.get(mode);
        delegate.removed(player);
        // removed 只负责退回输入，合成/锻造等结果容器还可能持有旧的预览。
        for (Slot slot : slots(mode)) {
            if (((WorkSlot) slot).result) slot.set(ItemStack.EMPTY);
        }
        if (mode == WorkstationMode.ANVIL) {
            anvil.getSlot(0).container.setChanged();
            anvil.setItemName("");
        }
        if (mode == WorkstationMode.STONECUTTING) stonecutter.container.setChanged();
    }

    static final class WorkSlot extends Slot {
        final WorkstationMode mode;
        final int localIndex;
        final boolean result;
        private final Slot original;
        private final Supplier<WorkstationMode> active;

        private WorkSlot(Slot original, WorkstationMode mode, int localIndex, boolean result,
                Supplier<WorkstationMode> active, boolean client) {
            // 输入同步可能触发内层菜单重算；客户端显示的结果必须只被外层的服务端槽包更新。
            super(client && result ? new SimpleContainer(1) : original.container,
                    client && result ? 0 : original.getContainerSlot(), -10000, -10000);
            this.original = original;
            this.mode = mode;
            this.localIndex = localIndex;
            this.result = result;
            this.active = active;
        }

        @Override public boolean isActive() { return active.get() == mode; }
        @Override public boolean mayPlace(ItemStack stack) { return isActive() && original.mayPlace(stack); }
        @Override public boolean mayPickup(Player player) {
            return isActive() && (result && player.level().isClientSide() ? hasItem() : original.mayPickup(player));
        }
        @Override public ItemStack remove(int count) { return original.remove(count); }
        @Override public void onTake(Player player, ItemStack stack) { original.onTake(player, stack); }
        @Override public boolean isFake() { return original.isFake(); }
    }
}
