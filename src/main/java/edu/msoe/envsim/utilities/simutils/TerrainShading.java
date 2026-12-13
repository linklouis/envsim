package edu.msoe.envsim.utilities.simutils;

import javafx.scene.image.PixelFormat;
import javafx.scene.image.PixelWriter;
import javafx.scene.paint.Color;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Draws terrain with soft edges where some kinds of terrain meet: desert and grass, grass and marsh, and marsh and water.
 * Every other pair (water against grass, say) keeps a hard edge.
 * <p>
 * This is only how the terrain looks. Which tile is which type, and everything the simulation does with it, stays the same.
 * </p>
 * <p>
 * A terrain that is shaded is drawn into an image that has {@link #PIXELS_PER_TILE} pixels along each side of every tile,
 * instead of one pixel per tile. Each of those pixels averages the colors of the tiles near it.
 * </p>
 */
public final class TerrainShading {
    /** How many pixels across a tile is in a shaded image. */
    public static final int PIXELS_PER_TILE = 4;

    /** Each terrain type's color as an ARGB number, by ordinal. */
    private static final int[] TERRAIN_COLORS_ARGB = createTerrainColors();

    /** Gives {@link #paintTiles} the terrain of each tile. */
    @FunctionalInterface
    public interface TileSource {
        /** @return The terrain at a tile that is inside the terrain, or {@code null} if it hasn't been set yet */
        @Nullable TerrainType typeAt(int tileX, int tileY);
    }

    private TerrainShading() {
    }

    /**
     * @return Whether the edge between these two kinds of terrain is drawn soft
     */
    public static boolean fadesBetween(@NotNull TerrainType first, @NotNull TerrainType second) {
        return isFadingPair(first, second, TerrainType.DESERT, TerrainType.STANDARD)
                || isFadingPair(first, second, TerrainType.STANDARD, TerrainType.MARSH)
                || isFadingPair(first, second, TerrainType.MARSH, TerrainType.WATER);
    }

    private static boolean isFadingPair(@NotNull TerrainType first, @NotNull TerrainType second,
                                        @NotNull TerrainType oneSide, @NotNull TerrainType otherSide) {
        return (first == oneSide && second == otherSide) || (first == otherSide && second == oneSide);
    }

    /**
     * Draws some tiles, and the tiles around them that their change can reach, into a shaded image.
     * <p>
     * Each pixel is the average of the colors of the tiles near it, with the nearest counting most. A tile only counts
     * with its own color if it is a kind that fades with the pixel's tile, otherwise it counts as the pixel's tile. So
     * a tile that no fading terrain is near is just its own color.
     * </p>
     *
     * @param writer         Writes to an image that is {@link #PIXELS_PER_TILE} times as wide and tall as the terrain is in tiles
     * @param source         Where to find the terrain of each tile
     * @param widthInTiles   How many columns of tiles the terrain has
     * @param heightInTiles  How many rows of tiles the terrain has
     * @param firstChangedX  The first column of changed tiles (everything is inclusive)
     * @param firstChangedY  The first row of changed tiles
     * @param lastChangedX   The last column of changed tiles
     * @param lastChangedY   The last row of changed tiles
     * @param blendRadius    How far, in tiles, the colors of tiles reach. A radius of 1 blends only between neighboring tiles.
     */
    public static void paintTiles(@NotNull PixelWriter writer, @NotNull TileSource source, int widthInTiles, int heightInTiles,
                                  int firstChangedX, int firstChangedY, int lastChangedX, int lastChangedY, double blendRadius) {
        // Tiles farther than the radius have no say in a tile's color, so a change can only reach that far
        int reach = (int) Math.ceil(blendRadius) + 1;
        int firstTileX = Math.max(0, firstChangedX - reach);
        int firstTileY = Math.max(0, firstChangedY - reach);
        int lastTileX = Math.min(widthInTiles - 1, lastChangedX + reach);
        int lastTileY = Math.min(heightInTiles - 1, lastChangedY + reach);
        if (lastTileX < firstTileX || lastTileY < firstTileY) return;

        int blockWidth = (lastTileX - firstTileX + 1) * PIXELS_PER_TILE;
        int blockHeight = (lastTileY - firstTileY + 1) * PIXELS_PER_TILE;
        int[] pixels = new int[blockWidth * blockHeight];

        int windowRadius = (int) Math.ceil(blendRadius);
        int windowSize = 2 * windowRadius + 1;
        double[] weightsX = new double[windowSize];
        double[] weightsY = new double[windowSize];
        TerrainType[][] window = new TerrainType[windowSize][windowSize];

        for (int tileY = firstTileY; tileY <= lastTileY; tileY++) {
            for (int tileX = firstTileX; tileX <= lastTileX; tileX++) {
                TerrainType ownType = source.typeAt(tileX, tileY);
                if (ownType == null) continue;

                // The terrain around the tile that blends with it, and whether there is any
                boolean anyBlendingTile = false;
                for (int windowY = 0; windowY < windowSize; windowY++) {
                    for (int windowX = 0; windowX < windowSize; windowX++) {
                        TerrainType neighborType = null;
                        int neighborX = tileX + windowX - windowRadius;
                        int neighborY = tileY + windowY - windowRadius;
                        if (neighborX >= 0 && neighborX < widthInTiles && neighborY >= 0 && neighborY < heightInTiles) {
                            neighborType = source.typeAt(neighborX, neighborY);
                        }
                        window[windowY][windowX] = neighborType;
                        if (neighborType != null && fadesBetween(ownType, neighborType)) anyBlendingTile = true;
                    }
                }

                int ownColor = TERRAIN_COLORS_ARGB[ownType.ordinal()];
                for (int pixelY = 0; pixelY < PIXELS_PER_TILE; pixelY++) {
                    for (int pixelX = 0; pixelX < PIXELS_PER_TILE; pixelX++) {
                        int color = ownColor;
                        if (anyBlendingTile) {
                            color = blendedColor(ownType, window, windowRadius, pixelX, pixelY, blendRadius, weightsX, weightsY);
                        }
                        int blockX = (tileX - firstTileX) * PIXELS_PER_TILE + pixelX;
                        int blockY = (tileY - firstTileY) * PIXELS_PER_TILE + pixelY;
                        pixels[blockY * blockWidth + blockX] = color;
                    }
                }
            }
        }
        writer.setPixels(firstTileX * PIXELS_PER_TILE, firstTileY * PIXELS_PER_TILE, blockWidth, blockHeight,
                PixelFormat.getIntArgbInstance(), pixels, 0, blockWidth);
    }

    /**
     * The color of one pixel of a tile: the average of the tiles around it, nearest counting most, and none counting from the radius on.
     */
    private static int blendedColor(@NotNull TerrainType ownType, TerrainType @NotNull [][] window, int windowRadius,
                                    int pixelX, int pixelY, double blendRadius, double @NotNull [] weightsX, double @NotNull [] weightsY) {
        // Where the pixel is within its tile, from 0 to 1
        double positionX = (pixelX + 0.5) / PIXELS_PER_TILE;
        double positionY = (pixelY + 0.5) / PIXELS_PER_TILE;
        for (int offset = -windowRadius; offset <= windowRadius; offset++) {
            // The distance from the pixel to the middle of the tile that is that many tiles over
            weightsX[offset + windowRadius] = Math.max(0, 1 - Math.abs(offset + 0.5 - positionX) / blendRadius);
            weightsY[offset + windowRadius] = Math.max(0, 1 - Math.abs(offset + 0.5 - positionY) / blendRadius);
        }

        double totalWeight = 0;
        double red = 0;
        double green = 0;
        double blue = 0;
        for (int windowY = 0; windowY < window.length; windowY++) {
            for (int windowX = 0; windowX < window.length; windowX++) {
                TerrainType neighborType = window[windowY][windowX];
                double weight = weightsX[windowX] * weightsY[windowY];
                if (neighborType == null || weight <= 0) continue;

                // Terrain that doesn't fade into this tile's counts as this tile's own, so it keeps its hard edge
                TerrainType shownType = fadesBetween(ownType, neighborType) ? neighborType : ownType;
                int shownColor = TERRAIN_COLORS_ARGB[shownType.ordinal()];
                red += weight * ((shownColor >> 16) & 0xFF);
                green += weight * ((shownColor >> 8) & 0xFF);
                blue += weight * (shownColor & 0xFF);
                totalWeight += weight;
            }
        }
        if (totalWeight <= 0) return TERRAIN_COLORS_ARGB[ownType.ordinal()];
        return 0xFF000000 | ((int) Math.round(red / totalWeight) << 16) | ((int) Math.round(green / totalWeight) << 8)
                | (int) Math.round(blue / totalWeight);
    }

    private static int @NotNull [] createTerrainColors() {
        TerrainType[] terrainTypes = TerrainType.values();
        int[] colors = new int[terrainTypes.length];
        for (int index = 0; index < terrainTypes.length; index++) {
            Color color = terrainTypes[index].getColor();
            colors[index] = 0xFF000000
                    | ((int) Math.round(color.getRed() * 255) << 16)
                    | ((int) Math.round(color.getGreen() * 255) << 8)
                    | (int) Math.round(color.getBlue() * 255);
        }
        return colors;
    }
}
