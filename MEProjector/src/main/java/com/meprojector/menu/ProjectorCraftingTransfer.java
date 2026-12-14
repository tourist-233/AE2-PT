package com.meprojector.menu;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

import com.meprojector.network.ServerboundCraftingTransferPayload.AnvilInputs;
import com.meprojector.network.ServerboundCraftingTransferPayload.ItemHint;

import appeng.api.config.Actionable;
import appeng.api.config.FuzzyMode;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.energy.IEnergySource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.StorageHelper;
import appeng.helpers.ICraftingGridMenu.AutoCraftEntry;
import appeng.items.storage.ViewCellItem;
import appeng.me.storage.NullInventory;
import appeng.menu.me.items.CraftingTermMenu.MissingIngredientSlots;
import appeng.util.CraftingRecipeUtil;
import appeng.util.prioritylist.IPartitionList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;

public final class ProjectorCraftingTransfer {
    private ProjectorCraftingTransfer() {
    }

    public static RecipeInputs resolveInputs(Level level, ResourceLocation recipeId, WorkstationMode mode) {
        var holder = level.getRecipeManager().byKey(recipeId).orElse(null);
        if (holder == null) return null;
        var recipe = holder.value();
        List<Ingredient> ingredients;
        if (mode == WorkstationMode.CRAFTING && recipe instanceof CraftingRecipe crafting && recipe.getType() == RecipeType.CRAFTING) {
            if (!crafting.canCraftInDimensions(3, 3) || recipe.getIngredients().size() > 9) return null;
            if (recipe instanceof ShapedRecipe shaped && (shaped.getWidth() < 1 || shaped.getWidth() > 3
                    || shaped.getHeight() < 1 || shaped.getHeight() > 3
                    || recipe.getIngredients().size() != shaped.getWidth() * shaped.getHeight())) return null;
            ingredients = CraftingRecipeUtil.ensure3by3CraftingMatrix(recipe);
        } else if (mode == WorkstationMode.SMITHING && recipe instanceof SmithingRecipe && recipe.getType() == RecipeType.SMITHING) {
            ingredients = CraftingRecipeUtil.getIngredients(recipe);
            if (ingredients.size() != 3) return null;
        } else if (mode == WorkstationMode.STONECUTTING && recipe instanceof StonecutterRecipe && recipe.getType() == RecipeType.STONECUTTING) {
            ingredients = recipe.getIngredients();
            if (ingredients.size() != 1) return null;
        } else {
            return null;
        }
        return ingredients.stream().allMatch(Ingredient::isEmpty) ? null : new RecipeInputs(mode, recipe, List.copyOf(ingredients));
    }

    public record RecipeInputs(WorkstationMode mode, Recipe<?> recipe, List<Ingredient> ingredients) {
        public Slot slot(List<Slot> slots, int index) {
            // 只有合成的结果格在输入之前；缺料队列仍使用从 0 开始的输入索引。
            return slots.get(mode == WorkstationMode.CRAFTING ? index + 1 : index);
        }

        public boolean matches(Level level, int index, ItemStack stack) {
            if (stack.isEmpty() || !ingredients.get(index).test(stack)) return false;
            if (recipe instanceof StonecutterRecipe stone) return stone.matches(new SingleRecipeInput(stack), level);
            if (recipe instanceof SmithingRecipe smithing) {
                return switch (index) {
                    case 0 -> smithing.isTemplateIngredient(stack);
                    case 1 -> smithing.isBaseIngredient(stack);
                    case 2 -> smithing.isAdditionIngredient(stack);
                    default -> false;
                };
            }
            return true;
        }
    }

