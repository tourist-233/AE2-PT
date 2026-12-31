package com.meprojector.menu;

import java.util.List;
import java.util.UUID;

import com.meprojector.block.MeProjectorBlock;
import com.meprojector.blockentity.MeProjectorBlockEntity;
import com.meprojector.init.ModBlocks;
import com.mojang.authlib.GameProfile;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.helpers.patternprovider.PatternContainer;
import appeng.items.tools.NetworkToolItem;
import appeng.menu.SlotSemantics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Test-only mod sources. Each test has its own powered grid and two fresh server players. */
@GameTestHolder("meprojector")
@PrefixGameTestTemplate(false)
public final class TerminalGameTests {
    private record Grid(MeProjectorBlockEntity device, PatternContainer provider, ServerPlayer alice, ServerPlayer bob) {}

    private static ServerPlayer player(GameTestHelper h, BlockPos pos, String name) {
        var player = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), name));
        player.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 1.5);
        return player;
    }

    private static void onGrid(GameTestHelper h, java.util.function.Consumer<Grid> check) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlockAndUpdate(pos.below(), AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
        level.setBlockAndUpdate(pos.below().east(), AEBlocks.PATTERN_PROVIDER.block().defaultBlockState());
        level.setBlockAndUpdate(pos, ModBlocks.ME_PROJECTOR.get().defaultBlockState()
                .setValue(MeProjectorBlock.FACING, Direction.UP));
        level.setBlockAndUpdate(pos.above(), ModBlocks.ME_PROJECTOR_HEAD.get().defaultBlockState()
                .setValue(MeProjectorBlock.FACING, Direction.UP));
        h.runAfterDelay(100, () -> {
            var device = (MeProjectorBlockEntity) level.getBlockEntity(pos);
            var provider = (PatternContainer) level.getBlockEntity(pos.below().east());
            h.assertTrue(device != null && device.isOperational() && provider != null, "test grid not ready");
            var grid = new Grid(device, provider, player(h, pos, "Alice"), player(h, pos, "Bob"));
            try {
                check.accept(grid);
            } catch (AssertionError error) {
                h.fail(error.toString());
            } finally {
                grid.alice.closeContainer();
                grid.bob.closeContainer();
            }
            h.succeed();
        });
    }

    private static ProjectorTerminalMenu open(GameTestHelper h, Grid g, ServerPlayer p) {
        var menu = ProjectorTerminalMenu.create(1, p.getInventory(), g.device);
        p.containerMenu = menu;
        h.assertTrue(menu.stillValid(p), "invalid menu");
        return menu;
    }

    @GameTest(template = "empty", timeoutTicks = 180)
    public static void playerIsolation(GameTestHelper h) {
        onGrid(h, g -> PlayerTerminalCheck.run(g.device, g.alice, g.bob));
    }

    @GameTest(template = "empty", timeoutTicks = 180)
    public static void hiddenInventories(GameTestHelper h) {
        onGrid(h, g -> {
            var card = AEItems.ENERGY_CARD.stack();
            var inv = g.alice.getInventory();
            inv.setItem(0, AEItems.NETWORK_TOOL.stack());
            var tool = NetworkToolItem.findNetworkToolInv(g.alice).getInventory();
            h.assertTrue(tool.insertItem(0, card.copy(), false).isEmpty(), "could not seed toolbox");
            h.assertTrue(g.device.getUpgrades().insertItem(0, card.copy(), false).isEmpty(), "could not seed device");
            for (int i = 1; i < 36; i++) inv.setItem(i, new ItemStack(Items.STONE, 64));
            for (var p : List.of(g.alice, g.bob, g.alice)) {
                var before = p.getInventory().items.stream().map(ItemStack::copy).toList();
                var menu = open(h, g, p);
                var slots = menu.getSlots(SlotSemantics.UPGRADE);
                h.assertTrue(!slots.isEmpty(), "missing device slots");
                if (p == g.alice) h.assertTrue(!menu.getSlots(SlotSemantics.TOOLBOX).isEmpty(), "tool not bound");
                for (var type : List.of(SlotSemantics.UPGRADE, SlotSemantics.TOOLBOX)) {
                    for (var slot : menu.getSlots(type)) {
                        h.assertTrue(!menu.canDragTo(slot) && !menu.isValidQuickMoveDestination(slot, card, true),
                                "hidden destination accepted");
                        menu.clicked(slot.index, 0, ClickType.PICKUP, p);
                        h.assertTrue(menu.getCarried().isEmpty(), "picked up a hidden card");
                        menu.quickMoveStack(p, slot.index);
                        menu.setCarried(card.copy());
                        menu.clicked(slot.index, 0, ClickType.PICKUP, p);
                        h.assertTrue(ItemStack.matches(menu.getCarried(), card), "inserted into hidden slot");
                        menu.setCarried(ItemStack.EMPTY);
                    }
                }
                p.closeContainer();
                for (int i = 0; i < before.size(); i++) {
                    h.assertTrue(ItemStack.matches(before.get(i), p.getInventory().getItem(i)), "player inventory changed");
                }
                h.assertTrue(ItemStack.matches(card, g.device.getUpgrades().getStackInSlot(0)), "device card moved");
                var reopened = NetworkToolItem.findNetworkToolInv(g.alice).getInventory();
                h.assertTrue(ItemStack.matches(card, reopened.getStackInSlot(0)), "tool card moved");
                h.assertTrue(h.getLevel().getEntitiesOfClass(ItemEntity.class,
                        new AABB(g.device.getBlockPos()).inflate(3)).isEmpty(), "unexpected dropped item");
            }
        });
    }

    private static ItemStack pattern(Item output) {
        return PatternDetailsHelper.encodeProcessingPattern(List.of(new GenericStack(AEItemKey.of(Items.IRON_INGOT), 1)),
                List.of(new GenericStack(AEItemKey.of(output), 1)));
    }

    @GameTest(template = "empty", timeoutTicks = 180)
    public static void summaryInsertion(GameTestHelper h) {
        onGrid(h, g -> {
            var inventory = g.provider.getTerminalPatternInventory();
            var first = pattern(Items.GOLD_INGOT);
            var second = pattern(Items.DIAMOND);
            var filler = pattern(Items.REDSTONE);
            for (int i = 2; i < inventory.size(); i++) inventory.setItemDirect(i, filler.copy());
            var a = open(h, g, g.alice);
            var b = open(h, g, g.bob);
            // Each fresh menu assigns ID 0 to the only provider. No tick between requests.
            a.setPatternView(true);
            b.setPatternView(true);
            a.setCarried(first.copy());
            b.setCarried(second.copy());
            a.insertPattern(0, false);
            b.insertPattern(0, true);
            h.assertTrue(a.getCarried().isEmpty() && b.getCarried().isEmpty()
                    && ItemStack.matches(first, inventory.getStackInSlot(0))
                    && ItemStack.matches(second, inventory.getStackInSlot(1)), "two empty slots: wrong insertion");
            a.clickPattern(0, 0, 0);
            h.assertTrue(ItemStack.matches(first, a.getCarried()), "normal pickup failed");
            b.broadcastChanges();
            b.setCarried(filler.copy());
            a.insertPattern(0, false);
            b.insertPattern(0, false);
            h.assertTrue(a.getCarried().isEmpty() && ItemStack.matches(filler, b.getCarried())
                    && ItemStack.matches(first, inventory.getStackInSlot(0)), "last slot: replaced existing pattern");
            a.insertPattern(0, false);
            h.assertTrue(a.getCarried().isEmpty(), "empty cursor took a pattern");
            b.clickPattern(0, 0, 0);
            h.assertTrue(ItemStack.matches(first, b.getCarried()) && ItemStack.matches(filler, inventory.getStackInSlot(0)),
                    "ordinary slot swap failed");
            h.assertTrue(ItemStack.matches(second, inventory.getStackInSlot(1)), "unrelated slot changed");
        });
    }
}
