package com.meprojector.server;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.meprojector.blockentity.MeProjectorBlockEntity;
import com.meprojector.menu.ProjectorTerminalMenu;
import com.meprojector.menu.WorkstationReturn;
import com.meprojector.network.ClientboundProjectorStatusPayload;

import appeng.menu.MenuOpener;
import appeng.menu.locator.MenuLocators;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 跟踪所有已加载的投影仪，并把「玩家背包是否该被替换」的状态推给客户端。
 * 状态以服务端为准：客户端只负责在状态为真时拦截背包界面。
 */
public final class ProjectorTracker {

    /** 触发范围（格）。超出后玩家看到的是原版背包。 */
    public static final int RANGE = 32;

    private static final int SYNC_INTERVAL_TICKS = 10;

    private static final ChunkIndex<ServerLevel, MeProjectorBlockEntity> PROJECTORS = new ChunkIndex<>();
    private static final Map<UUID, Boolean> LAST_ACTIVE = new ConcurrentHashMap<>();

    public static void track(MeProjectorBlockEntity projector) {
        if (projector.getLevel() instanceof ServerLevel level) {
            var pos = projector.getBlockPos();
            PROJECTORS.add(level, pos.getX(), pos.getZ(), projector);
        }
    }

    public static void untrack(MeProjectorBlockEntity projector) {
        if (projector.getLevel() instanceof ServerLevel) PROJECTORS.remove(projector);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        ProjectorTerminalMenu.clearProviderCache();
        WorkstationReturn.prune();
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % SYNC_INTERVAL_TICKS != 0) {
            return;
        }

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            boolean active = findActiveProjector(player) != null;
            Boolean previous = LAST_ACTIVE.put(player.getUUID(), active);
            if (previous == null || previous != active) {
                PacketDistributor.sendToPlayer(player, new ClientboundProjectorStatusPayload(active));
            }
        }
    }

    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            // 登录后由下一次同步重新判定并下发，避免沿用上一局的状态。
            LAST_ACTIVE.remove(player.getUUID());
        }
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            WorkstationReturn.forget(player);
            LAST_ACTIVE.remove(player.getUUID());
        }
    }

    /** 切换存档或关闭服务器时清空，避免静态表残留上一局的对象。 */
    public static void onServerStopped(ServerStoppedEvent event) {
        PROJECTORS.clear();
        WorkstationReturn.clear();
        ProjectorTerminalMenu.clearProviderCache();
        LAST_ACTIVE.clear();
    }

    /** 返回玩家附近最近的、已接入频道并供电的投影仪；没有则返回 null。 */
    public static MeProjectorBlockEntity findActiveProjector(ServerPlayer player) {
        var pos = player.blockPosition();
        return PROJECTORS.nearest(player.serverLevel(), pos.getX(), pos.getZ(), RANGE, projector -> {
            double distance = projector.getBlockPos().distSqr(pos);
            return distance <= RANGE * RANGE && !projector.isRemoved() && projector.isOperational()
                    ? distance : Double.POSITIVE_INFINITY;
        });
    }

    /** 打开玩家附近投影仪的 ME 合成终端界面。返回是否成功打开。 */
    public static boolean openTerminal(ServerPlayer player) {
        MeProjectorBlockEntity projector = findActiveProjector(player);
        if (projector == null) {
            return false;
        }

        // 客户端定位菜单宿主依赖区块已加载，先确保目标区块在服务端存在。
        player.level().getChunkAt(projector.getBlockPos());
        return MenuOpener.open(ProjectorTerminalMenu.TYPE, player, MenuLocators.forBlockEntity(projector));
    }

    private ProjectorTracker() {
    }
}
