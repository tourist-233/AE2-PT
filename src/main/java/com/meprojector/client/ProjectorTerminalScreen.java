package com.meprojector.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import com.meprojector.MeProjectorMod;
import com.meprojector.menu.ProjectorTerminalMenu;

import appeng.api.behaviors.ContainerItemStrategies;
import appeng.api.behaviors.EmptyingAction;
import appeng.api.client.AEKeyRendering;
import appeng.api.config.Setting;
import appeng.api.config.Settings;
import appeng.api.config.SortDir;
import appeng.api.config.SortOrder;
import appeng.api.config.ViewItems;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.AEKeyTypes;
import appeng.api.stacks.AmountFormat;
import appeng.api.stacks.GenericStack;
import appeng.client.Point;
import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.Icon;
import appeng.client.gui.me.common.Repo;
import appeng.client.gui.me.common.StackSizeRenderer;
import appeng.client.gui.style.StyleManager;
import appeng.client.gui.widgets.ISortSource;
import appeng.client.gui.widgets.IconButton;
import appeng.client.gui.widgets.Scrollbar;
import appeng.client.gui.widgets.SettingToggleButton;
import appeng.client.gui.widgets.TabButton;
import appeng.core.localization.ButtonToolTips;
import appeng.core.localization.GuiText;
import appeng.core.localization.Tooltips;
import appeng.core.definitions.AEItems;
import appeng.core.definitions.AEBlocks;
import appeng.core.network.bidirectional.ConfigValuePacket;
import appeng.core.network.serverbound.SwitchGuisPacket;
import appeng.helpers.InventoryAction;
import appeng.menu.SlotSemantics;
import appeng.menu.me.common.GridInventoryEntry;
import appeng.menu.me.crafting.CraftingStatusMenu;
import appeng.util.Platform;
import org.lwjgl.glfw.GLFW;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 用两张材质左右拼接出来的投影仪终端界面：
 * 左半是 7x10 的网络存储格，右半是玩家装备、模型预览与背包；
 * 排序、显示模式、合成状态等按钮沿用 AE2 原版控件，统一竖排在界面最左侧。
 */
public class ProjectorTerminalScreen extends AEBaseScreen<ProjectorTerminalMenu> implements ISortSource {

    private static final ResourceLocation STORAGE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(MeProjectorMod.MOD_ID, "textures/guis/inventory_storage.png");
    private static final ResourceLocation MENU_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(MeProjectorMod.MOD_ID, "textures/guis/inventory_menu.png");
    private static final ResourceLocation PATTERN_ACCESS_TEXTURE = ResourceLocation.fromNamespaceAndPath(
            MeProjectorMod.MOD_ID, "textures/guis/pattern_access.png");

    private static final int TEXTURE_SIZE = 256;
    private static final int PART_SOURCE_Y = 47;
    private static final int PART_HEIGHT = TEXTURE_SIZE - PART_SOURCE_Y;
    /** 左侧材质绘制宽度：保留滚动条与右侧面板边框，只跳过最外层的白描边和黑描边。 */
    private static final int STORAGE_DRAW_WIDTH = 145;
    /** 面板底色：背包材质右下角是透明的，铺底避免露出世界。 */
    private static final int PANEL_COLOR = 0xFFCBCCD4;
    /** 背包材质绘制起点与源偏移：同样跳过它最外层的黑描边和白描边。 */
    private static final int MENU_DRAW_X = STORAGE_DRAW_WIDTH;
    private static final int MENU_SOURCE_U = 2;
    private static final int MENU_SOURCE_WIDTH = 193;
    /** 背包材质内部坐标 0 对应的界面坐标（只用于摆槽位与模型）。 */
    private static final int MENU_ORIGIN_X = MENU_DRAW_X - MENU_SOURCE_U;
    static final int PATTERN_SLOT_X = MENU_ORIGIN_X + 174;
    static final int BLANK_PATTERN_Y = 67 - PART_SOURCE_Y;
    static final int ENCODED_PATTERN_Y = 122 - PART_SOURCE_Y;

    private static final int COLUMNS = 7;
    private static final int ROWS = 10;
    private static final int VISIBLE_SLOTS = COLUMNS * ROWS;
    /** 槽位内部 16px、间隔 2px，和材质图片一致。 */
    private static final int SLOT_SIZE = 16;
    private static final int SLOT_PITCH = 18;

    private static final int STORAGE_X = 8;
    private static final int STORAGE_Y = 68 - PART_SOURCE_Y;
    /** 背包材质里的槽位坐标。 */
    private static final int INVENTORY_X = 6;
    private static final int INVENTORY_Y = 172 - PART_SOURCE_Y;
    private static final int HOTBAR_Y = 230 - PART_SOURCE_Y;
    private static final int OFFHAND_Y = 139 - PART_SOURCE_Y;
    private static final int[] ARMOR_SLOT_Y = { 20, 38, 56, 74 };
    /** 背包材质里玩家模型预览的黑色区域。 */
    private static final int PREVIEW_X1 = 23;
    private static final int PREVIEW_Y1 = 20;
    private static final int PREVIEW_X2 = 70;
    private static final int PREVIEW_Y2 = 155 - PART_SOURCE_Y;

