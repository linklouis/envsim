package edu.msoe.envsim.utilities.apputils;

import edu.msoe.envsim.utilities.simutils.TerrainBlendRadii;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyControlMode;
import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyOptions;
import edu.msoe.envsim.utilities.simutils.freezing.FreezableTrait;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import org.jetbrains.annotations.NotNull;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

/**
 * Tiny key/value store for settings that should survive between launches.
 * Lives in {@code settings.properties} next to the {@code agents} and {@code environments} folders.
 * Source: Claude
 */
public final class AppSettings {
    private static final File SETTINGS_FILE = new File("settings.properties");
    private static final String DEFAULT_TERRAIN_KEY = "defaultTerrain";
    private static final String UNIT_SYSTEM_KEY = "unitSystem";
    private static final String DIFFICULTY_CONTROL_MODE_KEY = "difficultyControlMode";
    private static final String MAX_FRAMES_PER_SECOND_KEY = "maxFramesPerSecond";
    private static final String CRUSHING_LIMIT_KEY = "crushingLimit";
    public static final int MIN_CRUSHING_LIMIT = 2;
    public static final int MAX_CRUSHING_LIMIT = 30;
    /**
     * Picked by timing worlds full of piled-up agents. Lower limits crush more agents without being any faster, and higher
     * ones are slower. It is also how many agents fit around another without overlapping it, so a loose flock is safe.
     */
    public static final int DEFAULT_CRUSHING_LIMIT = 6;
    /** Each stats chart's Log setting is saved under this, followed by the chart's name. */
    private static final String LOGARITHMIC_CHART_KEY_PREFIX = "logarithmicChart.";
    /** Each stats chart's Range setting (the min and max lines) is saved under this, followed by the chart's name. */
    private static final String RANGE_CHART_KEY_PREFIX = "rangeChart.";
    private static final String CHART_RANGES_SHOWN_BY_DEFAULT_KEY = "chartRangesShownByDefault";
    private static final boolean DEFAULT_CHART_RANGES_SHOWN = true;
    /**
     * Each pair of terrains' blend radius is saved under this, followed by the two types, like {@code terrainBlendRadius.DESERT.STANDARD}.
     * Without the types, it is the single radius the blend had before each pair got its own.
     */
    private static final String TERRAIN_BLEND_RADIUS_KEY = "terrainBlendRadius";
    /** How many tiles away a tile's color reaches when terrain edges are blended. The first version of the blend used 1. */
    public static final double MAX_TERRAIN_BLEND_RADIUS = 20;
    /** Each pair of terrains' blend roundness is saved under this, followed by the two types. */
    private static final String TERRAIN_BLEND_ROUNDNESS_KEY = "terrainBlendRoundness";
    /**
     * The ids of terrain types the player said not to be asked about adding to the terrain library again, separated by commas.
     */
    private static final String TERRAIN_TYPES_NOT_TO_OFFER_KEY = "terrainTypesNotToOffer";
    /** The overall blend amount, which every pair's radius is multiplied by, is saved under this. */
    private static final String TERRAIN_BLEND_AMOUNT_KEY = "terrainBlendAmount";
    public static final double MAX_TERRAIN_BLEND_AMOUNT = 3;
    public static final double DEFAULT_TERRAIN_BLEND_AMOUNT = 1;
    /** What the player last picked on the Set Up Game page is saved under these. */
    private static final String NEW_GAME_AGENT_PERCENTAGE_KEY = "newGame.agentPercentage";
    private static final String NEW_GAME_FOOD_PERCENTAGE_KEY = "newGame.foodPercentage";
    private static final String NEW_GAME_SMALLEST_AGENT_SIZE_KEY = "newGame.smallestAgentSize";
    private static final String NEW_GAME_LARGEST_AGENT_SIZE_KEY = "newGame.largestAgentSize";
    /** Trait names, separated by commas */
    private static final String NEW_GAME_FROZEN_TRAITS_KEY = "newGame.frozenTraits";
    /** Food names, one on each line, since a food's name can have a comma in it */
    private static final String NEW_GAME_FROZEN_FOODS_KEY = "newGame.frozenFoods";
    private static final String NEW_GAME_DIFFICULTY_PROGRESSION_KEY = "newGame.difficultyProgression";
    private static final String NEW_GAME_HIGHEST_DIFFICULTY_PERCENTAGE_KEY = "newGame.highestDifficultyPercentage";
    private static final String NEW_GAME_DIFFICULTY_SPEED_KEY = "newGame.difficultySpeed";
    private static final String NEW_GAME_CROWDING_HURTS_KEY = "newGame.crowdingHurts";
    /** The radius and roundness of each pair, as the player set them. Kept here because the world checks it every frame, which is too often to read the settings file. */
    private static volatile TerrainBlendRadii terrainBlendRadii = readTerrainBlendRadii();
    private static volatile double terrainBlendAmount = readTerrainBlendAmount();
    /** {@link #terrainBlendRadii} with the overall blend amount applied, which is what gets drawn */
    private static volatile TerrainBlendRadii effectiveTerrainBlendRadii = terrainBlendRadii.scaledBy(terrainBlendAmount);
    /** Who controls the difficulty when the settings file doesn't say, or says something this build doesn't know. */
    private static final DifficultyControlMode DEFAULT_DIFFICULTY_CONTROL_MODE = DifficultyControlMode.LEARNING;

