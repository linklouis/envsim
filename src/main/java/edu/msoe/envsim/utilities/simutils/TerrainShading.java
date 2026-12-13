package edu.msoe.envsim.utilities.simutils;

import javafx.scene.paint.Color;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.stream.IntStream;

/**
 * Draws pictures of terrain where kinds of terrain blend into each other. Each pair of terrain types has its own blend
 * radius (see {@link TerrainBlendRadii}), and a pair with none keeps a hard edge.
 * <p>
 * This is only how the terrain looks. Which tile is which type, and everything the simulation does with it, stays the same.
 * </p>
 * <p>
 * <b>How the blend looks:</b> near an edge, each kind of terrain reaches into the other in uneven patches and fingers,
 * the way sand drifts into grass, instead of the edge just being smudged. Each spot is decided by how much of each kind
 * of terrain is around it (how far it is from the edge) plus some noise of its own, and the strongest one wins, so the
 * patches thin out with distance from the edge. The colors are also nudged a little towards each other near the edge,
 * so the two sides feel related.
 * </p>
 * <p>
 * <b>How it's fast:</b> how much of each kind of terrain is around each tile is worked out once per tile, by blurring
 * the terrain one direction at a time. A pixel then only looks up the four tiles nearest it. Pixels with no blending
 * terrain nearby are just their tile's color. Big pictures are drawn in strips, on several threads at once.
 * </p>
 */
public final class TerrainShading {
    private static final TerrainType[] TERRAIN_TYPES = TerrainType.values();
    private static final int TERRAIN_TYPE_COUNT = TERRAIN_TYPES.length;
    /** Each terrain type's color as an ARGB number, by ordinal. */
    private static final int[] TERRAIN_COLORS_ARGB = createTerrainColors();
    private static final byte NO_TILE = -1;

    /**
     * How much the noise can add to or take from a terrain's claim on a spot. A terrain's claim goes evenly from 0.5 at
     * its edge to 0 a blend radius away, a little over 0.5 lets the furthest patches reach about as far as the blend radius.
     */
    private static final double NOISE_STRENGTH = 0.7;
    /** Value noise mostly stays near its middle, so it is spread out by this much to make full use of its range. */
    private static final double NOISE_STRETCH = 2.2;
    /** How wide the soft rim of each patch is. Small enough that the patches read as shapes, not as a blur. */
    private static final double PATCH_EDGE_SOFTNESS = 0.06;
    /** How wide the fade is for a fully round pair: across most of the blend radius on each side of the edge. */
    private static final double ROUND_EDGE_SOFTNESS = 0.8;
    /** How much of each pixel's color is the smooth average of the terrain around it, rather than its patch's color. */
    private static final double GRADIENT_SHARE = 0.2;
    /** The smallest number of tile rows in a strip that one thread draws. Strips share their edges, so they shouldn't be too thin. */
    private static final int MIN_STRIP_TILE_ROWS = 32;
    /** Each terrain type gets its own noise, made from this seed and its ordinal, so their patches don't line up. */
    private static final int NOISE_SEED = 0x51ED27;

    /** Gives the shading the terrain of each tile. Called from other threads, so it must be safe to read from them. */
    @FunctionalInterface
    public interface TileSource {
        /** @return The terrain at a tile that is inside the terrain, or {@code null} if it hasn't been set yet */
        @Nullable TerrainType typeAt(int tileX, int tileY);
    }

    /**
     * The part of the terrain a picture shows, and how many pixels the picture has. A picture can have any number of
     * pixels per tile, including fewer than one.
     *
     * @param firstTileX The column of tiles at the picture's left edge
     * @param firstTileY The row of tiles at the picture's top edge
     * @param tilesWide  How many columns of tiles it shows
     * @param tilesHigh  How many rows of tiles it shows
     */
    public record PictureArea(int firstTileX, int firstTileY, int tilesWide, int tilesHigh, int pixelsWide, int pixelsHigh) {
        public double pixelsPerTileX() {
            return (double) pixelsWide / tilesWide;
        }

