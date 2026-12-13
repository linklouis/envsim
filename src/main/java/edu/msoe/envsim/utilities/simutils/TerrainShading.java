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
        // How much each tile of the window counts for each pixel of a tile. The same for every tile, so worked out once.
        double[][] weightsByPixel = new double[PIXELS_PER_TILE][windowSize];
        for (int pixel = 0; pixel < PIXELS_PER_TILE; pixel++) {
            double positionInTile = (pixel + 0.5) / PIXELS_PER_TILE;
            for (int offset = -windowRadius; offset <= windowRadius; offset++) {
                // The distance from the pixel to the middle of the tile that is that many tiles over
                weightsByPixel[pixel][offset + windowRadius] = Math.max(0, 1 - Math.abs(offset + 0.5 - positionInTile) / blendRadius);
            }
        }
        // The color each tile of the window counts as, or -1 for no tile
        int[][] windowColors = new int[windowSize][windowSize];

        for (int tileY = firstTileY; tileY <= lastTileY; tileY++) {
            for (int tileX = firstTileX; tileX <= lastTileX; tileX++) {
                TerrainType ownType = source.typeAt(tileX, tileY);
                if (ownType == null) continue;

                int ownColor = TERRAIN_COLORS_ARGB[ownType.ordinal()];
                boolean anyBlendingTile = false;
                for (int windowY = 0; windowY < windowSize; windowY++) {
                    int neighborY = tileY + windowY - windowRadius;
                    for (int windowX = 0; windowX < windowSize; windowX++) {
                        int neighborX = tileX + windowX - windowRadius;
                        TerrainType neighborType = null;
                        if (neighborX >= 0 && neighborX < widthInTiles && neighborY >= 0 && neighborY < heightInTiles) {
                            neighborType = source.typeAt(neighborX, neighborY);
                        }
                        if (neighborType == null) {
                            windowColors[windowY][windowX] = -1;
                        } else if (fadesBetween(ownType, neighborType)) {
                            // Terrain that doesn't fade into this tile's counts as this tile's own, so it keeps its hard edge
                            windowColors[windowY][windowX] = TERRAIN_COLORS_ARGB[neighborType.ordinal()];
                            anyBlendingTile = true;
                        } else {
                            windowColors[windowY][windowX] = ownColor;
                        }
                    }
                }

                for (int pixelY = 0; pixelY < PIXELS_PER_TILE; pixelY++) {
                    for (int pixelX = 0; pixelX < PIXELS_PER_TILE; pixelX++) {
                        int color = anyBlendingTile
                                ? averageColor(windowColors, weightsByPixel[pixelX], weightsByPixel[pixelY], ownColor)
                                : ownColor;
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
     * The color of one pixel of a tile: the average of the colors of the tiles around it, nearest counting most.
     */
    private static int averageColor(int @NotNull [][] windowColors, double @NotNull [] weightsX, double @NotNull [] weightsY,
                                    int fallbackColor) {
        double totalWeight = 0;
        double red = 0;
        double green = 0;
        double blue = 0;
        for (int windowY = 0; windowY < windowColors.length; windowY++) {
            double weightY = weightsY[windowY];
            if (weightY <= 0) continue;

            for (int windowX = 0; windowX < windowColors.length; windowX++) {
                int color = windowColors[windowY][windowX];
                double weight = weightsX[windowX] * weightY;
                if (color == -1 || weight <= 0) continue;

                red += weight * ((color >> 16) & 0xFF);
                green += weight * ((color >> 8) & 0xFF);
                blue += weight * (color & 0xFF);
                totalWeight += weight;
            }
        }
        if (totalWeight <= 0) return fallbackColor;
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
