package edu.msoe.envsim.utilities.simutils;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The terrain of a world as plain data: one {@link TerrainType} for every tile, with no world, window or simulation attached.
 * That lets terrains be made, edited, saved and loaded without a game running.
 * <p>
 * A terrain has its own list of terrain types, and each tile holds its type's place in that list. The list is saved
 * with the terrain, so a terrain painted with terrain types the player has since changed or removed still loads.
 * </p>
 * <p>
 * <b>File layout</b> (the same {@code .terrain} files the {@code Environment} reads and writes, via {@link DataOutputStream}):
 * {@link #FILE_MARKER}, the format version, the width and height in tiles, the terrain types (see
 * {@link TerrainType#writeListTo}), and then one byte per tile holding its terrain type's place in that list, in
 * {@code terrain[x][y]} order (all of column 0 first).
 * </p>
 * <p>
 * Files from before terrain types could be added have no marker, version or terrain types: just the width, the height,
 * and one {@code int} per tile holding a built-in terrain type's ordinal. Those still load.
 * </p>
 */
public final class TerrainGrid {
    /**
     * Far more than any world uses. Only here so a corrupt file can't make us allocate something enormous.
     */
    public static final int MAX_TILE_COUNT = 16_000_000;
    /**
     * What files with their own terrain types start with ("TERR"). The old files start with their width, which can
     * never be this big, so the two can be told apart.
     */
    private static final int FILE_MARKER = 0x54455252;
    private static final int FORMAT_VERSION = 2;

    private static final int WRITE_BUFFER_BYTES = 1 << 16;

    private final int width;
    private final int height;
    private final List<TerrainType> terrainTypes;
    /** One byte per tile, {@code tileOrdinals[x * height + y]} */
    private final byte[] tileOrdinals;

    /**
     * The size at the start of a terrain file, from {@link #readSize}.
     */
    public record Size(int width, int height) {
    }

    /**
     * @param width        How many columns of tiles there are
     * @param height       How many rows of tiles there are
     * @param terrainTypes The terrain types its tiles can be, see {@link TerrainType#requireValidList}
     * @param fillType     What every tile starts out as. The terrain's own version of it is used.
     */
    public TerrainGrid(int width, int height, @NotNull List<TerrainType> terrainTypes, @NotNull TerrainType fillType) {
        if (width <= 0 || height <= 0 || (long) width * height > MAX_TILE_COUNT) {
            throw new IllegalArgumentException("Bad terrain size: " + width + "x" + height + ".");
        }
        this.width = width;
        this.height = height;
        this.terrainTypes = TerrainType.requireValidList(terrainTypes);
        this.tileOrdinals = new byte[width * height];
        Arrays.fill(tileOrdinals, (byte) TerrainType.inList(this.terrainTypes, fillType).ordinal());
    }

    public static @NotNull TerrainGrid fromPreset(@NotNull TerrainPreset preset, int width, int height,
                                                  @NotNull List<TerrainType> terrainTypes) {
        TerrainGrid terrainGrid = new TerrainGrid(width, height, terrainTypes, TerrainType.STANDARD);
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

    /**
     * @return The terrain types its tiles can be, by ordinal
     */
    public @NotNull List<TerrainType> getTerrainTypes() {
        return terrainTypes;
    }

    public boolean contains(int tileX, int tileY) {
        return tileX >= 0 && tileX < width && tileY >= 0 && tileY < height;
    }

    public @NotNull TerrainType get(int tileX, int tileY) {
        if (!contains(tileX, tileY)) {
            throw new IndexOutOfBoundsException("Tile " + tileX + ", " + tileY + " is outside a " + width + "x" + height + " terrain.");
        }
        return terrainTypes.get(tileOrdinals[tileX * height + tileY]);
    }

    /**
     * @param terrainType One of this terrain's own terrain types, or one of the built-in constants
     */
    public void set(int tileX, int tileY, @NotNull TerrainType terrainType) {
        if (!contains(tileX, tileY)) {
            throw new IndexOutOfBoundsException("Tile " + tileX + ", " + tileY + " is outside a " + width + "x" + height + " terrain.");
        }
        int ordinal = terrainType.ordinal();
        if (ordinal >= terrainTypes.size() || !terrainTypes.get(ordinal).isSameKindAs(terrainType)) {
            ordinal = TerrainType.inList(terrainTypes, terrainType).ordinal();
        }
        tileOrdinals[tileX * height + tileY] = (byte) ordinal;
    }

    /**
     * @return The terrain types at least one tile is
     */
    public @NotNull List<TerrainType> getTerrainTypesInUse() {
        boolean[] inUse = new boolean[terrainTypes.size()];
        for (byte tileOrdinal : tileOrdinals) {
            inUse[tileOrdinal] = true;
        }
        List<TerrainType> typesInUse = new ArrayList<>();
        for (int ordinal = 0; ordinal < inUse.length; ordinal++) {
            if (inUse[ordinal]) typesInUse.add(terrainTypes.get(ordinal));
        }
        return typesInUse;
    }

    /**
     * @return The terrain types to use this terrain with, when the player's own terrain types are {@code preferredTypes}:
     * those, plus any this terrain uses that they don't have. Where both have the same kind of terrain, the player's
     * version is used.
     */
    public @NotNull List<TerrainType> terrainTypesToUseWith(@NotNull List<TerrainType> preferredTypes) {
        return TerrainType.withExtraTypes(preferredTypes, getTerrainTypesInUse());
    }

    /**
     * @return A copy of this terrain that uses {@code newTerrainTypes}, with every tile the same kind of terrain as before.
     * A tile whose kind of terrain {@code newTerrainTypes} doesn't have becomes the closest built-in terrain type.
     */
    public @NotNull TerrainGrid withTerrainTypes(@NotNull List<TerrainType> newTerrainTypes) {
        TerrainGrid copy = new TerrainGrid(width, height, newTerrainTypes, TerrainType.STANDARD);
        byte[] newOrdinalByOldOrdinal = new byte[terrainTypes.size()];
        for (int oldOrdinal = 0; oldOrdinal < terrainTypes.size(); oldOrdinal++) {
            newOrdinalByOldOrdinal[oldOrdinal] = (byte) TerrainType.inList(copy.terrainTypes, terrainTypes.get(oldOrdinal)).ordinal();
        }
        for (int tileIndex = 0; tileIndex < tileOrdinals.length; tileIndex++) {
            copy.tileOrdinals[tileIndex] = newOrdinalByOldOrdinal[tileOrdinals[tileIndex]];
        }
        return copy;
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
                out.writeInt(FILE_MARKER);
                out.writeInt(FORMAT_VERSION);
                out.writeInt(width);
                out.writeInt(height);
                TerrainType.writeListTo(out, terrainTypes);
                out.write(tileOrdinals);
            }
            Files.move(temporaryPath, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException exception) {
            Files.deleteIfExists(temporaryPath);
            throw exception;
        }
    }

    /**
     * Reads a whole terrain, with the terrain types saved in it. Nothing in the game is touched, so this is safe to
     * call on a background thread.
     *
     * @throws IOException if the file is corrupt or can't be read
     */
    public static @NotNull TerrainGrid load(@NotNull File file) throws IOException {
        try (DataInputStream in = new DataInputStream(
                new BufferedInputStream(Files.newInputStream(file.toPath()), WRITE_BUFFER_BYTES))) {
            Header header = readHeader(in);
            TerrainGrid terrainGrid = new TerrainGrid(header.width(), header.height(), header.terrainTypes(), TerrainType.STANDARD);
            if (header.oneIntPerTile()) {
                for (int tileIndex = 0; tileIndex < terrainGrid.tileOrdinals.length; tileIndex++) {
                    terrainGrid.tileOrdinals[tileIndex] = checkedOrdinal(in.readInt(), header.terrainTypes());
                }
            } else {
                in.readFully(terrainGrid.tileOrdinals);
                for (byte tileOrdinal : terrainGrid.tileOrdinals) {
                    checkedOrdinal(tileOrdinal, header.terrainTypes());
                }
            }
            return terrainGrid;
        }
    }

    /**
     * Reads only the size at the start of a terrain file.
     *
     * @throws IOException if the file can't be read or its size is unusable
     */
    public static @NotNull Size readSize(@NotNull File file) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file.toPath())))) {
            int firstNumber = in.readInt();
            int width = firstNumber;
            if (firstNumber == FILE_MARKER) {
                in.readInt();   // The format version
                width = in.readInt();
            }
            int height = in.readInt();
            checkSize(width, height);
            return new Size(width, height);
        }
    }

    /**
     * Reads only the terrain types saved at the start of a terrain file. Old files, which have none, give the built-in ones.
     *
     * @throws IOException if the file can't be read or is corrupt
     */
    public static @NotNull List<TerrainType> readTerrainTypes(@NotNull File file) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file.toPath())))) {
            return readHeader(in).terrainTypes();
        }
    }

    /**
     * Reads just enough of a terrain file to draw a small picture of it. Only the columns of tiles the picture needs are
     * read, so on a big terrain this is far faster than {@link #load}, and it never holds the whole terrain in memory.
     * Safe to call on a background thread.
     *
     * @param preferredTypes Terrain types whose colors are used in place of the file's own for the same kinds of terrain,
     *                       like the player's terrain library, so the picture looks like the terrain will in a game
     * @return One ARGB color per pixel, row by row, or {@code null} if the file can't be read or is corrupt. The picture keeps
     * the terrain's shape, so pixels beside or above and below it are left transparent.
     */
    public static int @Nullable [] loadThumbnailPixels(@NotNull File file, int thumbnailWidth, int thumbnailHeight,
                                                      @NotNull List<TerrainType> preferredTypes) {
        try (FileChannel channel = FileChannel.open(file.toPath(), StandardOpenOption.READ)) {
            // Not buffered, so the channel's position is exactly where the header ends
            Header header = readHeader(new DataInputStream(Channels.newInputStream(channel)));
            List<TerrainType> terrainTypes = header.terrainTypes();
            int[] colorByOrdinal = new int[terrainTypes.size()];
            for (int ordinal = 0; ordinal < colorByOrdinal.length; ordinal++) {
                int preferredIndex = TerrainType.indexOfId(preferredTypes, terrainTypes.get(ordinal).getId());
                colorByOrdinal[ordinal] = (preferredIndex >= 0 ? preferredTypes.get(preferredIndex) : terrainTypes.get(ordinal)).getArgbColor();
            }
            return readThumbnailPixels(channel, header.width(), header.height(), header.oneIntPerTile(), colorByOrdinal,
                    thumbnailWidth, thumbnailHeight);
        } catch (IOException exception) {
            return null;
        }
    }

    /**
     * Draws a small picture of the tiles that start where {@code channel} is, reading only the columns the picture needs.
     * The tiles are all of column 0, then all of column 1, and so on, which is how both terrain files and saves hold them.
     *
     * @param width          How many tiles wide the terrain is
     * @param height         How many tiles high the terrain is
     * @param oneIntPerTile  Whether each tile is an {@code int} instead of a byte
     * @param colorByOrdinal The ARGB color of each terrain type, by ordinal
     * @return The same as {@link #loadThumbnailPixels}
     */
    public static int @Nullable [] readThumbnailPixels(@NotNull FileChannel channel, int width, int height, boolean oneIntPerTile,
                                                       int @NotNull [] colorByOrdinal, int thumbnailWidth, int thumbnailHeight) throws IOException {
        long tilesStart = channel.position();
        int bytesPerTile = oneIntPerTile ? Integer.BYTES : 1;

        // As big as fits without stretching the terrain, in the middle of the picture
        double pixelsPerTile = Math.min((double) thumbnailWidth / width, (double) thumbnailHeight / height);
        int shownWidth = Math.clamp(Math.round(width * pixelsPerTile), 1, thumbnailWidth);
        int shownHeight = Math.clamp(Math.round(height * pixelsPerTile), 1, thumbnailHeight);
        int leftEdge = (thumbnailWidth - shownWidth) / 2;
        int topEdge = (thumbnailHeight - shownHeight) / 2;

        int[] pixels = new int[thumbnailWidth * thumbnailHeight];
        // Byte buffers read big-endian, the same as DataOutputStream writes
        ByteBuffer columnBuffer = ByteBuffer.allocate(height * bytesPerTile);
        int columnInBuffer = -1;
        for (int shownX = 0; shownX < shownWidth; shownX++) {
            int tileX = Math.min((int) ((double) shownX / shownWidth * width), width - 1);
            if (tileX != columnInBuffer) {
                readFully(channel, columnBuffer.clear(), tilesStart + (long) tileX * height * bytesPerTile);
                columnInBuffer = tileX;
            }
            for (int shownY = 0; shownY < shownHeight; shownY++) {
                int tileY = Math.min((int) ((double) shownY / shownHeight * height), height - 1);
                int ordinal = oneIntPerTile ? columnBuffer.getInt(tileY * Integer.BYTES) : columnBuffer.get(tileY);
                if (ordinal < 0 || ordinal >= colorByOrdinal.length) return null;
                pixels[(topEdge + shownY) * thumbnailWidth + leftEdge + shownX] = colorByOrdinal[ordinal];
            }
        }
        return pixels;
    }

    /**
     * Everything in a terrain file before its tiles.
     *
     * @param oneIntPerTile Whether it is an old file, with an {@code int} per tile instead of a byte
     */
    private record Header(int width, int height, @NotNull List<TerrainType> terrainTypes, boolean oneIntPerTile) {
    }

    private static @NotNull Header readHeader(@NotNull DataInputStream in) throws IOException {
        int firstNumber = in.readInt();
        if (firstNumber != FILE_MARKER) {
            // An old file, which starts with its width and only has the built-in terrain types
            int height = in.readInt();
            checkSize(firstNumber, height);
            return new Header(firstNumber, height, TerrainType.BUILT_IN_TERRAIN_TYPES, true);
        }

        int formatVersion = in.readInt();
        if (formatVersion > FORMAT_VERSION) {
            throw new IOException("This terrain was made by a newer version of MicroLife.");
        }
        int width = in.readInt();
        int height = in.readInt();
        checkSize(width, height);
        return new Header(width, height, TerrainType.readListFrom(in), false);
    }

    private static void checkSize(int width, int height) throws IOException {
        if (width <= 0 || height <= 0 || (long) width * height > MAX_TILE_COUNT) {
            throw new IOException("Corrupt terrain file: bad size " + width + "x" + height + ".");
        }
    }

    private static byte checkedOrdinal(int ordinal, @NotNull List<TerrainType> terrainTypes) throws IOException {
        if (ordinal < 0 || ordinal >= terrainTypes.size()) {
            throw new IOException("Corrupt terrain file: unknown terrain type " + ordinal + ".");
        }
        return (byte) ordinal;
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
}