        public double pixelsPerTileY() {
            return (double) pixelsHigh / tilesHigh;
        }
    }

    private TerrainShading() {
    }

    /**
     * @return The terrain type's color as one ARGB number, the form pixels are written in
     */
    public static int argbColorOf(@NotNull TerrainType terrainType) {
        return TERRAIN_COLORS_ARGB[terrainType.ordinal()];
    }

    /**
     * Draws part of a picture of the terrain. A whole picture is drawn by asking for all of its pixels, and a picture
     * whose terrain changed can be patched by drawing just the pixels near the change.
     *
     * @param area        The part of the terrain the whole picture shows, and its size in pixels
     * @param firstPixelX The column of the picture's pixels to start drawing at
     * @param firstPixelY The row of the picture's pixels to start drawing at
     * @param pixelsWide  How many columns of pixels to draw
     * @param pixelsHigh  How many rows of pixels to draw
     * @param radii       How many tiles each pair of terrains reaches into each other. Zero draws a hard edge.
     * @return One ARGB color per pixel drawn, row by row. Tiles that haven't been set are transparent.
     */
    public static int @NotNull [] render(@NotNull TileSource source, int terrainWidthInTiles, int terrainHeightInTiles,
                                         @NotNull PictureArea area, int firstPixelX, int firstPixelY,
                                         int pixelsWide, int pixelsHigh, @NotNull TerrainBlendRadii radii) {
        int[] pixels = new int[pixelsWide * pixelsHigh];
        if (pixelsWide <= 0 || pixelsHigh <= 0) return pixels;

        Strip.Setup setup = new Strip.Setup(source, terrainWidthInTiles, terrainHeightInTiles, area, firstPixelX, pixelsWide,
                radii, pixels);
        int kernelRadius = setup.kernel().length / 2;
        int stripPixelRows = Math.max(1, (int) Math.ceil(Math.max(MIN_STRIP_TILE_ROWS, 4 * (kernelRadius + 1)) * area.pixelsPerTileY()));
        int stripCount = (pixelsHigh + stripPixelRows - 1) / stripPixelRows;

        IntStream strips = IntStream.range(0, stripCount);
        if (stripCount > 1) strips = strips.parallel();
        strips.forEach(stripIndex -> {
            int stripFirstRow = stripIndex * stripPixelRows;
            int stripRows = Math.min(stripPixelRows, pixelsHigh - stripFirstRow);
            new Strip(setup, firstPixelY + stripFirstRow, stripFirstRow, stripRows).draw();
        });
        return pixels;
    }

    /**
     * One band of rows of a picture, drawn by one thread.
     */
    private static final class Strip {
        /** What every strip of one picture shares. */
        private record Setup(@NotNull TileSource source, int terrainWidthInTiles, int terrainHeightInTiles,
                             @NotNull PictureArea area, int firstPixelX, int pixelsWide, @NotNull TerrainBlendRadii radii,
                             int @NotNull [] pixels, float @NotNull [] kernel, double kernelTotal) {
            Setup(@NotNull TileSource source, int terrainWidthInTiles, int terrainHeightInTiles, @NotNull PictureArea area,
                  int firstPixelX, int pixelsWide, @NotNull TerrainBlendRadii radii, int @NotNull [] pixels) {
                // The blur reaches as far as the widest blend, and each pair scales it down to its own radius
                this(source, terrainWidthInTiles, terrainHeightInTiles, area, firstPixelX, pixelsWide, radii, pixels,
                        createKernel(radii.largest()), totalOf(createKernel(radii.largest())));
            }
        }

        private final Setup setup;
        /** The row of the picture's pixels this strip starts at */
        private final int firstPictureRow;
        /** Where this strip's first row goes in the pixels being returned */
        private final int firstOutputRow;
        private final int rowCount;

