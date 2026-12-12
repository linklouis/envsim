package edu.msoe.envsim.utilities.simutils;

import javafx.scene.paint.Color;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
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
    /** Each terrain type's color as an ARGB number, by ordinal, for thumbnails. */
    private static final int[] TERRAIN_COLORS_ARGB = createTerrainColors();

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

    /**
     * Reads just enough of a terrain file to draw a small picture of it. Only the columns of tiles the picture needs are
     * read, so on a big terrain this is far faster than {@link #load}, and it never holds the whole terrain in memory.
     * Safe to call on a background thread.
     *
     * @return One ARGB color per pixel, row by row, or {@code null} if the file can't be read or is corrupt
     */
    public static int @Nullable [] loadThumbnailPixels(@NotNull File file, int thumbnailWidth, int thumbnailHeight) {
        try (FileChannel channel = FileChannel.open(file.toPath(), StandardOpenOption.READ)) {
            // Byte buffers read big-endian, the same as DataOutputStream writes
            ByteBuffer sizeBuffer = ByteBuffer.allocate(2 * Integer.BYTES);
            readFully(channel, sizeBuffer, 0);
            int width = sizeBuffer.getInt(0);
            int height = sizeBuffer.getInt(Integer.BYTES);
            if (width <= 0 || height <= 0 || (long) width * height > MAX_TILE_COUNT) return null;

            int[] pixels = new int[thumbnailWidth * thumbnailHeight];
            ByteBuffer columnBuffer = ByteBuffer.allocate(height * Integer.BYTES);
            int columnInBuffer = -1;
            for (int thumbnailX = 0; thumbnailX < thumbnailWidth; thumbnailX++) {
                int tileX = Math.min((int) ((double) thumbnailX / thumbnailWidth * width), width - 1);
                if (tileX != columnInBuffer) {
                    // The file holds all of column 0, then all of column 1, and so on, after the two sizes
                    long columnStart = 2L * Integer.BYTES + (long) tileX * height * Integer.BYTES;
                    readFully(channel, columnBuffer.clear(), columnStart);
                    columnInBuffer = tileX;
                }
                for (int thumbnailY = 0; thumbnailY < thumbnailHeight; thumbnailY++) {
                    int tileY = Math.min((int) ((double) thumbnailY / thumbnailHeight * height), height - 1);
                    int ordinal = columnBuffer.getInt(tileY * Integer.BYTES);
                    if (ordinal < 0 || ordinal >= TERRAIN_TYPES.length) return null;
                    pixels[thumbnailY * thumbnailWidth + thumbnailX] = TERRAIN_COLORS_ARGB[ordinal];
                }
            }
            return pixels;
        } catch (IOException exception) {
            return null;
        }
    }

    /**
     * Fills {@code buffer} from the file, starting {@code position} bytes in.
     *
     * @throws EOFException if the file ends first
     */
    private static void readFully(@NotNull FileChannel channel, @NotNull ByteBuffer buffer, long position) throws IOException {
        long nextPosition = position;
        while (buffer.hasRemaining()) {
            int bytesRead = channel.read(buffer, nextPosition);
            if (bytesRead < 0) throw new EOFException("The terrain file is shorter than its size says.");
            nextPosition += bytesRead;
        }
    }

    private static int @NotNull [] createTerrainColors() {
        int[] colors = new int[TERRAIN_TYPES.length];
        for (int index = 0; index < TERRAIN_TYPES.length; index++) {
            Color color = TERRAIN_TYPES[index].getColor();
            colors[index] = 0xFF000000
                    | ((int) Math.round(color.getRed() * 255) << 16)
                    | ((int) Math.round(color.getGreen() * 255) << 8)
                    | (int) Math.round(color.getBlue() * 255);
        }
        return colors;
    }
}