    static List<AutoCraftEntry> fill(ProjectorTerminalMenu menu, List<Slot> slots, RecipeInputs inputs,
            IGrid grid, IEnergySource energy, boolean craftMissing) {
        var storageService = grid == null ? null : grid.getStorageService();
        var storage = storageService == null ? NullInventory.of() : storageService.getInventory();
        var available = storageService == null ? new KeyCounter() : storageService.getCachedInventory();
        var crafting = craftMissing && grid != null ? grid.getCraftingService() : null;
        var source = menu.getActionSource();
        var filter = ViewCellItem.createItemFilter(menu.getViewCells());
        Map<AEItemKey, List<Integer>> missing = new LinkedHashMap<>();
        boolean touchedStorage = false;

        for (int index = 0; index < inputs.ingredients().size(); index++) {
            Slot slot = inputs.slot(slots, index);
            Ingredient ingredient = inputs.ingredients().get(index);
            int inputIndex = index;
            Predicate<ItemStack> accepts = stack -> inputs.matches(menu.getPlayer().level(), inputIndex, stack) && slot.mayPlace(stack);
            ItemStack current = slot.getItem();
            if (!current.isEmpty()) {
                if (accepts.test(current)) continue;
                long inserted = StorageHelper.poweredInsert(energy, storage, AEItemKey.of(current), current.getCount(), source);
                touchedStorage |= inserted > 0;
                // 背包装不下时由原版退料逻辑掉落，随后才替换槽位。
                if (inserted < current.getCount()) {
                    menu.getPlayerInventory().placeItemBackInInventory(current.copyWithCount(current.getCount() - (int) inserted), false);
                }
                slot.set(ItemStack.EMPTY);
            }
            if (ingredient.isEmpty()) continue;

            ItemStack replacement = ItemStack.EMPTY;
            for (AEItemKey key : findNetworkCandidates(ingredient, filter, available)) {
                if (accepts.test(key.toStack()) && StorageHelper.poweredExtraction(energy, storage, key, 1, source) > 0) {
                    touchedStorage = true;
                    replacement = key.toStack();
                    break;
                }
            }
            if (replacement.isEmpty()) {
                var inventory = menu.getPlayerInventory();
                for (int i = 0; i < inventory.items.size(); i++) {
                    if (!menu.isPlayerInventorySlotLocked(i) && accepts.test(inventory.getItem(i))) {
                        replacement = inventory.removeItem(i, 1);
                        break;
                    }
                }
            }
            if (!replacement.isEmpty()) {
                slot.set(replacement);
            } else if (crafting != null) {
                var key = findCraftable(ingredient, crafting, accepts);
                if (key != null) missing.computeIfAbsent(key, ignored -> new ArrayList<>()).add(index);
            }
        }
        if (touchedStorage && storageService != null) storageService.invalidateCache();
        return craftEntries(missing);
    }

    private static List<AEItemKey> findNetworkCandidates(Ingredient ingredient, IPartitionList filter, KeyCounter available) {
        return Arrays.stream(ingredient.getItems())
                .map(AEItemKey::of)
                .filter(Objects::nonNull)
                .flatMap(key -> available.findFuzzy(key, FuzzyMode.IGNORE_ALL).stream())
                .filter(entry -> entry.getLongValue() > 0 && entry.getKey() instanceof AEItemKey key
                        && (filter == null || filter.isListed(key)) && key.matches(ingredient))
                .sorted((left, right) -> Long.compare(right.getLongValue(), left.getLongValue()))
                .map(entry -> (AEItemKey) entry.getKey())
                .distinct()
                .toList();
    }

    private static AEItemKey findCraftable(Ingredient ingredient, ICraftingService crafting, Predicate<ItemStack> accepts) {
        for (ItemStack stack : ingredient.getItems()) {
            var template = AEItemKey.of(stack);
            if (template == null) continue;
            var craftable = crafting.getFuzzyCraftable(template,
                    key -> key instanceof AEItemKey item && accepts.test(item.toStack()));
            if (craftable instanceof AEItemKey item) return item;
        }
        return null;
    }

