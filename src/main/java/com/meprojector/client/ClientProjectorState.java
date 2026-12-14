package com.meprojector.client;

public final class ClientProjectorState {

    private static boolean active;

    public static boolean isActive() {
        return active;
    }

    static void setActive(boolean value) {
        active = value;
    }

    private ClientProjectorState() {
    }
}
