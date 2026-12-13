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
 * instead of one pixel per tile. Each of those pixels takes some of the color of the tile it is nearest to across the edge.
 * </p>
 */
public final class TerrainShading {
    /** How many pixels across a tile is in a shaded image. */
    public static final int PIXELS_PER_TILE = 4;

    /** Each terrain type's color as an ARGB number, by ordinal. */
    private static final int[] TERRAIN_COLORS_ARGB = createTerrainColors();

    /** How far into a tile, on each of its {@link #PIXELS_PER_TILE} pixels, the color of the neighbor reaches. Never more than a half. */
    private static final double[] NEIGHBOR_SHARES = createNeighborShares();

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
     * Draws some tiles, and the tiles next to them, which are the only others their change can reach, into a shaded image.
     *
     * @param writer         Writes to an image that is {@link #PIXELS_PER_TILE} times as wide and tall as the terrain is in tiles
     * @param source         Where to find the terrain of each tile
     * @param widthInTiles   How many columns of tiles the terrain has
     * @param heightInTiles  How many rows of tiles the terrain has
     * @param firstChangedX  The first column of changed tiles (everything is inclusive)
     * @param firstChangedY  The first row of changed tiles
     * @param lastChangedX   The last column of changed tiles
     * @param lastChangedY   The last row of changed tiles
     */
    public static void paintTiles(@NotNull PixelWriter writer, @NotNull TileSource source, int widthInTiles, int heightInTiles,
                                  int firstChangedX, int firstChangedY, int lastChangedX, int lastChangedY) {
        int firstTileX = Math.max(0, firstChangedX - 1);
        int firstTileY = Math.max(0, firstChangedY - 1);
        int lastTileX = Math.min(widthInTiles - 1, lastChangedX + 1);
        int lastTileY = Math.min(heightInTiles - 1, lastChangedY + 1);
        if (lastTileX < firstTileX || lastTileY < firstTileY) return;

        int blockWidth = (lastTileX - firstTileX + 1) * PIXELS_PER_TILE;
        int blockHeight = (lastTileY - firstTileY + 1) * PIXELS_PER_TILE;
        int[] pixels = new int[blockWidth * blockHeight];

        for (int tileY = firstTileY; tileY <= lastTileY; tileY++) {
            for (int tileX = firstTileX; tileX <= lastTileX; tileX++) {
                TerrainType ownType = source.typeAt(tileX, tileY);
                if (ownType == null) continue;

                TerrainType[] neighborsAlongX = {fadingNeighbor(source, ownType, tileX - 1, tileY, widthInTiles, heightInTiles),
                        fadingNeighbor(source, ownType, tileX + 1, tileY, widthInTiles, heightInTiles)};
                TerrainType[] neighborsAlongY = {fadingNeighbor(source, ownType, tileX, tileY - 1, widthInTiles, heightInTiles),
                        fadingNeighbor(source, ownType, tileX, tileY + 1, widthInTiles, heightInTiles)};

                for (int pixelY = 0; pixelY < PIXELS_PER_TILE; pixelY++) {
                    for (int pixelX = 0; pixelX < PIXELS_PER_TILE; pixelX++) {
                        int color = TERRAIN_COLORS_ARGB[ownType.ordinal()];
                        // The first half of the tile is nearer the neighbor before it, and the second half the one after
                        TerrainType neighborX = neighborsAlongX[pixelX < PIXELS_PER_TILE / 2 ? 0 : 1];
                        if (neighborX != null) {
                            color = blend(color, TERRAIN_COLORS_ARGB[neighborX.ordinal()], NEIGHBOR_SHARES[pixelX]);
                        }
                        TerrainType neighborY = neighborsAlongY[pixelY < PIXELS_PER_TILE / 2 ? 0 : 1];
                        if (neighborY != null) {
                            color = blend(color, TERRAIN_COLORS_ARGB[neighborY.ordinal()], NEIGHBOR_SHARES[pixelY]);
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
     * @return The neighbor's terrain if the edge with it is drawn soft, or {@code null} if it isn't, or there is no neighbor
     */
    private static @Nullable TerrainType fadingNeighbor(@NotNull TileSource source, @NotNull TerrainType ownType, int neighborX,
                                                        int neighborY, int widthInTiles, int heightInTiles) {
        if (neighborX < 0 || neighborX >= widthInTiles || neighborY < 0 || neighborY >= heightInTiles) return null;

        TerrainType neighborType = source.typeAt(neighborX, neighborY);
        return (neighborType != null && fadesBetween(ownType, neighborType)) ? neighborType : null;
    }

    private static int blend(int ownColor, int neighborColor, double neighborShare) {
        int alpha = 0xFF000000;
        int red = blendChannel(ownColor >> 16, neighborColor >> 16, neighborShare);
        int green = blendChannel(ownColor >> 8, neighborColor >> 8, neighborShare);
        int blue = blendChannel(ownColor, neighborColor, neighborShare);
        return alpha | (red << 16) | (green << 8) | blue;
    }

    private static int blendChannel(int ownChannel, int neighborChannel, double neighborShare) {
        int own = ownChannel & 0xFF;
        int neighbor = neighborChannel & 0xFF;
        return (int) Math.round(own + (neighbor - own) * neighborShare);
    }

    private static double @NotNull [] createNeighborShares() {
        double[] shares = new double[PIXELS_PER_TILE];
        for (int pixel = 0; pixel < PIXELS_PER_TILE; pixel++) {
            double positionInTile = (pixel + 0.5) / PIXELS_PER_TILE;
            // Half at the very edge, where both sides are the same color, and none from the middle of the tile
            shares[pixel] = Math.abs(positionInTile - 0.5);
        }
        return shares;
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
