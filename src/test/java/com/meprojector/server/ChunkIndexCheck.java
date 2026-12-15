package com.meprojector.server;

import java.util.ArrayList;
import java.util.Random;

/** 无需启动 Minecraft，直接用 JDK 21 编译并运行此类。 */
public final class ChunkIndexCheck {
    private record Point(int dimension, int x, int y, int z, boolean active) {
        double distance(Point other) {
            if (!active || dimension != other.dimension) return Double.POSITIVE_INFINITY;
            return Math.pow(x - other.x, 2) + Math.pow(y - other.y, 2) + Math.pow(z - other.z, 2);
        }
    }

    public static void main(String[] args) {
        var index = new ChunkIndex<Integer, Point>();
        var edge = new Point(0, -33, 0, -1, true);
        index.add(0, -33, -1, edge);
        index.add(0, -33, -1, edge);
        if (index.nearest(0, -1, -1, 32, p -> 1024) != edge) throw new AssertionError("boundary");
        index.remove(edge);
        if (index.nearest(0, -1, -1, 32, p -> 0) != null) throw new AssertionError("unload");

        var points = new ArrayList<Point>();
        var random = new Random(42);
        for (int i = 0; i < 10000; i++) {
            var point = new Point(random.nextInt(3), random.nextInt(-512, 513), random.nextInt(64),
                    random.nextInt(-512, 513), random.nextBoolean());
            points.add(point);
            index.add(point.dimension, point.x, point.z, point);
        }
        long[] visits = {0};
        for (int i = 0; i < 2000; i++) {
            var player = new Point(random.nextInt(3), random.nextInt(-512, 513), random.nextInt(64),
                    random.nextInt(-512, 513), true);
            var actual = index.nearest(player.dimension, player.x, player.z, 32, p -> {
                visits[0]++;
                return p.distance(player);
            });
            double expected = Double.POSITIVE_INFINITY;
            for (var point : points) {
                double distance = point.distance(player);
                if (distance <= 1024) expected = Math.min(expected, distance);
            }
            if ((actual == null ? Double.POSITIVE_INFINITY : actual.distance(player)) != expected) {
                throw new AssertionError("nearest mismatch for " + player);
            }
        }
        index.clear();
        if (index.nearest(0, 0, 0, 32, p -> 0) != null) throw new AssertionError("shutdown");
        System.out.println("Passed 2000 queries; candidates visited: " + visits[0] + " / 20000000");
    }
}
