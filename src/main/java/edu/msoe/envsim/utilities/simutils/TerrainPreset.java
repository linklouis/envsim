package edu.msoe.envsim.utilities.simutils;

import org.jetbrains.annotations.NotNull;

/**
 * Starting layouts for a new terrain, which can be painted over afterwards.
 * Each one decides the terrain of every tile from where the tile is, so it works for a terrain of any size.
 */
public enum TerrainPreset {
    GRASSLAND("Grassland", (tileX, tileY, width, height) -> TerrainType.STANDARD),
    DESERT("Desert", (tileX, tileY, width, height) -> TerrainType.DESERT),
    MARSH("Marsh", (tileX, tileY, width, height) -> TerrainType.MARSH),
    OPEN_WATER("Open Water", (tileX, tileY, width, height) -> TerrainType.WATER),
    /** Land on the left half and water on the right half, like the default Standard terrain. */
    COAST("Coast", (tileX, tileY, width, height) -> (tileX < width / 2) ? TerrainType.STANDARD : TerrainType.WATER),
    /** A round island in the middle of the water, like the default Island terrain. */
    ISLAND("Island", (tileX, tileY, width, height) ->
            isWithinCentralCircle(tileX, tileY, width, height, 0.35) ? TerrainType.STANDARD : TerrainType.WATER),
    LAKE("Lake", (tileX, tileY, width, height) ->
            isWithinCentralCircle(tileX, tileY, width, height, 0.25) ? TerrainType.WATER : TerrainType.STANDARD);

    @FunctionalInterface
    private interface TerrainPattern {
        TerrainType terrainAt(int tileX, int tileY, int width, int height);
    }

    private final String displayName;
    private final TerrainPattern pattern;

    TerrainPreset(@NotNull String displayName, @NotNull TerrainPattern pattern) {
        this.displayName = displayName;
        this.pattern = pattern;
    }

    public @NotNull String getDisplayName() {
        return displayName;
    }

    /**
     * @param tileX  Which column of tiles, from 0 to {@code width - 1}
     * @param tileY  Which row of tiles, from 0 to {@code height - 1}
     * @param width  How many columns of tiles the whole terrain has
     * @param height How many rows of tiles the whole terrain has
     * @return What this preset puts at that tile of a terrain of that size
     */
    public @NotNull TerrainType terrainAt(int tileX, int tileY, int width, int height) {
        return pattern.terrainAt(tileX, tileY, width, height);
    }

    /**
     * @param radiusAsShareOfShorterSide The circle's radius, as a portion of whichever side of the terrain is shorter
     */
    private static boolean isWithinCentralCircle(int tileX, int tileY, int width, int height, double radiusAsShareOfShorterSide) {
        double distanceFromCenter = Math.hypot(tileX - width / 2.0, tileY - height / 2.0);
        return distanceFromCenter <= Math.min(width, height) * radiusAsShareOfShorterSide;
    }
}