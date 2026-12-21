package edu.msoe.envsim.utilities.apputils.ui.terrain;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.utilities.other.Vector;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import edu.msoe.envsim.utilities.simutils.fertility.TerrainLookup;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.function.IntSupplier;
import java.util.function.UnaryOperator;

/**
 * Paints terrain where the player drags the mouse: the brush they picked, how big it is, and which terrain it paints.
 * Used by the game's edit mode and by the terrain editor. Only used on the JavaFX thread, while the simulation is paused.
 */
public final class TerrainPainter {
    /**
     * What the mouse does to the terrain in edit mode.
     */
    public enum BrushTool {
        SQUARE,
        ROUND,
        /** Replaces the whole connected area of the clicked terrain. */
        FILL
    }

    /**
     * Changes one tile of the terrain. Tiles outside the terrain are ignored.
     */
    @FunctionalInterface
    public interface TileSetter {
        void setTile(int tileX, int tileY, @NotNull TerrainType terrainType);
    }

    /** Marks that no tile has been painted yet in this stroke. Tile -1 is a real place just off the edge, so it can't be the marker. */
    private static final int NO_TERRAIN_TILE = Integer.MIN_VALUE;
    /** The tiles next to a tile, for the fill tool: right, left, down and up. */
    private static final int[] NEIGHBOUR_X_OFFSETS = {1, -1, 0, 0};
    private static final int[] NEIGHBOUR_Y_OFFSETS = {0, 0, 1, -1};

    private final TerrainLookup terrain;
    private final TileSetter tileSetter;
    private final UnaryOperator<TerrainType> gameVersionOf;
    private final IntSupplier widthInTiles;
    private final IntSupplier heightInTiles;

    private TerrainType currentBrush = TerrainType.STANDARD;
    private int brushSize = 5;
    private BrushTool brushTool = BrushTool.SQUARE;

    private int lastTerrainX = NO_TERRAIN_TILE;
    private int lastTerrainY = NO_TERRAIN_TILE;
    private boolean isPainting = false;

    /**
     * @param terrain       What each tile of the terrain is right now
     * @param tileSetter    Changes a tile. Is also given tiles just outside the terrain, which it should ignore.
     * @param gameVersionOf Gives the game's own version of a terrain type, which may have been edited
     * @param widthInTiles  How many tiles wide the terrain is right now
     * @param heightInTiles How many tiles high the terrain is right now
     */
    public TerrainPainter(@NotNull TerrainLookup terrain, @NotNull TileSetter tileSetter,
                          @NotNull UnaryOperator<TerrainType> gameVersionOf,
                          @NotNull IntSupplier widthInTiles, @NotNull IntSupplier heightInTiles) {
        this.terrain = terrain;
        this.tileSetter = tileSetter;
        this.gameVersionOf = gameVersionOf;
        this.widthInTiles = widthInTiles;
        this.heightInTiles = heightInTiles;
    }

    public @NotNull BrushTool getBrushTool() {
        return brushTool;
    }

    public void setBrushTool(@NotNull BrushTool brushTool) {
        this.brushTool = brushTool;
    }

    public void setBrushSize(int brushRadius) {
        this.brushSize = Math.max(0, brushRadius); // Prevent negative radius
    }

    public void setBrush(@NotNull TerrainType newBrush) {
        this.currentBrush = gameVersionOf.apply(newBrush);
    }

    /**
     * Switches the brush to the game's version of the terrain it paints, for when the game's terrain types change.
     */
    public void useGameVersionOfBrush() {
        currentBrush = gameVersionOf.apply(currentBrush);
    }

    /**
     * Starts a new stroke, so it doesn't join up with where the last one ended.
     */
    public void startStroke() {
        isPainting = true;
        lastTerrainX = NO_TERRAIN_TILE;
        lastTerrainY = NO_TERRAIN_TILE;
    }

    public void endStroke() {
        isPainting = false;
        lastTerrainX = NO_TERRAIN_TILE;
        lastTerrainY = NO_TERRAIN_TILE;
    }

