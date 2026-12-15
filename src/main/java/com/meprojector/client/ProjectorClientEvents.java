package com.meprojector.client;

import com.meprojector.MeProjectorMod;
import com.meprojector.network.ServerboundOpenTerminalPayload;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = MeProjectorMod.MOD_ID, value = Dist.CLIENT)
public final class ProjectorClientEvents {
    private static InventoryScreen fallback;

    static void restoreInventory(Minecraft minecraft) {
        if (!(minecraft.screen instanceof PendingProjectorScreen)) return;
        if (minecraft.player == null || minecraft.player.containerMenu != minecraft.player.inventoryMenu) {
            minecraft.setScreen(null);
            return;
        }
        // 只跳过这一次恢复；不要禁用后续的投影仪检测。
        fallback = new InventoryScreen(minecraft.player);
        try {
            minecraft.setScreen(fallback);
        } finally {
            fallback = null;
        }
    }

    /**
     * 拦截原版背包界面：状态为真时先把背包换成一个空界面占位，
     * 同时请服务端打开投影仪的合成终端；终端界面由服务端下发的打开界面包带来。
     */
    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (event.getNewScreen() == fallback || !(event.getNewScreen() instanceof InventoryScreen)
                || !ClientProjectorState.isActive()) {
            return;
        }

        PacketDistributor.sendToServer(new ServerboundOpenTerminalPayload());
        event.setNewScreen(new PendingProjectorScreen());
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientProjectorState.setActive(false);
    }

    private ProjectorClientEvents() {
    }
}
