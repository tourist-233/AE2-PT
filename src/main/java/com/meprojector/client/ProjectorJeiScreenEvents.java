package com.meprojector.client;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Optional;

import com.meprojector.MeProjectorMod;
import com.meprojector.menu.ProjectorCraftingTransfer;
import com.meprojector.menu.ProjectorCraftingTransfer.RecipeInputs;
import com.meprojector.menu.ProjectorTerminalMenu;
import com.meprojector.menu.WorkstationMode;
import com.meprojector.network.ServerboundCraftingTransferPayload;
import com.meprojector.network.ServerboundCraftingTransferPayload.AnvilInputs;
import com.meprojector.network.ServerboundCraftingTransferPayload.ItemHint;
import com.mojang.blaze3d.platform.InputConstants;

import appeng.api.stacks.AEItemKey;
import appeng.client.gui.Icon;
import appeng.core.localization.ItemModText;
import appeng.integration.modules.itemlists.TransferHelper;
import appeng.menu.me.items.CraftingTermMenu.MissingIngredientSlots;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.buttons.IButtonState;
import mezz.jei.api.gui.buttons.IIconButtonController;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.inputs.IJeiUserInput;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.advanced.IRecipeButtonControllerFactory;
import mezz.jei.api.recipe.vanilla.IJeiAnvilRecipe;
import mezz.jei.api.registration.IAdvancedRegistration;
import mezz.jei.api.runtime.IRecipesGui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

public final class ProjectorJeiScreenEvents {
    private ProjectorJeiScreenEvents() {
    }

    @JeiPlugin
    public static final class HammerPlugin implements IModPlugin {
        @Override
        public ResourceLocation getPluginUid() {
            return ResourceLocation.fromNamespaceAndPath(MeProjectorMod.MOD_ID, "workstation_hammer");
        }

        @Override
        public void registerAdvanced(IAdvancedRegistration registration) {
            registration.addRecipeButtonFactory(new IRecipeButtonControllerFactory() {
                @Override
                public <T> IIconButtonController createButtonController(IRecipeLayoutDrawable<T> layout) {
                    var mode = switch (layout.getRecipe()) {
                        case IJeiAnvilRecipe ignored -> WorkstationMode.ANVIL;
                        case RecipeHolder<?> holder -> switch (holder.value()) {
                            case CraftingRecipe ignored -> WorkstationMode.CRAFTING;
                            case SmithingRecipe ignored -> WorkstationMode.SMITHING;
                            case StonecutterRecipe ignored -> WorkstationMode.STONECUTTING;
                            default -> null;
                        };
                        default -> null;
                    };
                    // JEI 为短配方换列并分配热区，避免锤子叠到上下相邻配方。
                    return mode == null ? null : new HammerButton(layout, mode);
                }
            });
        }
    }

    private static final class HammerButton implements IIconButtonController {
        private static final IDrawable ICON = new IDrawable() {
            @Override public int getWidth() { return 10; }
            @Override public int getHeight() { return 10; }
            @Override public void draw(GuiGraphics graphics, int x, int y) {
                Icon.CRAFT_HAMMER.getBlitter().dest(x, y, getWidth(), getHeight()).blit(graphics);
            }
        };
        private static final InputConstants.Key LEFT_CLICK = InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_LEFT);

        private final IRecipeLayoutDrawable<?> layout;
        private final WorkstationMode mode;
        private Availability availability;

        private HammerButton(IRecipeLayoutDrawable<?> layout, WorkstationMode mode) {
            this.layout = layout;
            this.mode = mode;
        }

        @Override
        public void initState(IButtonState state) {
            state.setIcon(ICON);
            updateState(state);
        }

        @Override
        public void updateState(IButtonState state) {
            var menu = activeMenu();
            var request = menu == null ? null : request(menu, false);
            availability = request == null ? null : inspect(menu, request);
            state.setVisible(availability != null);
            state.setActive(availability != null && !availability.noneAvailable());
        }

        @Override
        public boolean onPress(IJeiUserInput input) {
            var minecraft = Minecraft.getInstance();
            if (!input.getKey().equals(LEFT_CLICK) || !(minecraft.screen instanceof IRecipesGui)) return false;
            var menu = activeMenu();
            if (menu == null) return false;
            var request = request(menu, Screen.hasControlDown());
            var current = request == null ? null : inspect(menu, request);
            if (current == null || current.noneAvailable()) return false;
            if (!input.isSimulate()) {
                minecraft.screen.onClose();
                if (minecraft.player != null && minecraft.player.containerMenu == menu) PacketDistributor.sendToServer(request);
            }
            return true;
        }

        @Override
        public void getTooltips(ITooltipBuilder tooltip) {
            if (availability == null) return;
            if (availability.noneAvailable()) tooltip.add(ItemModText.NO_ITEMS.text());
            else tooltip.addAll(TransferHelper.createCraftingTooltip(availability.slots(), Screen.hasControlDown(), true));
        }

        @Override
        public void drawExtras(GuiGraphics graphics, Rect2i bounds, int mouseX, int mouseY, float partialTick) {
            if (availability != null && bounds.contains(mouseX, mouseY)) highlightIngredients(graphics, layout, availability);
        }