        // The tiles whose middles the pixels are looked up between: one more on every side than the pixels' own tiles
        private int firstCenterX;
        private int firstCenterY;
        private int centersWide;
        private int centersHigh;
        /** How much of each terrain type is around the middle of each of those tiles, {@code [type][row * centersWide + column]} */
        private float[][] amountsAround;
        /** The terrain of each of those tiles, {@link #NO_TILE} outside the terrain */
        private byte[] centerTypes;

        private Strip(@NotNull Setup setup, int firstPictureRow, int firstOutputRow, int rowCount) {
            this.setup = setup;
            this.firstPictureRow = firstPictureRow;
            this.firstOutputRow = firstOutputRow;
            this.rowCount = rowCount;
        }

        private void draw() {
            PictureArea area = setup.area();
            double firstU = tileXOfPixel(setup.firstPixelX());
            double lastU = tileXOfPixel(setup.firstPixelX() + setup.pixelsWide() - 1);
            double firstV = tileYOfPixel(firstPictureRow);
            double lastV = tileYOfPixel(firstPictureRow + rowCount - 1);

            firstCenterX = (int) Math.floor(firstU) - 1;
            firstCenterY = (int) Math.floor(firstV) - 1;
            centersWide = (int) Math.floor(lastU) + 1 - firstCenterX + 1;
            centersHigh = (int) Math.floor(lastV) + 1 - firstCenterY + 1;
            measureTerrainAround();

            double pixelsPerTileX = area.pixelsPerTileX();
            int[] pixels = setup.pixels();
            for (int row = 0; row < rowCount; row++) {
                double v = tileYOfPixel(firstPictureRow + row);
                int outputRowStart = (firstOutputRow + row) * setup.pixelsWide();
                for (int column = 0; column < setup.pixelsWide(); column++) {
                    double u = area.firstTileX() + (setup.firstPixelX() + column + 0.5) / pixelsPerTileX;
                    pixels[outputRowStart + column] = colorAt(u, v);
                }
            }
        }

        private double tileXOfPixel(int pictureColumn) {
            return setup.area().firstTileX() + (pictureColumn + 0.5) / setup.area().pixelsPerTileX();
        }

        private double tileYOfPixel(int pictureRow) {
            return setup.area().firstTileY() + (pictureRow + 0.5) / setup.area().pixelsPerTileY();
        }

        /**
         * Reads the tiles this strip needs and blurs each terrain type across them, first along rows, then along columns.
         */
        private void measureTerrainAround() {
            float[] kernel = setup.kernel();
            int kernelRadius = kernel.length / 2;
            int firstReadX = firstCenterX - kernelRadius;
            int firstReadY = firstCenterY - kernelRadius;
            int readWide = centersWide + 2 * kernelRadius;
            int readHigh = centersHigh + 2 * kernelRadius;

            centerTypes = new byte[centersWide * centersHigh];
            // Along rows: every tile adds its share to the tiles near it in its row
            float[][] blurredAlongRows = new float[TERRAIN_TYPE_COUNT][readHigh * centersWide];
            for (int readRow = 0; readRow < readHigh; readRow++) {
                int tileY = firstReadY + readRow;
                for (int readColumn = 0; readColumn < readWide; readColumn++) {
                    int tileX = firstReadX + readColumn;
                    byte type = typeAt(tileX, tileY);
                    int centerColumn = tileX - firstCenterX;
                    int centerRow = tileY - firstCenterY;
                    if (centerColumn >= 0 && centerColumn < centersWide && centerRow >= 0 && centerRow < centersHigh) {
                        centerTypes[centerRow * centersWide + centerColumn] = type;
                    }
                    if (type == NO_TILE) continue;

                    float[] typeRow = blurredAlongRows[type];
                    int rowStart = readRow * centersWide;
                    int firstReached = Math.max(0, centerColumn - kernelRadius);
                    int lastReached = Math.min(centersWide - 1, centerColumn + kernelRadius);
                    for (int reached = firstReached; reached <= lastReached; reached++) {
                        typeRow[rowStart + reached] += kernel[reached - centerColumn + kernelRadius];
                    }
                }
            }

            // Along columns
            amountsAround = new float[TERRAIN_TYPE_COUNT][centersWide * centersHigh];
            for (int type = 0; type < TERRAIN_TYPE_COUNT; type++) {
                float[] source = blurredAlongRows[type];
                float[] destination = amountsAround[type];
                for (int centerRow = 0; centerRow < centersHigh; centerRow++) {
                    for (int centerColumn = 0; centerColumn < centersWide; centerColumn++) {
                        float sum = 0;
                        for (int offset = 0; offset < kernel.length; offset++) {
                            sum += kernel[offset] * source[(centerRow + offset) * centersWide + centerColumn];
                        }
                        destination[centerRow * centersWide + centerColumn] = sum;
                    }
                }
            }
        }

