package com.meprojector.client;

import java.util.List;
import java.util.function.Consumer;

import com.meprojector.MeProjectorMod;
import com.meprojector.menu.ProjectorTerminalMenu;
import com.meprojector.menu.WorkstationMode;

import appeng.api.config.ActionItems;
import appeng.client.gui.Icon;
import appeng.client.gui.widgets.ActionButton;
import appeng.client.gui.widgets.TabButton;
import appeng.core.localization.GuiText;
import appeng.parts.encoding.EncodingMode;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

final class WorkstationPanel {
    static final ResourceLocation FUNCTION_MODES = ResourceLocation.fromNamespaceAndPath(
            MeProjectorMod.MOD_ID, "textures/guis/function_modes.png");
    static final int SHEET_SIZE = 256;
    private static final int WIDTH = 97, HEIGHT = 70;
    private static final int TAB_SIZE = 18, TAB_PITCH = TAB_SIZE - 1;
    private static final int SUBMODE_ICON_SIZE = 14;
    private static final int STATES_WIDTH = 256, STATES_HEIGHT = 128;
    private static final int HIDDEN = -10000;
    static final int LEFT = 214, TOP = 20;
    private final ProjectorTerminalMenu menu;
    private final Font font;
    private final Player player;
    private final EditBox name;
    private final StonecutterPicker picker;
    private final PatternEncodingPanel encoding;
    private final ActionButton transferToMe;
    private final ActionButton transferToInventory;
    private int x, y;
    private WorkstationMode displayed;
    private ItemStack nameSource = ItemStack.EMPTY;
    private String lastSentName;
    private boolean settingName;

    WorkstationPanel(ProjectorTerminalMenu menu, Font font, Player player) {
        this.menu = menu;
        this.font = font;
        this.player = player;
        this.picker = new StonecutterPicker(menu, player);
        this.encoding = new PatternEncodingPanel(menu, font);
        var label = Component.translatable("gui.meprojector.anvil_name");
        this.name = new EditBox(font, 0, 0, 83, 9, label);
        name.setBordered(false);
        name.setMaxLength(AnvilMenu.MAX_NAME_LENGTH);
        name.setTextColor(0x413F54);
        name.setTextShadow(false);
        name.setResponder(this::rename);
        transferToMe = createTransferButton(ActionItems.S_STASH, true);
        transferToInventory = createTransferButton(ActionItems.S_STASH_TO_PLAYER_INV, false);
    }

    private ActionButton createTransferButton(ActionItems action, boolean toNetwork) {
        ActionButton button = new ActionButton(action, () -> menu.transferWorkstationInputs(displayed, toNetwork));
        button.setSize(8, 8);
        button.setHalfSize(true);
        button.setDisableBackground(true);
        return button;
    }

    void init(int left, int top, Consumer<AbstractWidget> add) {
        x = left + LEFT;
        y = top + TOP;
        name.setPosition(x + 7, y + 12);
        add.accept(name);
        add.accept(transferToMe);
        add.accept(transferToInventory);
        int tabY = y + HEIGHT + 1;
        var function = new ModeButton(WorkstationMode.ENCODING, null, GuiText.PatternEncoding.text());
        function.setPosition(x, tabY);
        add.accept(function);
        var layouts = Layout.values();
        int tabX = x + WIDTH - TAB_SIZE - (layouts.length - 1) * TAB_PITCH;
        for (int i = 0; i < layouts.length; i++) {
            var layout = layouts[i];
            var button = new ModeButton(layout.mode, layout.icon, layout.label);
            button.setPosition(tabX + i * TAB_PITCH, tabY);
            // 共享边线归右侧标签，绘制仍保留完整底板，点击和提示区域不重叠。
            if (i + 1 < layouts.length) button.setWidth(TAB_PITCH);
            add.accept(button);
        }
        encoding.init(x, y, add);
        sync(true);
    }

    // 菜单在网络回调中变更；输入与绘制都以同一份同步模式定位，不在点击切换时预摆槽。
    boolean sync() {
        return sync(false);
    }