    /**
     * Paints from where the stroke last was to {@code worldPosition}, starting a new stroke if there isn't one.
     * @param worldPosition The place in the world to paint to
     */
    public void paintStrokeTo(@NotNull Vector worldPosition) {
        paintStrokeToTile(toTile(worldPosition.x()), toTile(worldPosition.y()));
    }

    /**
     * Paints from where the stroke last was to the tile at {@code currentTerrainX}, {@code currentTerrainY}, starting a
     * new stroke if there isn't one. For callers that already work in tiles.
     * Source: Google Gemini
     */
    public void paintStrokeToTile(int currentTerrainX, int currentTerrainY) {
        if (!isPainting) startStroke();

        // If this is the start of a stroke, initialize last position to current position
        if (lastTerrainX == NO_TERRAIN_TILE || lastTerrainY == NO_TERRAIN_TILE) {
            lastTerrainX = currentTerrainX;
            lastTerrainY = currentTerrainY;
        }

        // Paint an unbroken line of brush shapes from the last position to the current position
        paintLine(lastTerrainX, lastTerrainY, currentTerrainX, currentTerrainY, currentBrush);

        // Update last position
        lastTerrainX = currentTerrainX;
        lastTerrainY = currentTerrainY;
    }

    /**
     * Bresenham's line algorithm adapted for grid-based terrain painting.
     * Ensures zero gaps no matter how fast the mouse moves.
     * Source: Google Gemini
     */
    private void paintLine(int x0, int y0, int x1, int y1, TerrainType brushType) {
        int dx = Math.abs(x1 - x0);
        int dy = Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1;
        int sy = y0 < y1 ? 1 : -1;
        int err = dx - dy;

        while (true) {
            paintBrushAt(x0, y0, brushType);
            if (x0 == x1 && y0 == y1) break;
            int e2 = 2 * err;
            if (e2 > -dy) {
                err -= dy;
                x0 += sx;
            }
            if (e2 < dx) {
                err += dx;
                y0 += sy;
            }
        }
    }

    /**
     * Source: Google Gemini
     * @param centerTerrainX The x location on the terrain that the brush stroke should be centered around
     * @param centerTerrainY The y location on the terrain that the brush stroke should be centered around
     * @param brushType The {@link TerrainType} to paint
     */
    private void paintBrushAt(int centerTerrainX, int centerTerrainY, TerrainType brushType) {
        for (int x = centerTerrainX - brushSize; x <= centerTerrainX + brushSize; x++) {
            for (int y = centerTerrainY - brushSize; y <= centerTerrainY + brushSize; y++) {
                if (brushTool != BrushTool.ROUND || Math.hypot(x - centerTerrainX, y - centerTerrainY) <= brushSize + 0.5) {
                    tileSetter.setTile(x, y, brushType);
                }
            }
        }
    }

    /**
     * Fills the area of the clicked terrain around {@code worldPosition} with the brush's terrain.
     * @param worldPosition The place in the world to fill from
     */
    public void fillFrom(@NotNull Vector worldPosition) {
        fillFromTile(toTile(worldPosition.x()), toTile(worldPosition.y()));
    }

    /**
     * Fills the area of the clicked terrain around the tile at {@code tileX}, {@code tileY} with the brush's terrain.
     * For callers that already work in tiles.
     * @return Whether anything was filled. Nothing is if the tile is outside the terrain, or already the brush's terrain.
     */
    public boolean fillFromTile(int tileX, int tileY) {
        return floodFillTerrain(tileX, tileY, currentBrush);
    }

