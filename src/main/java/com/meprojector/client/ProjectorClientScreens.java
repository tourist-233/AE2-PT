package com.meprojector.client;

import com.meprojector.MeProjectorMod;
import com.meprojector.menu.ProjectorTerminalMenu;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid = MeProjectorMod.MOD_ID, value = Dist.CLIENT)
public final class ProjectorClientScreens {

    @SubscribeEvent
    public static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(ProjectorTerminalMenu.TYPE, ProjectorTerminalScreen::new);
    }

    private ProjectorClientScreens() {
    }
}
