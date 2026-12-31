package com.meprojector.client;

import java.util.List;
import java.util.function.Consumer;

import com.meprojector.MeProjectorMod;
import com.meprojector.menu.ProjectorTerminalMenu;

import appeng.api.config.ActionItems;
import appeng.api.stacks.GenericStack;
import appeng.client.gui.AESubScreen;
import appeng.client.gui.Icon;
import appeng.client.gui.NumberEntryType;
import appeng.client.gui.me.common.ClientDisplaySlot;
import appeng.client.gui.widgets.ActionButton;
import appeng.client.gui.widgets.IconButton;
import appeng.client.gui.widgets.NumberEntryWidget;
import appeng.client.gui.widgets.Scrollbar;
import appeng.client.gui.widgets.TabButton;
import appeng.client.gui.widgets.ToggleButton;
import appeng.core.localization.ButtonToolTips;
import appeng.core.localization.GuiText;
import appeng.core.network.serverbound.InventoryActionPacket;
import appeng.helpers.InventoryAction;
import appeng.menu.SlotSemantics;
import appeng.menu.slot.AppEngSlot;
import appeng.parts.encoding.EncodingMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.neoforged.neoforge.network.PacketDistributor;

final class PatternEncodingPanel {
    static final ResourceLocation STATES = ResourceLocation.fromNamespaceAndPath(MeProjectorMod.MOD_ID,
            "textures/guis/states.png");
    private static final ResourceLocation CODING_MODES = ResourceLocation.fromNamespaceAndPath(MeProjectorMod.MOD_ID,
            "textures/guis/coding_modes.png");
    private static final int SIZE = 256;
    private static final int HIDDEN = -10000;
    private static final int WIDTH = 97, HEIGHT = 70;
    private static final int PITCH = 18, SLOT_SIZE = 16;
    private static final int RIGHT_SLOT_X = 75;
    private static final int CRAFTING_PREVIEW_Y = 27, SMITHING_PREVIEW_Y = 28;
    private static final int PROCESSING_FIRST_Y = 9, PROCESSING_SECOND_Y = 28;
    private static final int OUTPUTS_PER_PAGE = 3;
    private static final int STONE_GRID_X = 28, STONE_GRID_Y = 7;
    private static final int STONE_COLS = 3, STONE_ROWS = 3;
    private static final int STONE_GRID_HEIGHT = 56;
    private static final int THUMB_HEIGHT = 15;

    private final ProjectorTerminalMenu menu;
    private final Font font;
    private final List<Slot> encodingSlots;
    private final ActionButton encode;
    private final ActionButton clear;
    private final ActionButton cycle;
    private final ToggleButton substitute;
    private final ToggleButton substituteFluids;
    private final IconButton previousOutput;
    private final IconButton nextOutput;
    private final AppEngSlot blankPattern, encodedPattern;
    private final Slot craftingPreview;
    private final Slot stoneInput;
    private List<RecipeHolder<StonecutterRecipe>> displayedRecipes = List.of();
    private ItemStack stoneSource = ItemStack.EMPTY;
    private ItemStack smithingPreview = ItemStack.EMPTY;
    private SmithingRecipeInput smithingSource;
    private EncodingMode mode;
    private int x, y;
    private int inputRow, outputIndex, stoneRow, drawnStoneRow;
    private double grab = -1;

