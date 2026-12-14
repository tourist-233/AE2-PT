package com.meprojector.network;

import com.meprojector.MeProjectorMod;
import com.meprojector.client.ClientProjectorHandler;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 服务端 -> 客户端：玩家附近是否存在已激活的投影仪。 */
public record ClientboundProjectorStatusPayload(boolean active) implements CustomPacketPayload {

    public static final Type<ClientboundProjectorStatusPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(MeProjectorMod.MOD_ID, "projector_status"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundProjectorStatusPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.BOOL, ClientboundProjectorStatusPayload::active,
                    ClientboundProjectorStatusPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ClientboundProjectorStatusPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientProjectorHandler.onStatus(payload.active()));
    }
}
