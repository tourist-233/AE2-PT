package com.meprojector.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import org.lwjgl.glfw.GLFW;

import com.meprojector.menu.ProjectorTerminalMenu;
import com.meprojector.network.ClientboundPatternListPayload.Provider;

import appeng.api.client.AEKeyRendering;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.implementations.blockentities.PatternContainerGroup;
import appeng.api.stacks.AEKey;
import appeng.client.Point;
import appeng.client.gui.widgets.Scrollbar;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

final class PatternAccessPanel {
    static final ResourceLocation STATES = ResourceLocation.fromNamespaceAndPath("meprojector", "textures/guis/states.png");
    private static final ResourceLocation AE2_PATTERN_PANEL = ResourceLocation.fromNamespaceAndPath(
            "ae2", "textures/guis/patternaccessterminal.png");
    private static final int COLUMNS = 7;
    private static final int SLOT_SIZE = 16;
    private static final int PITCH = 18;
    private static final int VISIBLE_ROWS = 10;
    /** 汇总槽标记：一个供应器的所有空样板槽压缩成这一格，格上显示未显示的空槽数量。 */
    private static final int SUMMARY_SLOT = -1;
    private static final int TEXT_COLOR = 0xFF413F54;
    private static final int SCROLLBAR_X = 134;
    private static final int SCROLLBAR_WIDTH = 7;
    static final int LEFT = 8;
    static final int TOP = 20;
    static final int WIDTH = SCROLLBAR_X + SCROLLBAR_WIDTH - LEFT;
    static final int HEIGHT = VISIBLE_ROWS * PITCH;
    private static final int CONTENT_WIDTH = (COLUMNS - 1) * PITCH + SLOT_SIZE;
    private static final int ROW_TOP = TOP + 1;

    private final ProjectorTerminalMenu menu;
    private final Font font;
    private final Scrollbar scrollbar = new Scrollbar(Scrollbar.SMALL);
    private final Map<ItemStack, PatternPreview> previews = new WeakHashMap<>();
    private List<Provider> snapshot;
    private List<Row> rows = List.of();
    private String search = "";
    /** 对应 EAE Plus 扩展样板管理终端的「隐藏槽位」开关：只留供应器分组标题，收起所有样板槽位。 */
    private boolean slotsHidden;
    private SearchMode mode = SearchMode.BOTH;

    enum SearchMode {
        BOTH, INPUT, OUTPUT;

        Component label() {
            return Component.translatable("gui.meprojector.pattern_access." + name().toLowerCase(Locale.ROOT));
        }
    }

    SearchMode searchMode() { return mode; }

    boolean slotsHidden() { return slotsHidden; }

    void toggleSlots() {
        slotsHidden = !slotsHidden;
        rebuild();
        scrollbar.setCurrentScroll(0);
    }

    void cycleSearch() {
        mode = switch (mode) {
            case BOTH -> SearchMode.INPUT;
            case INPUT -> SearchMode.OUTPUT;
            case OUTPUT -> SearchMode.BOTH;
        };
        snapshot = null;
        setSearch(search);
        scrollbar.setCurrentScroll(0);
    }
    private int pressedButtons;
    private boolean scrollbarPressed;

    PatternAccessPanel(ProjectorTerminalMenu menu, Font font) {
        this.menu = menu;
        this.font = font;
        scrollbar.setPosition(new Point(SCROLLBAR_X, ROW_TOP));
        scrollbar.setHeight(HEIGHT - 2);
    }

    void setSearch(String search) {
        String normalized = search.strip().toLowerCase(Locale.ROOT);
        var providers = menu.getClientPatternProviders();
        boolean changed = !this.search.equals(normalized);
        if (providers == snapshot && !changed) return;
        snapshot = providers;
        this.search = normalized;
        rebuild();
        if (changed) scrollbar.setCurrentScroll(0);
    }

