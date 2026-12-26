package edu.msoe.envsim.utilities.apputils;

import edu.msoe.envsim.utilities.apputils.ui.terrain.TerrainPainter.TileSetter;
import edu.msoe.envsim.utilities.simutils.TerrainGrid;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import edu.msoe.envsim.utilities.simutils.fertility.TerrainLookup;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Deque;
import java.util.List;

/**
 * Undo and redo for changes to a terrain: a {@link TerrainGrid}, or the one in a world.
 * <p>
 * Changes are grouped into edits, such as one brush stroke or one fill, and each undo takes back a whole edit.
 * Call {@link #beginEdit()} before an edit starts, {@link #recordTileBeforeChange(int, int)} before each tile is changed,
 * and {@link #finishEdit()} when the edit is over. An edit only remembers the tiles it changed and what they were
 * before, and each tile at most once, however many times a brush passes over it.
 * </p>
 * <p>
 * The history forgets its oldest edits once there are more than {@link #MAX_EDITS} of them, or once together they
 * remember more than {@link #MAX_REMEMBERED_TILE_CHANGES} tiles, so a few fills of a huge terrain can't use up the memory.
 * The newest edit is always kept.
 * </p>
 */
public class TerrainEditHistory {
    public static final int MAX_EDITS = 200;
    /** Each remembered tile takes 5 bytes, so this is about 100 MB. */
    public static final long MAX_REMEMBERED_TILE_CHANGES = 20_000_000;

    private static final int INITIAL_EDIT_CAPACITY = 256;

    /**
     * The tiles an edit changed, as {@code x * height + y}, and for each one the terrain it has to go back to.
     * Undoing or redoing it swaps that terrain with the one on the grid, so the same edit then holds what it takes
     * to go the other way.
     */
    private static final class TerrainEdit {
        private int[] tileIndices = new int[INITIAL_EDIT_CAPACITY];
        private byte[] otherTerrainOrdinals = new byte[INITIAL_EDIT_CAPACITY];
        private int tileCount = 0;

        private void add(int tileIndex, @NotNull TerrainType terrainType) {
            if (tileCount == tileIndices.length) {
                int newCapacity = tileIndices.length * 2;
                tileIndices = Arrays.copyOf(tileIndices, newCapacity);
                otherTerrainOrdinals = Arrays.copyOf(otherTerrainOrdinals, newCapacity);
            }
            tileIndices[tileCount] = tileIndex;
            otherTerrainOrdinals[tileCount] = (byte) terrainType.ordinal();
            tileCount++;
        }

        /**
         * Lets go of the room the edit had to grow into, since a finished edit never grows again.
         */
        private void trimToSize() {
            tileIndices = Arrays.copyOf(tileIndices, tileCount);
            otherTerrainOrdinals = Arrays.copyOf(otherTerrainOrdinals, tileCount);
        }

        private void swapWith(@NotNull TerrainLookup terrain, @NotNull TileSetter tileSetter,
                              @NotNull List<TerrainType> terrainTypes, int terrainHeight) {
            for (int changeIndex = 0; changeIndex < tileCount; changeIndex++) {
                int tileX = tileIndices[changeIndex] / terrainHeight;
                int tileY = tileIndices[changeIndex] % terrainHeight;
                TerrainType terrainOnGrid = terrain.terrainAt(tileX, tileY);
                tileSetter.setTile(tileX, tileY, terrainTypes.get(otherTerrainOrdinals[changeIndex]));
                otherTerrainOrdinals[changeIndex] = (byte) terrainOnGrid.ordinal();
            }
        }
    }

    /**
     * The tiles an undo or redo changed.
     *
     * @param tileIndices Each changed tile as {@code x * height + y}. Only the first {@code tileCount} are used.
     * @param tileCount   How many tiles changed
     */
    public record ChangedTiles(int @NotNull [] tileIndices, int tileCount) {
    }

    private final TerrainLookup terrain;
    private final TileSetter tileSetter;
    private final List<TerrainType> terrainTypes;
    private final int heightInTiles;
    /** Newest first */
    private final Deque<TerrainEdit> undoableEdits = new ArrayDeque<>();
    /** The edits that were most recently undone first */
    private final Deque<TerrainEdit> redoableEdits = new ArrayDeque<>();
    private long rememberedTileChanges = 0;

    private @Nullable TerrainEdit editInProgress = null;
    /** Which tiles the edit in progress has already remembered, so none is remembered twice */
    private final BitSet tilesInEditInProgress;

