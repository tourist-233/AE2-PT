package com.meprojector.network;

import java.util.List;
import java.util.Optional;

import com.meprojector.MeProjectorMod;
import com.meprojector.menu.ProjectorTerminalMenu;

import appeng.parts.encoding.EncodingMode;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record ServerboundPatternDraftPayload(int containerId, EncodingMode mode, Optional<ResourceLocation> stoneRecipe,
        List<ItemStack> inputs, List<ItemStack> outputs) implements CustomPacketPayload {
    public static final Type<ServerboundPatternDraftPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(MeProjectorMod.MOD_ID, "pattern_draft"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundPatternDraftPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, ServerboundPatternDraftPayload::containerId,
                    StreamCodec.of((buf, mode) -> buf.writeEnum(mode), buf -> buf.readEnum(EncodingMode.class)),
                    ServerboundPatternDraftPayload::mode,
                    ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC), ServerboundPatternDraftPayload::stoneRecipe,
                    ItemStack.OPTIONAL_STREAM_CODEC.apply(ByteBufCodecs.list(81)), ServerboundPatternDraftPayload::inputs,
                    ItemStack.OPTIONAL_STREAM_CODEC.apply(ByteBufCodecs.list(27)), ServerboundPatternDraftPayload::outputs,
                    ServerboundPatternDraftPayload::new);

    @Override
    public Type<ServerboundPatternDraftPayload> type() {
        return TYPE;
    }

    public static void handle(ServerboundPatternDraftPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player
                    && player.containerMenu instanceof ProjectorTerminalMenu menu
                    && menu.containerId == payload.containerId()) {
                menu.applyPatternDraft(payload);
            }
        });
    }
}
