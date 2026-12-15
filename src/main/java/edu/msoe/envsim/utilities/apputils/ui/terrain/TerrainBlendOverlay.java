package edu.msoe.envsim.utilities.apputils.ui.terrain;

import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.simutils.TerrainBlendRadii;
import edu.msoe.envsim.utilities.simutils.TerrainShading;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import edu.msoe.envsim.utilities.simutils.TerrainShading.PictureArea;
import edu.msoe.envsim.utilities.simutils.TerrainShading.TileSource;
import javafx.application.Platform;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Draws the blended terrain (see {@link TerrainShading}) over the plain, one-color-per-tile terrain, but only for the
 * part of the terrain that is on screen, at about the screen's own resolution.
 * <p>
 * A whole big terrain drawn in detail would be far too large a picture, and too slow to draw. Instead, this keeps a
 * picture of what is on screen plus a margin around it. When the view moves past the margin, zooms a fair amount, or
 * the blend setting changes, a new picture is drawn on another thread, and the old one stays up until it is ready.
 * Zoomed out, the picture has fewer pixels than tiles, so it stays about the size of the screen however much it shows.
 * </p>
 * <p>
 * All of its methods must be called on the JavaFX thread.
 * </p>
 */
public final class TerrainBlendOverlay {
    /** Past this, the picture is stretched instead of drawn in more detail, so zooming in a long way doesn't make it huge. */
    private static final double MAX_PICTURE_PIXELS_PER_TILE = 12;
    /** How much more than the screen the picture covers on each side, as a share of the screen, so small moves don't need a new one. */
    private static final double MARGIN_SHARE = 0.25;
    private static final long MAX_PICTURE_PIXELS = 12_000_000;
    /** Edits that touch more pixels than this get a new picture drawn on another thread, instead of patching this one straight away. */
    private static final long MAX_PIXELS_PATCHED_STRAIGHT_AWAY = 400_000;
    /** The picture's detail goes up and down in steps of this much, so a little zooming doesn't need a new picture. */
    private static final double DETAIL_STEP = Math.sqrt(2);

    private final Runnable onPictureReady;

    private @Nullable TileSource source = null;
    /** The terrain types {@link #source} gives, by ordinal */
    private List<TerrainType> terrainTypes = TerrainType.BUILT_IN_TERRAIN_TYPES;
    private int terrainWidthInTiles = 0;
    private int terrainHeightInTiles = 0;
    /** Goes up whenever the terrain is replaced, so a picture of the old terrain that finishes late is thrown away. */
    private int terrainVersion = 0;

    private @Nullable WritableImage picture = null;
    private @Nullable PictureArea pictureArea = null;
    private TerrainBlendRadii pictureBlendRadii = TerrainBlendRadii.none();
    private double pictureDetail = 0;
    /** False after an edit too big to patch, when the picture no longer matches the terrain and mustn't be shown. */
    private boolean pictureMatchesTerrain = false;

    private boolean drawingNewPicture = false;
    /** The tiles edited while a new picture was being drawn, which it may have missed. Empty when the last is before the first. */
    private int editedFirstTileX = Integer.MAX_VALUE;
    private int editedFirstTileY = Integer.MAX_VALUE;
    private int editedLastTileX = -1;
    private int editedLastTileY = -1;

    /**
     * @param onPictureReady Called on the JavaFX thread when a new picture has been drawn, so whatever shows it can redraw
     */
    public TerrainBlendOverlay(@NotNull Runnable onPictureReady) {
        this.onPictureReady = onPictureReady;
    }

    /**
     * Switches to a different terrain, or to none if {@code newSource} is {@code null}. Also called when the terrain types
     * of the same terrain change, since that changes how it looks.
     *
     * @param newSource       Will be read from other threads while pictures are drawn
     * @param newTerrainTypes The terrain types {@code newSource} gives, by ordinal
     */
    public void setTerrain(@Nullable TileSource newSource, @NotNull List<TerrainType> newTerrainTypes, int widthInTiles, int heightInTiles) {
        source = newSource;
        terrainTypes = newTerrainTypes;
        terrainWidthInTiles = widthInTiles;
        terrainHeightInTiles = heightInTiles;
        terrainVersion++;
        picture = null;
        pictureArea = null;
        pictureMatchesTerrain = false;
    }