    /**
     * The frame rate limits the settings offer. JavaFX only draws 60 frames per second, and a limiter can only skip
     * whole frames, so these are the rates that divide evenly into 60.
     */
    public static final List<Integer> MAX_FRAMES_PER_SECOND_CHOICES = List.of(10, 15, 20, 30, 60);
    private static final int DEFAULT_MAX_FRAMES_PER_SECOND = 60;

    /**
     * The unit system the UI shows physical quantities in. Changing it saves it, so it is remembered for next time.
     * Panels listen to this property so they all update when any one of them changes it.
     */
    private static final ObjectProperty<UnitSystem> UNIT_SYSTEM = createUnitSystemProperty();

    /**
     * The most frames per second the world is drawn at. Changing it saves it, and the environment listens to this
     * property to apply it straight away.
     */
    private static final IntegerProperty MAX_FRAMES_PER_SECOND = createMaxFramesPerSecondProperty();

    /**
     * How many agents its own size an agent can be touching before it starts to get crushed. Changing it saves it, and
     * the environment listens to this property to apply it straight away.
     */
    private static final IntegerProperty CRUSHING_LIMIT = createCrushingLimitProperty();

    /**
     * What the game used before the default became selectable, so nothing changes until the user picks one.
     */
    private static final String FALLBACK_DEFAULT_TERRAIN_NAME = "marsh & desert huge";

    private AppSettings() {
    }

    /**
     * @return The name (without the {@code .terrain} extension) of the terrain that should be preselected for a new game.
     */
    public static @NotNull String getDefaultTerrainName() {
        return loadProperties().getProperty(DEFAULT_TERRAIN_KEY, FALLBACK_DEFAULT_TERRAIN_NAME);
    }

    public static void setDefaultTerrainName(@NotNull String terrainName) throws IOException {
        Properties properties = loadProperties();
        properties.setProperty(DEFAULT_TERRAIN_KEY, terrainName);

        storeProperties(properties);
    }

    /**
     * @return Who moves the difficulty knobs: the rule-based annealing, or the learned controller (which learns as it
     * plays, or is frozen). To change it, edit {@code difficultyControlMode} in {@code settings.properties} to one of
     * the {@link DifficultyControlMode} names.
     */
    public static @NotNull DifficultyControlMode getDifficultyControlMode() {
        String savedName = loadProperties().getProperty(DIFFICULTY_CONTROL_MODE_KEY, DEFAULT_DIFFICULTY_CONTROL_MODE.name());
        try {
            return DifficultyControlMode.valueOf(savedName.trim());
        } catch (IllegalArgumentException exception) {
            // An unknown value in the file just means we use the default
            return DEFAULT_DIFFICULTY_CONTROL_MODE;
        }
    }

    public static void setDifficultyControlMode(@NotNull DifficultyControlMode difficultyControlMode) throws IOException {
        Properties properties = loadProperties();
        properties.setProperty(DIFFICULTY_CONTROL_MODE_KEY, difficultyControlMode.name());

        storeProperties(properties);
    }

