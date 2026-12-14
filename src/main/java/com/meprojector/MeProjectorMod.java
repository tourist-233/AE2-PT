package com.meprojector;

import com.meprojector.blockentity.MeProjectorBlockEntity;
import com.meprojector.init.ModBlockEntities;
import com.meprojector.init.ModBlocks;
import com.meprojector.init.ModCreativeTabs;
import com.meprojector.init.ModMenus;
import com.meprojector.network.ProjectorNetwork;
import com.meprojector.server.ProjectorTracker;

import appeng.api.AECapabilities;
import appeng.api.upgrades.Upgrades;
import appeng.blockentity.AEBaseBlockEntity;
import appeng.core.definitions.AEItems;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;

@Mod(MeProjectorMod.MOD_ID)
public final class MeProjectorMod {

    public static final String MOD_ID = "meprojector";

    public MeProjectorMod(IEventBus modBus) {
        ModBlocks.register(modBus);
        ModBlockEntities.register(modBus);
        ModCreativeTabs.register(modBus);
        // 触碰 ModMenus，使其菜单类型在 AE2 的注册事件触发前入队。
        ModMenus.init();
        modBus.addListener(ProjectorNetwork::register);
        modBus.addListener(MeProjectorMod::registerCapabilities);
        modBus.addListener(MeProjectorMod::commonSetup);

        NeoForge.EVENT_BUS.addListener(ProjectorTracker::onServerTick);
        NeoForge.EVENT_BUS.addListener(ProjectorTracker::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(ProjectorTracker::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(ProjectorTracker::onServerStopped);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        // AE2 只为它自己的方块注册节点宿主；重载时后就绪的线缆也必须能反向发现投影仪。
        event.registerBlockEntity(AECapabilities.IN_WORLD_GRID_NODE_HOST, ModBlockEntities.ME_PROJECTOR.get(),
                (projector, context) -> projector);
    }

    /**
     * 方块实体类型注册完成后再把类型交给方块：方块在此时才知道如何创建实体，
     * 并注册代表物品（用于界面标题与调试导出）。
     */
    private static void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            ModBlocks.ME_PROJECTOR.get().setBlockEntity(MeProjectorBlockEntity.class,
                    ModBlockEntities.ME_PROJECTOR.get(), null,
                    (level, pos, state, projector) -> projector.serverTick());
            AEBaseBlockEntity.registerBlockEntityItem(ModBlockEntities.ME_PROJECTOR.get(),
                    ModBlocks.ME_PROJECTOR_ITEM.get());
            // 升级槽默认知晓的升级卡来自这张注册表；不注册的话终端会拒绝所有卡。
            Upgrades.add(AEItems.ENERGY_CARD, ModBlocks.ME_PROJECTOR_ITEM.get(), 5);
        });
    }
}