        private ServerboundCraftingTransferPayload request(ProjectorTerminalMenu menu, boolean craftMissing) {
            if (mode == WorkstationMode.ANVIL) {
                var views = layout.getRecipeSlotsView().getSlotViews(RecipeIngredientRole.INPUT);
                if (views.size() != 2) return null;
                var left = views.get(0).getDisplayedItemStack().flatMap(ItemHint::of);
                var right = views.get(1).getDisplayedItemStack().flatMap(ItemHint::of);
                if (left.isEmpty() || right.isEmpty()) return null;
                return new ServerboundCraftingTransferPayload(menu.containerId, mode, craftMissing, Optional.empty(),
                        Optional.of(new AnvilInputs(left.get(), right.get())));
            }
            var id = ((RecipeHolder<?>) layout.getRecipe()).id();
            return new ServerboundCraftingTransferPayload(menu.containerId, mode, craftMissing, Optional.of(id), Optional.empty());
        }

        private Availability inspect(ProjectorTerminalMenu menu, ServerboundCraftingTransferPayload request) {
            if (mode == WorkstationMode.ANVIL) {
                var slots = ProjectorCraftingTransfer.inspectAnvil(menu, request.anvilInputs().orElseThrow());
                return new Availability(slots, null, slots.anyMissing());
            }
            var inputs = ProjectorCraftingTransfer.resolveInputs(menu.getPlayer().level(), request.recipeId().orElseThrow(), mode);
            return inputs == null ? null : inspectIngredients(menu, inputs);
        }
    }

    private static ProjectorTerminalMenu activeMenu() {
        var minecraft = Minecraft.getInstance();
        Screen parent = minecraft.screen instanceof IRecipesGui recipes ? recipes.getParentScreen().orElse(null) : minecraft.screen;
        return parent instanceof ProjectorTerminalScreen screen && minecraft.player != null
                && minecraft.player.containerMenu == screen.getMenu() ? screen.getMenu() : null;
    }

    private static Availability inspectIngredients(ProjectorTerminalMenu menu, RecipeInputs inputs) {
        var inventory = menu.getPlayerInventory().items;
        var level = menu.getPlayer().level();
        int[] reserved = new int[inventory.size()];
        var reservedNetwork = new Object2IntOpenHashMap<AEItemKey>();
        var grid = menu.getWorkstationSlots(inputs.mode());
        var repo = menu.getClientRepo();
        var missing = new HashSet<Integer>();
        var craftable = new HashSet<Integer>();
        int required = 0;
        for (int slot = 0; slot < inputs.ingredients().size(); slot++) {
            var ingredient = inputs.ingredients().get(slot);
            if (ingredient.isEmpty()) continue;
            required++;
            if (menu.getWorkstationMode() == inputs.mode() && inputs.matches(level, slot, inputs.slot(grid, slot).getItem())) continue;
            boolean found = false;
            boolean canCraft = false;
            if (repo != null && menu.getLinkStatus().connected()) {
                for (var entry : repo.getByIngredient(ingredient)) {
                    if (!(entry.getWhat() instanceof AEItemKey key) || !inputs.matches(level, slot, key.toStack())) continue;
                    if (entry.getStoredAmount() > reservedNetwork.getInt(key)) {
                        reservedNetwork.addTo(key, 1);
                        found = true;
                        break;
                    }
                    canCraft |= entry.isCraftable();
                }
            }
            if (found) continue;
            for (int i = 0; i < inventory.size(); i++) {
                var stack = inventory.get(i);
                if (!menu.isPlayerInventorySlotLocked(i) && stack.getCount() > reserved[i] && inputs.matches(level, slot, stack)) {
                    reserved[i]++;
                    found = true;
                    break;
                }
            }
            if (!found) (canCraft ? craftable : missing).add(slot);
        }
        return new Availability(new MissingIngredientSlots(missing, craftable), inputs, missing.size() == required);
    }

    private static void highlightIngredients(GuiGraphics graphics, IRecipeLayoutDrawable<?> layout, Availability availability) {
        if (!availability.slots().anyMissingOrCraftable()) return;
        var inputSlots = layout.getRecipeSlotsView().getSlotViews(RecipeIngredientRole.INPUT);
        var indices = new ArrayList<Integer>();
        if (availability.inputs() == null) {
            if (inputSlots.size() != 2) return;
            indices.add(0);
            indices.add(1);
        } else {
            var inputs = availability.inputs();
            var ingredients = inputs.ingredients();
            if (inputSlots.size() == ingredients.size()) {
                for (int i = 0; i < ingredients.size(); i++) indices.add(i);
            } else if (inputs.recipe() instanceof ShapedRecipe shaped && inputSlots.size() == shaped.getWidth() * shaped.getHeight()) {
                for (int i = 0; i < inputSlots.size(); i++) indices.add(i / shaped.getWidth() * 3 + i % shaped.getWidth());
            } else if (inputSlots.size() == ingredients.stream().filter(i -> !i.isEmpty()).count()) {
                for (int i = 0; i < ingredients.size(); i++) if (!ingredients.get(i).isEmpty()) indices.add(i);
            } else return;
        }
        var rect = layout.getRect();
        graphics.pose().pushPose();
        graphics.pose().translate(rect.getX(), rect.getY(), 400);
        for (int i = 0; i < indices.size(); i++) {
            int index = indices.get(i);
            var view = inputSlots.get(i);
            if (availability.slots().missingSlots().contains(index)) view.drawHighlight(graphics, TransferHelper.RED_SLOT_HIGHLIGHT_COLOR);
            else if (availability.slots().craftableSlots().contains(index)) view.drawHighlight(graphics, TransferHelper.BLUE_SLOT_HIGHLIGHT_COLOR);
        }
        graphics.pose().popPose();
    }

    private record Availability(MissingIngredientSlots slots, RecipeInputs inputs, boolean noneAvailable) {
    }
}