    private static List<AutoCraftEntry> craftEntries(Map<AEItemKey, List<Integer>> missing) {
        return missing.entrySet().stream()
                .map(entry -> new AutoCraftEntry(entry.getKey(), List.copyOf(entry.getValue())))
                .toList();
    }

    public static MissingIngredientSlots inspectAnvil(ProjectorTerminalMenu menu, AnvilInputs inputs) {
        var left = clientAnvilCandidates(menu, inputs.left(), 0);
        var right = clientAnvilCandidates(menu, inputs.right(), 1);
        var pair = findPair(menu.getPlayer(), left, right);
        if (pair == null) {
            if (left.isEmpty() == right.isEmpty()) return new MissingIngredientSlots(Set.of(0, 1), Set.of());
            return new MissingIngredientSlots(Set.of(left.isEmpty() ? 0 : 1), Set.of());
        }
        var craftable = new HashSet<Integer>();
        if (pair.left().source() == Source.CRAFTABLE) craftable.add(0);
        if (pair.right().source() == Source.CRAFTABLE) craftable.add(1);
        return new MissingIngredientSlots(Set.of(), craftable);
    }

    private static List<Candidate> clientAnvilCandidates(ProjectorTerminalMenu menu, ItemHint hint, int index) {
        var candidates = new ArrayList<Candidate>();
        addCurrentCandidate(menu, hint, index, candidates);
        var repo = menu.getClientRepo();
        if (repo != null && menu.getLinkStatus().connected()) {
            var entries = repo.getByIngredient(Ingredient.of(hint.item()));
            for (var entry : entries) {
                if (!(entry.getWhat() instanceof AEItemKey key)) continue;
                var stack = key.toStack();
                if (!hint.matches(stack)) continue;
                if (entry.getStoredAmount() > 0) candidates.add(new Candidate(Source.NETWORK, stack, key, -1, entry.getStoredAmount()));
                if (entry.isCraftable()) candidates.add(new Candidate(Source.CRAFTABLE, stack, key, -1, 2));
            }
        }
        addPlayerCandidates(menu, hint, candidates);
        return candidates;
    }

