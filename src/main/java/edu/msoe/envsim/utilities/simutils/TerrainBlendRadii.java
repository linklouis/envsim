package edu.msoe.envsim.utilities.simutils;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * How each pair of terrain types blends into each other (see {@link TerrainShading}):
 * <ul>
 *     <li>The <b>radius</b>: how far, in tiles. Zero keeps a hard edge between them.</li>
 *     <li>The <b>roundness</b>, from 0 to 1: at 0 they reach into each other in ragged patches and islands, and at 1 they
 *         meet along a smooth, rounded edge that fades from one color to the other.</li>
 * </ul>
 * Pairs are kept by the terrain types' ids, so it works for any list of terrain types, and a pair that was never set
 * has a hard edge. Never changes once made, so it can be handed to other threads.
 */
public final class TerrainBlendRadii {
    /** Two different terrain types, in the order {@link #pairKey} puts them. */
    public record Pair(@NotNull TerrainType first, @NotNull TerrainType second) {
    }

    /**
     * How a pair of built-in terrain types blends when the player hasn't chosen
     */
    private record DefaultBlend(@NotNull TerrainType oneSide, @NotNull TerrainType otherSide, double radius, double roundness) {
        private boolean isFor(@NotNull TerrainType first, @NotNull TerrainType second) {
            return (first.isSameKindAs(oneSide) && second.isSameKindAs(otherSide))
                    || (first.isSameKindAs(otherSide) && second.isSameKindAs(oneSide));
        }
    }

    private static final List<DefaultBlend> DEFAULT_BLENDS = List.of(
            new DefaultBlend(TerrainType.DESERT, TerrainType.STANDARD, 6.0, 0.1),
            new DefaultBlend(TerrainType.DESERT, TerrainType.MARSH, 2.5, 0.05),
            new DefaultBlend(TerrainType.DESERT, TerrainType.WATER, 1.5, 0.5),
            new DefaultBlend(TerrainType.STANDARD, TerrainType.MARSH, 8.5, 0.1),
            new DefaultBlend(TerrainType.STANDARD, TerrainType.WATER, 5.5, 0.55),
            new DefaultBlend(TerrainType.MARSH, TerrainType.WATER, 9.0, 0.1));

    /** By {@link #pairKey} */
    private final Map<String, Double> radii;
    /** By {@link #pairKey}. A pair not in here has {@link #defaultRoundness}. */
    private final Map<String, Double> roundness;
    private final double largestRadius;

    private TerrainBlendRadii(@NotNull Map<String, Double> radii, @NotNull Map<String, Double> roundness) {
        this.radii = Map.copyOf(radii);
        this.roundness = Map.copyOf(roundness);
        double largest = 0;
        for (double radius : radii.values()) {
            largest = Math.max(largest, radius);
        }
        this.largestRadius = largest;
    }

    /** No blending at all */
    public static @NotNull TerrainBlendRadii none() {
        return new TerrainBlendRadii(Map.of(), Map.of());
    }

    /**
     * @return Every pair of different terrain types in the list, once each
     */
    public static @NotNull List<Pair> allPairs(@NotNull List<TerrainType> terrainTypes) {
        List<Pair> pairs = new ArrayList<>();
        for (int first = 0; first < terrainTypes.size(); first++) {
            for (int second = first + 1; second < terrainTypes.size(); second++) {
                pairs.add(new Pair(terrainTypes.get(first), terrainTypes.get(second)));
            }
        }
        return pairs;
    }

    /**
     * @return The name of a pair of terrain types, the same either way round: their ids, built-in ones first in their
     * usual order, then the player's in id order, joined by a dot
     */
    public static @NotNull String pairKey(@NotNull String firstId, @NotNull String secondId) {
        boolean firstComesFirst = compareIds(firstId, secondId) <= 0;
        return firstComesFirst ? firstId + "." + secondId : secondId + "." + firstId;
    }

    private static int compareIds(@NotNull String firstId, @NotNull String secondId) {
        int firstBuiltInIndex = TerrainType.indexOfId(TerrainType.BUILT_IN_TERRAIN_TYPES, firstId);
        int secondBuiltInIndex = TerrainType.indexOfId(TerrainType.BUILT_IN_TERRAIN_TYPES, secondId);
        if (firstBuiltInIndex >= 0 && secondBuiltInIndex >= 0) return Integer.compare(firstBuiltInIndex, secondBuiltInIndex);
        if (firstBuiltInIndex >= 0) return -1;
        if (secondBuiltInIndex >= 0) return 1;
        return firstId.compareTo(secondId);
    }

    private static @NotNull String pairKey(@NotNull TerrainType first, @NotNull TerrainType second) {
        return pairKey(first.getId(), second.getId());
    }

    /**
     * @return How far two terrains blend when the player hasn't chosen. The built-in pairs have their own, and other pairs don't blend.
     */
    public static double defaultRadius(@NotNull TerrainType first, @NotNull TerrainType second) {
        for (DefaultBlend defaultBlend : DEFAULT_BLENDS) {
            if (defaultBlend.isFor(first, second)) return defaultBlend.radius();
        }
        return 0;
    }

