package com.meprojector.network;

import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class ProjectorNetwork {

    private static final String PROTOCOL_VERSION = "3";

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
        registrar.playToServer(ServerboundCraftingTransferPayload.TYPE,
                ServerboundCraftingTransferPayload.STREAM_CODEC, ServerboundCraftingTransferPayload::handle);
        registrar.playToServer(ServerboundPatternDraftPayload.TYPE,
                ServerboundPatternDraftPayload.STREAM_CODEC, ServerboundPatternDraftPayload::handle);
        registrar.playToServer(ServerboundOpenTerminalPayload.TYPE,
                ServerboundOpenTerminalPayload.STREAM_CODEC, ServerboundOpenTerminalPayload::handle);
        registrar.playToClient(ClientboundProjectorStatusPayload.TYPE,
                ClientboundProjectorStatusPayload.STREAM_CODEC, ClientboundProjectorStatusPayload::handle);
        registrar.playToClient(ClientboundOpenTerminalResultPayload.TYPE,
                ClientboundOpenTerminalResultPayload.STREAM_CODEC, ClientboundOpenTerminalResultPayload::handle);
        registrar.playToClient(ClientboundPatternListPayload.TYPE,
                ClientboundPatternListPayload.STREAM_CODEC, ClientboundPatternListPayload::handle);
    }

    private ProjectorNetwork() {
    }
}