    private boolean sync(boolean reposition) {
        var mode = menu.getWorkstationMode();
        boolean changed = mode != displayed;
        if (reposition || changed) {
            for (Layout layout : Layout.values()) {
                if (layout.mode != mode) {
                    for (Slot slot : menu.getWorkstationSlots(layout.mode)) {
                        slot.x = HIDDEN;
                        slot.y = HIDDEN;
                    }
                }
            }
            boolean showEncoding = menu.isEncoding();
            transferToMe.setVisibility(!showEncoding);
            transferToInventory.setVisibility(!showEncoding);
            if (!showEncoding) {
                var layout = Layout.of(mode);
                var slots = menu.getWorkstationSlots(mode);
                transferToMe.setPosition(x + layout.transferX, y + layout.transferY);
                transferToInventory.setPosition(x + layout.transferX + 10, y + layout.transferY);
                for (int i = 0; i < slots.size(); i++) {
                    slots.get(i).x = LEFT + layout.positions[i * 2];
                    slots.get(i).y = TOP + layout.positions[i * 2 + 1];
                }
            }
            if (changed) picker.reset();
            else picker.release();
            name.visible = mode == WorkstationMode.ANVIL;
            displayed = mode;
        }
        if (name.visible) {
            ItemStack input = menu.getWorkstationSlots(WorkstationMode.ANVIL).getFirst().getItem();
            if (changed || !ItemStack.isSameItemSameComponents(input, nameSource)) {
                nameSource = input.copy();
                String initial = input.isEmpty() ? "" : input.getHoverName().getString();
                // setValue 同时移动光标并通知 responder；仅在换入物品时给原版铁砧发一次初始名。
                lastSentName = null;
                settingName = true;
                name.setValue(initial);
                settingName = false;
                rename(initial);
            }
            name.active = !input.isEmpty();
        } else {
            name.active = false;
            nameSource = ItemStack.EMPTY;
        }
        name.setEditable(name.active);
        return encoding.sync(reposition || changed) || changed;
    }

    private void rename(String text) {
        if (!settingName && menu.getWorkstationMode() == WorkstationMode.ANVIL && !nameSource.isEmpty()) {
            String value = !nameSource.has(DataComponents.CUSTOM_NAME)
                    && text.equals(nameSource.getHoverName().getString()) ? "" : text;
            if (value.length() <= AnvilMenu.MAX_NAME_LENGTH && !value.equals(lastSentName)) {
                lastSentName = value;
                menu.renameAnvilItem(value);
            }
        }
    }

    boolean ownsFocus(GuiEventListener widget) {
        return widget == name || widget == transferToMe || widget == transferToInventory
                || widget instanceof ModeButton || encoding.ownsFocus(widget);
    }

    EditBox nameField() {
        return name;
    }

    void draw(GuiGraphics graphics, int mouseX, int mouseY) {
        if (displayed == WorkstationMode.ENCODING) {
            encoding.draw(graphics, mouseX, mouseY);
            return;
        }
        encoding.drawReadOnlyPatternSlots(graphics);
        var layout = Layout.of(displayed);
        graphics.blit(FUNCTION_MODES, x, y, layout.u, layout.v, WIDTH, HEIGHT, SHEET_SIZE, SHEET_SIZE);
        if (displayed == WorkstationMode.STONECUTTING) {
            picker.draw(graphics, x, y, mouseX - x, mouseY - y);
        } else if (displayed == WorkstationMode.ANVIL) {
            drawCost(graphics);
        }
    }