    static List<AutoCraftEntry> fillAnvil(ProjectorTerminalMenu menu, List<Slot> slots, AnvilInputs inputs,
            IGrid grid, IEnergySource energy, boolean craftMissing) {
        var storageService = grid == null ? null : grid.getStorageService();
        var storage = storageService == null ? NullInventory.of() : storageService.getInventory();
        var available = storageService == null ? new KeyCounter() : storageService.getCachedInventory();
        var crafting = grid == null ? null : grid.getCraftingService();
        var source = menu.getActionSource();
        var inventory = menu.getPlayerInventory();
        var filter = ViewCellItem.createItemFilter(menu.getViewCells());
        var sides = List.of(inputs.left(), inputs.right());
        var candidates = List.of(new ArrayList<Candidate>(), new ArrayList<Candidate>());
        for (int i = 0; i < 2; i++) {
            var hint = sides.get(i);
            var options = candidates.get(i);
            addCurrentCandidate(menu, hint, i, options);
            for (var key : findNetworkCandidates(Ingredient.of(hint.item()), filter, available)) {
                var stack = key.toStack();
                if (!hint.matches(stack)) continue;
                long count = StorageHelper.poweredExtraction(energy, storage, key, 2, source, Actionable.SIMULATE);
                if (count > 0) options.add(new Candidate(Source.NETWORK, stack, key, -1, count));
            }
            addPlayerCandidates(menu, hint, options);
            if (crafting != null) {
                for (var craftable : crafting.getCraftables(key -> key instanceof AEItemKey item
                        && item.getItem() == hint.item() && hint.matches(item.toStack()) && crafting.isCraftable(key))) {
                    var key = (AEItemKey) craftable;
                    options.add(new Candidate(Source.CRAFTABLE, key.toStack(), key, -1, 2));
                }
            }
        }
        var pair = findPair(menu.getPlayer(), candidates.getFirst(), candidates.getLast());
        if (pair == null || !craftMissing && pair.craftableCount() == 2) return List.of();

        // 确认真实配对并取齐可用材料后才切换模式，以免失败时提前退掉旧工作台的输入。
        var chosen = List.of(pair.left(), pair.right());
        var taken = new ItemStack[]{ItemStack.EMPTY, ItemStack.EMPTY};
        boolean touchedStorage = false;
        boolean staged = true;
        for (int i = 0; i < 2; i++) {
            var candidate = chosen.get(i);
            if (candidate.source() == Source.NETWORK) {
                if (StorageHelper.poweredExtraction(energy, storage, candidate.key(), 1, source) > 0) {
                    touchedStorage = true;
                    taken[i] = candidate.stack();
                }
            } else if (candidate.source() == Source.PLAYER) {
                taken[i] = inventory.removeItem(candidate.playerSlot(), 1);
            } else continue;
            if (taken[i].isEmpty()) {
                staged = false;
                break;
            }
        }

        var player = menu.getPlayer();
        if (staged && player.containerMenu == menu && menu.stillValid(player)) {
            menu.selectWorkstation(WorkstationMode.ANVIL);
        }
        if (!staged || menu.getWorkstationMode() != WorkstationMode.ANVIL
                || player.containerMenu != menu || !menu.stillValid(player)) {
            for (int i = 0; i < 2; i++) {
                if (taken[i].isEmpty()) continue;
                var candidate = chosen.get(i);
                long returned = candidate.source() == Source.NETWORK
                        ? StorageHelper.poweredInsert(energy, storage, candidate.key(), 1, source) : 0;
                if (returned == 0) inventory.placeItemBackInInventory(taken[i], false);
            }
            if (touchedStorage && storageService != null) storageService.invalidateCache();
            return List.of();
        }

        Map<AEItemKey, List<Integer>> missing = new LinkedHashMap<>();
        for (int i = 0; i < 2; i++) {
            var candidate = chosen.get(i);
            if (candidate.source() == Source.CURRENT) continue;
            var slot = slots.get(i);
            var current = slot.getItem();
            if (!current.isEmpty()) {
                long inserted = StorageHelper.poweredInsert(energy, storage, AEItemKey.of(current), current.getCount(), source);
                touchedStorage |= inserted > 0;
                if (inserted < current.getCount()) {
                    inventory.placeItemBackInInventory(current.copyWithCount(current.getCount() - (int) inserted), false);
                }
            }
            slot.set(taken[i]);
            if (craftMissing && candidate.source() == Source.CRAFTABLE) {
                missing.computeIfAbsent(candidate.key(), ignored -> new ArrayList<>()).add(i);
            }
        }
        if (touchedStorage && storageService != null) storageService.invalidateCache();
        return craftEntries(missing);
    }

    private static void addCurrentCandidate(ProjectorTerminalMenu menu, ItemHint hint, int index, List<Candidate> candidates) {
        if (menu.getWorkstationMode() == WorkstationMode.ANVIL) {
            var current = menu.getWorkstationSlots(WorkstationMode.ANVIL).get(index).getItem();
            if (hint.matches(current)) candidates.add(new Candidate(Source.CURRENT, current, null, -1, current.getCount()));
        }
    }

    private static void addPlayerCandidates(ProjectorTerminalMenu menu, ItemHint hint, List<Candidate> candidates) {
        var inventory = menu.getPlayerInventory();
        for (int i = 0; i < inventory.items.size(); i++) {
            var stack = inventory.getItem(i);
            if (!menu.isPlayerInventorySlotLocked(i) && hint.matches(stack)) {
                candidates.add(new Candidate(Source.PLAYER, stack.copyWithCount(1), null, i, stack.getCount()));
            }
        }
    }

