package com.meprojector.init;

import java.util.concurrent.atomic.AtomicReference;

import com.meprojector.MeProjectorMod;
import com.meprojector.blockentity.MeProjectorBlockEntity;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlockEntities {

    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MeProjectorMod.MOD_ID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MeProjectorBlockEntity>> ME_PROJECTOR =
            BLOCK_ENTITY_TYPES.register("me_projector", () -> {
                // 工厂签名只带 pos/state，实体又需要自己的类型，先建类型再回填（AE2 原生方块实体同款做法）。
                AtomicReference<BlockEntityType<MeProjectorBlockEntity>> typeHolder = new AtomicReference<>();
                BlockEntityType<MeProjectorBlockEntity> type = BlockEntityType.Builder
                        .of((pos, state) -> new MeProjectorBlockEntity(typeHolder.get(), pos, state),
                                ModBlocks.ME_PROJECTOR.get())
                        .build(null);
                typeHolder.set(type);
                return type;
            });

    public static void register(IEventBus modBus) {
        BLOCK_ENTITY_TYPES.register(modBus);
    }

    private ModBlockEntities() {
    }
}
