package com.meprojector.network;

import java.util.List;
import java.util.Optional;

import com.meprojector.MeProjectorMod;
import com.meprojector.menu.ProjectorTerminalMenu;

import appeng.api.implementations.blockentities.PatternContainerGroup;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record ClientboundPatternListPayload(int containerId, long providerId, Optional<Provider> provider)
        implements CustomPacketPayload {
    public static final long RESET_VIEW = -1L;
    public static final Type<ClientboundPatternListPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(MeProjectorMod.MOD_ID, "pattern_list"));
    private static final StreamCodec<RegistryFriendlyByteBuf, PatternContainerGroup> GROUP_CODEC = StreamCodec.ofMember(
            PatternContainerGroup::writeToPacket, PatternContainerGroup::readFromPacket);
    private static final StreamCodec<RegistryFriendlyByteBuf, Provider> PROVIDER_CODEC = StreamCodec.composite(
            GROUP_CODEC, Provider::group,
            ByteBufCodecs.VAR_LONG, Provider::id,
            ByteBufCodecs.VAR_LONG, Provider::sortOrder,
            ByteBufCodecs.BOOL, Provider::visible,
            ByteBufCodecs.BOOL, Provider::configurable,
            ItemStack.OPTIONAL_STREAM_CODEC.apply(ByteBufCodecs.list(4096)), Provider::patterns,
            Provider::new);
    public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundPatternListPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ClientboundPatternListPayload::containerId,
            ByteBufCodecs.VAR_LONG, ClientboundPatternListPayload::providerId,
            ByteBufCodecs.optional(PROVIDER_CODEC), ClientboundPatternListPayload::provider,
            ClientboundPatternListPayload::new);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void handle(ClientboundPatternListPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player().containerMenu instanceof ProjectorTerminalMenu menu && menu.containerId == payload.containerId()) {
                menu.updateClientPatternProviders(payload);
            }
        });
    }

    public record Provider(PatternContainerGroup group, long id, long sortOrder, boolean visible,
            boolean configurable, List<ItemStack> patterns) {
        public Provider { patterns = List.copyOf(patterns); }
    }
}
