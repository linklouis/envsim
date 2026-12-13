package edu.msoe.envsim.utilities.simutils;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * How far each pair of terrain types blends into each other, in tiles (see {@link TerrainShading}). Zero keeps a hard
 * edge between them. Never changes once made, so it can be handed to other threads.
 */
public final class TerrainBlendRadii {
    private static final TerrainType[] TERRAIN_TYPES = TerrainType.values();

    /** Two different terrain types, in ordinal order. */
    public record Pair(@NotNull TerrainType first, @NotNull TerrainType second) {
    }

    /** {@code radii[first][second]}, the same both ways round */
    private final double[][] radii;
    private final double largestRadius;

    private TerrainBlendRadii(double @NotNull [] @NotNull [] radii) {
        this.radii = radii;
        double largest = 0;
        for (double[] row : radii) {
            for (double radius : row) {
                largest = Math.max(largest, radius);
            }
        }
        this.largestRadius = largest;
    }

    /** No blending at all */
    public static @NotNull TerrainBlendRadii none() {
        return new TerrainBlendRadii(new double[TERRAIN_TYPES.length][TERRAIN_TYPES.length]);
    }

    /**
     * @return Every pair of different terrain types, once each
     */
    public static @NotNull List<Pair> allPairs() {
        List<Pair> pairs = new ArrayList<>();
        for (int first = 0; first < TERRAIN_TYPES.length; first++) {
            for (int second = first + 1; second < TERRAIN_TYPES.length; second++) {
                pairs.add(new Pair(TERRAIN_TYPES[first], TERRAIN_TYPES[second]));
            }
        }
        return pairs;
    }

    public double between(@NotNull TerrainType first, @NotNull TerrainType second) {
        return radii[first.ordinal()][second.ordinal()];
    }

    double between(int firstOrdinal, int secondOrdinal) {
        return radii[firstOrdinal][secondOrdinal];
    }

    public double largest() {
        return largestRadius;
    }

    /**
     * @return A copy with one pair's radius changed
     */
    public @NotNull TerrainBlendRadii with(@NotNull TerrainType first, @NotNull TerrainType second, double radius) {
        if (first == second) return this;
        double[][] newRadii = new double[radii.length][];
        for (int row = 0; row < radii.length; row++) {
            newRadii[row] = radii[row].clone();
        }
        newRadii[first.ordinal()][second.ordinal()] = Math.max(0, radius);
        newRadii[second.ordinal()][first.ordinal()] = Math.max(0, radius);
        return new TerrainBlendRadii(newRadii);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof TerrainBlendRadii otherRadii && Arrays.deepEquals(radii, otherRadii.radii);
    }

    @Override
    public int hashCode() {
        return Arrays.deepHashCode(radii);
    }
}