    private void rebuild() {
        var grouped = new LinkedHashMap<PatternContainerGroup, List<Provider>>();
        for (var provider : snapshot) {
            if (search.isEmpty() || (mode == SearchMode.BOTH && nameMatches(provider.group().name()))
                    || provider.patterns().stream().anyMatch(this::patternMatches)) {
                grouped.computeIfAbsent(provider.group(), ignored -> new ArrayList<>()).add(provider);
            }
        }
        var groups = new ArrayList<>(grouped.keySet());
        groups.sort(Comparator.comparing(group -> group.name().getString().toLowerCase(Locale.ROOT)));
        var result = new ArrayList<Row>();
        for (var group : groups) {
            var providers = grouped.get(group);
            providers.sort(Comparator.comparingLong(Provider::sortOrder));
            result.add(new Header(group, providers.size()));
            if (slotsHidden) continue;
            for (var provider : providers) {
                // 与 WCWT 样板管理区一致：只列已有样板的槽位，其余空槽压缩成末尾一个汇总槽。
                var displayed = new ArrayList<Integer>();
                var stacks = provider.patterns();
                for (int i = 0; i < stacks.size(); i++) {
                    if (!stacks.get(i).isEmpty()) displayed.add(i);
                }
                if (stacks.size() > displayed.size()) displayed.add(SUMMARY_SLOT);
                for (int offset = 0; offset < displayed.size(); offset += COLUMNS) {
                    int end = Math.min(displayed.size(), offset + COLUMNS);
                    result.add(new Patterns(provider, List.copyOf(displayed.subList(offset, end))));
                }
            }
        }
        rows = List.copyOf(result);
        scrollbar.setRange(0, Math.max(0, rows.size() - VISIBLE_ROWS), 2);
    }

    private boolean nameMatches(Component name) {
        return name.getString().toLowerCase(Locale.ROOT).contains(search);
    }

    private boolean patternMatches(ItemStack stack) {
        if (stack.isEmpty()) return false;
        var data = preview(stack);
        return (mode != SearchMode.OUTPUT && data.inputNames().contains(search))
                || (mode != SearchMode.INPUT && data.outputNames().contains(search));
    }

    private PatternPreview preview(ItemStack stack) {
        return previews.computeIfAbsent(stack, pattern -> {
            var details = PatternDetailsHelper.decodePattern(pattern, menu.getPlayer().level());
            if (details == null || details.getOutputs().isEmpty()) return new PatternPreview(null, "", "");
            var inputs = new StringBuilder();
            for (var input : details.getInputs()) {
                for (var option : input.getPossibleInputs()) {
                    inputs.append(option.what().getDisplayName().getString().toLowerCase(Locale.ROOT)).append('\n');
                }
            }
            var names = new StringBuilder();
            for (var output : details.getOutputs()) {
                names.append(output.what().getDisplayName().getString().toLowerCase(Locale.ROOT)).append('\n');
            }
            return new PatternPreview(details.getPrimaryOutput().what(), inputs.toString(), names.toString());
        });
    }

    void draw(GuiGraphics g, Font font, int mouseX, int mouseY, String search) {
        setSearch(search);
        scrollbar.tick();
        var title = Component.translatable("gui.meprojector.pattern_access.title");
        float scale = Math.min(1.0F, 51.0F / font.width(title));
        g.pose().pushPose();
        g.pose().translate(LEFT, 7 + (1 - scale) * font.lineHeight / 2, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, title, 0, 0, TEXT_COLOR, false);
        g.pose().popPose();

        for (int line = 0; line < VISIBLE_ROWS && scrollbar.getCurrentScroll() + line < rows.size(); line++) {
            Row row = rows.get(scrollbar.getCurrentScroll() + line);
            int y = ROW_TOP + line * PITCH;
            // 只取 AE2 行的内侧像素，保留投影仪底图 x=7 和 x=132 的外框。
            int textureY = line == 0 ? 17 : line == VISIBLE_ROWS - 1 ? 89 : 53;
            g.blit(AE2_PATTERN_PANEL, LEFT, y - 1, LEFT, textureY, CONTENT_WIDTH, PITCH);
            if (row instanceof Header header) {
                drawHeader(g, font, header, y);
            } else if (row instanceof Patterns patterns) {
                int width = patterns.count() * PITCH - (PITCH - SLOT_SIZE);
                g.blit(AE2_PATTERN_PANEL, LEFT, y - 1, LEFT, textureY + PITCH, width, PITCH);
                for (int col = 0; col < patterns.count(); col++) {
                    int x = LEFT + col * PITCH;
                    if (patterns.summary(col)) {
                        drawHiddenSlotCount(g, font, x, y, patterns.hiddenSlots());
                    }
                    ItemStack stack = patterns.stack(col);
                    if (!stack.isEmpty()) {
                        AEKey output = preview(stack).output();
                        if (output == null) g.fill(x, y, x + SLOT_SIZE, y + SLOT_SIZE, 0x7FFF0000);
                        else AEKeyRendering.drawInGui(Minecraft.getInstance(), g, x, y, output);
                    }
                    if (slotContains(x, y, mouseX, mouseY)) {
                        g.fill(x, y, x + SLOT_SIZE, y + SLOT_SIZE, 0x66FFFFFF);
                    }
                }
            }
        }
        if (rows.isEmpty()) {
            var message = Component.translatable("gui.meprojector.pattern_access.empty");
            g.drawString(font, Language.getInstance().getVisualOrder(font.substrByWidth(message, CONTENT_WIDTH - 8)),
                    LEFT + 4, ROW_TOP + 5, TEXT_COLOR, false);
        }
        scrollbar.drawForegroundLayer(g, scrollbar.getBounds(), new Point(mouseX, mouseY));
    }