    PatternEncodingPanel(ProjectorTerminalMenu menu, Font font) {
        this.menu = menu;
        this.font = font;
        encodingSlots = menu.slots.stream().filter(menu::isEncodingSlot).toList();
        blankPattern = (AppEngSlot) menu.getSlots(SlotSemantics.BLANK_PATTERN).getFirst();
        encodedPattern = (AppEngSlot) menu.getSlots(SlotSemantics.ENCODED_PATTERN).getFirst();
        blankPattern.setIcon(null);
        encodedPattern.setIcon(null);
        craftingPreview = menu.getSlots(SlotSemantics.CRAFTING_RESULT).getFirst();
        stoneInput = menu.getSlots(SlotSemantics.STONECUTTING_INPUT).getFirst();
        encode = new ActionButton(ActionItems.ENCODE, menu::encode) {
            @Override
            public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
                renderCompact(graphics, this, getIcon(), isHoveredOrFocused());
            }
        };
        clear = small(new ActionButton(ActionItems.S_CLOSE, menu::clear));
        cycle = small(new ActionButton(ActionItems.S_CYCLE_PROCESSING_OUTPUT, menu::cycleProcessingOutput));
        substitute = small(new ToggleButton(Icon.S_SUBSTITUTION_ENABLED, Icon.S_SUBSTITUTION_DISABLED,
                menu::setSubstitute));
        substitute.setTooltipOn(List.of(ButtonToolTips.SubstitutionsOn.text(), ButtonToolTips.SubstitutionsDescEnabled.text()));
        substitute.setTooltipOff(List.of(ButtonToolTips.SubstitutionsOff.text(), ButtonToolTips.SubstitutionsDescDisabled.text()));
        substituteFluids = small(new ToggleButton(Icon.S_FLUID_SUBSTITUTION_ENABLED, Icon.S_FLUID_SUBSTITUTION_DISABLED,
                menu::setSubstituteFluids));
        substituteFluids.setTooltipOn(List.of(ButtonToolTips.FluidSubstitutions.text(), ButtonToolTips.FluidSubstitutionsDescEnabled.text()));
        substituteFluids.setTooltipOff(List.of(ButtonToolTips.FluidSubstitutions.text(), ButtonToolTips.FluidSubstitutionsDescDisabled.text()));
        previousOutput = outputButton(Icon.S_ARROW_UP, -1, "gui.meprojector.encoding.previous_output");
        nextOutput = outputButton(Icon.S_ARROW_DOWN, 1, "gui.meprojector.encoding.next_output");
    }

    private static <B extends IconButton> B small(B button) {
        button.setSize(8, 8);
        button.setHalfSize(true);
        button.setDisableBackground(true);
        return button;
    }

    private IconButton outputButton(Icon icon, int step, String key) {
        var button = new IconButton(ignored -> changeOutput(step)) {
            @Override
            protected Icon getIcon() { return icon; }
        };
        button.setMessage(Component.translatable(key));
        return small(button);
    }

    void init(int x, int y, Consumer<AbstractWidget> add) {
        this.x = x;
        this.y = y;
        encode.setSize(16, 16);
        encode.setPosition(patternScreenX(), patternScreenY(
                (ProjectorTerminalScreen.BLANK_PATTERN_Y + ProjectorTerminalScreen.ENCODED_PATTERN_Y) / 2));
        cycle.setPosition(x + 64, y + 8);
        previousOutput.setPosition(x + 64, y + 20);
        nextOutput.setPosition(x + 64, y + 46);
        List.of(encode, clear, substitute, substituteFluids, cycle, previousOutput, nextOutput).forEach(add);
    }

    private static void renderCompact(GuiGraphics graphics, IconButton button, Icon icon, boolean highlighted) {
        var background = highlighted ? Icon.TOOLBAR_BUTTON_BACKGROUND_FOCUS : Icon.TOOLBAR_BUTTON_BACKGROUND;
        background.getBlitter().dest(button.getX(), button.getY(), 16, 16).blit(graphics);
        icon.getBlitter().dest(button.getX() + 1, button.getY() + 1, 14, 14).zOffset(1).blit(graphics);
    }

    boolean sync(boolean reposition) {
        EncodingMode current = menu.isEncoding() ? menu.getMode() : null;
        boolean changed = current != mode;
        if (changed) {
            release();
            displayedRecipes = List.of();
            stoneRow = 0;
            mode = current;
        }
        if (reposition || changed) {
            // 仅挪走坐标：隐藏的 AE2 幻影槽也需要接收服务端的单槽更新。
            for (Slot slot : encodingSlots) hide(slot);
            boolean visible = mode != null;
            encode.setVisibility(visible);
            // 原版 AE2 的切石机样板模式没有清除按钮，这里同样不显示。
            clear.setVisibility(visible && mode != EncodingMode.STONECUTTING);
            substitute.setVisibility(mode == EncodingMode.CRAFTING || mode == EncodingMode.SMITHING_TABLE);
            substituteFluids.setVisibility(mode == EncodingMode.CRAFTING);
            cycle.setVisibility(mode == EncodingMode.PROCESSING);
            previousOutput.setVisibility(mode == EncodingMode.PROCESSING);
            nextOutput.setVisibility(mode == EncodingMode.PROCESSING);
            if (visible) positionSlots();
        }
        if (mode != null) {
            substitute.setState(menu.isSubstitute());
            substituteFluids.setState(menu.isSubstituteFluids());
            if (mode == EncodingMode.PROCESSING) {
                cycle.active = menu.canCycleProcessingOutputs();
                updateOutputButtons();
            }
        }
        return changed;
    }

    boolean ownsFocus(GuiEventListener widget) {
        return widget == encode || widget == clear || widget == cycle || widget == substitute
                || widget == substituteFluids || widget == previousOutput || widget == nextOutput;
    }

    private void positionSlots() {
        switch (mode) {
            case CRAFTING -> {
                // 原版 AE2 样板编码终端：清除 / 替换 / 流体替换紧贴 3x3 合成格右侧，与第一行格子上边对齐。
                clear.setPosition(x + 61, y + 8);
                substitute.setPosition(x + 71, y + 8);
                substituteFluids.setPosition(x + 81, y + 8);
                var grid = menu.getCraftingGridSlots();
                for (int i = 0; i < grid.length; i++) place(grid[i], 6 + i % 3 * PITCH, 9 + i / 3 * PITCH);
            }
            case SMITHING_TABLE -> {
                // 锻造样板：清除 / 替换放在第一格（锻造模板槽）下方，垂直间距取原版样式 151-140=11px（槽底 44 + 11 = 55）。
                clear.setPosition(x + 5, y + 55);
                substitute.setPosition(x + 15, y + 55);
                place(menu.getSmithingTableTemplateSlot(), 6, 28);
                place(menu.getSmithingTableBaseSlot(), 24, 28);
                place(menu.getSmithingTableAdditionSlot(), 42, 28);
            }
            case PROCESSING -> {
                // 处理样板维持原有布局不变。
                clear.setPosition(x + 64, y + 56);
                positionProcessingInputs();
                positionProcessingOutputs();
            }
            case STONECUTTING -> place(stoneInput, 6, 28);
            default -> throw new IllegalStateException("Unexpected encoding mode: " + mode);
        }
        positionPatternSlot(blankPattern, ProjectorTerminalScreen.BLANK_PATTERN_Y);
        positionPatternSlot(encodedPattern, ProjectorTerminalScreen.ENCODED_PATTERN_Y);
    }

    private static void positionPatternSlot(AppEngSlot slot, int guiY) {
        slot.x = ProjectorTerminalScreen.PATTERN_SLOT_X;
        slot.y = guiY;
    }

    private int patternScreenX() {
        return x - WorkstationPanel.LEFT + ProjectorTerminalScreen.PATTERN_SLOT_X;
    }

    private int patternScreenY(int guiY) {
        return y - WorkstationPanel.TOP + guiY;
    }

    // 普通工作台只展示同步的样板；真实槽仍隐藏，避免鼠标命中不可操作的槽位。
    void drawReadOnlyPatternSlots(GuiGraphics graphics) {
        drawPatternSlot(graphics, blankPattern, ProjectorTerminalScreen.BLANK_PATTERN_Y);
        drawPatternSlot(graphics, encodedPattern, ProjectorTerminalScreen.ENCODED_PATTERN_Y);
    }

    private void drawPatternSlot(GuiGraphics graphics, AppEngSlot slot, int guiY) {
        int left = patternScreenX(), top = patternScreenY(guiY);
        if (slot.hasItem()) drawItem(graphics, slot.getItem(), left, top);
    }

    private void positionProcessingInputs() {
        var inputs = menu.getProcessingInputSlots();
        for (int i = 0; i < inputs.length; i++) {
            int visibleIndex = i - inputRow * 3;
            if (visibleIndex >= 0 && visibleIndex < 9) {
                place(inputs[i], 9 + visibleIndex % 3 * PITCH, processingRowY(visibleIndex / 3));
            } else hide(inputs[i]);
        }
    }

    private static int processingRowY(int row) {
        // 切片首行与次行的起点相差 19px，后两行相差 18px。
        return row == 0 ? PROCESSING_FIRST_Y : PROCESSING_SECOND_Y + (row - 1) * PITCH;
    }

    private void positionProcessingOutputs() {
        var outputs = menu.getProcessingOutputSlots();
        for (int i = 0; i < outputs.length; i++) {
            int row = i - outputIndex;
            if (row >= 0 && row < OUTPUTS_PER_PAGE) place(outputs[i], RIGHT_SLOT_X, processingRowY(row));
            else hide(outputs[i]);
        }
    }

    private static void place(Slot slot, int x, int y) {
        slot.x = WorkstationPanel.LEFT + x;
        slot.y = WorkstationPanel.TOP + y;
    }

    private static void hide(Slot slot) {
        slot.x = HIDDEN;
        slot.y = HIDDEN;
    }

    private void changeOutput(int step) {
        var outputs = menu.getProcessingOutputSlots();
        int next = Mth.clamp(outputIndex + step * OUTPUTS_PER_PAGE, 0, outputs.length - OUTPUTS_PER_PAGE);
        if (next == outputIndex) return;
        outputIndex = next;
        positionProcessingOutputs();
        updateOutputButtons();
    }

    private void updateOutputButtons() {
        previousOutput.active = outputIndex > 0;
        nextOutput.active = outputIndex + OUTPUTS_PER_PAGE < menu.getProcessingOutputSlots().length;
    }

    void draw(GuiGraphics graphics, int mouseX, int mouseY) {
        int v = switch (mode) {
            case CRAFTING -> 10;
            case PROCESSING -> 156;
            case SMITHING_TABLE -> 83;
            case STONECUTTING -> 83;
        };
        blit(graphics, 0, 0, mode == EncodingMode.STONECUTTING ? 112 : 11, v, WIDTH, HEIGHT);
        switch (mode) {
            case CRAFTING -> {
                if (menu.isSubstituteFluids() && substituteFluids.isMouseOver(mouseX, mouseY)) {
                    var grid = menu.getCraftingGridSlots();
                    for (int i = 0; i < grid.length; i++) {
                        if (menu.slotsSupportingFluidSubstitution.contains(i)) {
                            graphics.fill(x + 6 + i % 3 * PITCH, y + 9 + i / 3 * PITCH,
                                    x + 22 + i % 3 * PITCH, y + 25 + i / 3 * PITCH, 0x5500FF00);
                        }
                    }
                }
                drawPreview(graphics, craftingPreview.getItem());
            }
            case SMITHING_TABLE -> drawPreview(graphics, smithingPreview());
            case PROCESSING -> drawThumb(graphics, Track.PROCESSING, inputRow, maxInputRow());
            case STONECUTTING -> drawStonecutting(graphics, mouseX - x, mouseY - y);
        }
    }

    private ItemStack smithingPreview() {
        ItemStack template = menu.getSmithingTableTemplateSlot().getItem();
        ItemStack base = menu.getSmithingTableBaseSlot().getItem();
        ItemStack addition = menu.getSmithingTableAdditionSlot().getItem();
        if (smithingSource == null || !ItemStack.matches(template, smithingSource.template())
                || !ItemStack.matches(base, smithingSource.base()) || !ItemStack.matches(addition, smithingSource.addition())) {
            var level = menu.getPlayer().level();
            smithingSource = new SmithingRecipeInput(template.copy(), base.copy(), addition.copy());
            smithingPreview = level.getRecipeManager().getRecipeFor(RecipeType.SMITHING, smithingSource, level)
                    .map(recipe -> recipe.value().assemble(smithingSource, level.registryAccess())).orElse(ItemStack.EMPTY);
        }
        return smithingPreview;
    }

    private void drawPreview(GuiGraphics graphics, ItemStack item) {
        if (item.isEmpty()) return;
        drawItem(graphics, item, x + RIGHT_SLOT_X, y + previewY());
    }

    private int previewY() {
        return mode == EncodingMode.CRAFTING ? CRAFTING_PREVIEW_Y : SMITHING_PREVIEW_Y;
    }

    private void drawStonecutting(GuiGraphics graphics, int mouseX, int mouseY) {
        var recipes = menu.getStonecuttingRecipes();
        ItemStack current = stoneInput.getItem();
        if (!ItemStack.isSameItemSameComponents(stoneSource, current)) {
            stoneSource = current.copy();
            stoneRow = 0;
            release();
        }
        if (!displayedRecipes.equals(recipes)) displayedRecipes = List.copyOf(recipes);
        stoneRow = Math.min(stoneRow, maxStoneRow());
        drawnStoneRow = stoneRow;
        var selected = menu.getStonecuttingRecipeId();
        int hovered = stoneIndexAt(mouseX, mouseY);
        int first = stoneRow * STONE_COLS;
        for (int i = first; i < Math.min(first + STONE_COLS * STONE_ROWS, displayedRecipes.size()); i++) {
            int bx = STONE_GRID_X + (i - first) % STONE_COLS * PITCH;
            int by = STONE_GRID_Y + (i - first) / STONE_COLS * PITCH;
            int spriteY = displayedRecipes.get(i).id().equals(selected) ? 106 : i == hovered ? 128 : 83;
            int height = Math.min(spriteY == 83 ? 20 : 19, STONE_GRID_Y + STONE_GRID_HEIGHT - by);
            blit(graphics, bx, by, 212, spriteY, PITCH, height);
            drawItem(graphics, stoneResult(i), x + bx + 1, y + by + 1);
        }
        drawThumb(graphics, Track.STONECUTTING, stoneRow, maxStoneRow());
    }

    private void blit(GuiGraphics graphics, int dx, int dy, int u, int v, int width, int height) {
        graphics.blit(CODING_MODES, x + dx, y + dy, u, v, width, height, SIZE, SIZE);
    }

    private void drawItem(GuiGraphics graphics, ItemStack stack, int x, int y) {
        graphics.renderItem(stack, x, y);
        graphics.renderItemDecorations(font, stack, x, y);
    }

    boolean tooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        int localX = mouseX - x, localY = mouseY - y;
        if (mode == EncodingMode.STONECUTTING) {
            int index = stoneIndexAt(localX, localY);
            if (index < 0) return false;
            graphics.renderTooltip(font, stoneResult(index), mouseX, mouseY);
            return true;
        }
        if ((mode == EncodingMode.CRAFTING || mode == EncodingMode.SMITHING_TABLE)
                && inside(localX, localY, RIGHT_SLOT_X, previewY(), SLOT_SIZE, SLOT_SIZE)) {
            ItemStack preview = mode == EncodingMode.CRAFTING ? craftingPreview.getItem() : smithingPreview;
            if (!preview.isEmpty()) {
                graphics.renderTooltip(font, preview, mouseX, mouseY);
                return true;
            }
        }
        return false;
    }

    boolean click(double mouseX, double mouseY) {
        double localX = mouseX - x, localY = mouseY - y;
        if (mode == EncodingMode.STONECUTTING) {
            int index = stoneIndexAt(localX, localY);
            if (index >= 0) {
                var recipe = displayedRecipes.get(index);
                if (menu.getStonecuttingRecipes().contains(recipe)) {
                    menu.setStonecuttingRecipeId(recipe.id());
                    Minecraft.getInstance().getSoundManager().play(
                            SimpleSoundInstance.forUI(SoundEvents.UI_STONECUTTER_SELECT_RECIPE, 1f));
                }
                return true;
            }
        }
        Track track = track();
        if (track == null || !inside(localX, localY, track.x, track.y, track.width, track.height)) return false;
        int max = maxScroll();
        if (max > 0) {
            double offset = localY - track.y - thumbOffset(track, currentScroll(), max);
            grab = offset >= 0 && offset < THUMB_HEIGHT ? offset : THUMB_HEIGHT / 2.0;
            drag(mouseY);
        }
        return true;
    }

    void drag(double mouseY) {
        Track track = track();
        if (grab >= 0 && track != null) {
            double fraction = Mth.clamp((mouseY - y - track.y - grab) / (track.height - THUMB_HEIGHT), 0, 1);
            setScroll((int) Math.round(fraction * maxScroll()));
        }
    }

    void release() {
        grab = -1;
    }

    boolean scroll(double mouseX, double mouseY, double delta) {
        if (delta == 0) return false;
        double localX = mouseX - x, localY = mouseY - y;
        int step = (int) Math.signum(delta);
        if (mode == EncodingMode.PROCESSING && inside(localX, localY, RIGHT_SLOT_X - 1, PROCESSING_FIRST_Y - 1,
                PITCH, processingRowY(OUTPUTS_PER_PAGE - 1) - PROCESSING_FIRST_Y + PITCH)) {
            changeOutput(-step);
            return true;
        }
        Track track = track();
        if (track != null && (inside(localX, localY, track.x, track.y, track.width, track.height)
                || (mode == EncodingMode.PROCESSING ? inside(localX, localY, 8, 8, 54, 55)
                : isOverStoneGrid(localX, localY)))) {
            setScroll(currentScroll() - step);
            return true;
        }
        return false;
    }

    private Track track() {
        if (mode == EncodingMode.PROCESSING) return Track.PROCESSING;
        return mode == EncodingMode.STONECUTTING ? Track.STONECUTTING : null;
    }

    private int currentScroll() {
        return mode == EncodingMode.PROCESSING ? inputRow : stoneRow;
    }

    private int maxScroll() {
        return mode == EncodingMode.PROCESSING ? maxInputRow() : maxStoneRow();
    }

    private void setScroll(int row) {
        row = Mth.clamp(row, 0, maxScroll());
        if (mode == EncodingMode.PROCESSING) {
            if (row != inputRow) {
                inputRow = row;
                positionProcessingInputs();
            }
        } else stoneRow = row;
    }

    private int maxInputRow() {
        return menu.getProcessingInputSlots().length / 3 - 3;
    }

    private int maxStoneRow() {
        return Math.max(0, Mth.positiveCeilDiv(displayedRecipes.size(), STONE_COLS) - STONE_ROWS);
    }

    private void drawThumb(GuiGraphics graphics, Track track, int row, int max) {
        ResourceLocation sprite = max > 0 ? Scrollbar.SMALL.enabledSprite() : Scrollbar.SMALL.disabledSprite();
        graphics.blitSprite(sprite, x + track.x, y + track.y + thumbOffset(track, row, max), track.width, THUMB_HEIGHT);
    }

    private static int thumbOffset(Track track, int row, int max) {
        return max == 0 ? 0 : Math.round((float) row / max * (track.height - THUMB_HEIGHT));
    }

    private ItemStack stoneResult(int index) {
        return displayedRecipes.get(index).value().getResultItem(menu.getPlayer().registryAccess());
    }

    private static boolean isOverStoneGrid(double x, double y) {
        return inside(x, y, STONE_GRID_X, STONE_GRID_Y, STONE_COLS * PITCH, STONE_ROWS * PITCH);
    }

    private int stoneIndexAt(double x, double y) {
        if (!isOverStoneGrid(x, y)) return -1;
        int index = (drawnStoneRow + (int) (y - STONE_GRID_Y) / PITCH) * STONE_COLS
                + (int) (x - STONE_GRID_X) / PITCH;
        return index < displayedRecipes.size() ? index : -1;
    }

    private static boolean inside(double x, double y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }

    Component outputPageTooltip() {
        return Component.translatable("gui.meprojector.encoding.output_page", (outputIndex + 1) + "–" + (outputIndex + OUTPUTS_PER_PAGE),
                menu.getProcessingOutputSlots().length);
    }

    static final class AmountScreen extends AESubScreen<ProjectorTerminalMenu, ProjectorTerminalScreen> {
        private final Slot slot;
        private final GenericStack contents;
        private final NumberEntryWidget amount;

        AmountScreen(ProjectorTerminalScreen parent, Slot slot, GenericStack contents) {
            super(parent, "/screens/set_processing_pattern_amount.json");
            this.slot = slot;
            this.contents = contents;
            amount = widgets.addNumberEntryWidget("amountToStock", NumberEntryType.of(contents.what()));
            amount.setTextFieldStyle(style.getWidget("amountToStockInput"));
            amount.setMinValue(0);
            amount.setMaxValue(999_999L * contents.what().getAmountPerUnit());
            amount.setLongValue(contents.amount());
            amount.setHideValidationIcon(true);
            amount.setOnConfirm(this::confirm);
            widgets.addButton("save", GuiText.Set.text(), this::confirm);
            widgets.add("back", new TabButton(Icon.BACK, getMenu().getHost().getMainMenuIcon().getHoverName(),
                    button -> returnToParent()));
            addClientSideSlot(new ClientDisplaySlot(contents), SlotSemantics.MACHINE_OUTPUT);
        }

        @Override
        public void onClose() {
            returnToParent();
        }

        private void confirm() {
            amount.getLongValue().ifPresent(value -> {
                var menu = getMenu();
                if (menu.isEncoding() && menu.canModifyAmountForSlot(slot)
                        && contents.equals(GenericStack.fromItemStack(slot.getItem()))) {
                    ItemStack filter = value > 0 ? GenericStack.wrapInItemStack(contents.what(), value) : ItemStack.EMPTY;
                    PacketDistributor.sendToServer(new InventoryActionPacket(InventoryAction.SET_FILTER, slot.index, filter));
                }
                returnToParent();
            });
        }
    }

    private record Track(int x, int y, int width, int height) {
        private static final Track PROCESSING = new Track(2, 8, 4, 55);
        private static final Track STONECUTTING = new Track(87, 6, 5, 58);
    }
}