    /**
     * Brings the picture up to date with some changed tiles (everything is inclusive).
     */
    public void tilesChanged(int firstTileX, int firstTileY, int lastTileX, int lastTileY) {
        if (lastTileX < firstTileX || lastTileY < firstTileY) return;
        if (drawingNewPicture) {
            editedFirstTileX = Math.min(editedFirstTileX, firstTileX);
            editedFirstTileY = Math.min(editedFirstTileY, firstTileY);
            editedLastTileX = Math.max(editedLastTileX, lastTileX);
            editedLastTileY = Math.max(editedLastTileY, lastTileY);
        }
        if (picture == null || pictureArea == null || source == null || !pictureMatchesTerrain) return;

        // A tile's terrain reaches this far, and the pixels between tile middles look one tile further
        int reach = (int) Math.ceil(pictureBlendRadii.largest()) + 2;
        double pixelsPerTileX = pictureArea.pixelsPerTileX();
        double pixelsPerTileY = pictureArea.pixelsPerTileY();
        int firstPixelX = Math.max(0, (int) Math.floor((firstTileX - reach - pictureArea.firstTileX()) * pixelsPerTileX));
        int firstPixelY = Math.max(0, (int) Math.floor((firstTileY - reach - pictureArea.firstTileY()) * pixelsPerTileY));
        int endPixelX = Math.min(pictureArea.pixelsWide(), (int) Math.ceil((lastTileX + 1 + reach - pictureArea.firstTileX()) * pixelsPerTileX));
        int endPixelY = Math.min(pictureArea.pixelsHigh(), (int) Math.ceil((lastTileY + 1 + reach - pictureArea.firstTileY()) * pixelsPerTileY));
        int pixelsWide = endPixelX - firstPixelX;
        int pixelsHigh = endPixelY - firstPixelY;
        if (pixelsWide <= 0 || pixelsHigh <= 0) return;

        if ((long) pixelsWide * pixelsHigh > MAX_PIXELS_PATCHED_STRAIGHT_AWAY) {
            // Hidden until a new one is drawn, since showing it would show the terrain as it was
            pictureMatchesTerrain = false;
            return;
        }
        int[] pixels = TerrainShading.render(source, terrainTypes, terrainWidthInTiles, terrainHeightInTiles, pictureArea,
                firstPixelX, firstPixelY, pixelsWide, pixelsHigh, pictureBlendRadii);
        picture.getPixelWriter().setPixels(firstPixelX, firstPixelY, pixelsWide, pixelsHigh,
                PixelFormat.getIntArgbInstance(), pixels, 0, pixelsWide);
    }

    /**
     * Draws the blend over the plain terrain, which must already have been drawn, and starts drawing a new picture
     * if this one doesn't suit the view.
     *
     * @param visibleFirstTileX   The left edge of the view, in tiles (it can be outside the terrain)
     * @param visibleFirstTileY   The top edge of the view, in tiles
     * @param visibleTilesWide    How many tiles fit across the view
     * @param visibleTilesHigh    How many tiles fit down the view
     * @param screenPixelsPerTile How big a tile is on the screen
     * @param originX             Where the terrain's left edge is drawn, in {@code gc}'s current coordinates
     * @param originY             Where the terrain's top edge is drawn
     * @param drawnTileSize       How big a tile is in {@code gc}'s current coordinates
     */
    public void draw(@NotNull GraphicsContext gc, double visibleFirstTileX, double visibleFirstTileY,
                     double visibleTilesWide, double visibleTilesHigh, double screenPixelsPerTile,
                     double originX, double originY, double drawnTileSize) {
        TerrainBlendRadii blendRadii = AppSettings.getEffectiveTerrainBlendRadii();
        if (source == null || blendRadii.largest() <= 0) {
            picture = null;
            pictureArea = null;
            return;
        }

        // Only the part of the view that has terrain in it
        double firstX = Math.max(0, visibleFirstTileX);
        double firstY = Math.max(0, visibleFirstTileY);
        double endX = Math.min(terrainWidthInTiles, visibleFirstTileX + visibleTilesWide);
        double endY = Math.min(terrainHeightInTiles, visibleFirstTileY + visibleTilesHigh);
        if (endX <= firstX || endY <= firstY) return;

        double wantedDetail = Math.pow(DETAIL_STEP, Math.round(Math.log(Math.min(screenPixelsPerTile, MAX_PICTURE_PIXELS_PER_TILE)) / Math.log(DETAIL_STEP)));
        boolean pictureSuitsView = picture != null && pictureArea != null && pictureMatchesTerrain
                && pictureBlendRadii.equals(blendRadii) && pictureDetail == wantedDetail
                && firstX >= pictureArea.firstTileX() && firstY >= pictureArea.firstTileY()
                && endX <= pictureArea.firstTileX() + pictureArea.tilesWide()
                && endY <= pictureArea.firstTileY() + pictureArea.tilesHigh();
        if (!pictureSuitsView && !drawingNewPicture) {
            startDrawingPicture(firstX, firstY, endX, endY, wantedDetail, blendRadii);
        }

        if (picture != null && pictureArea != null && pictureMatchesTerrain) {
            gc.setImageSmoothing(true);
            gc.drawImage(picture,
                    originX + pictureArea.firstTileX() * drawnTileSize, originY + pictureArea.firstTileY() * drawnTileSize,
                    pictureArea.tilesWide() * drawnTileSize, pictureArea.tilesHigh() * drawnTileSize);
        }
    }

