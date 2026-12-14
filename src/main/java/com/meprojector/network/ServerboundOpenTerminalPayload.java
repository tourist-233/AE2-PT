package com.meprojector.network;

import com.meprojector.MeProjectorMod;
import com.meprojector.server.ProjectorTracker;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 客户端 -> 服务端：请求打开附近已激活投影仪的合成终端。 */
public record ServerboundOpenTerminalPayload() implements CustomPacketPayload {

    public static final Type<ServerboundOpenTerminalPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(MeProjectorMod.MOD_ID, "open_terminal"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundOpenTerminalPayload> STREAM_CODEC =
            StreamCodec.unit(new ServerboundOpenTerminalPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ServerboundOpenTerminalPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                // 目标方块由服务端自行定位并校验，客户端无法指定要打开哪台投影仪。
                if (!ProjectorTracker.openTerminal(player)) {
                    PacketDistributor.sendToPlayer(player, new ClientboundOpenTerminalResultPayload(false));
                }
            }
        });
    }
}