    /** WCWT 式汇总槽角标：空槽数量右对齐画在槽位右上角（0.75 倍字号、白色带阴影）。 */
    private static void drawHiddenSlotCount(GuiGraphics g, Font font, int x, int y, int hiddenSlots) {
        String count = Integer.toString(hiddenSlots);
        g.pose().pushPose();
        g.pose().translate(x + SLOT_SIZE, y - 1, 0);
        g.pose().scale(0.75F, 0.75F, 1.0F);
        g.drawString(font, count, -font.width(count), 0, 0xFFFFFF, true);
        g.pose().popPose();
    }

    private static void drawHeader(GuiGraphics g, Font font, Header header, int y) {
        var group = header.group();
        if (group.icon() != null) {
            g.pose().pushPose();
            g.pose().translate(LEFT + 2, y + 5, 0);
            g.pose().scale(0.5F, 0.5F, 1);
            AEKeyRendering.drawInGui(Minecraft.getInstance(), g, 0, 0, group.icon());
            g.pose().popPose();
        }
        Component name = header.count() > 1
                ? group.name().copy().append(Component.literal(" (" + header.count() + ")"))
                : group.name();
        g.drawString(font, Language.getInstance().getVisualOrder(font.substrByWidth(name, CONTENT_WIDTH - 15)),
                LEFT + 12, y + 5, TEXT_COLOR, false);
    }

    boolean click(double mx, double my, int button) {
        if (mx < LEFT || mx >= LEFT + WIDTH || my < TOP || my >= TOP + HEIGHT) return false;
        if (button < GLFW.GLFW_MOUSE_BUTTON_LEFT || button > GLFW.GLFW_MOUSE_BUTTON_LAST) return true;
        // 原版没有收到这次按下；抬键也由面板消费，避免拖出面板后误操作背包槽。
        pressedButtons |= 1 << button;
        var point = new Point(Mth.floor(mx), Mth.floor(my));
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && point.isIn(scrollbar.getBounds())) {
            scrollbarPressed = scrollbar.onMouseDown(point, button);
            return true;
        }
        int line = lineAt(mx, my);
        if (line < 0 || !(rows.get(line) instanceof Patterns row)) return true;
        int col = columnAt(row, line, mx, my);
        if (col < 0) return true;
        int slotIndex = row.slot(col);
        // 与 WCWT 一致：汇总槽不是死格，点击落到该供应器的第一个空的实际槽位，收起后仍可把样板放回去。
        if (slotIndex < 0) slotIndex = row.firstEmptySlot();
        if (slotIndex < 0) return true;