    /**
     * @param chartName     The chart's name. It must stay the same between launches for the choice to be remembered.
     * @param defaultChoice What to use if the player has never switched this chart
     * @return Whether the player last left this stats chart's left axis on a logarithmic scale
     */
    public static boolean isChartLogarithmic(@NotNull String chartName, boolean defaultChoice) {
        String savedChoice = loadProperties().getProperty(LOGARITHMIC_CHART_KEY_PREFIX + chartName);
        return (savedChoice != null) ? Boolean.parseBoolean(savedChoice.trim()) : defaultChoice;
    }

    /**
     * Remembers whether a stats chart's left axis is logarithmic. If the file can't be written, the choice
     * just isn't remembered, like the other settings that save themselves.
     */
    public static void setChartLogarithmic(@NotNull String chartName, boolean logarithmic) {
        try {
            Properties properties = loadProperties();
            properties.setProperty(LOGARITHMIC_CHART_KEY_PREFIX + chartName, String.valueOf(logarithmic));
            storeProperties(properties);
        } catch (IOException exception) {
            exception.printStackTrace();
        }
    }

    private static @NotNull TerrainBlendRadii readTerrainBlendRadii() {
        Properties properties = loadProperties();
        // A settings file from before each pair had its own radius gives its one radius to the pairs that blended then
        String oldSingleRadius = properties.getProperty(TERRAIN_BLEND_RADIUS_KEY);

        TerrainBlendRadii radii = TerrainBlendRadii.none();
        // The built-in pairs that blend when the player hasn't chosen
        for (TerrainBlendRadii.Pair pair : TerrainBlendRadii.allPairs(TerrainType.BUILT_IN_TERRAIN_TYPES)) {
            double defaultRadius = defaultBlendRadius(pair.first(), pair.second());
            if (defaultRadius > 0) {
                radii = radii.with(pair.first(), pair.second(), parseBlendRadius(oldSingleRadius, defaultRadius));
            }
        }

        // Then every pair the player has chosen, which can include terrain types they added
        String radiusKeyStart = TERRAIN_BLEND_RADIUS_KEY + ".";
        String roundnessKeyStart = TERRAIN_BLEND_ROUNDNESS_KEY + ".";
        for (String key : properties.stringPropertyNames()) {
            boolean isRadius = key.startsWith(radiusKeyStart);
            if (!isRadius && !key.startsWith(roundnessKeyStart)) continue;
            String[] terrainTypeIds = key.substring(isRadius ? radiusKeyStart.length() : roundnessKeyStart.length()).split("\\.");
            if (terrainTypeIds.length != 2 || terrainTypeIds[0].isBlank() || terrainTypeIds[1].isBlank()) continue;

            if (isRadius) {
                radii = radii.with(terrainTypeIds[0], terrainTypeIds[1],
                        parseBlendRadius(properties.getProperty(key), radii.between(terrainTypeIds[0], terrainTypeIds[1])));
            } else {
                String savedRoundness = properties.getProperty(key);
                try {
                    radii = radii.withRoundness(terrainTypeIds[0], terrainTypeIds[1], Math.clamp(Double.parseDouble(savedRoundness.trim()), 0, 1));
                } catch (NumberFormatException exception) {
                    // Left at its default
                }
            }
        }
        return radii;
    }

    private static double readTerrainBlendAmount() {
        return parseDouble(loadProperties().getProperty(TERRAIN_BLEND_AMOUNT_KEY), DEFAULT_TERRAIN_BLEND_AMOUNT, 0, MAX_TERRAIN_BLEND_AMOUNT);
    }

    private static double parseDouble(String savedChoice, double defaultValue, double minimum, double maximum) {
        if (savedChoice == null) return defaultValue;
        try {
            return Math.clamp(Double.parseDouble(savedChoice.trim()), minimum, maximum);
        } catch (NumberFormatException exception) {
            return defaultValue;
        }
    }

    private static @NotNull String terrainBlendRoundnessKey(@NotNull TerrainType first, @NotNull TerrainType second) {
        return TERRAIN_BLEND_ROUNDNESS_KEY + "." + TerrainBlendRadii.pairKey(first.getId(), second.getId());
    }

    /**
     * @return How round two terrains' meeting is when the player hasn't chosen (see {@link TerrainBlendRadii#defaultRoundness})
     */
    public static double defaultBlendRoundness(@NotNull TerrainType first, @NotNull TerrainType second) {
        return TerrainBlendRadii.defaultRoundness(first, second);
    }

