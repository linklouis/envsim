package edu.msoe.envsim.utilities.simutils.fertility;

import edu.msoe.envsim.utilities.simutils.TerrainType;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Where one type of food likes to grow. This only describes the terrain, and it never changes while the game runs
 * (the player can edit food types in the food library, which makes new habitats for the next game).
 * How fertile the soil currently is gets layered on top by the {@link FertilityMap}.
 * <p>
 * A tile's habitat weight is made of two parts that are added together:
 * </p>
 * <ul>
 *     <li>How well the food grows on that kind of terrain anywhere ({@link Builder#growsOn}).</li>
 *     <li>An extra amount near water ({@link Builder#growsAlongWaterOn}). It is largest at the preferred distance
 *         from water and fades out from there, so it can make riverbanks green even in a desert.</li>
 * </ul>
 * <p>
 * For example, food that only grows on the water's edge grows nowhere on its own and only grows along water:
 * </p>
 * <pre>{@code
 * FoodHabitat.builder()
 *         .growsAlongWaterOn(TerrainType.STANDARD, 1.0)
 *         .growsAlongWaterOn(TerrainType.DESERT, 1.0)
 *         .withWaterEdgeShape(1, 1)
 *         .build();
 * }</pre>
 */
public final class FoodHabitat {
    private static final int TERRAIN_TYPE_COUNT = TerrainType.values().length;

    private final double[] growthWeightByTerrainType;
    private final double[] waterEdgeWeightByTerrainType;
    private final double preferredWaterDistanceInTiles;
    private final double waterEdgeWidthInTiles;

    private FoodHabitat(@NotNull Builder builder) {
        this.growthWeightByTerrainType = builder.growthWeightByTerrainType.clone();
        this.waterEdgeWeightByTerrainType = builder.waterEdgeWeightByTerrainType.clone();
        this.preferredWaterDistanceInTiles = builder.preferredWaterDistanceInTiles;
        this.waterEdgeWidthInTiles = builder.waterEdgeWidthInTiles;
    }

    @Contract(" -> new")
    public static @NotNull Builder builder() {
        return new Builder();
    }

    /**
     * @param distanceToWaterInTiles From {@link WaterDistanceField}, which may be {@link WaterDistanceField#NO_WATER}
     * @return How well this food grows on a tile, ignoring the soil. 0 means it never grows there.
     */
    public double weightAt(@NotNull TerrainType terrainType, int distanceToWaterInTiles) {
        int terrainIndex = terrainType.ordinal();
        double weight = growthWeightByTerrainType[terrainIndex];

        double waterEdgeWeight = waterEdgeWeightByTerrainType[terrainIndex];
        if (waterEdgeWeight > 0 && distanceToWaterInTiles != WaterDistanceField.NO_WATER) {
            double distanceFromPreferred = (distanceToWaterInTiles - preferredWaterDistanceInTiles) / waterEdgeWidthInTiles;
            weight += waterEdgeWeight * Math.exp(-distanceFromPreferred * distanceFromPreferred);
        }
        return weight;
    }

    /**
     * @return How densely the food grows anywhere on this terrain, see {@link Builder#growsOn}
     */
    public double getGrowthWeight(@NotNull TerrainType terrainType) {
        return growthWeightByTerrainType[terrainType.ordinal()];
    }

    /**
     * @return How much more densely the food grows on this terrain near water, see {@link Builder#growsAlongWaterOn}
     */
    public double getWaterEdgeWeight(@NotNull TerrainType terrainType) {
        return waterEdgeWeightByTerrainType[terrainType.ordinal()];
    }

    public double getPreferredWaterDistanceInTiles() {
        return preferredWaterDistanceInTiles;
    }

    public double getWaterEdgeWidthInTiles() {
        return waterEdgeWidthInTiles;
    }

    /**
     * @return Whether the food can grow anywhere at all, on its own or along water
     */
    public boolean growsAnywhere() {
        for (int terrainIndex = 0; terrainIndex < TERRAIN_TYPE_COUNT; terrainIndex++) {
            if (growthWeightByTerrainType[terrainIndex] > 0 || waterEdgeWeightByTerrainType[terrainIndex] > 0) return true;
        }
        return false;
    }

    public static final class Builder {
        private final double[] growthWeightByTerrainType = new double[TERRAIN_TYPE_COUNT];
        private final double[] waterEdgeWeightByTerrainType = new double[TERRAIN_TYPE_COUNT];
        private double preferredWaterDistanceInTiles = 1;
        private double waterEdgeWidthInTiles = 2;

        private Builder() {
        }

        /**
         * @param weight How densely the food grows anywhere on this terrain, compared to an ordinary tile at 1.
         *               0 means never. It can be much more than 1.
         */
        @Contract("_, _ -> this")
        public @NotNull Builder growsOn(@NotNull TerrainType terrainType, double weight) {
            growthWeightByTerrainType[terrainType.ordinal()] = requireNonNegative(weight);
            return this;
        }

        /**
         * @param weight How much more densely the food grows on this terrain at its preferred distance from water.
         *               Weights are relative densities, so a thin strip like a shoreline needs a big one (tens)
         *               for the food to still be common there.
         */
        @Contract("_, _ -> this")
        public @NotNull Builder growsAlongWaterOn(@NotNull TerrainType terrainType, double weight) {
            waterEdgeWeightByTerrainType[terrainType.ordinal()] = requireNonNegative(weight);
            return this;
        }

        /**
         * @param preferredDistanceInTiles How far from water the water bonus is strongest. Water tiles are 0 away.
         * @param widthInTiles             About how far from the preferred distance the bonus has faded to a third
         */
        @Contract("_, _ -> this")
        public @NotNull Builder withWaterEdgeShape(double preferredDistanceInTiles, double widthInTiles) {
            if (widthInTiles <= 0) throw new IllegalArgumentException("The water edge must have a positive width: " + widthInTiles);
            this.preferredWaterDistanceInTiles = preferredDistanceInTiles;
            this.waterEdgeWidthInTiles = widthInTiles;
            return this;
        }

        @Contract(" -> new")
        public @NotNull FoodHabitat build() {
            return new FoodHabitat(this);
        }

        private static double requireNonNegative(double weight) {
            if (!(weight >= 0)) throw new IllegalArgumentException("Habitat weights can't be negative: " + weight);
            return weight;
        }
    }
}