        private byte typeAt(int tileX, int tileY) {
            if (tileX < 0 || tileX >= setup.terrainWidthInTiles() || tileY < 0 || tileY >= setup.terrainHeightInTiles()) return NO_TILE;
            TerrainType type = setup.source().typeAt(tileX, tileY);
            return (type == null) ? NO_TILE : (byte) type.ordinal();
        }

        /**
         * @param u Where the pixel is, in tiles from the terrain's left edge
         * @param v Where the pixel is, in tiles from the terrain's top edge
         */
        private int colorAt(double u, double v) {
            int ownColumn = (int) Math.floor(u) - firstCenterX;
            int ownRow = (int) Math.floor(v) - firstCenterY;
            byte ownType = centerTypes[ownRow * centersWide + ownColumn];
            if (ownType == NO_TILE) return 0;

            int ownColor = TERRAIN_COLORS_ARGB[ownType];
            TerrainBlendRadii radii = setup.radii();
            if (radii.largest() <= 0) return ownColor;

            // Between the middles of the four tiles nearest the pixel
            double centerX = u - 0.5 - firstCenterX;
            double centerY = v - 0.5 - firstCenterY;
            int leftColumn = (int) Math.floor(centerX);
            int topRow = (int) Math.floor(centerY);
            double shareRight = centerX - leftColumn;
            double shareBottom = centerY - topRow;
            int topLeft = topRow * centersWide + leftColumn;
            int bottomLeft = topLeft + centersWide;

            // How close the pixel is to its own terrain's edges, from 0.5 right at an edge to 1 a blend radius away
            double ownCloseness = evenedOut(amountAt(amountsAround[ownType], topLeft, bottomLeft, shareRight, shareBottom) / setup.kernelTotal());
            double reach = radii.largest() + 1;

            // Each terrain that blends with this pixel's own one makes a claim on it, by how close its edge is, measured
            // against how far that pair blends, give or take noise. Terrains that don't blend with this one are left out,
            // so the edges with them stay where the tiles say.
            int winningType = -1;
            double winningClaim = Double.NEGATIVE_INFINITY;
            double neighborWeight = 0;
            double red = 0;
            double green = 0;
            double blue = 0;
            for (int type = 0; type < TERRAIN_TYPE_COUNT; type++) {
                if (type == ownType) continue;
                double pairRadius = radii.between(ownType, type);
                if (pairRadius <= 0) continue;

                double amount = amountAt(amountsAround[type], topLeft, bottomLeft, shareRight, shareBottom) / setup.kernelTotal();
                if (amount <= 0) continue;

                // Zero right at the edge between the two, down to -1 this pair's blend radius into this pixel's own terrain
                double nearness = (evenedOut(amount) - ownCloseness) * reach / (pairRadius + 1);

                // A round pair has no noise, so its edge is the smooth shape of the blur, and it fades across a wide rim
                // instead of a thin one. Ragged pairs are all noise and thin rims.
                double roundness = radii.roundnessBetween(ownType, type);
                double noiseStrength = NOISE_STRENGTH * (1 - roundness);
                double edgeSoftness = PATCH_EDGE_SOFTNESS + (ROUND_EDGE_SOFTNESS - PATCH_EDGE_SOFTNESS) * roundness;
                // Past where even the strongest noise could win, which saves working the noise out
                if (nearness <= -1 - 2 * noiseStrength - edgeSoftness) continue;

                // Both sides of an edge work this out the same way, only negated, so patches carry on smoothly across tiles.
                // It is measured in rim widths, so pairs with different rims can be compared.
                double noise = (noiseStrength > 0)
                        ? noiseAt(u, v, type, pairRadius, roundness) - noiseAt(u, v, ownType, pairRadius, roundness)
                        : 0;
                double claim = (nearness + noiseStrength * noise) / edgeSoftness;
                if (claim > winningClaim) {
                    winningClaim = claim;
                    winningType = type;
                }

                // A smooth share for the color gradient: a half at the edge, nothing a blend radius in
                double gradientShare = 0.5 * Math.max(0, 1 + nearness);
                int color = TERRAIN_COLORS_ARGB[type];
                red += gradientShare * ((color >> 16) & 0xFF);
                green += gradientShare * ((color >> 8) & 0xFF);
                blue += gradientShare * (color & 0xFF);
                neighborWeight += gradientShare;
            }
            if (winningType < 0) return ownColor;

            double ownWeight = Math.max(0, 1 - neighborWeight);
            double totalWeight = ownWeight + neighborWeight;
            red += ownWeight * ((ownColor >> 16) & 0xFF);
            green += ownWeight * ((ownColor >> 8) & 0xFF);
            blue += ownWeight * (ownColor & 0xFF);

            // Where the claim is almost even with the pixel's own terrain, the colors are mixed, which smooths the rim of each patch
            double winnerShare = smoothStep(-1, 1, winningClaim);
            int winningColor = TERRAIN_COLORS_ARGB[winningType];
            return 0xFF000000
                    | (mixChannel(ownColor >> 16, winningColor >> 16, winnerShare, red / totalWeight) << 16)
                    | (mixChannel(ownColor >> 8, winningColor >> 8, winnerShare, green / totalWeight) << 8)
                    | mixChannel(ownColor, winningColor, winnerShare, blue / totalWeight);
        }