    private static double parseBlendRadius(String savedChoice, double defaultRadius) {
        if (savedChoice == null) return defaultRadius;
        try {
            return Math.clamp(Double.parseDouble(savedChoice.trim()), 0, MAX_TERRAIN_BLEND_RADIUS);
        } catch (NumberFormatException exception) {
            return defaultRadius;
        }
    }

    private static @NotNull String terrainBlendRadiusKey(@NotNull TerrainType first, @NotNull TerrainType second) {
        // By the terrain types' ids, always in the same order, so either way round finds the same setting
        return TERRAIN_BLEND_RADIUS_KEY + "." + TerrainBlendRadii.pairKey(first.getId(), second.getId());
    }

    /**
     * @return How far two terrains blend when the player hasn't chosen (see {@link TerrainBlendRadii#defaultRadius})
     */
    public static double defaultBlendRadius(@NotNull TerrainType first, @NotNull TerrainType second) {
        return TerrainBlendRadii.defaultRadius(first, second);
    }

    /**
     * @return How many tiles away each pair of terrains reaches into each other where they meet (zero is a hard edge),
     * and how round their meeting is, as the player set them. See {@link #getEffectiveTerrainBlendRadii()} for what gets drawn.
     */
    public static @NotNull TerrainBlendRadii getTerrainBlendRadii() {
        return terrainBlendRadii;
    }

    public static void setTerrainBlendRadius(@NotNull TerrainType first, @NotNull TerrainType second, double radius) {
        double clampedRadius = Math.clamp(radius, 0, MAX_TERRAIN_BLEND_RADIUS);
        terrainBlendRadii = terrainBlendRadii.with(first, second, clampedRadius);
        effectiveTerrainBlendRadii = terrainBlendRadii.scaledBy(terrainBlendAmount);
        saveProperty(terrainBlendRadiusKey(first, second), String.valueOf(clampedRadius));
    }

    public static void setTerrainBlendRoundness(@NotNull TerrainType first, @NotNull TerrainType second, double roundness) {
        double clampedRoundness = Math.clamp(roundness, 0, 1);
        terrainBlendRadii = terrainBlendRadii.withRoundness(first, second, clampedRoundness);
        effectiveTerrainBlendRadii = terrainBlendRadii.scaledBy(terrainBlendAmount);
        saveProperty(terrainBlendRoundnessKey(first, second), String.valueOf(clampedRoundness));
    }

    /**
     * @return What every pair's blend radius is multiplied by. 1 draws them as set.
     */
    public static double getTerrainBlendAmount() {
        return terrainBlendAmount;
    }

    public static void setTerrainBlendAmount(double amount) {
        terrainBlendAmount = Math.clamp(amount, 0, MAX_TERRAIN_BLEND_AMOUNT);
        effectiveTerrainBlendRadii = terrainBlendRadii.scaledBy(terrainBlendAmount);
        saveProperty(TERRAIN_BLEND_AMOUNT_KEY, String.valueOf(terrainBlendAmount));
    }

    /**
     * @return Each pair's blend with the overall blend amount applied, which is what the terrain should be drawn with
     */
    public static @NotNull TerrainBlendRadii getEffectiveTerrainBlendRadii() {
        return effectiveTerrainBlendRadii;
    }

    /**
     * @return Whether the player said not to be asked again about adding the terrain type with this id to the terrain
     * library when a terrain using it is opened. They can still add it themselves.
     */
    public static boolean isTerrainTypeNotToOffer(@NotNull String terrainTypeId) {
        return readTerrainTypesNotToOffer().contains(terrainTypeId);
    }

    /**
     * Remembers not to ask about adding these terrain types (by id) to the terrain library again.
     */
    public static void stopOfferingTerrainTypes(@NotNull Collection<String> terrainTypeIds) {
        Set<String> notToOffer = new LinkedHashSet<>(readTerrainTypesNotToOffer());
        notToOffer.addAll(terrainTypeIds);
        saveProperty(TERRAIN_TYPES_NOT_TO_OFFER_KEY, String.join(",", notToOffer));
    }

    private static @NotNull Set<String> readTerrainTypesNotToOffer() {
        String saved = loadProperties().getProperty(TERRAIN_TYPES_NOT_TO_OFFER_KEY, "");
        Set<String> terrainTypeIds = new LinkedHashSet<>();
        for (String terrainTypeId : saved.split(",")) {
            if (!terrainTypeId.isBlank()) terrainTypeIds.add(terrainTypeId.strip());
        }
        return terrainTypeIds;
    }

