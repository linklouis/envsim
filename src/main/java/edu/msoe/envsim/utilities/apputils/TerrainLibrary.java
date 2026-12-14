package edu.msoe.envsim.utilities.apputils;

import edu.msoe.envsim.utilities.simutils.TerrainType;
import javafx.scene.paint.Color;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * The player's terrain types, which the terrain editor paints with and every new game is played with. They are kept
 * in {@code terrains.properties}, a text file that can also be edited by hand. Without that file, the library holds the
 * {@link TerrainType#BUILT_IN_TERRAIN_TYPES built-in terrain types}.
 * <p>
 * The built-in terrain types are always in the library, first and in their usual order, even if the file leaves them
 * out, so they can be edited but never removed. Changing the library doesn't change a game that is already going, and
 * terrains and saves keep their own copy of the terrain types they use, so they still load after one is removed.
 * </p>
 * <p>
 * Each terrain type is written as a group of lines starting with {@code terrain.<number>.}, numbered from 0 in the
 * order they are in. The id is what terrain files and foods refer to it by, so it must never change. For example:
 * </p>
 * <pre>
 * count=5
 * terrain.4.id=CUSTOM_1A2B3C4D5E6F
 * terrain.4.name=Snow
 * terrain.4.color=#e8eef2
 * terrain.4.turningResistance=1.3
 * terrain.4.lateralGrip=0.4
 * terrain.4.walkingResistance=0.05
 * terrain.4.swimSkillRequired=0.0
 * terrain.4.fluidDensity=1.0
 * terrain.4.foodValue=0.7
 * terrain.4.countsAsWater=false
 * </pre>
 */
public final class TerrainLibrary {
    private static final File TERRAIN_LIBRARY_FILE = new File("terrains.properties");

    private TerrainLibrary() {
    }

    /**
     * @return The player's terrain types, numbered in order, or the built-in ones if the player hasn't changed any yet
     * @throws IOException if the library file exists but can't be read or makes no sense
     */
    public static @NotNull List<TerrainType> load() throws IOException {
        if (!TERRAIN_LIBRARY_FILE.exists()) return TerrainType.BUILT_IN_TERRAIN_TYPES;

        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(TERRAIN_LIBRARY_FILE.toPath(), StandardCharsets.UTF_8)) {
            properties.load(reader);
        }

        int terrainTypeCount = (int) readNumber(properties, "count");
        if (terrainTypeCount < 0 || terrainTypeCount > TerrainType.MAX_TERRAIN_TYPE_COUNT) {
            throw new IOException("The terrain library can have at most " + TerrainType.MAX_TERRAIN_TYPE_COUNT
                    + " terrain types, not " + terrainTypeCount + ".");
        }

        List<TerrainType> savedTerrainTypes = new ArrayList<>(terrainTypeCount);
        for (int terrainTypeIndex = 0; terrainTypeIndex < terrainTypeCount; terrainTypeIndex++) {
            TerrainType terrainType = readTerrainType(properties, "terrain." + terrainTypeIndex + ".");
            if (TerrainType.indexOfId(savedTerrainTypes, terrainType.getId()) >= 0) {
                throw new IOException("Two terrain types in the terrain library have the id " + terrainType.getId() + ".");
            }
            savedTerrainTypes.add(terrainType);
        }
        return withBuiltInTypesFirst(savedTerrainTypes);
    }

    /**
     * Saves {@code terrainTypes} as the player's terrain types. The file is written in full before it replaces the old
     * one, so a failure part way through can't lose the library.
     */
    public static void save(@NotNull List<TerrainType> terrainTypes) throws IOException {
        List<TerrainType> terrainTypesToSave = withBuiltInTypesFirst(terrainTypes);

        Properties properties = new Properties();
        properties.setProperty("count", String.valueOf(terrainTypesToSave.size()));
        for (int terrainTypeIndex = 0; terrainTypeIndex < terrainTypesToSave.size(); terrainTypeIndex++) {
            writeTerrainType(properties, "terrain." + terrainTypeIndex + ".", terrainTypesToSave.get(terrainTypeIndex));
        }

        Path temporaryPath = Path.of(TERRAIN_LIBRARY_FILE.getPath() + ".tmp");
        try (Writer writer = Files.newBufferedWriter(temporaryPath, StandardCharsets.UTF_8)) {
            properties.store(writer, "MicroLife terrain types. The terrain editor paints with these, and every new game is played with them.");
        }
        Files.move(temporaryPath, TERRAIN_LIBRARY_FILE.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Adds terrain types from a terrain file or save to the library, keeping their ids, so that terrain's tiles of those
     * types count as the library's. Ones the library already has (by id) are skipped. One whose name another terrain type
     * in the library already has gets a number after its name.
     *
     * @return The terrain types that were added, as they are in the library now
     * @throws IOException if the library can't be read or saved, in which case nothing is added
     */
    public static @NotNull List<TerrainType> addTerrainTypes(@NotNull Collection<TerrainType> newTerrainTypes) throws IOException {
        List<TerrainType> terrainTypes = new ArrayList<>(load());
        List<TerrainType> added = new ArrayList<>();
        for (TerrainType newTerrainType : newTerrainTypes) {
            if (TerrainType.indexOfId(terrainTypes, newTerrainType.getId()) >= 0) continue;
            if (terrainTypes.size() >= TerrainType.MAX_TERRAIN_TYPE_COUNT) {
                throw new IOException("The terrain library already has the most terrain types it can hold ("
                        + TerrainType.MAX_TERRAIN_TYPE_COUNT + ").");
            }
            String name = unusedNameLike(terrainTypes, newTerrainType.getDisplayName());
            TerrainType addedType = new TerrainType(terrainTypes.size(), newTerrainType.getId(), name, newTerrainType.getColor(),
                    newTerrainType.getTurningResistance(), newTerrainType.getLateralGrip(), newTerrainType.getWalkingResistance(),
                    newTerrainType.getSwimSkillRequired(), newTerrainType.getFluidDensity(), newTerrainType.getFoodValue(),
                    newTerrainType.countsAsWater());
            terrainTypes.add(addedType);
            added.add(addedType);
        }
        if (!added.isEmpty()) save(terrainTypes);
        return added;
    }

    /**
     * @return Those of {@code terrainTypes} that {@code libraryTerrainTypes} doesn't have (by id), in order
     */
    public static @NotNull List<TerrainType> notIn(@NotNull List<TerrainType> libraryTerrainTypes,
                                                   @NotNull Collection<TerrainType> terrainTypes) {
        List<TerrainType> missing = new ArrayList<>();
        for (TerrainType terrainType : terrainTypes) {
            if (TerrainType.indexOfId(libraryTerrainTypes, terrainType.getId()) < 0) missing.add(terrainType);
        }
        return missing;
    }

    /**
     * @return {@code name}, or {@code name} with the lowest number after it that no terrain type in the list is called yet
     */
    private static @NotNull String unusedNameLike(@NotNull List<TerrainType> terrainTypes, @NotNull String name) {
        String candidate = name;
        int number = 2;
        while (hasTerrainNamed(terrainTypes, candidate)) {
            candidate = name + " " + number++;
        }
        return candidate;
    }

    private static boolean hasTerrainNamed(@NotNull List<TerrainType> terrainTypes, @NotNull String name) {
        for (TerrainType terrainType : terrainTypes) {
            if (terrainType.getDisplayName().equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    /**
     * Reads the terrain library, or gives the built-in terrain types if it can't be read, for places that only show
     * terrain and have nowhere to report the problem.
     */
    public static @NotNull List<TerrainType> loadOrUseBuiltIn() {
        try {
            return load();
        } catch (IOException exception) {
            return TerrainType.BUILT_IN_TERRAIN_TYPES;
        }
    }

    /**
     * @return When the library file was last changed, or 0 if the player hasn't changed the built-in terrain types.
     * Lets pictures of terrain tell when they need drawing again.
     */
    public static long lastModified() {
        return TERRAIN_LIBRARY_FILE.lastModified();
    }

    /**
     * Puts the built-in terrain types back the way they were and removes the player's own, by deleting the library file.
     */
    public static void restoreBuiltInTerrainTypes() throws IOException {
        Files.deleteIfExists(TERRAIN_LIBRARY_FILE.toPath());
    }

    /**
     * @return The terrain types with the built-in ones first, in their usual order (the unedited ones for any that are
     * missing), followed by the rest in the order they were in, all numbered
     */
    private static @NotNull List<TerrainType> withBuiltInTypesFirst(@NotNull List<TerrainType> terrainTypes) {
        List<TerrainType> ordered = new ArrayList<>();
        for (TerrainType builtInType : TerrainType.BUILT_IN_TERRAIN_TYPES) {
            int index = TerrainType.indexOfId(terrainTypes, builtInType.getId());
            ordered.add(index >= 0 ? terrainTypes.get(index) : builtInType);
        }
        for (TerrainType terrainType : terrainTypes) {
            if (!terrainType.isBuiltIn() && ordered.size() < TerrainType.MAX_TERRAIN_TYPE_COUNT) ordered.add(terrainType);
        }
        return TerrainType.numbered(ordered);
    }

    private static void writeTerrainType(@NotNull Properties properties, @NotNull String prefix, @NotNull TerrainType terrainType) {
        properties.setProperty(prefix + "id", terrainType.getId());
        properties.setProperty(prefix + "name", terrainType.getDisplayName());
        properties.setProperty(prefix + "color", toHexColor(terrainType.getColor()));
        properties.setProperty(prefix + "turningResistance", String.valueOf(terrainType.getTurningResistance()));
        properties.setProperty(prefix + "lateralGrip", String.valueOf(terrainType.getLateralGrip()));
        properties.setProperty(prefix + "walkingResistance", String.valueOf(terrainType.getWalkingResistance()));
        properties.setProperty(prefix + "swimSkillRequired", String.valueOf(terrainType.getSwimSkillRequired()));
        properties.setProperty(prefix + "fluidDensity", String.valueOf(terrainType.getFluidDensity()));
        properties.setProperty(prefix + "foodValue", String.valueOf(terrainType.getFoodValue()));
        properties.setProperty(prefix + "countsAsWater", String.valueOf(terrainType.countsAsWater()));
    }

    private static @NotNull TerrainType readTerrainType(@NotNull Properties properties, @NotNull String prefix) throws IOException {
        String id = properties.getProperty(prefix + "id", "").strip();
        if (id.isEmpty()) throw new IOException("A terrain type in the terrain library has no id (" + prefix + "id).");
        String name = properties.getProperty(prefix + "name", "").strip();
        if (name.isEmpty()) throw new IOException("A terrain type in the terrain library has no name (" + prefix + "name).");

        try {
            Color color = Color.web(properties.getProperty(prefix + "color", "#888888"));
            // Numbered properly once the whole list has been read
            return new TerrainType(0, id, name, color, readNumber(properties, prefix + "turningResistance"),
                    readNumber(properties, prefix + "lateralGrip"), readNumber(properties, prefix + "walkingResistance"),
                    readNumber(properties, prefix + "swimSkillRequired"), readNumber(properties, prefix + "fluidDensity"),
                    readNumber(properties, prefix + "foodValue"),
                    Boolean.parseBoolean(properties.getProperty(prefix + "countsAsWater", "false").strip()));
        } catch (IllegalArgumentException exception) {
            throw new IOException("The terrain type '" + name + "' in the terrain library makes no sense: " + exception.getMessage(), exception);
        }
    }

    private static double readNumber(@NotNull Properties properties, @NotNull String key) throws IOException {
        String text = properties.getProperty(key);
        if (text == null) throw new IOException("The terrain library is missing " + key + ".");
        try {
            double value = Double.parseDouble(text.strip());
            if (!Double.isFinite(value)) throw new NumberFormatException();
            return value;
        } catch (NumberFormatException exception) {
            throw new IOException("In the terrain library, " + key + " should be a number, not '" + text + "'.");
        }
    }

    private static @NotNull String toHexColor(@NotNull Color color) {
        return String.format(Locale.US, "#%02x%02x%02x",
                Math.round(color.getRed() * 255), Math.round(color.getGreen() * 255), Math.round(color.getBlue() * 255));
    }
}
