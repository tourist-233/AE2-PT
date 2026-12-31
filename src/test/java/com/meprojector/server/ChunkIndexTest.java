package com.meprojector.server;

import org.junit.Test;

/** Run the same deterministic checks from Gradle and from the standalone JDK entry point. */
public final class ChunkIndexTest {
    @Test
    public void matchesFullScan() {
        ChunkIndexCheck.main(new String[0]);
    }
}
