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

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof PendingProjectorScreen) {
            minecraft.setScreen(null);
        }
    }

    private ClientProjectorHandler() {
    }
}
