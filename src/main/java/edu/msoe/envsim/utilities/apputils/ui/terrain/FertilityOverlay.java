package edu.msoe.envsim.utilities.apputils.ui.terrain;

import edu.msoe.envsim.utilities.simutils.fertility.FertilityMap;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The fertility overlay, drawn over the terrain in debug mode. It colors every tile by how far its soil is from its
 * normal level: green for hotspots, red for grazed-out soil, and nothing for soil that is about normal.
 * <p>
 * The simulation thread works out the colors (see {@link #update}), and the JavaFX thread draws them (see {@link #draw}).
 * </p>
 */
public final class FertilityOverlay {
    /** The overlay is worked out again every this many ticks. It looks at every tile, so not every tick. */
    public static final int UPDATE_INTERVAL_TICKS = 200;
    /** Soil this close to its normal level isn't tinted at all, so only real hotspots and grazed patches stand out. */
    private static final double DEAD_ZONE = 0.05;
    /** A hotspot this many baselines above normal gets the strongest tint. */
    private static final double FULL_HOTSPOT = 2.0;
    /** The most opaque the tint gets, from 0 to 1, so the terrain still shows through. */
    private static final double MAX_OPACITY = 0.6;
    private static final int HOTSPOT_TINT_RGB = 0x3CFF5A;
    private static final int DEPLETED_TINT_RGB = 0xFF4040;

    /**
     * One ARGB color per tile, row by row, showing how far each tile's soil is from its normal level.
     * Written by the simulation thread (see {@link #update}), drawn by the JavaFX thread.
     * {@code null} until debug mode has been on during a game.
     */
    private volatile int @Nullable [] pixels = null;
    private volatile int widthInTiles = 0;
    private volatile int heightInTiles = 0;
    /** Goes up every time the pixels are rewritten, so the JavaFX thread only copies them into the image when they've changed. */
    private volatile int version = 0;
    /** Only touched by the JavaFX thread. */
    private @Nullable WritableImage image = null;
    private int versionDrawn = -1;

    /**
     * Colors every tile by how far its soil is from its normal level: green for hotspots, red for grazed-out soil,
     * and nothing for soil that is about normal. Callers must hold the simulation lock, since the fertility map isn't thread safe.
     */
    public void update(@NotNull FertilityMap fertilityMap) {
        int widthInTiles = fertilityMap.getWidthInTiles();
        int heightInTiles = fertilityMap.getHeightInTiles();
        if (widthInTiles <= 0 || heightInTiles <= 0) return;   // No world has been started yet

        int[] pixels = this.pixels;
        if (pixels == null || pixels.length != widthInTiles * heightInTiles) {
            pixels = new int[widthInTiles * heightInTiles];
        }
        for (int tileY = 0; tileY < heightInTiles; tileY++) {
            int rowStart = tileY * widthInTiles;
            for (int tileX = 0; tileX < widthInTiles; tileX++) {
                pixels[rowStart + tileX] = calculateColor(fertilityMap.getRelativeFertility(tileX, tileY));
            }
        }

        this.widthInTiles = widthInTiles;
        this.heightInTiles = heightInTiles;
        this.pixels = pixels;
        version++;
    }

    /**
     * Throws away the colors, since they were for the old world, which may not even be the right size.
     */
    public void clear() {
        pixels = null;
    }

    /**
     * @param relativeFertility The tile's soil compared with its normal level, see {@link FertilityMap#getRelativeFertility}
     * @return The ARGB color to tint the tile with
     */
    private static int calculateColor(double relativeFertility) {
        double distanceFromNormal = relativeFertility - 1;
        if (Math.abs(distanceFromNormal) < DEAD_ZONE) return 0;   // Fully transparent

        boolean isHotspot = distanceFromNormal > 0;
        // Used-up soil can only fall to 0, one baseline below normal, so it reaches the strongest tint there
        double tintStrength = isHotspot
                ? Math.min(distanceFromNormal / FULL_HOTSPOT, 1.0)
                : Math.min(-distanceFromNormal, 1.0);
        int alpha = (int) Math.round(tintStrength * MAX_OPACITY * 255);
        return (alpha << 24) | (isHotspot ? HOTSPOT_TINT_RGB : DEPLETED_TINT_RGB);
    }

    /**
     * Draws the fertility overlay over the terrain, copying the newest colors into its image first if they've changed.
     * Must be called on the JavaFX thread, with the camera transform already set.
     *
     * @param tileSize How big one tile is in the world
     */
    public void draw(@NotNull GraphicsContext gc, double tileSize) {
        int[] pixels = this.pixels;
        int widthInTiles = this.widthInTiles;
        int heightInTiles = this.heightInTiles;
        // The simulation thread may be partway through switching to a new size, so skip this frame if they disagree
        if (pixels == null || pixels.length != widthInTiles * heightInTiles) return;

        int version = this.version;
        if (image == null || image.getWidth() != widthInTiles || image.getHeight() != heightInTiles) {
            image = new WritableImage(widthInTiles, heightInTiles);
            versionDrawn = -1;
        }
        if (version != versionDrawn) {
            image.getPixelWriter().setPixels(0, 0, widthInTiles, heightInTiles,
                    PixelFormat.getIntArgbInstance(), pixels, 0, widthInTiles);
            versionDrawn = version;
        }
        gc.drawImage(image, 0, 0, widthInTiles * tileSize, heightInTiles * tileSize);
    }
}
