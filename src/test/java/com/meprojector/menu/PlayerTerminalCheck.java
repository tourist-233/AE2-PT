package com.meprojector.menu;

import java.util.List;
import java.util.Optional;

import com.meprojector.blockentity.MeProjectorBlockEntity;
import com.meprojector.network.ServerboundPatternDraftPayload;

import appeng.api.config.Settings;
import appeng.api.config.ShowPatternProviders;
import appeng.api.config.SortDir;
import appeng.api.stacks.AEKeyTypes;
import appeng.core.definitions.AEItems;
import appeng.menu.SlotSemantics;
import appeng.parts.encoding.EncodingMode;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** 在专用测试世界的服务端线程调用：两个全新模拟玩家都在同一台已激活的空投影仪旁。 */
public final class PlayerTerminalCheck {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static ProjectorTerminalMenu open(ServerPlayer player, MeProjectorBlockEntity device) {
        var menu = ProjectorTerminalMenu.create(3, player.getInventory(), device);
        player.containerMenu = menu;
        check(menu.stillValid(player), "invalid test projector");
        return menu;
    }

    private static void draft(ProjectorTerminalMenu menu, Item item) {
        menu.applyPatternDraft(new ServerboundPatternDraftPayload(menu.containerId, EncodingMode.CRAFTING,
                Optional.empty(), List.of(new ItemStack(item)), List.of()));
    }

    public static void run(MeProjectorBlockEntity device, ServerPlayer alice, ServerPlayer bob) {
        check(alice != bob && alice.getInventory().isEmpty() && bob.getInventory().isEmpty(), "use fresh players");
        var physical = device.deviceEncoding();
        check(physical.getBlankPatternInv().isEmpty() && physical.getEncodedPatternInv().isEmpty(), "use empty device");
        var a = open(alice, device);
        var b = open(bob, device);
        try {
            draft(a, Items.OAK_LOG);
            draft(b, Items.BIRCH_LOG);
            a.setShownProviders(ShowPatternProviders.ALL);
            a.getConfigManager().putSetting(Settings.SORT_DIRECTION, SortDir.DESCENDING);
            var type = AEKeyTypes.getAll().iterator().next();
            a.getServerKeyTypeSelection().setEnabled(type, false);
            a.broadcastChanges();
            b.broadcastChanges();
            check(a.getCraftingGridSlots()[0].getItem().is(Items.OAK_LOG)
                    && b.getCraftingGridSlots()[0].getItem().is(Items.BIRCH_LOG), "shared draft");
            check(b.getConfigManager().getSetting(Settings.SORT_DIRECTION) == SortDir.ASCENDING
                    && b.shownProviders == ShowPatternProviders.VISIBLE
                    && b.getServerKeyTypeSelection().isEnabled(type), "shared filters");

            var blank = a.getSlots(SlotSemantics.BLANK_PATTERN).getFirst();
            blank.set(AEItems.BLANK_PATTERN.stack(3));
            a.encode();
            var output = b.getSlots(SlotSemantics.ENCODED_PATTERN).getFirst();
            check(output.hasItem() && blank.getItem().getCount() == 2, "physical consumption");
            var old = output.getItem().copy();
            b.encode();
            check(ItemStack.matches(old, output.getItem()) && b.getCraftingGridSlots()[0].getItem().is(Items.BIRCH_LOG),
                    "overwrote another player's pattern");
            alice.closeContainer();
            a = open(alice, device);
            a.broadcastChanges();
            check(a.getCraftingGridSlots()[0].getItem().is(Items.OAK_LOG) && a.shownProviders == ShowPatternProviders.ALL
                    && !a.getServerKeyTypeSelection().isEnabled(type)
                    && a.getConfigManager().getSetting(Settings.SORT_DIRECTION) == SortDir.DESCENDING, "lost preferences");
            check(blank.getItem().getCount() == 2 && ItemStack.matches(old, output.getItem()), "reopen changed inventory");

            a.selectWorkstation(WorkstationMode.CRAFTING);
            var slots = a.getWorkstationSlots(WorkstationMode.CRAFTING);
            slots.get(1).set(new ItemStack(Items.STONE, 2));
            slots.get(5).set(new ItemStack(Items.STONE, 4));
            alice.getInventory().setItem(0, new ItemStack(Items.STONE, 10));
            var plan = new WorkstationReturn(a);
            plan.recordRelease(alice, alice::closeContainer);
            check(alice.getInventory().countItem(Items.STONE) == 16, "incomplete refund");
            a = open(alice, device);
            plan.restore(a);
            slots = a.getWorkstationSlots(WorkstationMode.CRAFTING);
            check(alice.getInventory().countItem(Items.STONE) == 10 && slots.get(1).getItem().getCount() == 2
                    && slots.get(5).getItem().getCount() == 4, "wrong restored layout");
            var changed = new WorkstationReturn(a);
            changed.recordRelease(alice, alice::closeContainer);
            alice.getInventory().removeItem(0, 1);
            a = open(alice, device);
            changed.restore(a);
            check(alice.getInventory().countItem(Items.STONE) == 15
                    && !a.getWorkstationSlots(WorkstationMode.CRAFTING).get(1).hasItem(), "reclaimed changed slot");
        } finally {
            alice.closeContainer();
            bob.closeContainer();
            physical.getEncodedPatternInv().clear();
            physical.getBlankPatternInv().clear();
        }
    }
}
