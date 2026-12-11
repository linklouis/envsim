package edu.msoe.envsim.utilities.simutils.fertility;

import edu.msoe.envsim.utilities.simutils.TerrainType;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;

/**
 * Works out how far every tile is from the nearest water tile, so food can prefer riverbanks and shores.
 * <p>
 * Distances are in tiles, counting diagonal steps as one, so the area within a given distance of a
 * water tile is a square rather than a circle. Water tiles are 0 away from water.
 * </p>
 */
public final class WaterDistanceField {
    /** The distance given to every tile when the terrain has no water at all. */
    public static final int NO_WATER = Integer.MAX_VALUE;

    private WaterDistanceField() {
    }

    /**
     * A breadth-first search that starts from every water tile at once, so each tile is reached
     * first by the water tile closest to it. Every tile is visited once.
     *
     * @return The distance to water for every tile, as {@code distances[tileX * heightInTiles + tileY]}
     */
    public static int @NotNull [] compute(int widthInTiles, int heightInTiles, @NotNull TerrainLookup terrain) {
        int tileCount = widthInTiles * heightInTiles;
        int[] distances = new int[tileCount];
        Arrays.fill(distances, NO_WATER);

        int[] tilesToVisit = new int[tileCount];
        int nextTileToVisit = 0;
        int tilesQueued = 0;

        for (int tileX = 0; tileX < widthInTiles; tileX++) {
            for (int tileY = 0; tileY < heightInTiles; tileY++) {
                if (terrain.terrainAt(tileX, tileY) == TerrainType.WATER) {
                    int tileIndex = tileX * heightInTiles + tileY;
                    distances[tileIndex] = 0;
                    tilesToVisit[tilesQueued++] = tileIndex;
                }
            }
        }

        while (nextTileToVisit < tilesQueued) {
            int tileIndex = tilesToVisit[nextTileToVisit++];
            int tileX = tileIndex / heightInTiles;
            int tileY = tileIndex % heightInTiles;
            int neighbourDistance = distances[tileIndex] + 1;

            for (int offsetX = -1; offsetX <= 1; offsetX++) {
                for (int offsetY = -1; offsetY <= 1; offsetY++) {
                    int neighbourX = tileX + offsetX;
                    int neighbourY = tileY + offsetY;
                    if (neighbourX < 0 || neighbourX >= widthInTiles || neighbourY < 0 || neighbourY >= heightInTiles) continue;

                    int neighbourIndex = neighbourX * heightInTiles + neighbourY;
                    // Already reached means already reached by closer water, since the search goes outward one step at a time
                    if (distances[neighbourIndex] != NO_WATER) continue;

                    distances[neighbourIndex] = neighbourDistance;
                    tilesToVisit[tilesQueued++] = neighbourIndex;
                }
            }
        }
        return distances;
    }
}