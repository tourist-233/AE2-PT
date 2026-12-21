package com.meprojector.client;

import com.meprojector.MeProjectorMod;
import com.meprojector.init.ModBlockEntities;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid = MeProjectorMod.MOD_ID, value = Dist.CLIENT)
public final class ProjectorClientRenderers {
    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModBlockEntities.ME_PROJECTOR.get(), ProjectorHologramRenderer::new);
    }

    private ProjectorClientRenderers() {
    }
}
