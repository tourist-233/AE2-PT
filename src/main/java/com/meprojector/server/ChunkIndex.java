package com.meprojector.server;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.ToDoubleFunction;

/** 服务端线程专用。反向索引允许在方块实体已脱离世界时清理空桶。 */
final class ChunkIndex<D, T> {
    private record Bucket<D>(D dimension, int x, int z) {}
    private final Map<Bucket<D>, Set<T>> buckets = new HashMap<>();
    private final Map<T, Bucket<D>> locations = new HashMap<>();

    void add(D dimension, int x, int z, T value) {
        remove(value);
        var bucket = new Bucket<>(dimension, x >> 4, z >> 4);
        locations.put(value, bucket);
        buckets.computeIfAbsent(bucket, ignored -> new HashSet<>()).add(value);
    }

    void remove(T value) {
        var bucket = locations.remove(value);
        if (bucket == null) return;
        var values = buckets.get(bucket);
        values.remove(value);
        if (values.isEmpty()) buckets.remove(bucket);
    }

    void clear() {
        buckets.clear();
        locations.clear();
    }

    T nearest(D dimension, int x, int z, int radius, ToDoubleFunction<T> distanceSquared) {
        T best = null;
        double limit = (double) radius * radius;
        for (int cx = (x - radius) >> 4; cx <= (x + radius) >> 4; cx++) {
            for (int cz = (z - radius) >> 4; cz <= (z + radius) >> 4; cz++) {
                var values = buckets.get(new Bucket<>(dimension, cx, cz));
                if (values == null) continue;
                for (T value : values) {
                    double distance = distanceSquared.applyAsDouble(value);
                    if (distance <= limit) {
                        best = value;
                        limit = distance;
                    }
                }
            }
        }
        return best;
    }
}
