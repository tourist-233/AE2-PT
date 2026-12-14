package com.meprojector.blockentity;

import java.util.List;

import com.meprojector.block.MeProjectorBlock;
import com.meprojector.init.ModBlocks;
import com.meprojector.menu.ProjectorTerminalMenu;
import com.meprojector.server.ProjectorTracker;

import appeng.api.config.Settings;
import appeng.api.config.ShowPatternProviders;
import appeng.api.config.SortDir;
import appeng.api.config.SortOrder;
import appeng.api.config.ViewItems;
import appeng.api.inventories.ISegmentedInventory;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNodeListener;
import appeng.api.storage.ILinkStatus;
import appeng.api.storage.MEStorage;
import appeng.api.storage.SupplierStorage;
import appeng.api.stacks.AEKeyTypes;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.UpgradeInventories;
import appeng.api.util.IConfigManager;
import appeng.api.util.KeyTypeSelection;
import appeng.api.util.KeyTypeSelectionHost;
import appeng.blockentity.ServerTickingBlockEntity;
import appeng.blockentity.grid.AENetworkedBlockEntity;
import appeng.helpers.IPatternTerminalLogicHost;
import appeng.helpers.IPatternTerminalMenuHost;
import appeng.menu.ISubMenu;
import appeng.menu.MenuOpener;
import appeng.menu.me.items.CraftingTermMenu;
import appeng.parts.reporting.CraftingTerminalPart;
import appeng.parts.encoding.PatternEncodingLogic;
import appeng.util.inv.AppEngInternalInventory;
import appeng.util.inv.InternalInventoryHost;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * ME 投影仪终端：一个接入 ME 频道的方块，同时充当 ME 合成终端的界面宿主。
 * 玩家靠近被激活的投影仪时，背包界面会被替换成合成终端界面。
 */