    /**
     * Saves one setting. If the file can't be written, the setting just isn't remembered, like the others that save themselves.
     */
    private static void saveProperty(@NotNull String key, @NotNull String value) {
        try {
            Properties properties = loadProperties();
            properties.setProperty(key, value);
            storeProperties(properties);
        } catch (IOException exception) {
            exception.printStackTrace();
        }
    }

    /**
     * @return Whether stats charts show the smallest and largest value around their averages, for a chart the player
     * hasn't switched themselves
     */
    public static boolean areChartRangesShownByDefault() {
        String savedChoice = loadProperties().getProperty(CHART_RANGES_SHOWN_BY_DEFAULT_KEY);
        return (savedChoice != null) ? Boolean.parseBoolean(savedChoice.trim()) : DEFAULT_CHART_RANGES_SHOWN;
    }

    public static void setChartRangesShownByDefault(boolean shown) {
        try {
            Properties properties = loadProperties();
            properties.setProperty(CHART_RANGES_SHOWN_BY_DEFAULT_KEY, String.valueOf(shown));
            storeProperties(properties);
        } catch (IOException exception) {
            exception.printStackTrace();
        }
    }

    /**
     * @param chartName The chart's name. It must stay the same between launches for the choice to be remembered.
     * @return Whether the player last left this stats chart showing the smallest and largest values, or the default if they never switched it
     */
    public static boolean isChartRangeShown(@NotNull String chartName) {
        String savedChoice = loadProperties().getProperty(RANGE_CHART_KEY_PREFIX + chartName);
        return (savedChoice != null) ? Boolean.parseBoolean(savedChoice.trim()) : areChartRangesShownByDefault();
    }

    public static void setChartRangeShown(@NotNull String chartName, boolean shown) {
        try {
            Properties properties = loadProperties();
            properties.setProperty(RANGE_CHART_KEY_PREFIX + chartName, String.valueOf(shown));
            storeProperties(properties);
        } catch (IOException exception) {
            exception.printStackTrace();
        }
    }

    /**
     * Forgets every switch the player made on the stats charts (Log and Range), so each chart goes back to its default.
     */
    public static void resetChartChoices() {
        try {
            Properties properties = loadProperties();
            properties.stringPropertyNames().removeIf(key ->
                    key.startsWith(LOGARITHMIC_CHART_KEY_PREFIX) || key.startsWith(RANGE_CHART_KEY_PREFIX));
            storeProperties(properties);
        } catch (IOException exception) {
            exception.printStackTrace();
        }
    }

    /**
     * @return How the player last set a new game up, with the default for anything they never picked
     */
    public static @NotNull NewGameSetup getNewGameSetup() {
        Properties properties = loadProperties();
        NewGameSetup defaults = NewGameSetup.DEFAULT;

        Set<FreezableTrait> frozenTraits = EnumSet.noneOf(FreezableTrait.class);
        List<String> frozenTraitNames = List.of(properties.getProperty(NEW_GAME_FROZEN_TRAITS_KEY, "").split(","));
        for (FreezableTrait trait : FreezableTrait.values()) {
            if (frozenTraitNames.contains(trait.name())) frozenTraits.add(trait);
        }
        Set<String> frozenFoodNames = new LinkedHashSet<>();
        for (String foodName : properties.getProperty(NEW_GAME_FROZEN_FOODS_KEY, "").split("\n")) {
            if (!foodName.isBlank()) frozenFoodNames.add(foodName);
        }
        DifficultyOptions defaultDifficulty = defaults.difficultyOptions();
        DifficultyOptions difficultyOptions = new DifficultyOptions(
                parseChoice(properties.getProperty(NEW_GAME_DIFFICULTY_PROGRESSION_KEY), defaultDifficulty.progression()),
                parseWholeNumber(properties.getProperty(NEW_GAME_HIGHEST_DIFFICULTY_PERCENTAGE_KEY), defaultDifficulty.highestPercentage()),
                parseChoice(properties.getProperty(NEW_GAME_DIFFICULTY_SPEED_KEY), defaultDifficulty.speed()));

        return new NewGameSetup(
                parseWholeNumber(properties.getProperty(NEW_GAME_AGENT_PERCENTAGE_KEY), defaults.agentPercentage()),
                parseWholeNumber(properties.getProperty(NEW_GAME_FOOD_PERCENTAGE_KEY), defaults.foodPercentage()),
                parseWholeNumber(properties.getProperty(NEW_GAME_SMALLEST_AGENT_SIZE_KEY), defaults.smallestAgentSize()),
                parseWholeNumber(properties.getProperty(NEW_GAME_LARGEST_AGENT_SIZE_KEY), defaults.largestAgentSize()),
                frozenTraits, frozenFoodNames, difficultyOptions,
                Boolean.parseBoolean(properties.getProperty(NEW_GAME_CROWDING_HURTS_KEY, String.valueOf(defaults.crowdingHurts()))));
    }