    /**
     * Replaces the area of connected tiles that have the same terrain as the starting tile with {@code fillType}.
     * A tile is changed as soon as it is queued, so no tile is ever queued twice.
     * @return Whether anything was filled
     */
    private boolean floodFillTerrain(int startTerrainX, int startTerrainY, TerrainType fillType) {
        if (!isInsideTerrain(startTerrainX, startTerrainY)) return false;

        fillType = gameVersionOf.apply(fillType);
        TerrainType replacedType = terrain.terrainAt(startTerrainX, startTerrainY);
        if (replacedType == fillType) return false;

        int terrainHeightInTiles = heightInTiles.getAsInt();
        int[] pendingTiles = new int[1024];   // Each is x * height + y
        int pendingCount = 0;

        tileSetter.setTile(startTerrainX, startTerrainY, fillType);
        pendingTiles[pendingCount++] = startTerrainX * terrainHeightInTiles + startTerrainY;
        while (pendingCount > 0) {
            int tileIndex = pendingTiles[--pendingCount];
            int tileX = tileIndex / terrainHeightInTiles;
            int tileY = tileIndex % terrainHeightInTiles;

            for (int neighbourIndex = 0; neighbourIndex < NEIGHBOUR_X_OFFSETS.length; neighbourIndex++) {
                int neighbourX = tileX + NEIGHBOUR_X_OFFSETS[neighbourIndex];
                int neighbourY = tileY + NEIGHBOUR_Y_OFFSETS[neighbourIndex];
                if (!isInsideTerrain(neighbourX, neighbourY) || terrain.terrainAt(neighbourX, neighbourY) != replacedType) continue;

                tileSetter.setTile(neighbourX, neighbourY, fillType);
                if (pendingCount == pendingTiles.length) {
                    pendingTiles = Arrays.copyOf(pendingTiles, pendingTiles.length * 2);
                }
                pendingTiles[pendingCount++] = neighbourX * terrainHeightInTiles + neighbourY;
            }
        }
        return true;
    }

    private boolean isInsideTerrain(int terrainX, int terrainY) {
        return terrainX >= 0 && terrainX < widthInTiles.getAsInt() && terrainY >= 0 && terrainY < heightInTiles.getAsInt();
    }

    /**
     * Draws the outline of the brush around the tile the mouse is over. The fill tool has no outline.
     * Must be called with the camera transform already set.
     *
     * @param mouseWorldPosition Where the mouse is in the world
     * @param scale              How many pixels on the screen one unit of the world takes up
     */
    public void drawBrushOutline(@NotNull GraphicsContext gc, @NotNull Vector mouseWorldPosition, double scale) {
        if (brushTool == BrushTool.FILL) return;

        int centerTerrainX = toTile(mouseWorldPosition.x());
        int centerTerrainY = toTile(mouseWorldPosition.y());

        // Calculate world coordinates for a square brush
        double brushWorldX = (centerTerrainX - brushSize) * Environment.TERRAIN_RESOLUTION_RATIO;
        double brushWorldY = (centerTerrainY - brushSize) * Environment.TERRAIN_RESOLUTION_RATIO;
        double brushWorldSize = (2 * brushSize + 1) * Environment.TERRAIN_RESOLUTION_RATIO;

        gc.setStroke(Color.WHITE);
        // Divide by scale so the outline stays 1 pixel wide regardless of zoom level
        gc.setLineWidth(1.0 / scale);

        if (brushTool == BrushTool.ROUND) {
            gc.strokeOval(brushWorldX, brushWorldY, brushWorldSize, brushWorldSize);
        } else {
            gc.strokeRect(brushWorldX, brushWorldY, brushWorldSize, brushWorldSize);
        }

        /*
         * Option B: If you decide to switch to a circular brush later,
         * use this instead of strokeRect:
         *
         * double radiusWorld = (brushSize + 0.5) * TERRAIN_RESOLUTION_RATIO;
         * gc.strokeOval(
         *     (centerTerrainX + 0.5) * TERRAIN_RESOLUTION_RATIO - radiusWorld,
         *     (centerTerrainY + 0.5) * TERRAIN_RESOLUTION_RATIO - radiusWorld,
         *     radiusWorld * 2, radiusWorld * 2
         * );
         */
    }

    /**
     * @return The tile that a coordinate in the world is in
     */
    private static int toTile(double worldCoordinate) {
        return (int) Math.floor(worldCoordinate / Environment.TERRAIN_RESOLUTION_RATIO);
    }
}
