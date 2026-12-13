package edu.msoe.envsim.utilities.simutils;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * How each pair of terrain types blends into each other (see {@link TerrainShading}):
 * <ul>
 *     <li>The <b>radius</b>: how far, in tiles. Zero keeps a hard edge between them.</li>
 *     <li>The <b>roundness</b>, from 0 to 1: at 0 they reach into each other in ragged patches and islands, and at 1 they
 *         meet along a smooth, rounded edge that fades from one color to the other.</li>
 * </ul>
 * Never changes once made, so it can be handed to other threads.
 */
public final class TerrainBlendRadii {
    private static final TerrainType[] TERRAIN_TYPES = TerrainType.values();

    /** Two different terrain types, in ordinal order. */
    public record Pair(@NotNull TerrainType first, @NotNull TerrainType second) {
    }

    /** {@code radii[first][second]}, the same both ways round */
    private final double[][] radii;
    /** {@code roundness[first][second]}, the same both ways round */
    private final double[][] roundness;
    private final double largestRadius;

    private TerrainBlendRadii(double @NotNull [] @NotNull [] radii, double @NotNull [] @NotNull [] roundness) {
        this.radii = radii;
        this.roundness = roundness;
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
        return new TerrainBlendRadii(new double[TERRAIN_TYPES.length][TERRAIN_TYPES.length],
                new double[TERRAIN_TYPES.length][TERRAIN_TYPES.length]);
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

    public double roundnessBetween(@NotNull TerrainType first, @NotNull TerrainType second) {
        return roundness[first.ordinal()][second.ordinal()];
    }

    double roundnessBetween(int firstOrdinal, int secondOrdinal) {
        return roundness[firstOrdinal][secondOrdinal];
    }

    public double largest() {
        return largestRadius;
    }

    /**
     * @return A copy with one pair's radius changed
     */
    public @NotNull TerrainBlendRadii with(@NotNull TerrainType first, @NotNull TerrainType second, double radius) {
        if (first == second) return this;
        double[][] newRadii = copyOf(radii);
        newRadii[first.ordinal()][second.ordinal()] = Math.max(0, radius);
        newRadii[second.ordinal()][first.ordinal()] = Math.max(0, radius);
        return new TerrainBlendRadii(newRadii, roundness);
    }

    /**
     * @return A copy with one pair's roundness changed
     */
    public @NotNull TerrainBlendRadii withRoundness(@NotNull TerrainType first, @NotNull TerrainType second, double newRoundness) {
        if (first == second) return this;
        double[][] newRoundnesses = copyOf(roundness);
        newRoundnesses[first.ordinal()][second.ordinal()] = Math.clamp(newRoundness, 0, 1);
        newRoundnesses[second.ordinal()][first.ordinal()] = Math.clamp(newRoundness, 0, 1);
        return new TerrainBlendRadii(radii, newRoundnesses);
    }

    /**
     * @return A copy with every radius multiplied by {@code factor}, for the overall blend amount
     */
    public @NotNull TerrainBlendRadii scaledBy(double factor) {
        double[][] scaledRadii = copyOf(radii);
        for (double[] row : scaledRadii) {
            for (int column = 0; column < row.length; column++) {
                row[column] *= Math.max(0, factor);
            }
        }
        return new TerrainBlendRadii(scaledRadii, roundness);
    }

    private static double @NotNull [] @NotNull [] copyOf(double @NotNull [] @NotNull [] values) {
        double[][] copy = new double[values.length][];
        for (int row = 0; row < values.length; row++) {
            copy[row] = values[row].clone();
        }
        return copy;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof TerrainBlendRadii otherRadii && Arrays.deepEquals(radii, otherRadii.radii)
                && Arrays.deepEquals(roundness, otherRadii.roundness);
    }

    @Override
    public int hashCode() {
        return 31 * Arrays.deepHashCode(radii) + Arrays.deepHashCode(roundness);
    }
}
