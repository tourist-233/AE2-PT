package com.meprojector.client;

import net.minecraft.client.Minecraft;

public final class ClientProjectorHandler {

    public static void onStatus(boolean active) {
        ClientProjectorState.setActive(active);
    }

    public static void onOpenResult(boolean opened) {
        if (opened) {
            return;
        }

        ProjectorClientEvents.restoreInventory(Minecraft.getInstance());
    }

    private ClientProjectorHandler() {
    }
}