    private static AnvilPair findPair(Player player, List<Candidate> left, List<Candidate> right) {
        if (left.isEmpty() || right.isEmpty()) return null;
        var priority = Comparator.comparing(Candidate::source);
        left.sort(priority);
        right.sort(priority);
        AnvilPair best = null;
        for (var first : left) {
            for (var second : right) {
                var pair = new AnvilPair(first, second);
                if (best != null && pair.craftableCount() >= best.craftableCount()) continue;
                if (first.count() < 2 && first.source() == second.source()
                        && (first.source() == Source.PLAYER && first.playerSlot() == second.playerSlot()
                        || first.source() == Source.NETWORK && first.key().equals(second.key()))) continue;
                if (canCombine(player, first.stack(), second.stack())) {
                    if (pair.craftableCount() == 0) return pair;
                    best = pair;
                }
            }
        }
        return best;
    }

    // 原版铁砧槽本身允许任意物品；预筛其组合规则，不对探测候选触发 NeoForge 铁砧事件。
    private static boolean canCombine(Player player, ItemStack left, ItemStack right) {
        if (!EnchantmentHelper.canStoreEnchantments(left)) return false;
        boolean book = right.has(DataComponents.STORED_ENCHANTMENTS);
        long cost = (long) left.getOrDefault(DataComponents.REPAIR_COST, 0) + right.getOrDefault(DataComponents.REPAIR_COST, 0);
        long operationCost = 0;
        if (left.isDamageableItem() && left.getItem().isValidRepairItem(left, right)) {
            int repairPerItem = left.getMaxDamage() / 4;
            if (repairPerItem <= 0 || !left.isDamaged()) return false;
            operationCost = Math.min(right.getCount(), 1 + (left.getDamageValue() - 1) / repairPerItem);
        } else {
            if (!book && (!left.is(right.getItem()) || !left.isDamageableItem())) return false;
            if (!book && left.isDamaged() && (long) right.getMaxDamage() - right.getDamageValue() + left.getMaxDamage() * 12L / 100 > 0) {
                operationCost = 2;
            }
            var enchantments = new ItemEnchantments.Mutable(EnchantmentHelper.getEnchantmentsForCrafting(left));
            boolean accepted = false, incompatible = false;
            for (var entry : EnchantmentHelper.getEnchantmentsForCrafting(right).entrySet()) {
                var enchantment = entry.getKey();
                boolean applies = player.getAbilities().instabuild || left.supportsEnchantment(enchantment);
                for (var present : enchantments.keySet()) {
                    if (!present.equals(enchantment) && !Enchantment.areCompatible(enchantment, present)) {
                        applies = false;
                        operationCost++;
                    }
                }
                if (!applies) {
                    incompatible = true;
                    continue;
                }
                accepted = true;
                int oldLevel = enchantments.getLevel(enchantment), newLevel = entry.getIntValue();
                int level = Math.min(oldLevel == newLevel ? newLevel + 1 : Math.max(oldLevel, newLevel), enchantment.value().getMaxLevel());
                enchantments.set(enchantment, level);
                int enchantCost = enchantment.value().getAnvilCost();
                operationCost += (long) level * (book ? Math.max(1, enchantCost / 2) : enchantCost);
                if (left.getCount() > 1) operationCost = 40;
            }
            if (incompatible && !accepted) return false;
        }
        return operationCost > 0 && (!book || left.isBookEnchantable(right))
                && (player.getAbilities().instabuild || cost + operationCost < 40);
    }

    private enum Source { CURRENT, NETWORK, PLAYER, CRAFTABLE }

    private record Candidate(Source source, ItemStack stack, AEItemKey key, int playerSlot, long count) {
    }

    private record AnvilPair(Candidate left, Candidate right) {
        int craftableCount() {
            return (left.source() == Source.CRAFTABLE ? 1 : 0) + (right.source() == Source.CRAFTABLE ? 1 : 0);
        }
    }
}