public class MeProjectorBlockEntity extends AENetworkedBlockEntity
        implements IPatternTerminalMenuHost, IPatternTerminalLogicHost, InternalInventoryHost, ServerTickingBlockEntity, KeyTypeSelectionHost {

    /** 升级槽数量与 AE2 的合成终端部件一致。 */
    private static final int UPGRADE_SLOTS = 5;

    private final PatternEncodingLogic encoding = new PatternEncodingLogic(this);
    private final AppEngInternalInventory craftingGrid = new AppEngInternalInventory(this, 9);
    private final IUpgradeInventory upgrades = UpgradeInventories.forMachine(
            ModBlocks.ME_PROJECTOR_ITEM.get(), UPGRADE_SLOTS, this::saveChanges);
    private final IConfigManager configManager = IConfigManager.builder(this::saveChanges)
            .registerSetting(Settings.SORT_BY, SortOrder.NAME)
            .registerSetting(Settings.VIEW_MODE, ViewItems.ALL)
            .registerSetting(Settings.SORT_DIRECTION, SortDir.ASCENDING)
            .build();
    // AE2 存储菜单只同步它认识的设置，样板筛选由投影仪菜单单独同步。
    private final IConfigManager patternAccessConfig = IConfigManager.builder(this::saveChanges)
            .registerSetting(Settings.TERMINAL_SHOW_PATTERN_PROVIDERS, ShowPatternProviders.VISIBLE)
            .build();
    private final KeyTypeSelection keyTypeSelection = new KeyTypeSelection(this::saveChanges, type -> true);
    /** 旧存档 / 首次放置时没有类型选择记录，加载后需要补成“全部可见”。 */
    private boolean keyTypesLoaded;

    public MeProjectorBlockEntity(BlockEntityType<?> blockEntityType, BlockPos pos, BlockState blockState) {
        super(blockEntityType, pos, blockState);
        // 必须占用频道才会激活：没接线、没供电或没频道时退回原版背包。
        getMainNode().setFlags(GridFlags.REQUIRE_CHANNEL);
    }

    /** 频道与供电都满足时才算启用。 */
    public boolean isOperational() {
        return getMainNode().isActive();
    }

    @Override
    public void serverTick() {
        // 节点状态回调不一定覆盖所有情形（如能量耗尽），这里低频兜底刷新模型。
        if (level != null && level.getGameTime() % 20 == 0) {
            updateBlockState();
        }
    }

    @Override
    public void onMainNodeStateChanged(IGridNodeListener.State reason) {
        if (reason != IGridNodeListener.State.GRID_BOOT) {
            markForUpdate();
            updateBlockState();
        }
    }

    private void updateBlockState() {
        if (isClientSide() || level == null) {
            return;
        }

        BlockState state = getBlockState();
        boolean active = isOperational();
        if (state.getValue(MeProjectorBlock.ACTIVE) != active) {
            level.setBlock(worldPosition, state.setValue(MeProjectorBlock.ACTIVE, active), Block.UPDATE_ALL);
        }
    }

    @Override
    public void onReady() {
        super.onReady();
        if (!isClientSide()) {
            if (!keyTypesLoaded) {
                keyTypeSelection.setEnabledSet(List.copyOf(AEKeyTypes.getAll()));
            }
            ProjectorTracker.track(this);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        ProjectorTracker.untrack(this);
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        ProjectorTracker.untrack(this);
    }

    @Override
    public void loadTag(CompoundTag data, HolderLookup.Provider registries) {
        super.loadTag(data, registries);
        craftingGrid.readFromNBT(data, "craftingGrid", registries);
        upgrades.readFromNBT(data, "upgrades", registries);
        configManager.readFromNBT(data, registries);
        patternAccessConfig.readFromNBT(data, registries);
        if (data.contains("patternEncoding")) {
            encoding.readFromNBT(data.getCompound("patternEncoding"), registries);
        }
        keyTypesLoaded = data.contains("enabledKeyTypes");
        if (keyTypesLoaded) {
            keyTypeSelection.readFromNBT(data, registries);
        }
    }

    @Override
    public void saveAdditional(CompoundTag data, HolderLookup.Provider registries) {
        super.saveAdditional(data, registries);
        craftingGrid.writeToNBT(data, "craftingGrid", registries);
        upgrades.writeToNBT(data, "upgrades", registries);
        configManager.writeToNBT(data, registries);
        patternAccessConfig.writeToNBT(data, registries);
        CompoundTag encodingData = new CompoundTag();
        encoding.writeToNBT(encodingData, registries);
        data.put("patternEncoding", encodingData);
        keyTypeSelection.writeToNBT(data);
    }

    @Override
    public void addAdditionalDrops(Level level, BlockPos pos, List<ItemStack> drops) {
        super.addAdditionalDrops(level, pos, drops);
        for (var inventory : List.of(encoding.getBlankPatternInv(), encoding.getEncodedPatternInv())) {
            for (ItemStack stack : inventory) {
                if (!stack.isEmpty()) drops.add(stack);
            }
        }
        for (ItemStack stack : craftingGrid) {
            if (!stack.isEmpty()) {
                drops.add(stack);
            }
        }
    }

    @Override
    public void clearContent() {
        super.clearContent();
        craftingGrid.clear();
        encoding.getBlankPatternInv().clear();
        encoding.getEncodedPatternInv().clear();
    }

    @Override
    public InternalInventory getSubInventory(ResourceLocation id) {
        if (id.equals(CraftingTerminalPart.INV_CRAFTING)) {
            return craftingGrid;
        }
        if (id.equals(ISegmentedInventory.UPGRADES)) {
            return upgrades;
        }
        return super.getSubInventory(id);
    }

    @Override
    public void saveChangedInventory(AppEngInternalInventory inv) {
        saveChanges();
    }

    @Override
    public void onChangeInventory(AppEngInternalInventory inv, int slot) {
        saveChanges();
    }

    @Override
    public IUpgradeInventory getUpgrades() {
        return upgrades;
    }

    @Override
    public PatternEncodingLogic getLogic() {
        return encoding;
    }

    @Override
    public void markForSave() {
        saveChanges();
    }

    @Override
    public IConfigManager getConfigManager() {
        return configManager;
    }

    public ShowPatternProviders getShownProviders() {
        return patternAccessConfig.getSetting(Settings.TERMINAL_SHOW_PATTERN_PROVIDERS);
    }

    public void setShownProviders(ShowPatternProviders value) {
        patternAccessConfig.putSetting(Settings.TERMINAL_SHOW_PATTERN_PROVIDERS, value);
    }

    @Override
    public KeyTypeSelection getKeyTypeSelection() {
        return keyTypeSelection;
    }

    @Override
    public MEStorage getInventory() {
        return new SupplierStorage(() -> {
            IGrid grid = getMainNode().getGrid();
            return grid != null ? grid.getStorageService().getInventory() : null;
        });
    }

    @Override
    public ILinkStatus getLinkStatus() {
        return ILinkStatus.ofManagedNode(getMainNode());
    }

    @Override
    public ItemStack getMainMenuIcon() {
        return new ItemStack(ModBlocks.ME_PROJECTOR_ITEM.get());
    }

    @Override
    public void returnToMainMenu(Player player, ISubMenu subMenu) {
        MenuOpener.open(ProjectorTerminalMenu.TYPE, player, subMenu.getLocator(), true);
    }
}
