package com.meprojector.init;

import com.meprojector.MeProjectorMod;
import com.meprojector.block.MeProjectorBlock;
import com.meprojector.block.ProjectorHeadBlock;

import net.minecraft.world.item.BlockItem;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlocks {

    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MeProjectorMod.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MeProjectorMod.MOD_ID);

    public static final DeferredBlock<MeProjectorBlock> ME_PROJECTOR =
            BLOCKS.register("me_projector", MeProjectorBlock::new);

    public static final DeferredBlock<ProjectorHeadBlock> ME_PROJECTOR_HEAD =
            BLOCKS.register("me_projector_head", ProjectorHeadBlock::new);

    public static final DeferredItem<BlockItem> ME_PROJECTOR_ITEM =
            ITEMS.registerSimpleBlockItem(ME_PROJECTOR);

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
    }

    private ModBlocks() {
    }
}