        int action;
        if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
            if (!menu.getPlayer().getAbilities().instabuild || row.stack(col).isEmpty() || !menu.getCarried().isEmpty()) return true;
            action = 3;
        } else if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT || button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            action = Screen.hasShiftDown() ? 2 : button == GLFW.GLFW_MOUSE_BUTTON_RIGHT ? 1 : 0;
        } else {
            return true;
        }
        menu.clickPattern(row.provider().id(), slotIndex, action);
        return true;
    }

    boolean drag(double mx, double my, int button) {
        if (!isPressed(button)) return false;
        if (scrollbarPressed && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            scrollbar.onMouseDrag(new Point(Mth.floor(mx), Mth.floor(my)), button);
        }
        return true;
    }

    boolean release(int button) {
        if (!isPressed(button)) return false;
        pressedButtons &= ~(1 << button);
        if (scrollbarPressed && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            scrollbarPressed = false;
            scrollbar.onMouseUp(Point.ZERO, button);
        }
        return true;
    }

    private boolean isPressed(int button) {
        return button >= GLFW.GLFW_MOUSE_BUTTON_LEFT && button <= GLFW.GLFW_MOUSE_BUTTON_LAST
                && (pressedButtons & (1 << button)) != 0;
    }

    boolean tooltip(GuiGraphics g, int mouseX, int mouseY, int panelX, int panelY) {
        int mx = mouseX - panelX;
        int my = mouseY - panelY;
        int line = lineAt(mx, my);
        if (line < 0) return false;
        if (rows.get(line) instanceof Header header && !header.group().tooltip().isEmpty()) {
            g.renderComponentTooltip(font, header.group().tooltip(), mouseX, mouseY);
            return true;
        }
        if (rows.get(line) instanceof Patterns row) {
            int col = columnAt(row, line, mx, my);
            if (col >= 0 && row.summary(col)) {
                g.renderTooltip(font, Component.translatable("gui.meprojector.pattern_access.hidden_slots",
                        row.hiddenSlots()), mouseX, mouseY);
                return true;
            }
            if (menu.getCarried().isEmpty() && col >= 0 && !row.stack(col).isEmpty()) {
                g.renderTooltip(font, row.stack(col), mouseX, mouseY);
                return true;
            }
        }
        return false;
    }

    void shiftClick(int menuSlot) {
        var ids = new LinkedHashSet<Long>();
        for (var row : rows) {
            if (row instanceof Patterns patterns) ids.add(patterns.provider().id());
        }
        if (!ids.isEmpty()) menu.quickMovePattern(new ProjectorTerminalMenu.PatternQuickMove(menuSlot, List.copyOf(ids)));
    }

    boolean scroll(double delta) {
        if (delta == 0) return false;
        return scrollbar.onMouseWheel(Point.ZERO, Math.signum(delta));
    }

    private int lineAt(double mx, double my) {
        if (mx < LEFT || mx >= LEFT + CONTENT_WIDTH || my < TOP || my >= TOP + HEIGHT) return -1;
        int line = scrollbar.getCurrentScroll() + (int) ((my - TOP) / PITCH);
        return line < rows.size() ? line : -1;
    }

    private int columnAt(Patterns row, int line, double mx, double my) {
        int col = (int) ((mx - LEFT) / PITCH);
        int y = ROW_TOP + (line - scrollbar.getCurrentScroll()) * PITCH;
        return col < row.count() && slotContains(LEFT + col * PITCH, y, mx, my) ? col : -1;
    }

    private static boolean slotContains(int x, int y, double mx, double my) {
        return mx >= x && mx < x + SLOT_SIZE && my >= y && my < y + SLOT_SIZE;
    }

    private sealed interface Row permits Header, Patterns {}
    private record Header(PatternContainerGroup group, int count) implements Row {}
    private record Patterns(Provider provider, List<Integer> slots) implements Row {
        int count() { return slots.size(); }
        int slot(int col) { return slots.get(col); }
        boolean summary(int col) { return slot(col) < 0; }
        ItemStack stack(int col) {
            int slot = slot(col);
            return slot < 0 ? ItemStack.EMPTY : provider.patterns().get(slot);
        }
        /** 该供应器被折叠进汇总槽的空槽数量。 */
        int hiddenSlots() {
            int used = 0;
            for (ItemStack stack : provider.patterns()) if (!stack.isEmpty()) used++;
            return Math.max(0, provider.patterns().size() - used);
        }
        /** 汇总槽的点击目标：该供应器第一个空槽位；全部占满时返回 -1。 */
        int firstEmptySlot() {
            var stacks = provider.patterns();
            for (int i = 0; i < stacks.size(); i++) {
                if (stacks.get(i).isEmpty()) return i;
            }
            return -1;
        }
    }
    private record PatternPreview(AEKey output, String inputNames, String outputNames) {}
}