    private void drawCost(GuiGraphics graphics) {
        int cost = menu.getAnvilCost();
        if (cost <= 0) return;
        boolean creative = player.getAbilities().instabuild;
        boolean expensive = cost >= 40 && !creative;
        if (!expensive && !menu.getWorkstationSlots(WorkstationMode.ANVIL).get(2).hasItem()) return;
        Component text = expensive ? Component.translatable("container.repair.expensive")
                : Component.translatable("container.repair.cost", cost);
        boolean insufficientLevels = !creative && player.experienceLevel < cost;
        int color = expensive || insufficientLevels ? 0xFF6060 : 0x80FF20;
        int width = font.width(text);
        float scale = Math.min(1f, 44f / Math.max(1, width));
        graphics.pose().pushPose();
        graphics.pose().translate(x + 70, y + 54, 0);
        graphics.pose().scale(scale, scale, 1);
        graphics.fill(-width - 2, -2, 2, font.lineHeight + 1, 0x99000000);
        graphics.drawString(font, text, -width, 0, color);
        graphics.pose().popPose();
    }

    boolean tooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (displayed == WorkstationMode.ENCODING) return encoding.tooltip(graphics, mouseX, mouseY);
        return displayed == WorkstationMode.STONECUTTING
                && picker.tooltip(graphics, font, mouseX, mouseY, mouseX - x, mouseY - y);
    }

    boolean click(double mouseX, double mouseY, int button) {
        if (button != 0) return false;
        if (displayed == WorkstationMode.ENCODING) return encoding.click(mouseX, mouseY);
        return displayed == WorkstationMode.STONECUTTING && picker.click(mouseX - x, mouseY - y);
    }

    void drag(double mouseY) {
        if (displayed == WorkstationMode.ENCODING) encoding.drag(mouseY);
        else if (displayed == WorkstationMode.STONECUTTING) picker.drag(mouseY - y);
    }

    Component processingOutputPage() {
        return encoding.outputPageTooltip();
    }

    void release() {
        encoding.release();
        picker.release();
    }

    boolean scroll(double mouseX, double mouseY, double delta) {
        if (displayed == WorkstationMode.ENCODING) return encoding.scroll(mouseX, mouseY, delta);
        return displayed == WorkstationMode.STONECUTTING && picker.scroll(mouseX - x, mouseY - y, delta);
    }

    private enum Layout {
        CRAFTING(WorkstationMode.CRAFTING, 11, 10, Icon.TAB_CRAFTING, Blocks.CRAFTING_TABLE.getName(), 61, 13,
                75,27, 6,9, 24,9, 42,9, 6,27, 24,27, 42,27, 6,45, 24,45, 42,45),
        SMITHING(WorkstationMode.SMITHING, 11, 83, Icon.TAB_SMITHING, Blocks.SMITHING_TABLE.getName(), 5, 47,
                6,28, 24,28, 42,28, 75,28),
        ANVIL(WorkstationMode.ANVIL, 11, 156, Icon.CRAFT_HAMMER, Blocks.ANVIL.getName(), 5, 47,
                6,28, 42,28, 75,28),
        STONECUTTING(WorkstationMode.STONECUTTING, 112, 83, Icon.TAB_STONECUTTING, Blocks.STONECUTTER.getName(), 5, 56,
                6,7, 6,37);

        final WorkstationMode mode;
        final int u, v;
        final Icon icon;
        final Component label;
        final int transferX, transferY;
        final int[] positions;

        Layout(WorkstationMode mode, int u, int v, Icon icon, Component label, int transferX, int transferY,
                int... positions) {
            this.mode = mode;
            this.u = u;
            this.v = v;
            this.icon = icon;
            this.label = label;
            this.transferX = transferX;
            this.transferY = transferY;
            this.positions = positions;
        }

        static Layout of(WorkstationMode mode) {
            return switch (mode) {
                case CRAFTING -> CRAFTING;
                case SMITHING -> SMITHING;
                case ANVIL -> ANVIL;
                case STONECUTTING -> STONECUTTING;
                case ENCODING -> throw new IllegalArgumentException("Encoding uses its own panel");
            };
        }
    }

    private final class ModeButton extends TabButton {
        private final WorkstationMode mode;
        private final Icon icon;

        private final EncodingMode subMode;

        ModeButton(WorkstationMode mode, Icon icon, Component label) {
            super((Icon) null, label, button -> {
                if (mode == WorkstationMode.ENCODING) {
                    menu.selectWorkstation(menu.isEncoding() ? menu.previousWorkstation : WorkstationMode.ENCODING);
                } else if (menu.isEncoding()) {
                    EncodingMode next = encodingAt(mode);
                    if (next != menu.getMode()) menu.setMode(next);
                } else menu.selectWorkstation(mode);
            });
            subMode = mode == WorkstationMode.ENCODING ? null : encodingAt(mode);
            this.mode = mode;
            this.icon = icon;
            setStyle(TabButton.Style.HORIZONTAL);
            setSize(TAB_SIZE, TAB_SIZE);
        }

        private static EncodingMode encodingAt(WorkstationMode position) {
            return switch (position) {
                case CRAFTING -> EncodingMode.CRAFTING;
                case SMITHING -> EncodingMode.PROCESSING;
                case ANVIL -> EncodingMode.SMITHING_TABLE;
                case STONECUTTING -> EncodingMode.STONECUTTING;
                case ENCODING -> throw new IllegalArgumentException();
            };
        }

        private boolean selected() {
            return subMode != null && (menu.isEncoding() ? subMode == menu.getMode() : mode == displayed);
        }

        @Override
        public Component getMessage() {
            if (subMode == null) return menu.isEncoding() ? GuiText.PatternEncoding.text() : Blocks.CRAFTING_TABLE.getName();
            if (!menu.isEncoding()) return super.getMessage();
            return switch (subMode) {
                case CRAFTING -> GuiText.CraftingPattern.text();
                case PROCESSING -> GuiText.ProcessingPattern.text();
                case SMITHING_TABLE -> GuiText.SmithingTablePattern.text();
                case STONECUTTING -> GuiText.StonecuttingPattern.text();
            };
        }

        private Icon modeIcon() {
            if (subMode == null || !menu.isEncoding()) return icon;
            return switch (subMode) {
                case CRAFTING -> Icon.TAB_CRAFTING;
                case PROCESSING -> Icon.TAB_PROCESSING;
                case SMITHING_TABLE -> Icon.TAB_SMITHING;
                case STONECUTTING -> Icon.TAB_STONECUTTING;
            };
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            if (!visible) return;
            setSelected(selected());
            boolean raised = subMode == null || isSelected();
            graphics.blit(PatternEncodingPanel.STATES, getX(), getY(), TAB_SIZE, TAB_SIZE,
                    raised ? 16 : 0, 64, 16, 16, STATES_WIDTH, STATES_HEIGHT);
            int size = subMode == null ? 16 : SUBMODE_ICON_SIZE;
            int iconX = getX() + (TAB_SIZE - size) / 2;
            int iconY = getY() + (TAB_SIZE - size) / 2 - (raised ? 2 : 0);
            if (subMode == null || (mode == WorkstationMode.ANVIL && !menu.isEncoding())) {
                int u = mode == WorkstationMode.ANVIL ? 64 : menu.isEncoding() ? 16 : 0;
                graphics.blit(PatternEncodingPanel.STATES, iconX, iconY, size, size,
                        u, 0, 16, 16, STATES_WIDTH, STATES_HEIGHT);
            } else {
                var glyph = modeIcon();
                // AE2 切石图标的可见行是 4..13，比其他子模式的 2..13 中心低一像素。
                glyph.getBlitter().dest(iconX, iconY - (glyph == Icon.TAB_STONECUTTING ? 1 : 0), size, size).blit(graphics);
            }
        }

        @Override
        public List<Component> getTooltipMessage() {
            if (subMode == null) {
                Component next = menu.isEncoding() ? Blocks.CRAFTING_TABLE.getName() : GuiText.PatternEncoding.text();
                return List.of(getMessage(), Component.translatable("gui.meprojector.switch_function", next));
            }
            return selected() ? List.of(getMessage(), Component.translatable("gui.meprojector.active_workstation"))
                    : List.of(getMessage());
        }
    }
}
