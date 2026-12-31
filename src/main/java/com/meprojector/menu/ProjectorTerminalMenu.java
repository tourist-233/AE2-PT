package com.meprojector.menu;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.meprojector.blockentity.MeProjectorBlockEntity;
import com.meprojector.client.ClientPatternList;
import com.meprojector.network.ClientboundPatternListPayload;
import com.meprojector.network.ServerboundCraftingTransferPayload;
import com.meprojector.network.ServerboundPatternDraftPayload;
import com.meprojector.server.ProjectorTracker;
import appeng.api.util.KeyTypeSelection;
import appeng.helpers.ICraftingGridMenu.AutoCraftEntry;
import appeng.api.storage.StorageHelper;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.blockentity.crafting.IMolecularAssemblerSupportedPattern;
import appeng.core.definitions.AEBlocks;
import appeng.api.implementations.blockentities.PatternContainerGroup;
import appeng.api.config.ShowPatternProviders;
import appeng.helpers.patternprovider.PatternContainer;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.api.config.Settings;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.util.ConfigInventory;
import appeng.util.inv.PlayerInternalInventory;
import appeng.helpers.InventoryAction;
import appeng.menu.SlotSemantic;
import appeng.menu.SlotSemantics;
import appeng.menu.slot.AppEngSlot;
import appeng.menu.guisync.GuiSync;
import appeng.menu.implementations.MenuTypeBuilder;
import appeng.menu.me.common.MEStorageMenu;
import appeng.menu.me.crafting.CraftConfirmMenu;
import appeng.menu.me.items.PatternEncodingTermMenu;
import appeng.parts.encoding.EncodingMode;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 投影仪终端的菜单：ME 存储 + 玩家装备/背包，界面由 {@link com.meprojector.client.ProjectorTerminalScreen} 自绘。
 * 存储行的交互沿用 {@link MEStorageMenu#handleInteraction}（按物品序列号操作，不依赖槽位）。
 */
public class ProjectorTerminalMenu extends PatternEncodingTermMenu {

    public static final MenuType<ProjectorTerminalMenu> TYPE = MenuTypeBuilder
            .create(ProjectorTerminalMenu::create, MeProjectorBlockEntity.class)
            .withMenuTitle(host -> Component.translatable("gui.meprojector.projector_terminal"))
            .build("projector_terminal");

    private static final String MODE_ACTION = "ProjectorWorkstation";
    private static final String PATTERN_VIEW_ACTION = "ProjectorPatternView";
    private static final String INSERT_PATTERN_ACTION = "ProjectorInsertPattern";
    private static final int PROVIDER_INTERVAL = 10;
    // 仅共享本 tick 同一网络的机器列表，筛选、槽位与操作仍按菜单实时读取。
    private static final Map<IGrid, List<PatternContainer>> PROVIDER_CACHE = new IdentityHashMap<>();
    private boolean patternView;
    private long lastProviderTick = Long.MIN_VALUE;
    private ShowPatternProviders lastFilter;
    private static final String RENAME_ACTION = "ProjectorRename";
    private static final String STONE_ACTION = "ProjectorStoneRecipe";
    private static final String INPUTS_TO_ME_ACTION = "ProjectorInputsToME";
    private static final String INPUTS_TO_INVENTORY_ACTION = "ProjectorInputsToInventory";
    private static final String WORKSTATION_MODE_TAG = "meprojector:workstation_mode";
    private static final String PREVIOUS_WORKSTATION_TAG = "meprojector:previous_workstation";
    @GuiSync(113) public WorkstationMode previousWorkstation = WorkstationMode.CRAFTING;
    @GuiSync(114) public ShowPatternProviders shownProviders = ShowPatternProviders.VISIBLE;
    private final Map<PatternContainer, ProviderTracker> patternProviders = new IdentityHashMap<>();
    private final Map<Long, ProviderTracker> providersById = new HashMap<>();
    private final Set<PatternContainer> pinnedProviders = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Slot> hiddenSlots = Collections.newSetFromMap(new IdentityHashMap<>());
    private final ClientPatternList clientPatterns = new ClientPatternList();
    private long nextProviderId;
    private final EmbeddedWorkstations workstations;
    private WorkstationReturn confirmation;
    private final PlayerTerminalState personal;
    private final MeProjectorBlockEntity device;
    private final Slot offhandSlot;
    @GuiSync(110) public WorkstationMode workstationMode = WorkstationMode.CRAFTING;
    @GuiSync(111) public int anvilCost;
    @GuiSync(112) public ResourceLocation selectedStoneRecipe;

    /** 投影仪终端自绘界面会摆放的槽位语义；名单之外的槽位属于被禁用的面板或附属模组，统一移出屏幕。 */
    private static final Set<SlotSemantic> OWNED_SLOT_SEMANTICS = Set.of(
            SlotSemantics.PLAYER_INVENTORY, SlotSemantics.PLAYER_HOTBAR,
            SlotSemantics.BLANK_PATTERN, SlotSemantics.ENCODED_PATTERN,
            SlotSemantics.CRAFTING_GRID, SlotSemantics.CRAFTING_RESULT,
            SlotSemantics.PROCESSING_INPUTS, SlotSemantics.PROCESSING_OUTPUTS,
            SlotSemantics.STONECUTTING_INPUT,
            SlotSemantics.SMITHING_TABLE_TEMPLATE, SlotSemantics.SMITHING_TABLE_BASE,
            SlotSemantics.SMITHING_TABLE_ADDITION);

    static ProjectorTerminalMenu create(int id, Inventory inventory, MeProjectorBlockEntity device) {
        var state = new PlayerTerminalState(inventory.player, device);
        return device.withMenuState(state, () -> new ProjectorTerminalMenu(id, inventory, device, state));
    }

    private ProjectorTerminalMenu(int id, Inventory playerInventory, MeProjectorBlockEntity host, PlayerTerminalState state) {
        // 所有槽位的最终位置由屏幕按材质图片重排，这里只负责登记。
        super(TYPE, id, playerInventory, host, false);
        personal = state;
        device = host;

        Player player = playerInventory.player;
        if (isServerSide()) {
            CompoundTag preferences = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
            String savedMode = preferences.getString(WORKSTATION_MODE_TAG);
            String previous = preferences.getString(PREVIOUS_WORKSTATION_TAG);
            for (WorkstationMode mode : WorkstationMode.values()) {
                if (mode.name().equals(savedMode)) {
                    workstationMode = mode;
                }
                if (mode != WorkstationMode.ENCODING && mode.name().equals(previous)) previousWorkstation = mode;
            }
        }
        // 包装原版槽，避免 addSlot 改写玩家 inventoryMenu 的槽号。
        for (int index = 5; index <= 8; index++) {
            addSlot(new EquipmentItemSlot(player.inventoryMenu.getSlot(index)));
        }
        offhandSlot = addSlot(new EquipmentItemSlot(player.inventoryMenu.getSlot(45)));

        createPlayerInventorySlots(playerInventory);
        var access = isServerSide() ? ContainerLevelAccess.create(player.level(), getBlockEntity().getBlockPos())
                : ContainerLevelAccess.NULL;
        workstations = new EmbeddedWorkstations(playerInventory, access, this::getWorkstationMode, this::addSlot);
        hideForeignSlots();
        registerClientAction(MODE_ACTION, WorkstationMode.class, this::selectWorkstation);
        registerClientAction(PATTERN_VIEW_ACTION, Boolean.class, value -> setPatternView(Boolean.TRUE.equals(value)));
        registerClientAction("ProjectorPatternClick", PatternClick.class, click -> {
            if (click != null) clickPattern(click.providerId(), click.slot(), click.action());
        });
        registerClientAction(INSERT_PATTERN_ACTION, PatternInsert.class, insert -> {
            if (insert != null) insertPattern(insert.providerId(), insert.single());
        });
        registerClientAction("ProjectorShownProviders", ShowPatternProviders.class, this::setShownProviders);
        registerClientAction("ProjectorPatternQuickMove", PatternQuickMove.class, this::quickMovePattern);
        registerClientAction(RENAME_ACTION, String.class, this::renameAnvilItem);
        registerClientAction(INPUTS_TO_ME_ACTION, WorkstationMode.class, mode -> transferWorkstationInputs(mode, true));
        registerClientAction(INPUTS_TO_INVENTORY_ACTION, WorkstationMode.class, mode -> transferWorkstationInputs(mode, false));
        registerClientAction(STONE_ACTION, String.class, idText -> {
            if (idText != null) selectStonecutterRecipe(ResourceLocation.tryParse(idText));
        });
    }

    /**
     * 投影仪终端不提供升级卡/工具箱面板，界面也是完全自绘的。
     * AE2 自己的 UPGRADE、TOOLBOX 槽只保留槽号和库存；像 Myotus 这类附属会在 MEStorageMenu 构造时
     * 追加自定义语义的槽位（如 MYO_UPGRADE_SLOT），它们不在 {@link #OWNED_SLOT_SEMANTICS} 里，
     * 默认停在 (0,0)，会盖在界面左上角（整合包里“多出来的升级槽”）。这里把所有不属于本界面的槽位
     * 移出屏幕并停用。库存归工具或设备所有，打开菜单不得取出或退还其中的物品。
     */
    private void hideForeignSlots() {
        for (Slot slot : slots) {
            if (slot instanceof EmbeddedWorkstations.WorkSlot || slot instanceof EquipmentItemSlot) continue;
            if (OWNED_SLOT_SEMANTICS.contains(getSlotSemantic(slot))) continue;
            hiddenSlots.add(slot);
            slot.x = -10000;
            slot.y = -10000;
            if (slot instanceof AppEngSlot aeSlot) aeSlot.setSlotEnabled(false);
        }
    }

    // 附属模组的普通 Slot 不一定支持 setSlotEnabled，服务端也要拒绝按槽号访问。
    private boolean canUseSlot(Slot slot) {
        return !hiddenSlots.contains(slot) && (!isEncodingSlot(slot) || canUseEncodingSlot(slot));
    }

    private boolean blockedSlot(int index) {
        return index >= 0 && index < slots.size() && !canUseSlot(getSlot(index));
    }

    public WorkstationMode getWorkstationMode() { return workstationMode; }

    public List<Slot> getWorkstationSlots(WorkstationMode mode) {
        return mode == WorkstationMode.ENCODING ? List.of() : workstations.slots(mode);
    }

    public Slot getOffhandSlot() { return offhandSlot; }

    public boolean isEncoding() {
        return workstationMode == WorkstationMode.ENCODING;
    }

    public boolean isEncodingSlot(Slot slot) {
        var semantic = getSlotSemantic(slot);
        return semantic == SlotSemantics.BLANK_PATTERN || semantic == SlotSemantics.ENCODED_PATTERN
                || semantic == SlotSemantics.CRAFTING_GRID || semantic == SlotSemantics.CRAFTING_RESULT
                || semantic == SlotSemantics.PROCESSING_INPUTS || semantic == SlotSemantics.PROCESSING_OUTPUTS
                || semantic == SlotSemantics.SMITHING_TABLE_TEMPLATE || semantic == SlotSemantics.SMITHING_TABLE_BASE
                || semantic == SlotSemantics.SMITHING_TABLE_ADDITION || semantic == SlotSemantics.STONECUTTING_INPUT;
    }

    private boolean canUseEncodingSlot(Slot slot) {
        if (!isEncoding() || !stillValid(getPlayer())) return false;
        var semantic = getSlotSemantic(slot);
        if (semantic == SlotSemantics.BLANK_PATTERN || semantic == SlotSemantics.ENCODED_PATTERN) return true;
        EncodingMode mode = isClientSide() ? getMode() : personal.getLogic().getMode();
        return switch (mode) {
            case CRAFTING -> semantic == SlotSemantics.CRAFTING_GRID;
            case PROCESSING -> semantic == SlotSemantics.PROCESSING_INPUTS || semantic == SlotSemantics.PROCESSING_OUTPUTS;
            case SMITHING_TABLE -> semantic == SlotSemantics.SMITHING_TABLE_TEMPLATE
                    || semantic == SlotSemantics.SMITHING_TABLE_BASE || semantic == SlotSemantics.SMITHING_TABLE_ADDITION;
            case STONECUTTING -> semantic == SlotSemantics.STONECUTTING_INPUT;
        };
    }

    @Override
    public void encode() {
        if (!isEncoding() || !stillValid(getPlayer())) return;
        if (isServerSide()) {
            if (!personal.canEncode()) {
                getPlayer().displayClientMessage(Component.translatable("gui.meprojector.pattern_occupied"), true);
                return;
            }
            refreshEncodingSettings();
        }
        super.encode();
    }

    @Override
    public void onSlotChange(Slot slot) {
        if (isServerSide() && getSlotSemantic(slot) == SlotSemantics.ENCODED_PATTERN) {
            personal.onPatternInserted(device.deviceEncoding());
        }
        super.onSlotChange(slot);
    }

    @Override
    public KeyTypeSelection getServerKeyTypeSelection() {
        return personal.types();
    }

    public void applyPatternDraft(ServerboundPatternDraftPayload draft) {
        if (isClientSide() || draft.containerId() != containerId || !stillValid(getPlayer())) return;

        var logic = personal.getLogic();
        var inputs = draft.inputs().stream().map(GenericStack::fromItemStack).toList();
        var outputs = draft.outputs().stream().map(GenericStack::fromItemStack).toList();
        boolean processing = draft.mode() == EncodingMode.PROCESSING;
        int maxInputs = switch (draft.mode()) {
            case CRAFTING -> 9;
            case PROCESSING -> logic.getEncodedInputInv().size();
            case SMITHING_TABLE -> 3;
            case STONECUTTING -> 1;
        };
        if (inputs.size() > maxInputs || inputs.stream().noneMatch(stack -> stack != null)
                || outputs.size() > logic.getEncodedOutputInv().size()) return;
        if (processing) {
            if (outputs.isEmpty() || outputs.getFirst() == null) return;
            if (inputs.stream().anyMatch(stack -> stack != null && stack.amount() <= 0)
                    || outputs.stream().anyMatch(stack -> stack != null && stack.amount() <= 0)) return;
        } else if (!outputs.isEmpty() || inputs.stream().anyMatch(stack -> stack != null && !(stack.what() instanceof AEItemKey))) {
            return;
        }

        if (draft.mode() == EncodingMode.STONECUTTING) {
            if (draft.stoneRecipe().isEmpty() || !(inputs.getFirst().what() instanceof AEItemKey item)) return;
            var level = getPlayer().level();
            // 按 ID 查找，避免 getRecipeFor 在指定配方不匹配时返回同原料的其他配方。
            var recipe = level.getRecipeManager().byKey(draft.stoneRecipe().get()).orElse(null);
            if (recipe == null || !(recipe.value() instanceof StonecutterRecipe stoneRecipe)
                    || !stoneRecipe.matches(new SingleRecipeInput(item.toStack()), level)) return;
        } else if (draft.stoneRecipe().isPresent()) return;

        // 模式和虚拟格一起提交，避免切换子模式时把接下来的样板输入误判为隐藏槽操作。
        logic.setMode(draft.mode());
        writeDraft(logic.getEncodedInputInv(), inputs);
        writeDraft(logic.getEncodedOutputInv(), outputs);
        logic.setStonecuttingRecipeId(draft.stoneRecipe().orElse(null));
        if (isEncoding()) broadcastChanges();
        else selectWorkstation(WorkstationMode.ENCODING);
    }

    private static void writeDraft(ConfigInventory inventory, List<GenericStack> stacks) {
        inventory.beginBatch();
        try {
            for (int i = 0; i < inventory.size(); i++) {
                inventory.setStack(i, i < stacks.size() ? stacks.get(i) : null);
            }
        } finally {
            inventory.endBatch();
        }
    }

    private void refreshEncodingSettings() {
        var logic = personal.getLogic();
        mode = logic.getMode();
        substitute = logic.isSubstitution();
        substituteFluids = logic.isFluidSubstitution();
        stonecuttingRecipeId = logic.getStonecuttingRecipeId();
    }

    @Override
    public void clear() {
        if (isEncoding() && stillValid(getPlayer())) super.clear();
    }

    @Override
    public void cycleProcessingOutput() {
        if (!isEncoding() || !stillValid(getPlayer())) return;
        if (isServerSide()) refreshEncodingSettings();
        super.cycleProcessingOutput();
    }

    @Override
    public boolean isValidForSlot(Slot slot, ItemStack stack) {
        return canUseSlot(slot) && super.isValidForSlot(slot, stack);
    }

    @Override
    public boolean canDragTo(Slot slot) {
        return canUseSlot(slot) && super.canDragTo(slot);
    }

    @Override
    public void setFilter(int index, ItemStack stack) {
        if (blockedSlot(index)) return;
        super.setFilter(index, stack);
    }

    @Override
    public void doAction(ServerPlayer player, InventoryAction action, int slot, long id) {
        if (blockedSlot(slot)) return;
        super.doAction(player, action, slot, id);
    }

    @Override
    public void swapSlotContents(int first, int second) {
        if (first < 0 || second < 0 || first >= slots.size() || second >= slots.size()) return;
        Slot firstSlot = getSlot(first);
        Slot secondSlot = getSlot(second);
        // AE2 的直接换位不会走真实工作台的点击校验或结果取出逻辑。
        if (hiddenSlots.contains(firstSlot) || hiddenSlots.contains(secondSlot)
                || isEncodingSlot(firstSlot) || isEncodingSlot(secondSlot)
                || firstSlot instanceof EmbeddedWorkstations.WorkSlot || secondSlot instanceof EmbeddedWorkstations.WorkSlot) return;
        super.swapSlotContents(first, second);
    }

    public void selectWorkstation(WorkstationMode mode) {
        if (mode == null || mode == workstationMode) return;
        if (isClientSide()) {
            sendClientAction(MODE_ACTION, mode);
        } else if (stillValid(getPlayer())) {
            resetQuickCraft();
            if (!isEncoding()) {
                previousWorkstation = workstationMode;
                workstations.release(workstationMode, getPlayer());
            }
            workstationMode = mode;
            CompoundTag persistentData = getPlayer().getPersistentData();
            CompoundTag preferences = persistentData.getCompound(Player.PERSISTED_NBT_TAG);
            preferences.putString(WORKSTATION_MODE_TAG, mode.name());
            if (isEncoding()) preferences.putString(PREVIOUS_WORKSTATION_TAG, previousWorkstation.name());
            persistentData.put(Player.PERSISTED_NBT_TAG, preferences);
            broadcastChanges();
        }
    }

    public void transferCraftingRecipe(ServerboundCraftingTransferPayload request) {
        if (!(getPlayer() instanceof ServerPlayer player) || player.containerMenu != this || !stillValid(player)) return;
        var requestedMode = request.mode();
        var recipeId = request.recipeId().orElse(null);
        var anvil = request.anvilInputs().orElse(null);
        ProjectorCraftingTransfer.RecipeInputs inputs = null;
        if (requestedMode == WorkstationMode.ANVIL) {
            if (recipeId != null || anvil == null) return;
        } else {
            if (recipeId == null || anvil != null) return;
            inputs = ProjectorCraftingTransfer.resolveInputs(player.serverLevel(), recipeId, requestedMode);
            if (inputs == null) return;
        }

        if (anvil == null) {
            selectWorkstation(requestedMode);
            if (workstationMode != requestedMode || !stillValid(player)) return;
        }
        // 首次广播前 AE2 的菜单连接状态可能尚未同步，取料以此刻的服务端节点为准。
        var node = getGridNode();
        var grid = node != null && node.isActive() ? node.getGrid() : null;
        // 不实现 ICraftingGridMenu，避免 AE2 通用转移包用客户端模板写入真实格。
        var workSlots = workstations.slots(requestedMode);
        var entries = anvil != null
                ? ProjectorCraftingTransfer.fillAnvil(this, workSlots, anvil, grid, energySource, request.craftMissing())
                : ProjectorCraftingTransfer.fill(this, workSlots, inputs, grid, energySource, request.craftMissing());
        if (requestedMode == WorkstationMode.STONECUTTING) selectStonecutterRecipe(recipeId);
        broadcastChanges();
        if (!entries.isEmpty()) openConfirmation(player, entries);
    }

    void openConfirmation(ServerPlayer player, List<AutoCraftEntry> entries) {
        confirmation = new WorkstationReturn(this);
        try {
            CraftConfirmMenu.openWithCraftingList(getActionHost(), player, getLocator(), entries);
            confirmation.remember(player);
        } finally {
            confirmation = null;
        }
    }

    public void transferWorkstationInputs(WorkstationMode mode, boolean toNetwork) {
        if (mode != workstationMode || isEncoding()) return;
        if (isClientSide()) {
            sendClientAction(toNetwork ? INPUTS_TO_ME_ACTION : INPUTS_TO_INVENTORY_ACTION, mode);
            return;
        }

        Player player = getPlayer();
        if (!stillValid(player) || (toNetwork && !canInteractWithGrid())) return;

        for (Slot slot : workstations.slots(mode)) {
            var input = (EmbeddedWorkstations.WorkSlot) slot;
            if (input.result || !input.hasItem() || !input.mayPickup(player)) continue;
            if (toNetwork) {
                ItemStack stack = input.getItem();
                int moved = transferStackToMenu(stack.copy());
                // 只扣除 ME 实际接收的数量，并通过槽位写回触发配方重算。
                if (moved > 0) input.setByPlayer(stack.copyWithCount(stack.getCount() - moved));
            } else {
                workstations.quickMove(player, input);
            }
        }
        broadcastChanges();
    }

    public int getAnvilCost() { return isClientSide() ? anvilCost : workstations.anvil.getCost(); }

    public void renameAnvilItem(String text) {
        if (workstationMode != WorkstationMode.ANVIL || text == null || text.length() > AnvilMenu.MAX_NAME_LENGTH) return;
        if (isClientSide()) {
            sendClientAction(RENAME_ACTION, text);
        } else if (stillValid(getPlayer()) && workstations.anvil.getSlot(0).hasItem()) {
            workstations.anvil.setItemName(text);
        }
    }

    public List<RecipeHolder<StonecutterRecipe>> getStonecutterRecipes() { return workstations.stonecutter.getRecipes(); }

    public int getSelectedStonecutterRecipe() {
        if (isServerSide()) return workstations.stonecutter.getSelectedRecipeIndex();
        return indexOfStoneRecipe(selectedStoneRecipe);
    }

    private int indexOfStoneRecipe(ResourceLocation id) {
        if (id != null) {
            var recipes = getStonecutterRecipes();
            for (int i = 0; i < recipes.size(); i++) if (id.equals(recipes.get(i).id())) return i;
        }
        return -1;
    }

    public void selectStonecutterRecipe(ResourceLocation id) {
        if (workstationMode != WorkstationMode.STONECUTTING || id == null) return;
        if (isClientSide()) {
            sendClientAction(STONE_ACTION, id.toString());
        } else if (stillValid(getPlayer())) {
            int index = indexOfStoneRecipe(id);
            if (index >= 0) workstations.stonecutter.clickMenuButton(getPlayer(), index);
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return super.stillValid(player) && (isClientSide() || (getBlockEntity() instanceof MeProjectorBlockEntity projector
                && !projector.isRemoved() && projector.getLevel() == player.level() && projector.isOperational()
                && projector.getBlockPos().distSqr(player.blockPosition()) <= ProjectorTracker.RANGE * ProjectorTracker.RANGE));
    }

    @Override
    public void broadcastChanges() {
        if (isServerSide()) {
            shownProviders = personal.shown();
            // 原版菜单在发送同步后才读编码配置，先读一次让本次同步拿到最新值。
            refreshEncodingSettings();
            anvilCost = workstationMode == WorkstationMode.ANVIL ? workstations.anvil.getCost() : 0;
            int selected = workstations.stonecutter.getSelectedRecipeIndex();
            var recipes = getStonecutterRecipes();
            selectedStoneRecipe = selected >= 0 && selected < recipes.size() ? recipes.get(selected).id() : null;
        }
        device.withMenuState(personal, () -> {
            super.broadcastChanges();
            return null;
        });
        personal.flush();
        if (isServerSide() && patternView) {
            long tick = getPlayer().level().getGameTime();
            if (lastFilter != shownProviders || (tick % PROVIDER_INTERVAL == 0 && lastProviderTick != tick)) {
                lastFilter = shownProviders;
                lastProviderTick = tick;
                syncPatternProviders();
            }
        }
    }

    public void setPatternView(boolean selected) {
        if (patternView == selected) return;
        patternView = selected;
        if (isClientSide()) {
            clientPatterns.clear();
            sendClientAction(PATTERN_VIEW_ACTION, selected);
        } else if (selected) {
            // 服务端按发送顺序标记新视图，快速切换时丢弃上一次排队中的快照。
            sendPatternUpdate(ClientboundPatternListPayload.RESET_VIEW, Optional.empty());
            lastFilter = null;
            broadcastChanges();
        } else {
            patternProviders.clear();
            providersById.clear();
            pinnedProviders.clear();
        }
    }

    public static void clearProviderCache() {
        PROVIDER_CACHE.clear();
    }

    private static List<PatternContainer> scanProviders(IGrid grid) {
        var providers = new ArrayList<PatternContainer>();
        for (Class<?> type : grid.getMachineClasses()) {
            if (PatternContainer.class.isAssignableFrom(type)) {
                for (var provider : grid.getActiveMachines(type.asSubclass(PatternContainer.class))) {
                    providers.add(provider);
                }
            }
        }
        return providers;
    }

    public List<ClientboundPatternListPayload.Provider> getClientPatternProviders() {
        return clientPatterns.providers();
    }

    public void updateClientPatternProviders(ClientboundPatternListPayload payload) {
        if (isClientSide() && patternView && payload.containerId() == containerId) clientPatterns.update(payload);
    }

    @Override
    protected void handleNetworkInteraction(ServerPlayer player, AEKey key, InventoryAction action) {
        if (action == InventoryAction.AUTO_CRAFT) {
            var grid = activeGrid();
            if (!stillValid(player) || grid == null || key == null || !grid.getCraftingService().isCraftable(key)) return;
        }
        super.handleNetworkInteraction(player, key, action);
    }

    private IGrid activeGrid() {
        var node = getGridNode();
        return node != null && node.isActive() ? node.getGrid() : null;
    }

    private void syncPatternProviders() {
        var grid = stillValid(getPlayer()) ? activeGrid() : null;
        if (shownProviders != ShowPatternProviders.NOT_FULL || grid == null) pinnedProviders.clear();
        Set<PatternContainer> visible = Collections.newSetFromMap(new IdentityHashMap<>());
        if (grid != null) {
            for (var provider : PROVIDER_CACHE.computeIfAbsent(grid, ProjectorTerminalMenu::scanProviders)) {
                if (provider.getGrid() != grid || !isPatternProviderVisible(provider)) continue;
                visible.add(provider);
                if (shownProviders == ShowPatternProviders.NOT_FULL) pinnedProviders.add(provider);
                var tracker = patternProviders.computeIfAbsent(provider, container -> {
                    var created = new ProviderTracker(container, nextProviderId++);
                    providersById.put(created.id, created);
                    return created;
                });
                refreshProvider(tracker);
            }
        }
        pinnedProviders.retainAll(visible);
        patternProviders.entrySet().removeIf(entry -> {
            if (visible.contains(entry.getKey())) return false;
            long id = entry.getValue().id;
            providersById.remove(id);
            sendPatternUpdate(id, Optional.empty());
            return true;
        });
    }

    private void refreshProvider(ProviderTracker tracker) {
        if (tracker.refresh(tracker.container)) sendPatternUpdate(tracker.id, Optional.of(tracker.snapshot));
    }

    private void sendPatternUpdate(long id, Optional<ClientboundPatternListPayload.Provider> provider) {
        PacketDistributor.sendToPlayer((ServerPlayer) getPlayer(), new ClientboundPatternListPayload(containerId, id, provider));
    }

    private boolean isPatternProviderVisible(PatternContainer provider) {
        return switch (shownProviders) {
            case ALL -> true;
            case VISIBLE -> provider.isVisibleInTerminal();
            // 已显示的提供器装满后仍留在列表，避免最后一张插入后行突然跳走。
            case NOT_FULL -> provider.isVisibleInTerminal() && (pinnedProviders.contains(provider)
                    || hasEmptyPatternSlot(provider.getTerminalPatternInventory()));
        };
    }

    private static boolean hasEmptyPatternSlot(InternalInventory inventory) {
        for (int i = 0; i < inventory.size(); i++) if (inventory.getStackInSlot(i).isEmpty()) return true;
        return false;
    }

    private boolean isPatternProviderAccessible(PatternContainer provider, IGrid grid) {
        return grid != null && provider.getGrid() == grid && grid.getActiveMachines(provider.getClass()).contains(provider)
                && isPatternProviderVisible(provider);
    }

    public void setShownProviders(ShowPatternProviders value) {
        if (value == null) return;
        if (isClientSide()) sendClientAction("ProjectorShownProviders", value);
        else if (stillValid(getPlayer())) {
            personal.setShown(value);
            broadcastChanges();
        }
    }

    /** 汇总格只表达插入意图，绝不按客户端快照中的槽号取出或交换。 */
    public void insertPattern(long id, boolean single) {
        if (isClientSide()) {
            sendClientAction(INSERT_PATTERN_ACTION, new PatternInsert(id, single));
            return;
        }
        if (!stillValid(getPlayer())) return;
        var tracker = tracker(id);
        if (tracker == null) return;
        var carried = getCarried();
        if (!carried.isEmpty() && PatternDetailsHelper.isEncodedPattern(carried)) {
            var inventory = tracker.inventory;
            int count = single ? 1 : carried.getCount();
            for (int i = 0; i < inventory.size(); i++) {
                if (!inventory.getStackInSlot(i).isEmpty() || !inventory.isItemValid(i, carried)) continue;
                var remainder = inventory.insertItem(i, carried.copyWithCount(count), false);
                int inserted = count - remainder.getCount();
                if (inserted > 0) {
                    setCarried(carried.copyWithCount(carried.getCount() - inserted));
                    break;
                }
            }
        }
        // 另一玩家可能已占用最后一格，即便没有插入也要同步最新库存。
        refreshProvider(tracker);
        broadcastChanges();
    }

    public void clickPattern(long id, int index, int action) {
        if (isClientSide()) { sendClientAction("ProjectorPatternClick", new PatternClick(id, index, action)); return; }
        if (!stillValid(getPlayer())) return;
        ProviderTracker tracker = tracker(id);
        if (tracker == null || index < 0 || index >= tracker.inventory.size()) return;
        var inventory = tracker.inventory;
        ItemStack slotStack = inventory.getStackInSlot(index);
        ItemStack carried = getCarried();
        switch (action) {
            case 0 -> {
                if (carried.isEmpty()) {
                    if (!slotStack.isEmpty()) setCarried(inventory.extractItem(index, slotStack.getCount(), false));
                } else if (PatternDetailsHelper.isEncodedPattern(carried)) {
                    if (slotStack.isEmpty() || ItemStack.isSameItemSameComponents(slotStack, carried)) {
                        setCarried(inventory.insertItem(index, carried, false));
                    } else if (inventory.isItemValid(index, carried)
                            && carried.getCount() <= Math.min(inventory.getSlotLimit(index), carried.getMaxStackSize())
                            && ItemStack.matches(slotStack, inventory.extractItem(index, slotStack.getCount(), true))) {
                        var original = slotStack.copy();
                        var taken = inventory.extractItem(index, original.getCount(), false);
                        if (ItemStack.matches(original, taken)) {
                            var remainder = inventory.insertItem(index, carried.copy(), false);
                            if (remainder.isEmpty()) {
                                setCarried(taken);
                                break;
                            }
                            setCarried(remainder);
                        }
                        returnPattern(inventory, index, taken);
                    }
                }
            }
            case 1 -> {
                if (carried.isEmpty()) {
                    if (!slotStack.isEmpty()) setCarried(inventory.extractItem(index, (slotStack.getCount() + 1) / 2, false));
                } else if (PatternDetailsHelper.isEncodedPattern(carried)) {
                    if (inventory.insertItem(index, carried.copyWithCount(1), false).isEmpty()) {
                        setCarried(carried.copyWithCount(carried.getCount() - 1));
                    }
                }
            }
            case 2 -> {
                if (!slotStack.isEmpty()) {
                    var playerInventory = new PlayerInternalInventory(getPlayerInventory());
                    var preview = inventory.extractItem(index, slotStack.getCount(), true);
                    int amount = preview.getCount() - insertIntoPlayer(playerInventory, preview.copy(), true).getCount();
                    if (amount > 0) {
                        var taken = inventory.extractItem(index, amount, false);
                        returnPattern(inventory, index, insertIntoPlayer(playerInventory, taken, false));
                    }
                }
            }
            case 3 -> {
                if (carried.isEmpty() && getPlayer().getAbilities().instabuild) setCarried(slotStack.copy());
            }
            default -> { return; }
        }
        refreshProvider(tracker);
        broadcastChanges();
    }

    private ItemStack insertIntoPlayer(PlayerInternalInventory inventory, ItemStack moving, boolean simulate) {
        for (int i = 0; i < inventory.size() && !moving.isEmpty(); i++) {
            if (!isPlayerInventorySlotLocked(i)) moving = inventory.insertItem(i, moving, simulate);
        }
        return moving;
    }

    private void returnPattern(InternalInventory inventory, int index, ItemStack remainder) {
        if (remainder.isEmpty()) return;
        var rejected = inventory.insertItem(index, remainder, false);
        if (!rejected.isEmpty()) getPlayerInventory().placeItemBackInInventory(rejected, false);
    }

    public void quickMovePattern(PatternQuickMove move) {
        if (isClientSide()) { sendClientAction("ProjectorPatternQuickMove", move); return; }
        if (move == null || move.providerIds() == null || !stillValid(getPlayer())
                || move.slot() < 0 || move.slot() >= slots.size()) return;
        Slot source = getSlot(move.slot());
        if (hiddenSlots.contains(source) || !isPlayerSideSlot(source) || !source.mayPickup(getPlayer())) return;
        ItemStack stack = source.getItem();
        if (stack.getCount() != 1) return;
        var details = PatternDetailsHelper.decodePattern(stack, getPlayer().level());
        if (details == null) return;
        boolean assemblerPattern = details instanceof IMolecularAssemblerSupportedPattern;
        var targets = new ArrayList<ProviderTracker>();
        for (Long id : move.providerIds()) {
            if (id == null) continue;
            ProviderTracker target = tracker(id);
            if (target == null) continue;
            var icon = target.container.getTerminalGroup().icon();
            boolean assembler = icon != null && icon.is(AEBlocks.MOLECULAR_ASSEMBLER);
            if (assemblerPattern == assembler) targets.add(target);
        }
        if (targets.stream().map(target -> target.container.getTerminalGroup()).distinct().count() != 1) return;
        ItemStack moving = source.remove(1);
        for (ProviderTracker target : targets) {
            if (moving.isEmpty()) break;
            moving = target.inventory.addItems(moving);
            if (moving.isEmpty()) refreshProvider(target);
        }
        if (!moving.isEmpty()) {
            var remainder = source.safeInsert(moving);
            if (!remainder.isEmpty()) getPlayerInventory().placeItemBackInInventory(remainder, false);
        }
        broadcastChanges();
    }

    private ProviderTracker tracker(long id) {
        var tracker = providersById.get(id);
        if (!patternView || tracker == null || !isPatternProviderAccessible(tracker.container, activeGrid())) return null;
        tracker.inventory = tracker.container.getTerminalPatternInventory();
        return tracker;
    }

    public record PatternClick(long providerId, int slot, int action) {}
    public record PatternInsert(long providerId, boolean single) {}
    public record PatternQuickMove(int slot, List<Long> providerIds) {}

    private static final class ProviderTracker {
        private final long id;
        private final PatternContainer container;
        private InternalInventory inventory;
        private ClientboundPatternListPayload.Provider snapshot;

        private ProviderTracker(PatternContainer container, long id) {
            this.container = container;
            this.id = id;
        }

        private boolean refresh(PatternContainer provider) {
            inventory = provider.getTerminalPatternInventory();
            var group = provider.getTerminalGroup();
            long order = provider.getTerminalSortOrder();
            boolean visible = provider.isVisibleInTerminal();
            if (snapshot != null && snapshot.group().equals(group) && snapshot.sortOrder() == order
                    && snapshot.visible() == visible
                    && snapshot.patterns().size() == inventory.size()) {
                boolean changed = false;
                for (int i = 0; i < inventory.size(); i++) {
                    if (!ItemStack.matches(snapshot.patterns().get(i), inventory.getStackInSlot(i))) {
                        changed = true;
                        break;
                    }
                }
                if (!changed) return false;
            }
            var stacks = new ArrayList<ItemStack>(inventory.size());
            for (int i = 0; i < inventory.size(); i++) stacks.add(inventory.getStackInSlot(i).copy());
            snapshot = new ClientboundPatternListPayload.Provider(group, id, order, visible,
                    provider instanceof PatternProviderLogicHost, stacks);
            return true;
        }
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (blockedSlot(slotId)) return;
        if (slotId >= 0 && slotId < slots.size() && getSlot(slotId) instanceof EmbeddedWorkstations.WorkSlot slot) {
            if (!slot.isActive() || !stillValid(player) || (slot.result && isClientSide())) return;
            if (slot.result && clickType == ClickType.SWAP) {
                if ((button >= 0 && button < 9 || button == 40) && !isPlayerInventorySlotLocked(button) && slot.mayPickup(player)) {
                    workstations.swapResult(player, slot, button);
                }
                return;
            }
        }
        super.clicked(slotId, button, clickType, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        if (getSlot(index) instanceof EmbeddedWorkstations.WorkSlot slot) {
            return isServerSide() && stillValid(player) && slot.isActive() && slot.mayPickup(player)
                    ? workstations.quickMove(player, slot) : ItemStack.EMPTY;
        }
        Slot slot = getSlot(index);
        if (!canUseSlot(slot)) return ItemStack.EMPTY;
        if (!isClientSide() && isPlayerSideSlot(slot)) {
            // AE2 的 Shift 兜底会改第一个虚拟格，不区分面板或子模式；只保留真实槽的转移。
            return quickMoveFromPlayer(player, slot);
        }
        return super.quickMoveStack(player, index);
    }

    private ItemStack quickMoveFromPlayer(Player player, Slot slot) {
        if (!slot.mayPickup(player) || !stillValid(player) || !slot.hasItem()) return ItemStack.EMPTY;
        int transferred = transferStackToMenu(slot.getItem().copy());
        if (transferred > 0) slot.remove(transferred);
        ItemStack remaining = slot.getItem().copy();
        if (remaining.isEmpty()) return ItemStack.EMPTY;
        int originalCount = remaining.getCount();
        var targets = getQuickMoveDestinationSlots(remaining, true);
        for (boolean occupied : new boolean[] {true, false}) {
            for (Slot target : targets) {
                if (!remaining.isEmpty() && target.hasItem() == occupied) remaining = target.safeInsert(remaining);
            }
        }
        if (remaining.getCount() != originalCount) slot.setByPlayer(remaining);
        return ItemStack.EMPTY;
    }

    @Override
    protected int transferStackToMenu(ItemStack input) {
        if (isEncoding()) return super.transferStackToMenu(input);
        var key = AEItemKey.of(input);
        return canInteractWithGrid() && key != null && isKeyVisible(key)
                ? (int) StorageHelper.poweredInsert(energySource, storage, key, input.getCount(), getActionSource()) : 0;
    }

    @Override
    protected boolean isValidQuickMoveDestination(Slot slot, ItemStack stack, boolean fromPlayer) {
        // 背包 Shift 点击仍是「存入 ME」，不会把网络装不下的物品塞进工作台。
        return !hiddenSlots.contains(slot) && !(slot instanceof EmbeddedWorkstations.WorkSlot)
                && super.isValidQuickMoveDestination(slot, stack, fromPlayer);
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return canUseSlot(slot)
                && (!(slot instanceof EmbeddedWorkstations.WorkSlot work) || work.isActive() && !work.result)
                && super.canTakeItemForPickAll(stack, slot);
    }

    @Override
    public void removed(Player player) {
        personal.flush();
        if (isServerSide() && !isEncoding()) {
            if (confirmation == null) workstations.release(workstationMode, player);
            else confirmation.recordRelease(player, () -> workstations.release(workstationMode, player));
        }
        super.removed(player);
    }

    private static final class EquipmentItemSlot extends Slot {
        private final Slot vanilla;

        private EquipmentItemSlot(Slot vanilla) {
            super(vanilla.container, vanilla.getContainerSlot(), 0, 0);
            this.vanilla = vanilla;
        }

        @Override public int getMaxStackSize() { return vanilla.getMaxStackSize(); }
        @Override public boolean mayPlace(ItemStack stack) { return vanilla.mayPlace(stack); }
        @Override public boolean mayPickup(Player player) { return vanilla.mayPickup(player); }
        @Override public void setByPlayer(ItemStack stack, ItemStack previous) { vanilla.setByPlayer(stack, previous); }
    }
}
