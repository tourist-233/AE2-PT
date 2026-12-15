package com.meprojector.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.meprojector.network.ClientboundPatternListPayload;
import com.meprojector.network.ClientboundPatternListPayload.Provider;

public final class ClientPatternList {
    private final Map<Long, Provider> providers = new HashMap<>();
    private List<Provider> view = List.of();

    public void clear() {
        providers.clear();
        view = List.of();
    }

    public List<Provider> providers() {
        if (view == null) view = List.copyOf(providers.values());
        return view;
    }

    public void update(ClientboundPatternListPayload update) {
        if (update.providerId() == ClientboundPatternListPayload.RESET_VIEW) {
            clear();
            return;
        }
        if (update.provider().isPresent()) providers.put(update.providerId(), update.provider().get());
        else providers.remove(update.providerId());
        view = null;
    }
}
