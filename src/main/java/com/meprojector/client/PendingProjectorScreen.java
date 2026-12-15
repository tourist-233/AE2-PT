package com.meprojector.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 等待服务端打开终端期间占位的空界面：不作为暂停界面，也不绘制任何内容，
 * 避免背包界面被拦截后出现「界面已关闭但世界也卡住」的观感。
 */
public class PendingProjectorScreen extends Screen {

    private static final int TIMEOUT_TICKS = 40;

    private int ticks;

    public PendingProjectorScreen() {
        super(Component.empty());
    }

    @Override
    public void tick() {
        if (++ticks > TIMEOUT_TICKS) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.screen == this) {
                ProjectorClientEvents.restoreInventory(minecraft);
            }
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
