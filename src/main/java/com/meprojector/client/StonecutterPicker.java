package com.meprojector.client;

import java.util.List;

import com.meprojector.menu.ProjectorTerminalMenu;
import com.meprojector.menu.WorkstationMode;

import appeng.client.gui.widgets.Scrollbar;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.StonecutterRecipe;

final class StonecutterPicker {
    private static final int GRID_X = 28, GRID_Y = 7, GRID_HEIGHT = 56, PITCH = 18, COLS = 3, ROWS = 3;
    private static final int TRACK_X = 87, TRACK_Y = 6, TRACK_WIDTH = 5, TRACK_HEIGHT = 58, THUMB_HEIGHT = 15;
    private static final int RECIPE_U = 212;
    private static final int NORMAL_V = 83, SELECTED_V = 106, HOVERED_V = 128;
    private final ProjectorTerminalMenu menu;
    private final Player player;
    private List<RecipeHolder<StonecutterRecipe>> recipes = List.of();
    private ItemStack input = ItemStack.EMPTY;
    private int row, drawnRow;
    private double grab = -1;

    StonecutterPicker(ProjectorTerminalMenu menu, Player player) {
        this.menu = menu;
        this.player = player;
    }

    void reset() {
        recipes = List.of();
        input = ItemStack.EMPTY;
        row = 0;
        release();
    }

    void draw(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        ItemStack current = menu.getWorkstationSlots(WorkstationMode.STONECUTTING).getFirst().getItem();
        if (!ItemStack.isSameItemSameComponents(input, current)) {
            row = 0;
            release();
            input = current.copy();
        }
        recipes = menu.getStonecutterRecipes();
        row = Math.min(row, maxRow());
        drawnRow = row;
        int selected = menu.getSelectedStonecutterRecipe();
        int hovered = indexAt(mouseX, mouseY);
        int first = row * COLS;
        for (int i = first; i < Math.min(first + COLS * ROWS, recipes.size()); i++) {
            int bx = x + GRID_X + (i - first) % COLS * PITCH;
            int by = y + GRID_Y + (i - first) / COLS * PITCH;
            int v = i == selected ? SELECTED_V : i == hovered ? HOVERED_V : NORMAL_V;
            // 最后一排的贴图到候选框内侧为止，避免覆盖底边和下方槽位。
            int height = Math.min(v == NORMAL_V ? 20 : 19, y + GRID_Y + GRID_HEIGHT - by);
            graphics.blit(WorkstationPanel.FUNCTION_MODES, bx, by, RECIPE_U, v, PITCH, height,
                    WorkstationPanel.SHEET_SIZE, WorkstationPanel.SHEET_SIZE);
            var stack = result(i);
            graphics.renderItem(stack, bx + 1, by + 1);
            graphics.renderItemDecorations(Minecraft.getInstance().font, stack, bx + 1, by + 1);
        }
        var thumb = maxRow() > 0 ? Scrollbar.SMALL.enabledSprite() : Scrollbar.SMALL.disabledSprite();
        graphics.blitSprite(thumb, x + TRACK_X, y + TRACK_Y + thumbOffset(), TRACK_WIDTH, THUMB_HEIGHT);
    }

    boolean tooltip(GuiGraphics graphics, Font font, int mouseX, int mouseY, int localX, int localY) {
        int index = indexAt(localX, localY);
        if (index < 0) return false;
        graphics.renderTooltip(font, result(index), mouseX, mouseY);
        return true;
    }

    boolean click(double x, double y) {
        int index = indexAt(x, y);
        if (index >= 0) {
            // 用上一帧实际画出的配方 ID，不把可能因配方重排而过期的列表下标发给服务端。
            menu.selectStonecutterRecipe(recipes.get(index).id());
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_STONECUTTER_SELECT_RECIPE, 1f));
            return true;
        }
        if (!isOverTrack(x, y)) return false;
        if (maxRow() > 0) {
            double offset = y - TRACK_Y - thumbOffset();
            grab = offset >= 0 && offset < THUMB_HEIGHT ? offset : THUMB_HEIGHT / 2.0;
            drag(y);
        }
        return true;
    }

    void drag(double y) {
        if (grab >= 0) {
            double fraction = Mth.clamp((y - TRACK_Y - grab) / (TRACK_HEIGHT - THUMB_HEIGHT), 0, 1);
            row = (int) Math.round(fraction * maxRow());
        }
    }

    void release() {
        grab = -1;
    }

    boolean scroll(double x, double y, double delta) {
        if (delta == 0 || (!isOverGrid(x, y) && !isOverTrack(x, y))) {
            return false;
        }
        row = Mth.clamp(row - (int) Math.signum(delta), 0, maxRow());
        return true;
    }

    private ItemStack result(int index) {
        return recipes.get(index).value().getResultItem(player.registryAccess());
    }

    private boolean isOverGrid(double x, double y) {
        return x >= GRID_X && x < GRID_X + COLS * PITCH && y >= GRID_Y && y < GRID_Y + ROWS * PITCH;
    }

    private boolean isOverTrack(double x, double y) {
        return x >= TRACK_X && x < TRACK_X + TRACK_WIDTH && y >= TRACK_Y && y < TRACK_Y + TRACK_HEIGHT;
    }

    private int indexAt(double x, double y) {
        if (!isOverGrid(x, y)) return -1;
        int index = (drawnRow + (int) (y - GRID_Y) / PITCH) * COLS + (int) (x - GRID_X) / PITCH;
        return index < recipes.size() ? index : -1;
    }

    private int maxRow() {
        return Math.max(0, Mth.positiveCeilDiv(recipes.size(), COLS) - ROWS);
    }

    private int thumbOffset() {
        return maxRow() == 0 ? 0 : Math.round((float) row / maxRow() * (TRACK_HEIGHT - THUMB_HEIGHT));
    }
}