    /**
     * @return How round two terrains' meeting is when the player hasn't chosen. The built-in pairs have their own.
     * For other pairs, water meets dry land (grass or desert) along a smooth shoreline, and every other pair reaches
     * into each other in patches.
     */
    public static double defaultRoundness(@NotNull TerrainType first, @NotNull TerrainType second) {
        for (DefaultBlend defaultBlend : DEFAULT_BLENDS) {
            if (defaultBlend.isFor(first, second)) return defaultBlend.roundness();
        }
        boolean oneIsWater = first.countsAsWater() || second.countsAsWater();
        boolean oneIsMarsh = first.isSameKindAs(TerrainType.MARSH) || second.isSameKindAs(TerrainType.MARSH);
        return (oneIsWater && !oneIsMarsh) ? 1 : 0;
    }

    public double between(@NotNull TerrainType first, @NotNull TerrainType second) {
        return between(first.getId(), second.getId());
    }

    public double between(@NotNull String firstId, @NotNull String secondId) {
        if (firstId.equals(secondId)) return 0;
        return radii.getOrDefault(pairKey(firstId, secondId), 0.0);
    }

    public double roundnessBetween(@NotNull TerrainType first, @NotNull TerrainType second) {
        Double chosenRoundness = roundness.get(pairKey(first, second));
        return (chosenRoundness != null) ? chosenRoundness : defaultRoundness(first, second);
    }

    /**
     * @return Whether the player has chosen this pair's roundness
     */
    public boolean hasRoundnessFor(@NotNull String firstId, @NotNull String secondId) {
        return roundness.containsKey(pairKey(firstId, secondId));
    }

    /**
     * @return The widest blend of any pair, including pairs of terrain types that aren't in any list right now
     */
    public double largest() {
        return largestRadius;
    }

    /**
     * @return A copy with one pair's radius changed
     */
    public @NotNull TerrainBlendRadii with(@NotNull TerrainType first, @NotNull TerrainType second, double radius) {
        return with(first.getId(), second.getId(), radius);
    }

    /**
     * @return A copy with one pair's radius changed
     */
    public @NotNull TerrainBlendRadii with(@NotNull String firstId, @NotNull String secondId, double radius) {
        if (firstId.equals(secondId)) return this;
        Map<String, Double> newRadii = new HashMap<>(radii);
        newRadii.put(pairKey(firstId, secondId), Math.max(0, radius));
        return new TerrainBlendRadii(newRadii, roundness);
    }

    /**
     * @return A copy with one pair's roundness changed
     */
    public @NotNull TerrainBlendRadii withRoundness(@NotNull TerrainType first, @NotNull TerrainType second, double newRoundness) {
        return withRoundness(first.getId(), second.getId(), newRoundness);
    }

    /**
     * @return A copy with one pair's roundness changed
     */
    public @NotNull TerrainBlendRadii withRoundness(@NotNull String firstId, @NotNull String secondId, double newRoundness) {
        if (firstId.equals(secondId)) return this;
        Map<String, Double> newRoundnesses = new HashMap<>(roundness);
        newRoundnesses.put(pairKey(firstId, secondId), Math.clamp(newRoundness, 0, 1));
        return new TerrainBlendRadii(radii, newRoundnesses);
    }

    /**
     * @return A copy with every radius multiplied by {@code factor}, for the overall blend amount
     */
    public @NotNull TerrainBlendRadii scaledBy(double factor) {
        Map<String, Double> scaledRadii = new HashMap<>();
        for (Map.Entry<String, Double> entry : radii.entrySet()) {
            scaledRadii.put(entry.getKey(), entry.getValue() * Math.max(0, factor));
        }
        return new TerrainBlendRadii(scaledRadii, roundness);
    }

    /**
     * The radii and roundness of every pair in one list of terrain types, by ordinal, which is quick to look up while drawing.
     */
    record ForTypes(double @NotNull [] @NotNull [] radii, double @NotNull [] @NotNull [] roundness, double largest) {
    }

    @NotNull ForTypes forTypes(@NotNull List<TerrainType> terrainTypes) {
        int count = terrainTypes.size();
        double[][] radiiByOrdinal = new double[count][count];
        double[][] roundnessByOrdinal = new double[count][count];
        double largest = 0;
        for (int first = 0; first < count; first++) {
            for (int second = 0; second < count; second++) {
                if (first == second) continue;
                radiiByOrdinal[first][second] = between(terrainTypes.get(first), terrainTypes.get(second));
                roundnessByOrdinal[first][second] = roundnessBetween(terrainTypes.get(first), terrainTypes.get(second));
                largest = Math.max(largest, radiiByOrdinal[first][second]);
            }
        }
        return new ForTypes(radiiByOrdinal, roundnessByOrdinal, largest);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof TerrainBlendRadii otherRadii && radii.equals(otherRadii.radii)
                && roundness.equals(otherRadii.roundness);
    }

    @Override
    public int hashCode() {
        return 31 * radii.hashCode() + roundness.hashCode();
    }
}
