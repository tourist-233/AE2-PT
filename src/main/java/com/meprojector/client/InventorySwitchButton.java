package com.meprojector.client;

import appeng.client.gui.Icon;
import appeng.client.gui.widgets.IconButton;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;

/** 图标表示点击后要打开的界面。原版界面没有 AE2 的工具提示渲染器。 */
final class InventorySwitchButton extends IconButton {
    private final AbstractContainerScreen<?> owner;
    private final boolean toInventory;

    InventorySwitchButton(AbstractContainerScreen<?> owner) {
        super(button -> ProjectorClientEvents.switchScreen(owner));
        this.owner = owner;
        toInventory = owner instanceof ProjectorTerminalScreen;
        setMessage(Component.translatable(toInventory ? "gui.meprojector.open_inventory" : "gui.meprojector.open_terminal"));
        if (!toInventory) setTooltip(Tooltip.create(getMessage()));
    }

    @Override protected Icon getIcon() { return null; }

    @Override
    public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (!toInventory) {
            // 原版配方书展开时占用左侧空间，收起后恢复按钮。
            active = ClientProjectorState.isActive() && !(owner instanceof InventoryScreen inventory
                    && inventory.getRecipeBookComponent().isVisible());
            if (!active) {
                setPosition(-10000, -10000);
                return;
            }
            setPosition(owner.getGuiLeft() + ProjectorTerminalScreen.TOOLBAR_X,
                    owner.getGuiTop() + ProjectorTerminalScreen.TOOLBAR_Y_OFFSET);
            ProjectorTerminalScreen.drawToolbarBackground(graphics, owner.getGuiLeft(), owner.getGuiTop(), 1);
        }
        super.renderWidget(graphics, mouseX, mouseY, partialTick);
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 3);
        graphics.blit(PatternAccessPanel.STATES, getX(), getY() + (isHovered() ? 2 : 1),
                toInventory ? 32 : 48, 0, 16, 16, 256, 128);
        graphics.pose().popPose();
    }
}
