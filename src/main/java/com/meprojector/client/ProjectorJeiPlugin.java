package com.meprojector.client;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import com.google.common.math.LongMath;
import com.meprojector.MeProjectorMod;
import com.meprojector.menu.ProjectorTerminalMenu;
import com.meprojector.network.ServerboundPatternDraftPayload;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.core.localization.ItemModText;
import appeng.integration.modules.itemlists.EncodingHelper;
import appeng.menu.me.common.GridInventoryEntry;
import appeng.parts.encoding.EncodingMode;
import appeng.util.CraftingRecipeUtil;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.handlers.IGuiContainerHandler;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import mezz.jei.api.recipe.transfer.IUniversalRecipeTransferHandler;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeTransferRegistration;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.network.PacketDistributor;

@JeiPlugin
public final class ProjectorJeiPlugin implements IModPlugin {
    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath(MeProjectorMod.MOD_ID, "terminal");
    }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addGuiContainerHandler(ProjectorTerminalScreen.class, new IGuiContainerHandler<ProjectorTerminalScreen>() {
            @Override
            public List<Rect2i> getGuiExtraAreas(ProjectorTerminalScreen screen) {
                return screen.getExclusionZones();
            }
        });
    }

    @Override
    public void registerRecipeTransferHandlers(IRecipeTransferRegistration registration) {
        var helper = registration.getTransferHelper();
        registration.addUniversalRecipeTransferHandler(new IUniversalRecipeTransferHandler<ProjectorTerminalMenu>() {
            @Override
            public Class<ProjectorTerminalMenu> getContainerClass() {
                return ProjectorTerminalMenu.class;
            }

            @Override
            public Optional<MenuType<ProjectorTerminalMenu>> getMenuType() {
                return Optional.of(ProjectorTerminalMenu.TYPE);
            }

            @Override
            public IRecipeTransferError transferRecipe(ProjectorTerminalMenu menu, Object recipe, IRecipeSlotsView slots,
                    Player player, boolean maxTransfer, boolean doTransfer) {
                var holder = recipe instanceof RecipeHolder<?> recipeHolder ? recipeHolder : null;
                if (holder != null && player.level().getRecipeManager().byKey(holder.id()).isEmpty()) holder = null;
                EncodingMode mode = getEncodingMode(holder);
                if (mode == EncodingMode.CRAFTING && (holder.value().getIngredients().size() > 9
                        || holder.value() instanceof ShapedRecipe shaped && (shaped.getWidth() > 3 || shaped.getHeight() > 3))) {
                    return helper.createUserErrorWithTooltip(ItemModText.RECIPE_TOO_LARGE.text());
                }
                var priorities = doTransfer && menu.getClientRepo() != null ? EncodingHelper.getIngredientPriorities(menu,
                        Comparator.comparing(GridInventoryEntry::isCraftable).thenComparingLong(GridInventoryEntry::getStoredAmount))
                        : Map.<AEKey, Integer>of();
                var draft = prepareDraft(menu.containerId, holder, slots, mode, priorities);
                if (draft.inputs().stream().allMatch(ItemStack::isEmpty)
                        || mode == EncodingMode.PROCESSING && draft.outputs().isEmpty()) return helper.createInternalError();
                if (draft.inputs().size() > menu.getProcessingInputSlots().length
                        || draft.outputs().size() > menu.getProcessingOutputSlots().length) {
                    return helper.createUserErrorWithTooltip(ItemModText.RECIPE_TOO_LARGE.text());
                }
                if (doTransfer) PacketDistributor.sendToServer(draft);
                return null;
            }
        });
    }

    private static EncodingMode getEncodingMode(RecipeHolder<?> recipe) {
        if (recipe == null) return EncodingMode.PROCESSING;
        return switch (recipe.value()) {
            case CraftingRecipe ignored -> recipe.value().getIngredients().isEmpty() ? EncodingMode.PROCESSING : EncodingMode.CRAFTING;
            case SmithingRecipe ignored -> EncodingMode.SMITHING_TABLE;
            case StonecutterRecipe ignored -> EncodingMode.STONECUTTING;
            default -> EncodingMode.PROCESSING;
        };
    }

    private static ServerboundPatternDraftPayload prepareDraft(int containerId, RecipeHolder<?> recipe, IRecipeSlotsView slots,
            EncodingMode mode, Map<AEKey, Integer> priorities) {
        if (mode != EncodingMode.PROCESSING) {
            var ingredients = mode == EncodingMode.CRAFTING ? CraftingRecipeUtil.ensure3by3CraftingMatrix(recipe.value())
                    : CraftingRecipeUtil.getIngredients(recipe.value());
            var inputs = ingredients.stream().map(ingredient -> Stream.of(ingredient.getItems())
                    .filter(stack -> !stack.isEmpty())
                    .max(Comparator.comparingInt(stack -> priorities.getOrDefault(AEItemKey.of(stack), Integer.MIN_VALUE)))
                    .map(stack -> stack.copyWithCount(1)).orElse(ItemStack.EMPTY)).toList();
            return new ServerboundPatternDraftPayload(containerId, mode,
                    mode == EncodingMode.STONECUTTING ? Optional.of(recipe.id()) : Optional.empty(), inputs, List.of());
        }

        var inputs = slots.getSlotViews(RecipeIngredientRole.INPUT).stream().map(slot -> slot.getAllIngredients()
                .map(ProjectorJeiPlugin::toGenericStack).filter(Objects::nonNull)
                .max(Comparator.comparingInt(stack -> priorities.getOrDefault(stack.what(), Integer.MIN_VALUE)))
                .orElse(null));
        var outputs = slots.getSlotViews(RecipeIngredientRole.OUTPUT).stream().map(slot -> slot.getDisplayedIngredient()
                .map(ProjectorJeiPlugin::toGenericStack)
                .orElseGet(() -> slot.getAllIngredients().map(ProjectorJeiPlugin::toGenericStack)
                        .filter(Objects::nonNull).findFirst().orElse(null)));
        return new ServerboundPatternDraftPayload(containerId, mode, Optional.empty(), mergeStacks(inputs), mergeStacks(outputs));
    }

    private static GenericStack toGenericStack(ITypedIngredient<?> ingredient) {
        return switch (ingredient.getIngredient()) {
            case ItemStack item -> GenericStack.fromItemStack(item);
            case FluidStack fluid -> GenericStack.fromFluidStack(fluid);
            default -> null;
        };
    }

    private static List<ItemStack> mergeStacks(Stream<GenericStack> stacks) {
        var amounts = new LinkedHashMap<AEKey, Long>();
        stacks.filter(Objects::nonNull).forEach(stack -> amounts.merge(stack.what(), stack.amount(), LongMath::saturatedAdd));
        return amounts.entrySet().stream().map(entry -> GenericStack.wrapInItemStack(entry.getKey(), entry.getValue())).toList();
    }
}