    /**
     * Remembers how the player set a new game up. If the file can't be written, it just isn't remembered, like the
     * other settings that save themselves.
     */
    public static void setNewGameSetup(@NotNull NewGameSetup setup) {
        try {
            Properties properties = loadProperties();
            properties.setProperty(NEW_GAME_AGENT_PERCENTAGE_KEY, String.valueOf(setup.agentPercentage()));
            properties.setProperty(NEW_GAME_FOOD_PERCENTAGE_KEY, String.valueOf(setup.foodPercentage()));
            properties.setProperty(NEW_GAME_SMALLEST_AGENT_SIZE_KEY, String.valueOf(setup.smallestAgentSize()));
            properties.setProperty(NEW_GAME_LARGEST_AGENT_SIZE_KEY, String.valueOf(setup.largestAgentSize()));
            properties.setProperty(NEW_GAME_FROZEN_TRAITS_KEY,
                    String.join(",", setup.frozenTraits().stream().map(FreezableTrait::name).sorted().toList()));
            properties.setProperty(NEW_GAME_FROZEN_FOODS_KEY,
                    String.join("\n", setup.frozenFoodNames().stream().sorted().toList()));
            DifficultyOptions difficultyOptions = setup.difficultyOptions();
            properties.setProperty(NEW_GAME_DIFFICULTY_PROGRESSION_KEY, difficultyOptions.progression().name());
            properties.setProperty(NEW_GAME_HIGHEST_DIFFICULTY_PERCENTAGE_KEY, String.valueOf(difficultyOptions.highestPercentage()));
            properties.setProperty(NEW_GAME_DIFFICULTY_SPEED_KEY, difficultyOptions.speed().name());
            properties.setProperty(NEW_GAME_CROWDING_HURTS_KEY, String.valueOf(setup.crowdingHurts()));
            storeProperties(properties);
        } catch (IOException exception) {
            exception.printStackTrace();
        }
    }

    private static int parseWholeNumber(String savedChoice, int defaultValue) {
        if (savedChoice == null) return defaultValue;
        try {
            return Integer.parseInt(savedChoice.trim());
        } catch (NumberFormatException exception) {
            return defaultValue;
        }
    }

    private static <Choice extends Enum<Choice>> @NotNull Choice parseChoice(String savedChoice, @NotNull Choice defaultChoice) {
        if (savedChoice == null) return defaultChoice;
        try {
            return Enum.valueOf(defaultChoice.getDeclaringClass(), savedChoice.trim());
        } catch (IllegalArgumentException exception) {
            return defaultChoice;
        }
    }

    public static @NotNull ObjectProperty<UnitSystem> unitSystemProperty() {
        return UNIT_SYSTEM;
    }

    public static @NotNull UnitSystem getUnitSystem() {
        return UNIT_SYSTEM.get();
    }

    public static void setUnitSystem(@NotNull UnitSystem unitSystem) {
        UNIT_SYSTEM.set(unitSystem);
    }

    public static @NotNull IntegerProperty maxFramesPerSecondProperty() {
        return MAX_FRAMES_PER_SECOND;
    }

    public static int getMaxFramesPerSecond() {
        return MAX_FRAMES_PER_SECOND.get();
    }

    public static void setMaxFramesPerSecond(int maxFramesPerSecond) {
        MAX_FRAMES_PER_SECOND.set(maxFramesPerSecond);
    }

