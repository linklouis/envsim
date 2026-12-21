package edu.msoe.envsim.utilities.apputils;

import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.entities.Food.FoodType;
import edu.msoe.envsim.utilities.simutils.fertility.FoodHabitat;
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
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * The player's food types, which every new game is played with. They are kept in {@code foods.properties}, a text file
 * that can also be edited by hand. Without that file, the library holds the {@link Food#BUILT_IN_FOOD_TYPES built-in foods}.
 * <p>
 * Changing the library doesn't change a game that is already going: each game (and each save) keeps the foods it
 * was started with.
 * </p>
 * <p>
 * Each food is written as a group of lines starting with {@code food.<number>.}, numbered from 0 in the order the
 * foods are in. For example:
 * </p>
 * <pre>
 * count=1
 * food.0.name=Carrot
 * food.0.color=#ed9921
 * food.0.growsOn.STANDARD=1.0
 * food.0.growsAlongWaterOn.DESERT=10.0
 * food.0.waterEdgePreferredDistance=2.0
 * food.0.waterEdgeWidth=5.0
 * food.0.ticksToGrowHalfway=700
 * food.0.smallestMaxSize=10.0
 * food.0.largestMaxSize=45.0
 * </pre>
 */
public final class FoodLibrary {
    private static final File FOOD_LIBRARY_FILE = new File("foods.properties");
    private static final int MAX_FOOD_TYPE_COUNT = 1000;
    /** Followed by a terrain type's id */
    private static final String GROWS_ON_KEY = "growsOn.";
    /** Followed by a terrain type's id */
    private static final String GROWS_ALONG_WATER_ON_KEY = "growsAlongWaterOn.";

    private FoodLibrary() {
    }

    /**
     * @return The player's food types, or the built-in ones if the player hasn't changed any yet
     * @throws IOException if the library file exists but can't be read or makes no sense
     */
    public static @NotNull List<FoodType> load() throws IOException {
        if (!FOOD_LIBRARY_FILE.exists()) return Food.BUILT_IN_FOOD_TYPES;

        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(FOOD_LIBRARY_FILE.toPath(), StandardCharsets.UTF_8)) {
            properties.load(reader);
        }

        int foodTypeCount = (int) readNumber(properties, "count");
        if (foodTypeCount < 1 || foodTypeCount > MAX_FOOD_TYPE_COUNT) {
            throw new IOException("The food library must have between 1 and " + MAX_FOOD_TYPE_COUNT + " foods, not " + foodTypeCount + ".");
        }

        List<FoodType> foodTypes = new ArrayList<>(foodTypeCount);
        for (int foodTypeIndex = 0; foodTypeIndex < foodTypeCount; foodTypeIndex++) {
            foodTypes.add(readFoodType(properties, "food." + foodTypeIndex + "."));
        }
        return List.copyOf(foodTypes);
    }

    /**
     * Saves {@code foodTypes} as the player's food types. The file is written in full before it replaces the old one,
     * so a failure part way through can't lose the library.
     */
    public static void save(@NotNull List<FoodType> foodTypes) throws IOException {
        if (foodTypes.isEmpty()) throw new IllegalArgumentException("The food library needs at least one food.");

        Properties properties = new Properties();
        properties.setProperty("count", String.valueOf(foodTypes.size()));
        for (int foodTypeIndex = 0; foodTypeIndex < foodTypes.size(); foodTypeIndex++) {
            writeFoodType(properties, "food." + foodTypeIndex + ".", foodTypes.get(foodTypeIndex));
        }

        Path temporaryPath = Path.of(FOOD_LIBRARY_FILE.getPath() + ".tmp");
        try (Writer writer = Files.newBufferedWriter(temporaryPath, StandardCharsets.UTF_8)) {
            properties.store(writer, "MicroLife food types. Every new game is played with these.");
        }
        Files.move(temporaryPath, FOOD_LIBRARY_FILE.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Puts the built-in foods back, by deleting the player's library file.
     */
    public static void restoreBuiltInFoods() throws IOException {
        Files.deleteIfExists(FOOD_LIBRARY_FILE.toPath());
    }

    private static void writeFoodType(@NotNull Properties properties, @NotNull String prefix, @NotNull FoodType foodType) {
        FoodHabitat habitat = foodType.getFoodHabitat();
        properties.setProperty(prefix + "name", foodType.getDisplayName());
        properties.setProperty(prefix + "color", toHexColor(foodType.getColor()));
        // By terrain type id, which never changes when the terrain type is renamed
        for (String terrainTypeId : habitat.getTerrainTypeIdsGrownOn()) {
            if (habitat.getGrowthWeight(terrainTypeId) > 0) {
                properties.setProperty(prefix + GROWS_ON_KEY + terrainTypeId, String.valueOf(habitat.getGrowthWeight(terrainTypeId)));
            }
            if (habitat.getWaterEdgeWeight(terrainTypeId) > 0) {
                properties.setProperty(prefix + GROWS_ALONG_WATER_ON_KEY + terrainTypeId, String.valueOf(habitat.getWaterEdgeWeight(terrainTypeId)));
            }
        }
        properties.setProperty(prefix + "waterEdgePreferredDistance", String.valueOf(habitat.getPreferredWaterDistanceInTiles()));
        properties.setProperty(prefix + "waterEdgeWidth", String.valueOf(habitat.getWaterEdgeWidthInTiles()));
        properties.setProperty(prefix + "ticksToGrowHalfway", String.valueOf(foodType.getTicksToGrowHalfway()));
        properties.setProperty(prefix + "smallestMaxSize", String.valueOf(foodType.getSmallestMaxSize()));
        properties.setProperty(prefix + "largestMaxSize", String.valueOf(foodType.getLargestMaxSize()));
    }

    private static @NotNull FoodType readFoodType(@NotNull Properties properties, @NotNull String prefix) throws IOException {
        String name = properties.getProperty(prefix + "name", "").strip();
        if (name.isEmpty()) throw new IOException("A food in the food library has no name (" + prefix + "name).");

        try {
            Color color = Color.web(properties.getProperty(prefix + "color", "#888888"));
            FoodHabitat.Builder habitatBuilder = FoodHabitat.builder();
            for (String key : properties.stringPropertyNames()) {
                if (key.startsWith(prefix + GROWS_ON_KEY)) {
                    habitatBuilder.growsOn(key.substring((prefix + GROWS_ON_KEY).length()), readNumber(properties, key, 0));
                } else if (key.startsWith(prefix + GROWS_ALONG_WATER_ON_KEY)) {
                    habitatBuilder.growsAlongWaterOn(key.substring((prefix + GROWS_ALONG_WATER_ON_KEY).length()), readNumber(properties, key, 0));
                }
            }
            habitatBuilder.withWaterEdgeShape(readNumber(properties, prefix + "waterEdgePreferredDistance", 1),
                    readNumber(properties, prefix + "waterEdgeWidth", 2));

            return new FoodType(name, color, habitatBuilder.build(), (int) readNumber(properties, prefix + "ticksToGrowHalfway"),
                    readNumber(properties, prefix + "smallestMaxSize"), readNumber(properties, prefix + "largestMaxSize"));
        } catch (IllegalArgumentException exception) {
            throw new IOException("The food '" + name + "' in the food library makes no sense: " + exception.getMessage(), exception);
        }
    }

    private static double readNumber(@NotNull Properties properties, @NotNull String key) throws IOException {
        String text = properties.getProperty(key);
        if (text == null) throw new IOException("The food library is missing " + key + ".");
        return parseNumber(key, text);
    }

    private static double readNumber(@NotNull Properties properties, @NotNull String key, double valueIfMissing) throws IOException {
        String text = properties.getProperty(key);
        return (text == null) ? valueIfMissing : parseNumber(key, text);
    }

    private static double parseNumber(@NotNull String key, @NotNull String text) throws IOException {
        try {
            double value = Double.parseDouble(text.strip());
            if (!Double.isFinite(value)) throw new NumberFormatException();
            return value;
        } catch (NumberFormatException exception) {
            throw new IOException("In the food library, " + key + " should be a number, not '" + text + "'.");
        }
    }

    private static @NotNull String toHexColor(@NotNull Color color) {
        return String.format(Locale.US, "#%02x%02x%02x",
                Math.round(color.getRed() * 255), Math.round(color.getGreen() * 255), Math.round(color.getBlue() * 255));
    }
}