    private static final int TITLE_X = 8;
    private static final int SEARCH_X = 63;
    private static final int SEARCH_Y = 54 - PART_SOURCE_Y;
    private static final int SEARCH_WIDTH = 75;
    private static final int SEARCH_HEIGHT = 9;
    private static final int VIEW_BUTTON_SIZE = 22;
    private static final int VIEW_BUTTON_SELECTED_U = 45;
    private static final int VIEW_BUTTON_NORMAL_U = 67;
    private static final int VIEW_BUTTON_V = 64;
    private static final int VIEW_BUTTON_GAP = 2;
    private static final int VIEW_BUTTON_OVERLAP = 2;

    private static final int TOOLBAR_BAR_X = -22;
    private static final int TOOLBAR_BAR_RIGHT = 2;
    private static final int TOOLBAR_BORDER = 2;
    private static final int TOOLBAR_GAP = 2;
    private static final int TOOLBAR_SHADOW_HEIGHT = 2;
    // AE2 的按钮底图是 18×20，左缘比控件坐标多伸出 1px。
    private static final int TOOLBAR_BUTTON_HEIGHT = 20;
    static final int TOOLBAR_X = TOOLBAR_BAR_X + TOOLBAR_BORDER + TOOLBAR_GAP + 1;
    static final int TOOLBAR_Y_OFFSET = TOOLBAR_BORDER + TOOLBAR_GAP;
    private static final int TOOLBAR_SPACING = TOOLBAR_BUTTON_HEIGHT + TOOLBAR_GAP;
    private int toolbarRows;
    private static final int TOOLBAR_BORDER_DARK = 0xFF413F54;
    private static final int TOOLBAR_BORDER_LIGHT = 0xFFF2F2F2;
    private static final int TOOLBAR_SHADOW = 0xFF878FA5;

    /** 装备空槽的图标（AE2 色板的浅色剪影）。 */
    private static final ResourceLocation[] EQUIPMENT_SLOT_ICONS = {
            slotIcon("helmet"), slotIcon("chestplate"), slotIcon("leggings"), slotIcon("boots") };
    private static final ResourceLocation OFFHAND_SLOT_ICON = slotIcon("shield");

    private final Scrollbar scrollbar;
    private final Repo repo;
    /** 装备槽按头、胸、腿、脚顺序绘制空槽剪影。 */
    private final List<Slot> equipmentSlots = new ArrayList<>();

    private WorkstationPanel workstation;
    private int workstationPress = -1;
    private EditBox searchField;
    private SettingToggleButton<SortOrder> sortByButton;
    private SettingToggleButton<SortDir> sortDirButton;
    private SettingToggleButton<ViewItems> viewModeButton;
    private TypeFilterButton typeFilterButton;
    private InventorySwitchButton inventorySwitch;
    private TabButton craftingStatusButton;
    private PatternAccessPanel patternAccessPanel;
    private EditBox patternSearchField;
    private boolean patternView;
    private ViewButton storageViewButton, patternViewButton;
    private SettingToggleButton<appeng.api.config.ShowPatternProviders> providerFilterButton;
    private IconButton visibilityButton, patternSearchButton;

    private static ResourceLocation slotIcon(String name) {
        return ResourceLocation.fromNamespaceAndPath(MeProjectorMod.MOD_ID, "textures/guis/slot_" + name + ".png");
    }

