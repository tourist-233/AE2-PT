package com.meprojector.network;

import com.meprojector.MeProjectorMod;
import com.meprojector.client.ClientProjectorHandler;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 服务端 -> 客户端：请求打开终端的结果；失败时客户端关闭等待界面。 */
public record ClientboundOpenTerminalResultPayload(boolean opened) implements CustomPacketPayload {

    public static final Type<ClientboundOpenTerminalResultPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(MeProjectorMod.MOD_ID, "open_terminal_result"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundOpenTerminalResultPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.BOOL, ClientboundOpenTerminalResultPayload::opened,
                    ClientboundOpenTerminalResultPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ClientboundOpenTerminalResultPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientProjectorHandler.onOpenResult(payload.opened()));
    }
}
