package com.meprojector.menu;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import appeng.menu.ISubMenu;
import appeng.menu.me.crafting.CraftAmountMenu;
import appeng.menu.me.crafting.CraftConfirmMenu;
import com.meprojector.blockentity.MeProjectorBlockEntity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** 只保存退料位置和数量，不持有可发放的物品。关闭子菜单而未返回时材料仍在玩家背包。 */
public final class WorkstationReturn {
    private static final Map<ServerPlayer, WorkstationReturn> PENDING = new IdentityHashMap<>();
    private final MeProjectorBlockEntity device;
    private final WorkstationMode mode;
    private final ResourceLocation stoneRecipe;
    private final List<Input> inputs = new ArrayList<>();
    private final List<Refund> refunds = new ArrayList<>();

    private record Input(int index, ItemStack template) {}
    private record Refund(int index, ItemStack before, ItemStack after) {}

    WorkstationReturn(ProjectorTerminalMenu menu) {
        device = (MeProjectorBlockEntity) menu.getBlockEntity();
        mode = menu.getWorkstationMode();
        stoneRecipe = menu.selectedStoneRecipe;
        for (Slot slot : menu.getWorkstationSlots(mode)) {
            var work = (EmbeddedWorkstations.WorkSlot) slot;
            if (!work.result && work.hasItem()) inputs.add(new Input(work.localIndex, work.getItem().copy()));
        }
    }

    void recordRelease(Player player, Runnable release) {
        var items = player.getInventory().items;
        var before = items.stream().map(ItemStack::copy).toList();
        release.run();
        for (int i = 0; i < items.size(); i++) {
            var old = before.get(i);
            var now = items.get(i);
            if (now.getCount() > old.getCount() && (old.isEmpty() || ItemStack.isSameItemSameComponents(old, now))) {
                refunds.add(new Refund(i, old, now.copy()));
            }
        }
    }

    void remember(ServerPlayer player) {
        if (!refunds.isEmpty() && inConfirmation(player)) PENDING.put(player, this);
    }

    private boolean inConfirmation(ServerPlayer player) {
        return (player.containerMenu instanceof CraftConfirmMenu || player.containerMenu instanceof CraftAmountMenu)
                && player.containerMenu instanceof ISubMenu sub && sub.getHost() == device
                && player.isAlive() && !device.isRemoved() && player.level() == device.getLevel()
                && device.isOperational();
    }

    public static void prune() {
        PENDING.entrySet().removeIf(entry -> !entry.getValue().inConfirmation(entry.getKey()));
    }

    public static void forget(ServerPlayer player) { PENDING.remove(player); }
    public static void clear() { PENDING.clear(); }

    public static void returnToTerminal(Player player, ISubMenu subMenu, Runnable open) {
        var plan = PENDING.remove(player);
        boolean restore = plan != null && player instanceof ServerPlayer server
                && player.containerMenu == subMenu && plan.inConfirmation(server);
        open.run();
        if (restore && player.containerMenu instanceof ProjectorTerminalMenu menu
                && menu.getBlockEntity() == plan.device && menu.getWorkstationMode() == plan.mode
                && menu.stillValid(player)) plan.restore(menu);
    }

    void restore(ProjectorTerminalMenu menu) {
        var inventory = menu.getPlayerInventory();
        var slots = menu.getWorkstationSlots(mode);
        for (var input : inputs) {
            Slot target = slots.get(input.index());
            if (target.hasItem() || !target.mayPlace(input.template())) continue;
            int needed = Math.min(input.template().getCount(), target.getMaxStackSize(input.template()));
            for (var refund : refunds) {
                if (needed == 0) break;
                int i = refund.index();
                var actual = inventory.getItem(i);
                if (menu.isPlayerInventorySlotLocked(i) || !ItemStack.matches(actual, refund.after())
                        || !ItemStack.isSameItemSameComponents(actual, input.template())) continue;
                int amount = Math.min(needed, actual.getCount() - refund.before().getCount());
                if (amount <= 0) continue;
                var taken = inventory.removeItem(i, amount);
                int count = taken.getCount();
                var rejected = target.safeInsert(taken);
                int accepted = count - rejected.getCount();
                if (!rejected.isEmpty()) inventory.placeItemBackInInventory(rejected, false);
                refund.after().shrink(accepted);
                needed -= accepted;
            }
        }
        if (mode == WorkstationMode.STONECUTTING) menu.selectStonecutterRecipe(stoneRecipe);
        menu.broadcastChanges();
    }
}