    public TerrainEditHistory(@NotNull TerrainGrid terrainGrid) {
        this(terrainGrid::get, terrainGrid::set, terrainGrid.getTerrainTypes(), terrainGrid.getWidth(), terrainGrid.getHeight());
    }

    /**
     * @param terrain      What each tile of the terrain is right now
     * @param tileSetter   Changes a tile, for undo and redo
     * @param terrainTypes The terrain types the terrain is made of, by ordinal. A terrain that gets others needs a new history.
     */
    public TerrainEditHistory(@NotNull TerrainLookup terrain, @NotNull TileSetter tileSetter, @NotNull List<TerrainType> terrainTypes,
                              int widthInTiles, int heightInTiles) {
        this.terrain = terrain;
        this.tileSetter = tileSetter;
        this.terrainTypes = terrainTypes;
        this.heightInTiles = heightInTiles;
        this.tilesInEditInProgress = new BitSet(widthInTiles * heightInTiles);
    }

    /**
     * Starts grouping changes into a new edit. An edit that was still in progress is finished first.
     */
    public void beginEdit() {
        finishEdit();
        editInProgress = new TerrainEdit();
    }

    /**
     * Remembers what a tile is right now, so the edit in progress can put it back. Call it just before changing the tile.
     * Does nothing outside of an edit, or for a tile this edit has already remembered.
     */
    public void recordTileBeforeChange(int tileX, int tileY) {
        if (editInProgress == null) return;

        int tileIndex = tileX * heightInTiles + tileY;
        if (tilesInEditInProgress.get(tileIndex)) return;

        tilesInEditInProgress.set(tileIndex);
        editInProgress.add(tileIndex, terrain.terrainAt(tileX, tileY));
    }

    /**
     * Ends the edit in progress and makes it the one the next undo takes back. An edit that didn't change anything is
     * dropped, so it doesn't take an undo to get past it. Starting a new edit after an undo means the undone edits can't
     * be redone anymore.
     */
    public void finishEdit() {
        TerrainEdit finishedEdit = editInProgress;
        editInProgress = null;
        if (finishedEdit == null) return;

        for (int changeIndex = 0; changeIndex < finishedEdit.tileCount; changeIndex++) {
            tilesInEditInProgress.clear(finishedEdit.tileIndices[changeIndex]);
        }
        if (finishedEdit.tileCount == 0) return;

        finishedEdit.trimToSize();
        for (TerrainEdit redoableEdit : redoableEdits) {
            rememberedTileChanges -= redoableEdit.tileCount;
        }
        redoableEdits.clear();

        undoableEdits.addFirst(finishedEdit);
        rememberedTileChanges += finishedEdit.tileCount;
        forgetOldestEditsWhileTooBig();
    }

    private void forgetOldestEditsWhileTooBig() {
        while (undoableEdits.size() > 1
                && (undoableEdits.size() > MAX_EDITS || rememberedTileChanges > MAX_REMEMBERED_TILE_CHANGES)) {
            rememberedTileChanges -= undoableEdits.removeLast().tileCount;
        }
    }

    /**
     * Takes back the newest edit. An edit in progress is finished first, so it is the one taken back.
     *
     * @return The tiles that changed, or {@code null} if there was nothing to undo
     */
    public @Nullable ChangedTiles undo() {
        finishEdit();
        return moveNewestEdit(undoableEdits, redoableEdits);
    }

    /**
     * Puts back the edit that was most recently undone.
     *
     * @return The tiles that changed, or {@code null} if there was nothing to redo
     */
    public @Nullable ChangedTiles redo() {
        finishEdit();
        return moveNewestEdit(redoableEdits, undoableEdits);
    }

    private @Nullable ChangedTiles moveNewestEdit(@NotNull Deque<TerrainEdit> from, @NotNull Deque<TerrainEdit> to) {
        TerrainEdit edit = from.pollFirst();
        if (edit == null) return null;

        edit.swapWith(terrain, tileSetter, terrainTypes, heightInTiles);
        to.addFirst(edit);
        return new ChangedTiles(edit.tileIndices, edit.tileCount);
    }

    /**
     * @return Whether there is an edit to undo. An edit in progress that has changed something counts.
     */
    public boolean canUndo() {
        return !undoableEdits.isEmpty() || (editInProgress != null && editInProgress.tileCount > 0);
    }

    public boolean canRedo() {
        return !redoableEdits.isEmpty();
    }
}