    private void startDrawingPicture(double firstX, double firstY, double endX, double endY, double detail,
                                     @NotNull TerrainBlendRadii blendRadii) {
        double marginX = (endX - firstX) * MARGIN_SHARE;
        double marginY = (endY - firstY) * MARGIN_SHARE;
        int firstTileX = (int) Math.floor(Math.max(0, firstX - marginX));
        int firstTileY = (int) Math.floor(Math.max(0, firstY - marginY));
        int tilesWide = Math.max(1, (int) Math.ceil(Math.min(terrainWidthInTiles, endX + marginX)) - firstTileX);
        int tilesHigh = Math.max(1, (int) Math.ceil(Math.min(terrainHeightInTiles, endY + marginY)) - firstTileY);

        double pixelsPerTile = detail;
        double pixelCount = tilesWide * pixelsPerTile * tilesHigh * pixelsPerTile;
        if (pixelCount > MAX_PICTURE_PIXELS) {
            pixelsPerTile *= Math.sqrt(MAX_PICTURE_PIXELS / pixelCount);
        }
        PictureArea area = new PictureArea(firstTileX, firstTileY, tilesWide, tilesHigh,
                Math.max(1, (int) Math.round(tilesWide * pixelsPerTile)), Math.max(1, (int) Math.round(tilesHigh * pixelsPerTile)));

        TileSource sourceToDraw = source;
        List<TerrainType> terrainTypesToDraw = terrainTypes;
        int widthInTiles = terrainWidthInTiles;
        int heightInTiles = terrainHeightInTiles;
        int versionToDraw = terrainVersion;
        drawingNewPicture = true;
        editedFirstTileX = Integer.MAX_VALUE;
        editedFirstTileY = Integer.MAX_VALUE;
        editedLastTileX = -1;
        editedLastTileY = -1;

        CompletableFuture
                .supplyAsync(() -> TerrainShading.render(sourceToDraw, terrainTypesToDraw, widthInTiles, heightInTiles, area,
                        0, 0, area.pixelsWide(), area.pixelsHigh(), blendRadii))
                .whenComplete((pixels, error) -> Platform.runLater(() -> {
                    drawingNewPicture = false;
                    if (error != null) {
                        error.printStackTrace();
                    } else if (versionToDraw == terrainVersion) {
                        showNewPicture(area, pixels, blendRadii, detail);
                    }
                    onPictureReady.run();
                }));
    }

    private void showNewPicture(@NotNull PictureArea area, int @NotNull [] pixels, @NotNull TerrainBlendRadii blendRadii, double detail) {
        WritableImage newPicture = new WritableImage(area.pixelsWide(), area.pixelsHigh());
        newPicture.getPixelWriter().setPixels(0, 0, area.pixelsWide(), area.pixelsHigh(),
                PixelFormat.getIntArgbInstance(), pixels, 0, area.pixelsWide());
        picture = newPicture;
        pictureArea = area;
        pictureBlendRadii = blendRadii;
        pictureDetail = detail;
        pictureMatchesTerrain = true;
        // Anything edited while it was being drawn may not be in it
        tilesChanged(editedFirstTileX, editedFirstTileY, editedLastTileX, editedLastTileY);
    }
}
