package net.j40climb.mallet.brush;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import net.j40climb.mallet.edit.Noise;
import net.j40climb.mallet.edit.Plan.Point;

/** Seeded, continuous contours for Blend and Patches, independent of the palette. */
final class SmoothLayout {
    private final List<Spot> spots = new ArrayList<>(4);
    private final double radiusSquared;

    private record Spot(Point center, double stretch, double bend) {
        double distanceSquared(Point p) {
            double x = (p.x() - center.x()) * stretch;
            double y = (p.y() - center.y()) / stretch;
            double z = p.z() - center.z();
            double r2 = x*x + y*y + z*z;
            if (r2 == 0) return 0;
            // A broad three-lobed bend changes the perimeter without splitting a ring.
            return r2 + bend * (x*(x*x - 3*y*y) + z*(z*z - 3*x*x)) / Math.sqrt(r2);
        }
    }

    SmoothLayout(Set<Point> cells, long seed, boolean patches, int weight) {
        var random = new SplittableRandom(seed);
        int count = patches ? 1 + random.nextInt(Math.clamp(cells.size() / 48, 1, 4)) : 1;
        double area = cells.size() * (1 - weight / 100.0) / count;
        double radius = Math.max(1, area / Math.PI);
        for (int i = 0; i < count; i++) {
            long salt = random.nextLong();
            Point center = null;
            double best = -1;
            for (Point p : cells) {
                if (nearest(p) < 5 * radius) continue;
                double score = Noise.random(p, salt);
                if (score > best) {
                    center = p;
                    best = score;
                }
            }
            if (center == null) break;
            spots.add(new Spot(center, random.nextDouble(.78, 1.28), random.nextDouble(-.22, .22)));
        }
        radiusSquared = patches ? radius : Math.max(1, cells.stream().mapToDouble(this::nearest).max().orElse(1));
    }

    private double nearest(Point p) {
        double distance = Double.POSITIVE_INFINITY;
        for (var spot : spots) distance = Math.min(distance, spot.distanceSquared(p));
        return distance;
    }

    double position(Point p) {
        return Math.min(1, Math.sqrt(nearest(p) / radiusSquared));
    }
}
