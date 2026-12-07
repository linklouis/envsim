package edu.msoe.envsim.utilities.simutils;

import org.jetbrains.annotations.NotNull;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

/**
 * The terrain of a world as plain data: one {@link TerrainType} for every tile, with no world, window or simulation attached.
 * That lets terrains be made, edited, saved and loaded without a game running.
 * <p>
 * <b>File layout</b> (the same {@code .terrain} files the {@code Environment} reads and writes, via {@link DataOutputStream}):
 * the width in tiles, the height in tiles, and then one {@code int} per tile holding the {@link TerrainType} ordinal,
 * in {@code terrain[x][y]} order (all of column 0 first).
 * </p>
 */
public final class TerrainGrid {
    /**
     * Far more than any world uses. Only here so a corrupt file can't make us allocate something enormous.
     */
    public static final int MAX_TILE_COUNT = 16_000_000;

    private static final int WRITE_BUFFER_BYTES = 1 << 16;
    private static final TerrainType[] TERRAIN_TYPES = TerrainType.values();

    private final int width;
    private final int height;
    /** One byte per tile, {@code tileOrdinals[x * height + y]} */
    private final byte[] tileOrdinals;

    /**
     * @param width    How many columns of tiles there are
     * @param height   How many rows of tiles there are
     * @param fillType What every tile starts out as
     */
    public TerrainGrid(int width, int height, @NotNull TerrainType fillType) {
        if (width <= 0 || height <= 0 || (long) width * height > MAX_TILE_COUNT) {
            throw new IllegalArgumentException("Bad terrain size: " + width + "x" + height + ".");
        }
        this.width = width;
        this.height = height;
        this.tileOrdinals = new byte[width * height];
        Arrays.fill(tileOrdinals, (byte) fillType.ordinal());
    }

    public static @NotNull TerrainGrid fromPreset(@NotNull TerrainPreset preset, int width, int height) {
        TerrainGrid terrainGrid = new TerrainGrid(width, height, TerrainType.STANDARD);
        for (int tileX = 0; tileX < width; tileX++) {
            for (int tileY = 0; tileY < height; tileY++) {
                terrainGrid.set(tileX, tileY, preset.terrainAt(tileX, tileY, width, height));
            }
        }
        return terrainGrid;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public boolean contains(int tileX, int tileY) {
        return tileX >= 0 && tileX < width && tileY >= 0 && tileY < height;
    }

    public @NotNull TerrainType get(int tileX, int tileY) {
        if (!contains(tileX, tileY)) {
            throw new IndexOutOfBoundsException("Tile " + tileX + ", " + tileY + " is outside a " + width + "x" + height + " terrain.");
        }
        return TERRAIN_TYPES[tileOrdinals[tileX * height + tileY]];
    }

    public void set(int tileX, int tileY, @NotNull TerrainType terrainType) {
        if (!contains(tileX, tileY)) {
            throw new IndexOutOfBoundsException("Tile " + tileX + ", " + tileY + " is outside a " + width + "x" + height + " terrain.");
        }
        tileOrdinals[tileX * height + tileY] = (byte) terrainType.ordinal();
    }


    /*
     * Saving and loading:
     */

    /**
     * Writes the terrain to {@code file}. The data goes to a temporary file first and replaces the real one
     * only once everything has been written, so a failure part way through can't destroy an existing terrain.
     */
    public void save(@NotNull File file) throws IOException {
        File directory = file.getAbsoluteFile().getParentFile();
        if (directory != null) {
            Files.createDirectories(directory.toPath());
        }

        Path temporaryPath = Path.of(file.getPath() + ".tmp");
        try {
            try (DataOutputStream out = new DataOutputStream(
                    new BufferedOutputStream(Files.newOutputStream(temporaryPath), WRITE_BUFFER_BYTES))) {
                out.writeInt(width);
                out.writeInt(height);
                for (byte tileOrdinal : tileOrdinals) {
                    out.writeInt(tileOrdinal);
                }
            }
            Files.move(temporaryPath, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException exception) {
            Files.deleteIfExists(temporaryPath);
            throw exception;
        }
    }

    /**
     * Reads a whole terrain. Nothing in the game is touched, so this is safe to call on a background thread.
     *
     * @throws IOException if the file is corrupt or can't be read
     */
    public static @NotNull TerrainGrid load(@NotNull File file) throws IOException {
        try (DataInputStream in = new DataInputStream(
                new BufferedInputStream(Files.newInputStream(file.toPath()), WRITE_BUFFER_BYTES))) {
            int width = in.readInt();
            int height = in.readInt();
            if (width <= 0 || height <= 0 || (long) width * height > MAX_TILE_COUNT) {
                throw new IOException("Corrupt terrain file: bad size " + width + "x" + height + ".");
            }

            TerrainGrid terrainGrid = new TerrainGrid(width, height, TerrainType.STANDARD);
            for (int tileIndex = 0; tileIndex < terrainGrid.tileOrdinals.length; tileIndex++) {
                int ordinal = in.readInt();
                if (ordinal < 0 || ordinal >= TERRAIN_TYPES.length) {
                    throw new IOException("Corrupt terrain file: unknown terrain type " + ordinal + ".");
                }
                terrainGrid.tileOrdinals[tileIndex] = (byte) ordinal;
            }
            return terrainGrid;
        }
    }
}