    private static @NotNull IntegerProperty createMaxFramesPerSecondProperty() {
        int savedMaxFramesPerSecond = DEFAULT_MAX_FRAMES_PER_SECOND;
        try {
            int fileMaxFramesPerSecond = Integer.parseInt(loadProperties().getProperty(MAX_FRAMES_PER_SECOND_KEY,
                    String.valueOf(DEFAULT_MAX_FRAMES_PER_SECOND)).trim());
            if (MAX_FRAMES_PER_SECOND_CHOICES.contains(fileMaxFramesPerSecond)) {
                savedMaxFramesPerSecond = fileMaxFramesPerSecond;
            }
        } catch (NumberFormatException exception) {
            // An unreadable value in the file just means we use the default
        }

        IntegerProperty property = new SimpleIntegerProperty(savedMaxFramesPerSecond);
        property.addListener((_, _, newMaxFramesPerSecond) -> {
            try {
                Properties properties = loadProperties();
                properties.setProperty(MAX_FRAMES_PER_SECOND_KEY, String.valueOf(newMaxFramesPerSecond.intValue()));
                storeProperties(properties);
            } catch (IOException exception) {
                exception.printStackTrace();
            }
        });
        return property;
    }

    public static @NotNull IntegerProperty crushingLimitProperty() {
        return CRUSHING_LIMIT;
    }

    public static int getCrushingLimit() {
        return CRUSHING_LIMIT.get();
    }

    public static void setCrushingLimit(int crushingLimit) {
        CRUSHING_LIMIT.set(Math.clamp(crushingLimit, MIN_CRUSHING_LIMIT, MAX_CRUSHING_LIMIT));
    }

    private static @NotNull IntegerProperty createCrushingLimitProperty() {
        int savedCrushingLimit = parseWholeNumber(loadProperties().getProperty(CRUSHING_LIMIT_KEY), DEFAULT_CRUSHING_LIMIT);
        IntegerProperty property = new SimpleIntegerProperty(Math.clamp(savedCrushingLimit, MIN_CRUSHING_LIMIT, MAX_CRUSHING_LIMIT));
        property.addListener((_, _, newCrushingLimit) -> {
            try {
                Properties properties = loadProperties();
                properties.setProperty(CRUSHING_LIMIT_KEY, String.valueOf(newCrushingLimit.intValue()));
                storeProperties(properties);
            } catch (IOException exception) {
                exception.printStackTrace();
            }
        });
        return property;
    }

    private static @NotNull ObjectProperty<UnitSystem> createUnitSystemProperty() {
        UnitSystem savedUnitSystem = UnitSystem.METRIC;
        try {
            savedUnitSystem = UnitSystem.valueOf(loadProperties().getProperty(UNIT_SYSTEM_KEY, UnitSystem.METRIC.name()));
        } catch (IllegalArgumentException exception) {
            // An unknown value in the file just means we use the default
        }

        ObjectProperty<UnitSystem> property = new SimpleObjectProperty<>(savedUnitSystem);
        property.addListener((_, _, newUnitSystem) -> {
            try {
                Properties properties = loadProperties();
                properties.setProperty(UNIT_SYSTEM_KEY, newUnitSystem.name());
                storeProperties(properties);
            } catch (IOException exception) {
                exception.printStackTrace();
            }
        });
        return property;
    }

    private static void storeProperties(@NotNull Properties properties) throws IOException {
        // Written next to the file first, so a save that fails part of the way through can't wipe the player's settings
        Path temporaryPath = Path.of(SETTINGS_FILE.getPath() + ".tmp");
        try {
            try (BufferedWriter writer = Files.newBufferedWriter(temporaryPath, StandardCharsets.UTF_8)) {
                properties.store(writer, "MicroLife settings");
            }
            Files.move(temporaryPath, SETTINGS_FILE.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException exception) {
            Files.deleteIfExists(temporaryPath);
            throw exception;
        }
    }

    private static @NotNull Properties loadProperties() {
        Properties properties = new Properties();
        if (SETTINGS_FILE.isFile()) {
            try (BufferedReader reader = Files.newBufferedReader(SETTINGS_FILE.toPath(), StandardCharsets.UTF_8)) {
                properties.load(reader);
            } catch (IOException exception) {
                // A missing or unreadable settings file just means we use the defaults
                exception.printStackTrace();
            }
        }
        return properties;
    }
}