        private double amountAt(float @NotNull [] amounts, int topLeft, int bottomLeft, double shareRight, double shareBottom) {
            double top = amounts[topLeft] + (amounts[topLeft + 1] - amounts[topLeft]) * shareRight;
            double bottom = amounts[bottomLeft] + (amounts[bottomLeft + 1] - amounts[bottomLeft]) * shareRight;
            return top + (bottom - top) * shareBottom;
        }

        /**
         * @return Noise from -1 to 1 that changes smoothly across the terrain: big blobs about the size of the blend,
         * with smaller ones on them for ragged edges. Each terrain type has its own.
         */
        private double noiseAt(double u, double v, int terrainType, double pairRadius, double roundness) {
            int seed = NOISE_SEED + terrainType * 0x9E3779B1;
            // The blobs are sized for the pair's blend, so a narrow blend gets small, ragged patches and a wide one big ones
            double largeSize = Math.max(0.8, (pairRadius + 1) * 0.8);
            double mediumSize = largeSize * 0.4;
            double fineSize = Math.max(0.5, largeSize * 0.15);
            // Rounder pairs lose the smaller blobs, which are what make edges ragged
            double detailWeight = 1 - roundness;
            double combined = 0.55 * valueNoise(u / largeSize, v / largeSize, seed)
                    + detailWeight * 0.3 * valueNoise(u / mediumSize, v / mediumSize, seed + 1)
                    + detailWeight * 0.15 * valueNoise(u / fineSize, v / fineSize, seed + 2);
            combined /= 0.55 + detailWeight * 0.45;
            return Math.clamp((combined * 2 - 1) * NOISE_STRETCH, -1, 1);
        }
    }