    public ProjectorTerminalScreen(ProjectorTerminalMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title, StyleManager.loadStyleDoc("/screens/projector_terminal.json"));
        this.imageWidth = MENU_DRAW_X + MENU_SOURCE_WIDTH;
        this.imageHeight = PART_HEIGHT;
        this.scrollbar = widgets.addScrollBar("scrollbar", Scrollbar.SMALL);
        scrollbar.setCaptureMouseWheel(false);
        this.repo = new Repo(scrollbar, this);
        repo.setRowSize(COLUMNS);
        repo.setUpdateViewListener(this::updateScrollbar);
        menu.setClientRepo(this.repo);
        menu.setGui(this::onMenuSettingsChanged);
    }

    @Override
    protected boolean shouldAddToolbar() {
        return false;
    }

    @Override
    protected void init() {
        super.init();
        topPos = Math.max(VIEW_BUTTON_SIZE, topPos);
        positionSlots();
        createSearchField();
        if (patternAccessPanel == null) patternAccessPanel = new PatternAccessPanel(menu, font);
        createPatternSearchField();
        createToolbar();
        if (workstation == null) workstation = new WorkstationPanel(menu, font, minecraft.player);
        createViewButtons();
        setPatternView(patternView);
        workstation.init(leftPos, topPos, this::addRenderableWidget);
        workstationPress = -1;
        repo.updateView();
    }

    /** 把菜单自带的槽位移到材质图片画好的格子上。 */
    private void positionSlots() {
        equipmentSlots.clear();
        Inventory playerInventory = minecraft.player.getInventory();
        for (Slot slot : menu.slots) {
            if (slot.container != playerInventory) {
                continue;
            }

            int containerSlot = slot.getContainerSlot();
            if (containerSlot >= 36 && containerSlot <= 39) {
                // 背包索引 39=头、38=胸、37=腿、36=脚，与材质的盔甲列一致。
                int armorIndex = 39 - containerSlot;
                slot.x = MENU_ORIGIN_X + INVENTORY_X;
                slot.y = ARMOR_SLOT_Y[armorIndex];
                equipmentSlots.add(slot);
            }
        }

        Slot offhand = menu.getOffhandSlot();
        offhand.x = MENU_ORIGIN_X + INVENTORY_X;
        offhand.y = OFFHAND_Y;

        List<Slot> inventorySlots = menu.getSlots(SlotSemantics.PLAYER_INVENTORY);
        for (int i = 0; i < inventorySlots.size(); i++) {
            Slot slot = inventorySlots.get(i);
            slot.x = MENU_ORIGIN_X + INVENTORY_X + (i % 9) * SLOT_PITCH;
            slot.y = INVENTORY_Y + (i / 9) * SLOT_PITCH;
        }

        List<Slot> hotbarSlots = menu.getSlots(SlotSemantics.PLAYER_HOTBAR);
        for (int i = 0; i < hotbarSlots.size(); i++) {
            Slot slot = hotbarSlots.get(i);
            slot.x = MENU_ORIGIN_X + INVENTORY_X + (i % 9) * SLOT_PITCH;
            slot.y = HOTBAR_Y;
        }

    }

    private void createPatternSearchField() {
        String previousSearch = patternSearchField == null ? "" : patternSearchField.getValue();
        patternSearchField = new EditBox(font, leftPos + SEARCH_X, topPos + SEARCH_Y, SEARCH_WIDTH, SEARCH_HEIGHT,
                Component.translatable("gui.meprojector.pattern_access.search"));
        patternSearchField.setMaxLength(64);
        patternSearchField.setBordered(false);
        patternSearchField.setTextColor(0xFFFFFF);
        patternSearchField.setTextShadow(false);
        patternSearchField.setVisible(false);
        patternSearchField.setResponder(value -> patternAccessPanel.setSearch(value));
        patternSearchField.setValue(previousSearch);
        addRenderableWidget(patternSearchField);
    }

    private void createViewButtons() {
        storageViewButton = new ViewButton(false, AEItems.ITEM_CELL_1K.stack(), GuiText.Terminal.text());
        addRenderableWidget(storageViewButton);
        patternViewButton = new ViewButton(true, AEBlocks.PATTERN_PROVIDER.stack(),
                Component.translatable("gui.meprojector.pattern_access.title"));
        addRenderableWidget(patternViewButton);
    }

    private final class ViewButton extends TabButton {
        private final boolean opensPatterns;
        private final ItemStack icon;

        private ViewButton(boolean opensPatterns, ItemStack icon, Component label) {
            super((Icon) null, label, button -> setPatternView(opensPatterns));
            this.opensPatterns = opensPatterns;
            this.icon = icon;
            setSize(VIEW_BUTTON_SIZE, VIEW_BUTTON_SIZE);
        }

        private void updatePosition() {
            setSelected(patternView == opensPatterns);
            int x = leftPos + (opensPatterns ? VIEW_BUTTON_SIZE + VIEW_BUTTON_GAP : 0);
            setPosition(x, topPos - VIEW_BUTTON_SIZE + (isSelected() ? 0 : VIEW_BUTTON_OVERLAP));
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            int u = isSelected() ? VIEW_BUTTON_SELECTED_U : VIEW_BUTTON_NORMAL_U;
            // 选中时仅延长中间的直边，底部接缝仍然只绘制一次。
            int body = VIEW_BUTTON_SIZE - VIEW_BUTTON_OVERLAP;
            graphics.blit(PatternAccessPanel.STATES, getX(), getY(), u, VIEW_BUTTON_V,
                    VIEW_BUTTON_SIZE, body, 256, 128);
            if (isSelected()) {
                graphics.blit(PatternAccessPanel.STATES, getX(), getY() + body, u, VIEW_BUTTON_V + body - VIEW_BUTTON_OVERLAP,
                        VIEW_BUTTON_SIZE, VIEW_BUTTON_OVERLAP, 256, 128);
            }
            graphics.blit(PatternAccessPanel.STATES, getX(), topPos, u, VIEW_BUTTON_V + body,
                    VIEW_BUTTON_SIZE, VIEW_BUTTON_OVERLAP, 256, 128);
            int inset = (VIEW_BUTTON_SIZE - SLOT_SIZE) / 2;
            graphics.renderItem(icon, getX() + inset, getY() + inset);
        }
    }

    private void setPatternView(boolean selected) {
        if (getFocused() == (selected ? searchField : patternSearchField)) setFocused(null);
        patternView = selected;
        storageViewButton.updatePosition();
        patternViewButton.updatePosition();
        menu.setPatternView(selected);
        patternSearchField.setVisible(selected);
        searchField.setVisible(!selected);
        scrollbar.setVisible(!selected);
        toolbarRows = 0;
        layoutToolbarButton(sortByButton, !selected);
        layoutToolbarButton(sortDirButton, !selected);
        layoutToolbarButton(viewModeButton, !selected);
        layoutToolbarButton(typeFilterButton, !selected);
        layoutToolbarButton(providerFilterButton, selected);
        layoutToolbarButton(visibilityButton, selected);
        layoutToolbarButton(patternSearchButton, selected);
        layoutToolbarButton(inventorySwitch, true);
    }

    private void layoutToolbarButton(AbstractWidget button, boolean visible) {
        button.visible = visible;
        if (visible) button.setPosition(leftPos + TOOLBAR_X, topPos + TOOLBAR_Y_OFFSET + TOOLBAR_SPACING * toolbarRows++);
    }

    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int screenX, int screenY, int button) {
        // 顶部标签虽然在主面板外，但点击或松手都不应触发丢弃光标物品。
        return !isOverViewButtons(mouseX, mouseY) && !isOverToolbar(mouseX, mouseY)
                && super.hasClickedOutside(mouseX, mouseY, screenX, screenY, button);
    }

    private boolean isOverToolbar(double x, double y) {
        return x >= leftPos + TOOLBAR_BAR_X && x < leftPos + TOOLBAR_BAR_RIGHT
                && y >= topPos && y < topPos + toolbarHeight(toolbarRows);
    }

    private boolean isOverViewButtons(double mouseX, double mouseY) {
        return storageViewButton.isMouseOver(mouseX, mouseY) || patternViewButton.isMouseOver(mouseX, mouseY);
    }

    @Override
    public List<Rect2i> getExclusionZones() {
        var zones = super.getExclusionZones();
        if (storageViewButton != null && patternViewButton != null) {
            zones.add(storageViewButton.getTooltipArea());
            zones.add(patternViewButton.getTooltipArea());
            zones.add(new Rect2i(leftPos + TOOLBAR_BAR_X, topPos, TOOLBAR_BAR_RIGHT - TOOLBAR_BAR_X,
                    toolbarHeight(toolbarRows)));
        }
        return zones;
    }

    private void createSearchField() {
        searchField = new EditBox(font, leftPos + SEARCH_X, topPos + SEARCH_Y, SEARCH_WIDTH, SEARCH_HEIGHT,
                Component.translatable("gui.meprojector.search"));
        searchField.setMaxLength(64);
        searchField.setBordered(false);
        searchField.setTextColor(0xFFFFFF);
        searchField.setTextShadow(false);
        searchField.setHint(Component.translatable("gui.meprojector.search"));
        searchField.setValue(repo.getSearchString());
        searchField.setResponder(text -> {
            repo.setSearchString(text);
            repo.updateView();
            scrollbar.setCurrentScroll(0);
        });
        addRenderableWidget(searchField);
    }

    private void createToolbar() {
        sortByButton = new ToolbarToggleButton<>(Settings.SORT_BY, getSortBy(), Platform::isSortOrderAvailable,
                (button, backwards) -> changeTerminalSetting(button, backwards, true));
        addRenderableWidget(sortByButton);

        sortDirButton = new ToolbarToggleButton<>(Settings.SORT_DIRECTION, getSortDir(), value -> true,
                (button, backwards) -> changeTerminalSetting(button, backwards, false));
        addRenderableWidget(sortDirButton);

        viewModeButton = new ToolbarToggleButton<>(Settings.VIEW_MODE, getSortDisplay(), value -> true,
                (button, backwards) -> changeTerminalSetting(button, backwards, true));
        addRenderableWidget(viewModeButton);

        typeFilterButton = new TypeFilterButton();
        addRenderableWidget(typeFilterButton);

        providerFilterButton = new SettingToggleButton<>(Settings.TERMINAL_SHOW_PATTERN_PROVIDERS, menu.shownProviders,
                value -> true, (button, backwards) -> {
                    var next = button.getNextValue(backwards);
                    menu.setShownProviders(next);
                    button.set(next);
                });
        providerFilterButton.setMessage(Component.translatable("gui.meprojector.pattern_access.filter"));
        addRenderableWidget(providerFilterButton);
        visibilityButton = addRenderableWidget(new IconButton(button -> {
            if (!menu.getCarried().isEmpty()) return;
            menu.manageVisibility(!menu.isManagingVisibility());
            patternAccessPanel.setSearch(patternSearchField.getValue());
        }) {
            @Override protected Icon getIcon() {
                return menu.isManagingVisibility() ? Icon.PATTERN_ACCESS_SHOW : Icon.PATTERN_ACCESS_HIDE;
            }

            @Override public List<Component> getTooltipMessage() {
                return List.of(Component.translatable(menu.isManagingVisibility()
                        ? "gui.meprojector.pattern_access.done" : "gui.meprojector.pattern_access.manage"),
                        Component.translatable("gui.meprojector.pattern_access.hint"));
            }

            @Override public void renderWidget(GuiGraphics g, int x, int y, float tick) {
                renderToolbarButton(g, isHovered(), () -> super.renderWidget(g, x, y, tick));
            }
        });
        patternSearchButton = addRenderableWidget(new IconButton(button -> patternAccessPanel.cycleSearch()) {
            @Override protected Icon getIcon() { return null; }

            @Override public List<Component> getTooltipMessage() {
                return List.of(Component.translatable("gui.meprojector.pattern_access.search_mode"),
                        patternAccessPanel.searchMode().label());
            }

            @Override public void renderWidget(GuiGraphics g, int x, int y, float tick) {
                renderToolbarButton(g, isHovered(), () -> super.renderWidget(g, x, y, tick));
                g.pose().pushPose();
                g.pose().translate(0, 0, 3);
                g.blit(PatternAccessPanel.STATES, getX(), getY() + 1,
                        patternAccessPanel.searchMode().ordinal() * 16, 16, 16, 16, 256, 128);
                g.pose().popPose();
            }
        });
        inventorySwitch = addRenderableWidget(new InventorySwitchButton(this));

        craftingStatusButton = new TabButton(Icon.CRAFT_HAMMER, GuiText.CraftingStatus.text(),
                button -> PacketDistributor.sendToServer(SwitchGuisPacket.openSubMenu(CraftingStatusMenu.TYPE)));
        // AE2 base_terminal：195px 面板中，20px 按钮位于 (171, -5)。
        craftingStatusButton.setSize(20, 20);
        craftingStatusButton.setPosition(leftPos + imageWidth - 24, topPos - 5);
        addRenderableWidget(craftingStatusButton);
    }

    private <T extends Enum<T>> void changeTerminalSetting(SettingToggleButton<T> button, boolean backwards,
            boolean resetScroll) {
        T next = button.getNextValue(backwards);
        PacketDistributor.sendToServer(new ConfigValuePacket(button.getSetting(), next));
        button.set(next);
        if (resetScroll) scrollbar.setCurrentScroll(0);
    }

    private void onMenuSettingsChanged() {
        if (sortByButton != null) sortByButton.set(getSortBy());
        if (sortDirButton != null) sortDirButton.set(getSortDir());
        if (viewModeButton != null) viewModeButton.set(getSortDisplay());
        repo.updateView();
    }

    @Override
    public void containerTick() {
        super.containerTick();
        repo.setEnabled(menu.getLinkStatus().connected());
        providerFilterButton.set(menu.shownProviders);
        providerFilterButton.active = !menu.isManagingVisibility();
    }

    @Override
    protected void updateBeforeRender() {
        super.updateBeforeRender();
        syncWorkstation();
    }

    private void syncWorkstation() {
        if (workstation.sync()) hoveredSlot = null;
        if (getFocused() instanceof AbstractWidget widget && workstation.ownsFocus(widget)
                && (!widget.active || !widget.visible)) setFocused(null);
    }

    // ---- 排序/显示模式来源（Repo 每次 updateView 时读取） ----

    @Override
    public SortOrder getSortBy() {
        return menu.getConfigManager().getSetting(Settings.SORT_BY);
    }

    @Override
    public SortDir getSortDir() {
        return menu.getConfigManager().getSetting(Settings.SORT_DIRECTION);
    }

    @Override
    public ViewItems getSortDisplay() {
        return menu.getConfigManager().getSetting(Settings.VIEW_MODE);
    }

    @Override
    public Set<AEKeyType> getSortKeyTypes() {
        var selection = menu.getClientKeyTypeSelection();
        return selection.keyTypes().isEmpty() ? AEKeyTypes.getAll() : Set.copyOf(selection.enabledSet());
    }

    @Override
    public void drawBG(GuiGraphics guiGraphics, int offsetX, int offsetY, int mouseX, int mouseY, float partialTick) {
        // 两张材质只去掉拼接处相邻的黑/白描边各 1px，面板边框与滚动条原封不动。
        guiGraphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + PART_HEIGHT, PANEL_COLOR);
        if (patternView) {
            guiGraphics.blit(PATTERN_ACCESS_TEXTURE,leftPos,topPos,0,47,STORAGE_DRAW_WIDTH,PART_HEIGHT,TEXTURE_SIZE,TEXTURE_SIZE);
            guiGraphics.pose().pushPose();
            guiGraphics.pose().translate(leftPos,topPos,0);
            patternAccessPanel.draw(guiGraphics,font,mouseX-leftPos,mouseY-topPos,patternSearchField.getValue());
            guiGraphics.pose().popPose();
        } else {
            guiGraphics.blit(STORAGE_TEXTURE, leftPos, topPos, 0, PART_SOURCE_Y, STORAGE_DRAW_WIDTH,
                    PART_HEIGHT, TEXTURE_SIZE, TEXTURE_SIZE);
        }
        // 右图顶边在第 48 行，比左图低一行；在标题留白处复用一行，两侧上下描边都能接上。
        guiGraphics.blit(MENU_TEXTURE, leftPos + MENU_DRAW_X, topPos, MENU_SOURCE_U, 48,
                MENU_SOURCE_WIDTH, 3, TEXTURE_SIZE, TEXTURE_SIZE);
        guiGraphics.blit(MENU_TEXTURE, leftPos + MENU_DRAW_X, topPos + 3, MENU_SOURCE_U, 50,
                MENU_SOURCE_WIDTH, PART_HEIGHT - 3, TEXTURE_SIZE, TEXTURE_SIZE);

        if (minecraft.player != null) {
            InventoryScreen.renderEntityInInventoryFollowsMouse(guiGraphics,
                    leftPos + MENU_ORIGIN_X + PREVIEW_X1, topPos + PREVIEW_Y1,
                    leftPos + MENU_ORIGIN_X + PREVIEW_X2, topPos + PREVIEW_Y2,
                    30, 0.0625F, mouseX, mouseY, minecraft.player);
        }

        workstation.draw(guiGraphics, mouseX, mouseY);
        renderEquipmentSlotIcons(guiGraphics);
        renderHoverHighlight(guiGraphics, mouseX, mouseY);
        if (!patternView) renderStoredEntries(guiGraphics);
        drawToolbarBackground(guiGraphics, leftPos, topPos, toolbarRows);
    }

    /** 装备槽用 AE2 浅色剪影图标，空白时也能看出部位。 */
    private void renderEquipmentSlotIcons(GuiGraphics guiGraphics) {
        for (int i = 0; i < equipmentSlots.size() && i < EQUIPMENT_SLOT_ICONS.length; i++) {
            Slot slot = equipmentSlots.get(i);
            guiGraphics.blit(EQUIPMENT_SLOT_ICONS[i], leftPos + slot.x, topPos + slot.y, 0, 0, 16, 16, 16, 16);
        }
        Slot offhand = menu.getOffhandSlot();
        if (!offhand.hasItem()) {
            guiGraphics.blit(OFFHAND_SLOT_ICON, leftPos + offhand.x, topPos + offhand.y, 0, 0, 16, 16, 16, 16);
        }
    }

    private static int toolbarHeight(int rows) {
        return 2 * TOOLBAR_Y_OFFSET + TOOLBAR_SPACING * (rows - 1) + TOOLBAR_BUTTON_HEIGHT + TOOLBAR_SHADOW_HEIGHT;
    }

    static void drawToolbarBackground(GuiGraphics guiGraphics, int leftPos, int topPos, int rows) {
        int x0 = leftPos + TOOLBAR_BAR_X;
        int x1 = leftPos + TOOLBAR_BAR_RIGHT;
        int y0 = topPos;
        int bottom = y0 + toolbarHeight(rows) - 1;
        int shadowTop = bottom - TOOLBAR_SHADOW_HEIGHT;
        guiGraphics.fill(x0 + 2, y0 + 2, x1, shadowTop - 1, PANEL_COLOR);
        guiGraphics.fill(x0, y0, x0 + 1, bottom, TOOLBAR_BORDER_DARK);
        guiGraphics.fill(x0 + 1, y0 + 1, x0 + 2, shadowTop, TOOLBAR_BORDER_LIGHT);
        guiGraphics.fill(x0, y0, x1, y0 + 1, TOOLBAR_BORDER_DARK);
        guiGraphics.fill(x0 + 1, y0 + 1, x1, y0 + 2, TOOLBAR_BORDER_LIGHT);
        guiGraphics.fill(x0 + 1, shadowTop - 1, x1, shadowTop, TOOLBAR_BORDER_LIGHT);
        // 左栏接缝处让主面板的竖向白线继续向下，两行阴影止于白线外侧。
        guiGraphics.fill(x0 + 1, shadowTop, x1 - 1, bottom, TOOLBAR_SHADOW);
        guiGraphics.fill(x0, bottom, x1 - 1, bottom + 1, TOOLBAR_BORDER_DARK);
    }

    private void renderStoredEntries(GuiGraphics guiGraphics) {
        for (int i = 0; i < VISIBLE_SLOTS; i++) {
            GridInventoryEntry entry = repo.get(i);
            if (entry == null || entry.getWhat() == null) {
                continue;
            }

            int x = leftPos + STORAGE_X + (i % COLUMNS) * SLOT_PITCH;
            int y = topPos + STORAGE_Y + (i / COLUMNS) * SLOT_PITCH;

            AEKeyRendering.drawInGui(minecraft, guiGraphics, x, y, entry.getWhat());
            long amount = entry.getStoredAmount();
            if (entry.isCraftable() && (amount == 0 || getSortDisplay() == ViewItems.CRAFTABLE)) {
                StackSizeRenderer.renderSizeLabel(guiGraphics, font, x, y, "+");
            } else {
                if (amount > 1) {
                    StackSizeRenderer.renderSizeLabel(guiGraphics, font, x, y,
                            entry.getWhat().formatAmount(amount, AmountFormat.SLOT));
                }
                if (entry.isCraftable()) {
                    StackSizeRenderer.renderSizeLabel(guiGraphics, font, x - 11, y - 11, "+", false);
                }
            }
        }
    }

    private void renderHoverHighlight(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        if (patternView) return;
        int index = getStorageIndexAt(mouseX, mouseY);
        if (index < 0) {
            return;
        }

        int x = leftPos + STORAGE_X + (index % COLUMNS) * SLOT_PITCH;
        int y = topPos + STORAGE_Y + (index / COLUMNS) * SLOT_PITCH;
        guiGraphics.fill(x, y, x + SLOT_SIZE, y + SLOT_SIZE, 0x66FFFFFF);
    }

    @Override
    public void drawFG(GuiGraphics guiGraphics, int offsetX, int offsetY, int mouseX, int mouseY) {
        // 两种视图共用 AE2 的任务计数；首次同步前的 -1 也显示为 0。
        int countX = craftingStatusButton.getX() - leftPos + (craftingStatusButton.getWidth() - 18) / 2;
        int countY = craftingStatusButton.getY() - topPos + (craftingStatusButton.getHeight() - 18) / 2;
        StackSizeRenderer.renderSizeLabel(guiGraphics, font, countX, countY,
                Integer.toString(Math.max(0, menu.activeCraftingJobs)));
        if (patternView) return;
        int titleWidth = font.width(title);
        int availableWidth = SEARCH_X - TITLE_X - 4;
        float scale = titleWidth > availableWidth ? (float) availableWidth / titleWidth : 1.0F;
        int titleY = SEARCH_Y + Math.round((SEARCH_HEIGHT - font.lineHeight * scale) / 2);
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(TITLE_X, titleY, 0);
        guiGraphics.pose().scale(scale, scale, 1);
        guiGraphics.drawString(font, title, 0, 0, 0x413F54, false);
        guiGraphics.pose().popPose();
    }

    @Override
    protected void renderTooltip(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        if (patternView && patternAccessPanel.tooltip(guiGraphics, mouseX, mouseY, leftPos, topPos)) return;
        if (workstation.tooltip(guiGraphics, mouseX, mouseY)) return;
        if (menu.isEncoding() && menu.getCarried().isEmpty() && menu.isProcessingPatternSlot(hoveredSlot)) {
            boolean hasItem = hoveredSlot.hasItem();
            var lines = hasItem ? new ArrayList<>(getTooltipFromContainerItem(hoveredSlot.getItem()))
                    : new ArrayList<Component>();
            if (hasItem) {
                var stack = GenericStack.fromItemStack(hoveredSlot.getItem());
                if (stack != null) lines.add(Tooltips.getAmountTooltip(ButtonToolTips.Amount, stack));
                lines.add(Tooltips.getSetAmountTooltip());
            }
            if (menu.getSlotSemantic(hoveredSlot) == SlotSemantics.PROCESSING_OUTPUTS) {
                lines.add(workstation.processingOutputPage());
                String role = hoveredSlot == menu.getProcessingOutputSlots()[0] ? "primary" : "secondary";
                lines.add(Component.translatable("gui.ae2.PatternEncoding." + role + "_processing_result_tooltip"));
            }
            if (!lines.isEmpty()) {
                drawTooltip(guiGraphics, mouseX, mouseY, lines);
                return;
            }
        }
        int index = patternView ? -1 : getStorageIndexAt(mouseX, mouseY);
        if (index >= 0) {
            GridInventoryEntry entry = repo.get(index);
            if (entry != null && entry.getWhat() != null) {
                guiGraphics.renderComponentTooltip(font, AEKeyRendering.getTooltip(entry.getWhat()), mouseX, mouseY);
                return;
            }
        }
        super.renderTooltip(guiGraphics, mouseX, mouseY);
    }

    @Override
    protected EmptyingAction getEmptyingAction(Slot slot, ItemStack carried) {
        if (menu.isEncoding() && menu.isProcessingPatternSlot(slot)) {
            var action = ContainerItemStrategies.getEmptyingAction(carried);
            if (action != null) return action;
        }
        return super.getEmptyingAction(slot, carried);
    }

    private void openKeyTypeSelection() {
        if (!menu.getClientKeyTypeSelection().keyTypes().isEmpty()) {
            switchToScreen(new ProjectorKeyTypeScreen(this));
        }
    }

    // 保留 AE2 的悬停贴图，但抵消其 1px 下沉，避免改变上下留白。
    private static void renderToolbarButton(GuiGraphics graphics, boolean hovered, Runnable render) {
        if (hovered) {
            graphics.pose().pushPose();
            graphics.pose().translate(0, -1, 0);
        }
        render.run();
        if (hovered) {
            graphics.pose().popPose();
        }
    }

    private static final class ToolbarToggleButton<T extends Enum<T>> extends SettingToggleButton<T> {
        private ToolbarToggleButton(Setting<T> setting, T value, Predicate<T> valid, IHandler<SettingToggleButton<T>> onPress) {
            super(setting, value, valid, onPress);
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            renderToolbarButton(graphics, isHovered(), () -> super.renderWidget(graphics, mouseX, mouseY, partialTick));
        }
    }

    private final class TypeFilterButton extends IconButton {

        private TypeFilterButton() {
            super(button -> openKeyTypeSelection());
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            renderToolbarButton(graphics, isHovered(), () -> super.renderWidget(graphics, mouseX, mouseY, partialTick));
        }

        @Override
        protected Icon getIcon() {
            return Icon.TYPE_FILTER_ALL;
        }

        @Override
        public List<Component> getTooltipMessage() {
            String enabled = menu.getClientKeyTypeSelection().enabledSet().stream()
                    .map(type -> type.getDescription().getString())
                    .collect(Collectors.joining(", "));
            return List.of(GuiText.ConfigureVisibleTypes.text(), Component.literal(enabled));
        }
    }

    @Override
    protected void slotClicked(Slot slot, int slotIdx, int mouseButton, ClickType clickType) {
        if (patternView && clickType == ClickType.QUICK_MOVE && slot != null && menu.isPlayerSideSlot(slot)) {
            patternAccessPanel.shiftClick(slot.index);
            return;
        }
        super.slotClicked(slot,slotIdx,mouseButton,clickType);
    }

    private boolean mouseXWithinPattern(double mouseX, double mouseY) {
        return mouseX >= leftPos + PatternAccessPanel.LEFT
                && mouseX < leftPos + PatternAccessPanel.LEFT + PatternAccessPanel.WIDTH
                && mouseY >= topPos + PatternAccessPanel.TOP
                && mouseY < topPos + PatternAccessPanel.TOP + PatternAccessPanel.HEIGHT;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        syncWorkstation();
        if (getFocused() == workstation.nameField() && !workstation.nameField().isMouseOver(mouseX, mouseY)) {
            setFocused(null);
        }
        if (isOverViewButtons(mouseX, mouseY)) return super.mouseClicked(mouseX, mouseY, button);
        if (patternView && button == 1 && patternSearchField.isMouseOver(mouseX, mouseY)) {
            patternSearchField.setValue("");
            return true;
        }
        if (patternView && mouseXWithinPattern(mouseX, mouseY)) {
            patternAccessPanel.click(mouseX - leftPos, mouseY - topPos, button);
            return true;
        }
        if (workstation.click(mouseX, mouseY, button)) {
            setFocused(null);
            workstationPress = button;
            return true;
        }
        if (menu.isEncoding() && minecraft.options.keyPickItem.matchesMouse(button)) {
            for (Slot slot : menu.slots) {
                if (slot.isActive() && isHovering(slot, mouseX, mouseY) && menu.canModifyAmountForSlot(slot)) {
                    var stack = GenericStack.fromItemStack(slot.getItem());
                    if (stack != null) {
                        switchToScreen(new PatternEncodingPanel.AmountScreen(this, slot, stack));
                        return true;
                    }
                }
            }
        }
        int index = patternView ? -1 : getStorageIndexAt(mouseX, mouseY);
        if (index >= 0) {
            handleStorageClick(index, button);
            return true;
        }

        boolean handled = super.mouseClicked(mouseX, mouseY, button);
        var target = getFocused();
        if (handled && workstation.ownsFocus(target) && target.isMouseOver(mouseX, mouseY)) workstationPress = button;
        return handled;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (patternAccessPanel.drag(mouseX - leftPos, mouseY - topPos, button)) return true;
        if (button == workstationPress) {
            workstation.drag(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (patternAccessPanel.release(button)) return true;
        if (button == workstationPress) {
            workstationPress = -1;
            workstation.release();
            setDragging(false);
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        syncWorkstation();
        EditBox name = workstation.nameField();
        if (name.canConsumeInput() && keyCode != GLFW.GLFW_KEY_ESCAPE && keyCode != GLFW.GLFW_KEY_TAB) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) setFocused(null);
            else name.keyPressed(keyCode, scanCode, modifiers);
            // 字符稍后由 charTyped 输入；不让 E、Q 和数字键先落到容器快捷键上。
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void handleStorageClick(int index, int button) {
        GridInventoryEntry entry = repo.get(index);
        if (minecraft.options.keyPickItem.matchesMouse(button)) {
            if (entry != null && entry.isCraftable()) menu.handleInteraction(entry.getSerial(), InventoryAction.AUTO_CRAFT);
            else if (entry != null && menu.getPlayer().getAbilities().instabuild) {
                menu.handleInteraction(entry.getSerial(), InventoryAction.CREATIVE_DUPLICATE);
            }
            return;
        }
        if (button != 0 && button != 1) return;
        if (entry == null || entry.getWhat() == null) {
            // 空格子上点击且手上有物品：交给 AE2 处理「放入网络」。
            if (!menu.getCarried().isEmpty()) {
                menu.handleInteraction(-1L, button == 1
                        ? InventoryAction.SPLIT_OR_PLACE_SINGLE
                        : InventoryAction.PICKUP_OR_SET_DOWN);
            }
            return;
        }

        InventoryAction action;
        if (hasShiftDown()) {
            action = button == 1 ? InventoryAction.PICKUP_SINGLE : InventoryAction.SHIFT_CLICK;
        } else if (button == 0 && menu.getCarried().isEmpty() && entry.isCraftable()
                && (entry.getStoredAmount() == 0 || getSortDisplay() == ViewItems.CRAFTABLE)) {
            action = InventoryAction.AUTO_CRAFT;
        } else if (button == 1) {
            action = InventoryAction.SPLIT_OR_PLACE_SINGLE;
        } else {
            action = InventoryAction.PICKUP_OR_SET_DOWN;
        }
        menu.handleInteraction(entry.getSerial(), action);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        syncWorkstation();
        if (patternView && mouseXWithinPattern(mouseX, mouseY) && patternAccessPanel.scroll(scrollY)) return true;
        if (workstation.scroll(mouseX, mouseY, scrollY)) {
            if (menu.isEncoding()) hoveredSlot = null;
            return true;
        }
        if (patternView) return super.mouseScrolled(mouseX,mouseY,scrollX,scrollY);
        int x = Mth.floor(mouseX - leftPos);
        int y = Mth.floor(mouseY - topPos);
        if (scrollY != 0 && x >= STORAGE_X - 1 && x < STORAGE_X + COLUMNS * SLOT_PITCH - 1
                && y >= STORAGE_Y - 1 && y < STORAGE_Y + ROWS * SLOT_PITCH - 1
                && scrollbar.onMouseWheel(new Point(x, y), scrollY)) {
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void updateScrollbar() {
        scrollbar.setRange(0, getMaxScroll(), 1);
    }

    private int getMaxScroll() {
        // 置顶条目独占一整行，不能和最后一行普通条目一起取整。
        int pinnedCount = repo.getPinnedEntries().size();
        int regularRows = Mth.positiveCeilDiv(repo.size() - pinnedCount, COLUMNS);
        return Math.max(0, regularRows + (pinnedCount > 0 ? 1 : 0) - ROWS);
    }

    /** 返回鼠标命中的存储格索引（按当前可见行列），未命中返回 -1。 */
    private int getStorageIndexAt(double mouseX, double mouseY) {
        double relativeX = mouseX - leftPos - STORAGE_X;
        double relativeY = mouseY - topPos - STORAGE_Y;
        if (relativeX < 0 || relativeY < 0) {
            return -1;
        }

        int column = (int) (relativeX / SLOT_PITCH);
        int row = (int) (relativeY / SLOT_PITCH);
        if (column >= COLUMNS || row >= ROWS) {
            return -1;
        }
        if (relativeX - column * SLOT_PITCH > SLOT_SIZE || relativeY - row * SLOT_PITCH > SLOT_SIZE) {
            return -1;
        }

        return row * COLUMNS + column;
    }
}
