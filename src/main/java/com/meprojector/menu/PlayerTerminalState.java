package com.meprojector.menu;

import com.meprojector.blockentity.MeProjectorBlockEntity;

import appeng.api.config.Settings;
import appeng.api.config.ShowPatternProviders;
import appeng.api.inventories.InternalInventory;
import appeng.api.util.IConfigManager;
import appeng.api.util.KeyTypeSelection;
import appeng.helpers.IPatternTerminalLogicHost;
import appeng.parts.encoding.PatternEncodingLogic;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** 一个菜单一份。玩家数据只保存虚拟格和偏好，绝不保存实物槽。 */
public final class PlayerTerminalState implements IPatternTerminalLogicHost {
    private static final String TAG = "meprojector:terminal";
    private final Player player;
    private final PatternEncodingLogic logic;
    private final IConfigManager config;
    private final KeyTypeSelection types = new KeyTypeSelection(this::markForSave, type -> true);
    private ShowPatternProviders shown;
    private boolean dirty;
    private ItemStack editing = ItemStack.EMPTY;

    PlayerTerminalState(Player player, MeProjectorBlockEntity device) {
        this.player = player;
        var defaults = device.getConfigManager();
        config = IConfigManager.builder(this::markForSave)
                .registerSetting(Settings.SORT_BY, defaults.getSetting(Settings.SORT_BY))
                .registerSetting(Settings.VIEW_MODE, defaults.getSetting(Settings.VIEW_MODE))
                .registerSetting(Settings.SORT_DIRECTION, defaults.getSetting(Settings.SORT_DIRECTION)).build();
        shown = device.getShownProviders();
        if (player.level().isClientSide()) {
            logic = new PatternEncodingLogic(this);
            return;
        }

        var physical = device.getLogic();
        logic = new PatternEncodingLogic(this) {
            @Override public InternalInventory getBlankPatternInv() { return physical.getBlankPatternInv(); }
            @Override public InternalInventory getEncodedPatternInv() { return physical.getEncodedPatternInv(); }
        };
        types.setEnabledSet(device.getKeyTypeSelection().enabledSet());
        var saved = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound(TAG);
        if (saved.contains("config")) config.readFromNBT(saved.getCompound("config"), player.registryAccess());
        if (saved.contains("enabledKeyTypes")) types.readFromNBT(saved, player.registryAccess());
        for (var filter : ShowPatternProviders.values()) {
            if (filter.name().equals(saved.getString("providers"))) shown = filter;
        }
        if (saved.contains("draft")) logic.readFromNBT(saved.getCompound("draft"), player.registryAccess());
        dirty = false;
    }

    // AE2 已将刚放入设备的成品解码。只导入执行此次操作的菜单，不广播给其他玩家。
    void onPatternInserted(PatternEncodingLogic device) {
        editing = device.getEncodedPatternInv().getStackInSlot(0);
        if (!editing.isEmpty()) {
            logic.readFromNBT(draftOf(device), player.registryAccess());
            markForSave();
        }
    }

    boolean canEncode() {
        var current = logic.getEncodedPatternInv().getStackInSlot(0);
        return current.isEmpty() || current == editing;
    }

    private CompoundTag draftOf(PatternEncodingLogic source) {
        var tag = new CompoundTag();
        source.writeToNBT(tag, player.registryAccess());
        tag.remove("blankPattern");
        tag.remove("encodedPattern");
        return tag;
    }

    void flush() {
        if (!dirty || player.level().isClientSide()) return;
        var root = player.getPersistentData();
        var persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
        var data = new CompoundTag();
        var settings = new CompoundTag();
        config.writeToNBT(settings, player.registryAccess());
        data.put("config", settings);
        data.putString("providers", shown.name());
        types.writeToNBT(data);
        data.put("draft", draftOf(logic));
        persisted.put(TAG, data);
        root.put(Player.PERSISTED_NBT_TAG, persisted);
        dirty = false;
    }

    @Override public void markForSave() { dirty = true; }
    @Override public Level getLevel() { return player.level(); }
    @Override public PatternEncodingLogic getLogic() { return logic; }
    public IConfigManager config() { return config; }
    public KeyTypeSelection types() { return types; }
    ShowPatternProviders shown() { return shown; }
    void setShown(ShowPatternProviders value) { shown = value; markForSave(); }
}