    /**
     * Turns how much of a terrain is around a spot into something that changes evenly with the distance to that
     * terrain's edge. The blur that measures it falls off steeply near the edge and slowly further out, which kept
     * the patches bunched up right at the edge.
     * <p>
     * Next to a long, straight edge, a terrain's amount is {@code (1 - distance / reach)^2 / 2} on the far side, and one
     * minus that on its own side, where the reach is the blend radius plus one. This undoes the square, giving 0.5 at
     * the edge, going evenly to 0 or 1 a reach away.
     * </p>
     */
    private static double evenedOut(double amount) {
        return (amount < 0.5) ? Math.sqrt(2 * amount) / 2 : 1 - Math.sqrt(2 * Math.max(0, 1 - amount)) / 2;
    }

    /** The patch's color, nudged a little towards the smooth average of the terrain around the pixel. */
    private static int mixChannel(int runnerUpChannel, int winningChannel, double winnerShare, double averageChannel) {
        double runnerUp = runnerUpChannel & 0xFF;
        double patch = runnerUp + ((winningChannel & 0xFF) - runnerUp) * winnerShare;
        return (int) Math.round(patch + (averageChannel - patch) * GRADIENT_SHARE);
    }

    private static double smoothStep(double edgeStart, double edgeEnd, double value) {
        double t = Math.clamp((value - edgeStart) / (edgeEnd - edgeStart), 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** @return Smooth noise from 0 to 1, made by blending random values given to whole-number points */
    private static double valueNoise(double x, double y, int seed) {
        int cellX = (int) Math.floor(x);
        int cellY = (int) Math.floor(y);
        double shareX = x - cellX;
        double shareY = y - cellY;
        shareX = shareX * shareX * (3 - 2 * shareX);
        shareY = shareY * shareY * (3 - 2 * shareY);

        double top = randomAt(cellX, cellY, seed) + (randomAt(cellX + 1, cellY, seed) - randomAt(cellX, cellY, seed)) * shareX;
        double bottom = randomAt(cellX, cellY + 1, seed) + (randomAt(cellX + 1, cellY + 1, seed) - randomAt(cellX, cellY + 1, seed)) * shareX;
        return top + (bottom - top) * shareY;
    }

    /** @return A number from 0 to 1 that looks random, but is always the same for the same point */
    private static double randomAt(int x, int y, int seed) {
        int hash = x * 0x27D4EB2D ^ y * 0x165667B1 ^ seed;
        hash ^= hash >>> 15;
        hash *= 0x2C1B3C6D;
        hash ^= hash >>> 12;
        hash *= 0x297A2D39;
        hash ^= hash >>> 15;
        return (hash >>> 8) / (double) (1 << 24);
    }

    /**
     * How much a tile counts towards the tiles around it, by how far away they are. It falls off evenly, and reaches
     * just past {@code blendRadius}.
     */
    private static float @NotNull [] createKernel(double blendRadius) {
        int kernelRadius = (int) Math.ceil(blendRadius);
        float[] kernel = new float[2 * kernelRadius + 1];
        for (int offset = -kernelRadius; offset <= kernelRadius; offset++) {
            kernel[offset + kernelRadius] = (float) Math.max(0, 1 - Math.abs(offset) / (blendRadius + 1));
        }
        return kernel;
    }

    private static double totalOf(float @NotNull [] kernel) {
        double total = 0;
        for (float weight : kernel) {
            total += weight;
        }
        // The blur goes along rows, then along columns, so a tile surrounded by its own terrain adds up to this squared
        return total * total;
    }

    private static int @NotNull [] createTerrainColors() {
        int[] colors = new int[TERRAIN_TYPE_COUNT];
        for (int index = 0; index < TERRAIN_TYPE_COUNT; index++) {
            Color color = TERRAIN_TYPES[index].getColor();
            colors[index] = 0xFF000000
                    | ((int) Math.round(color.getRed() * 255) << 16)
                    | ((int) Math.round(color.getGreen() * 255) << 8)
                    | (int) Math.round(color.getBlue() * 255);
        }
        return colors;
    }
}
