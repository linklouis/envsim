package edu.msoe.envsim.entities;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.utilities.other.Vector;
import edu.msoe.envsim.utilities.apputils.GameSnapshot.FoodState;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import edu.msoe.envsim.utilities.simutils.fertility.FoodHabitat;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

public class Food extends StationaryEntity {
    private final static double RADIUS_VALUE_SCALE = 2;
    private static final double MIN_FOOD_PREFERENCE_WITHOUT_POISON = 0.3;

    private static final double MAX_SIZE_SKEW_EXPONENT = 4;   // Higher means most food is near the smallest size
    /** More food preferences than this in one file means the file is corrupt */
    private static final int MAX_SAVED_PREFERENCE_COUNT = 10_000;

    /** The food types every new game starts with, until the player changes them in the food library. */
    public static final List<FoodType> BUILT_IN_FOOD_TYPES = List.of(
            new FoodType("Carrot", new Color(0.93, 0.6, 0.13, 1),
                    FoodHabitat.builder()
                            .growsOn(TerrainType.STANDARD, 1.0)
                            .growsOn(TerrainType.MARSH, 1.0)
                            .growsOn(TerrainType.DESERT, 0.1)
                            .build(),
                    700, 10, 45),
            new FoodType("Raspberry", new Color(0.6, 0.05, 0.18, 1),
                    FoodHabitat.builder()
                            .growsOn(TerrainType.STANDARD, 1.0)
                            .growsOn(TerrainType.MARSH, 1.0)
                            .growsAlongWaterOn(TerrainType.DESERT, 10.0)
                            .withWaterEdgeShape(2, 5)
                            .build(),
                    300, 8, 30),
            new FoodType("Reeds", new Color(0.2, 0.35, 0.2, 1),
                    FoodHabitat.builder()
                            .growsOn(TerrainType.MARSH, 1.0)
                            .growsAlongWaterOn(TerrainType.STANDARD, 50.0) // A thin strip along the shore, so it needs a big weight to still be common
                            .growsAlongWaterOn(TerrainType.DESERT, 15.0)
                            .withWaterEdgeShape(1, 1)
                            .build(),
                    150, 6, 15),
            new FoodType("Cactus", new Color(0.3, 0.45, 0.22, 1),
                    FoodHabitat.builder()
                            .growsOn(TerrainType.DESERT, 0.5)
                            .build(),
                    500, 12, 60),
            new FoodType("Seaweed", new Color(0.0003, 0.25, 0.1608, 1),
                    FoodHabitat.builder()
                            .growsOn(TerrainType.WATER, 1.0)
                            .build(),
                    300, 12, 30),
            new FoodType("Kelp", new Color(0.2, 0.5, 0.16, 1),
                    FoodHabitat.builder()
                            .growsOn(TerrainType.WATER, 1.0)
                            .build(),
                    100, 6, 50));

    /**
     * The food types of the game being played. A food's position in this list is what agents' preferences, saves and
     * the food type brain input refer to it by.
     * <p>
     * It only changes between games (see {@link #setFoodTypes}), since every agent's preferences are sized to it.
     * </p>
     */
    private static volatile List<FoodType> foodTypes = BUILT_IN_FOOD_TYPES;

    private final double maxSize;
    private final FoodType foodType;
    private final int foodTypeIndex;

    /**
     * One kind of food: what it is called and looks like, where it grows, how fast, and how big. Food types never
     * change once made, so the food library makes a new one whenever the player edits one.
     */
    public static final class FoodType {
        private final String displayName;
        private final Color color;
        private final FoodHabitat foodHabitat;
        private final int ticksToGrowHalfway;
        private final double growthRatePerTick;
        private final double smallestMaxSize;
        private final double largestMaxSize;

        /**
         * @param color              The color this food is drawn in
         * @param foodHabitat        Where this food grows
         * @param ticksToGrowHalfway How many ticks it takes to grow half the way to its max size. Smaller is faster.
         * @param smallestMaxSize    The smallest max size a new piece of this food can have
         * @param largestMaxSize     The largest max size a new piece of this food can have
         */
        public FoodType(@NotNull String displayName, @NotNull Color color, @NotNull FoodHabitat foodHabitat,
                        int ticksToGrowHalfway, double smallestMaxSize, double largestMaxSize) {
            if (displayName.isBlank()) throw new IllegalArgumentException("A food type needs a name.");
            if (ticksToGrowHalfway < 1) throw new IllegalArgumentException("A food must take at least one tick to grow halfway: " + ticksToGrowHalfway);
            if (!(smallestMaxSize > 0) || !(largestMaxSize >= smallestMaxSize)) {
                throw new IllegalArgumentException("Bad food size range: " + smallestMaxSize + " to " + largestMaxSize);
            }
            this.displayName = displayName.strip();
            this.color = color;
            this.foodHabitat = foodHabitat;
            this.ticksToGrowHalfway = ticksToGrowHalfway;
            this.growthRatePerTick = 1 - Math.pow(0.5, 1.0 / ticksToGrowHalfway);
            this.smallestMaxSize = smallestMaxSize;
            this.largestMaxSize = largestMaxSize;
        }

        public double pickRandomMaxSize() {
            double skewedRandom = Math.pow(ThreadLocalRandom.current().nextDouble(), MAX_SIZE_SKEW_EXPONENT);
            return smallestMaxSize + skewedRandom * (largestMaxSize - smallestMaxSize);
        }

        /**
         * @return The name to show in the UI
         */
        public String getDisplayName() {
            return displayName;
        }

        public Color getColor() {
            return color;
        }

        public FoodHabitat getFoodHabitat() {
            return foodHabitat;
        }

        public int getTicksToGrowHalfway() {
            return ticksToGrowHalfway;
        }

        public double getGrowthRatePerTick() {
            return growthRatePerTick;
        }

        public double getSmallestMaxSize() {
            return smallestMaxSize;
        }

        public double getLargestMaxSize() {
            return largestMaxSize;
        }

        /**
         * Writes everything about this food type, for a save to keep its own copy of the foods it was played with.
         * Read back with {@link #readFrom}.
         */
        public void writeTo(@NotNull DataOutputStream out) throws IOException {
            out.writeUTF(displayName);
            out.writeDouble(color.getRed());
            out.writeDouble(color.getGreen());
            out.writeDouble(color.getBlue());
            Set<String> terrainTypeIds = foodHabitat.getTerrainTypeIdsGrownOn();
            out.writeInt(terrainTypeIds.size());
            for (String terrainTypeId : terrainTypeIds) {
                out.writeUTF(terrainTypeId);
                out.writeDouble(foodHabitat.getGrowthWeight(terrainTypeId));
                out.writeDouble(foodHabitat.getWaterEdgeWeight(terrainTypeId));
            }
            out.writeDouble(foodHabitat.getPreferredWaterDistanceInTiles());
            out.writeDouble(foodHabitat.getWaterEdgeWidthInTiles());
            out.writeInt(ticksToGrowHalfway);
            out.writeDouble(smallestMaxSize);
            out.writeDouble(largestMaxSize);
        }

        /**
         * Reads a food type written by {@link #writeTo}.
         *
         * @param terrainTypesById Whether it was written after terrain types could be added, when each terrain type was
         *                         written with its id. Before that, there was a weight for each built-in terrain type, in order.
         */
        public static @NotNull FoodType readFrom(@NotNull DataInputStream in, boolean terrainTypesById) throws IOException {
            String displayName = in.readUTF();
            Color color = new Color(readFraction(in), readFraction(in), readFraction(in), 1);
            int savedTerrainTypeCount = in.readInt();
            if (savedTerrainTypeCount < 0 || savedTerrainTypeCount > 1000) {
                throw new IOException("Corrupt food type: bad number of terrain types.");
            }
            FoodHabitat.Builder habitatBuilder = FoodHabitat.builder();
            List<TerrainType> builtInTerrainTypes = TerrainType.BUILT_IN_TERRAIN_TYPES;
            for (int terrainIndex = 0; terrainIndex < savedTerrainTypeCount; terrainIndex++) {
                String terrainTypeId = terrainTypesById ? in.readUTF() : null;
                double growthWeight = in.readDouble();
                double waterEdgeWeight = in.readDouble();
                if (terrainTypeId == null && terrainIndex < builtInTerrainTypes.size()) {
                    terrainTypeId = builtInTerrainTypes.get(terrainIndex).getId();
                }
                if (terrainTypeId != null) {
                    try {
                        habitatBuilder.growsOn(terrainTypeId, growthWeight).growsAlongWaterOn(terrainTypeId, waterEdgeWeight);
                    } catch (IllegalArgumentException exception) {
                        throw new IOException("Corrupt food type '" + displayName + "': " + exception.getMessage(), exception);
                    }
                }
            }
            habitatBuilder.withWaterEdgeShape(in.readDouble(), in.readDouble());
            try {
                return new FoodType(displayName, color, habitatBuilder.build(), in.readInt(), in.readDouble(), in.readDouble());
            } catch (IllegalArgumentException exception) {
                throw new IOException("Corrupt food type '" + displayName + "': " + exception.getMessage(), exception);
            }
        }

        private static double readFraction(@NotNull DataInputStream in) throws IOException {
            double value = in.readDouble();
            if (!(value >= 0 && value <= 1)) throw new IOException("Corrupt food type: bad color.");
            return value;
        }

        @Override
        public @NotNull String toString() {
            return displayName;
        }
    }

    /**
     * How much an agent likes each {@link FoodType}, from 0 to 1, indexed by the food type's position in the game's
     * food types (see {@link #getFoodTypes()}). It sizes itself to the number of food types.
     */
    public record FoodPreference(double @NotNull [] preferences, double balancedScore) {
        private static final double POLARIZATION_THRESHOLD = 0.6;
        private static final double POLARIZATION_EXPONENT = 5.0 / 9.0;

        // Precomputed constant term: (a / (1 - a))^(1/b)
        private static final double OFFSET_TERM = Math.pow(
                POLARIZATION_THRESHOLD / (1.0 - POLARIZATION_THRESHOLD),
                POLARIZATION_EXPONENT
        );
        private static final double DENOMINATOR = 1.0 + OFFSET_TERM;

        /**
         * Sensitivity of balanced score to imbalance (0.0 to ~0.707).
         */
        private static final double INEQUALITY_PENALTY_WEIGHT = 0.65;

        private static final double MIN_PREFERENCE_CONCENTRATION = 0.3;

        /**
         * A preference mutates by a portion of itself, but of at least this much. Without it, a preference that has fallen
         * to nearly 0 could only change by a tiny amount at a time, and a lineage that lost a food could never get it back.
         */
        private static final double SMALLEST_VALUE_MUTATED_FROM = 0.05;

        /**
         * Not checked against the game's food types, since a save's agents are read before its foods become the game's.
         * Agents check it when they are made instead.
         */
        public FoodPreference {
            if (preferences.length == 0) {
                throw new IllegalArgumentException("An agent needs a preference for at least one food.");
            }
            preferences = preferences.clone();
        }

        public FoodPreference(final double @NotNull [] preferences) {
            this(preferences, calculateBalancedScore(preferences));
        }

        /**
         * Applies a polarization curve:
         * \frac{\frac{x-a}{1-a}^{\frac{1}{b}}+\frac{a}{1-a}^{\frac{1}{b}}}{1+\frac{a}{1-a}^{\frac{1}{b}}}
         *
         * @param n Double between 0 and 1, inclusive
         * @return Polarized value between 0 and 1
         */
        private static double polarize(double n) {
            double normalized = (n - POLARIZATION_THRESHOLD) / (1.0 - POLARIZATION_THRESHOLD);
            double curved = Math.signum(normalized) * Math.pow(Math.abs(normalized), POLARIZATION_EXPONENT);
            return (curved + OFFSET_TERM) / DENOMINATOR;
        }

        private static double polarize(double n, double polarizationThreshold) {
            double normalized = (n - polarizationThreshold) / (1.0 - polarizationThreshold);
            double curved = Math.signum(normalized) * Math.pow(Math.abs(normalized), POLARIZATION_EXPONENT);
            double offsetTerm = Math.pow(
                    polarizationThreshold / (1.0 - polarizationThreshold),
                    POLARIZATION_EXPONENT
            );
            return (curved + offsetTerm) / (1.0 + offsetTerm);
        }

        @Contract(" -> new")
        public static @NotNull FoodPreference random() {
            int foodTypeCount = getFoodTypeCount();
            double[] randomPreferences = new double[foodTypeCount];
            for (int foodTypeIndex = 0; foodTypeIndex < foodTypeCount; foodTypeIndex++) {
                randomPreferences[foodTypeIndex] = polarize(ThreadLocalRandom.current().nextDouble());
            }
            return new FoodPreference(randomPreferences);
        }

        private double mutateOne(double value, double mutationSize) {
            double change = Math.max(value, SMALLEST_VALUE_MUTATED_FROM) * (ThreadLocalRandom.current().nextDouble() - 0.5) * mutationSize;
            return Math.clamp(value + change, 0, 1);
        }

        @Contract("_ -> new")
        public @NotNull FoodPreference mutate(double mutationSize) {
            return mutate(mutationSize, Set.of());
        }

        /**
         * @param frozenFoodTypeIndices The foods whose preference stays exactly the same
         */
        @Contract("_, _ -> new")
        public @NotNull FoodPreference mutate(double mutationSize, @NotNull Set<Integer> frozenFoodTypeIndices) {
            double[] mutatedPreferences = new double[preferences.length];
            for (int foodTypeIndex = 0; foodTypeIndex < mutatedPreferences.length; foodTypeIndex++) {
                mutatedPreferences[foodTypeIndex] = frozenFoodTypeIndices.contains(foodTypeIndex)
                        ? preferences[foodTypeIndex] : mutateOne(preferences[foodTypeIndex], mutationSize);
            }

            // TODO: Eventually replace with making it more likely for more concentrated setups to happen, but generalists still possible
            double threshold = POLARIZATION_THRESHOLD;
            int iterations = 0;
            while (calculatePreferenceConcentration(mutatedPreferences) < MIN_PREFERENCE_CONCENTRATION && iterations++ < 25) {
                for (int foodTypeIndex = 0; foodTypeIndex < mutatedPreferences.length; foodTypeIndex++) {
                    if (frozenFoodTypeIndices.contains(foodTypeIndex)) continue;
                    mutatedPreferences[foodTypeIndex] = polarize(mutatedPreferences[foodTypeIndex] * 0.99, threshold);
                }
                threshold += (1.0 - threshold) / 2.0;
            }
            return new FoodPreference(mutatedPreferences);
        }

        /**
         * @param preference How much an agent likes a food, from 0 to 1
         * @return Whether eating that food poisons the agent instead of feeding it
         */
        public static boolean isPoisonous(double preference) {
            return calculateCompatibility(preference) < 0;
        }

        private static double calculateCompatibilityNoNegative(double preference) {
            return Math.pow(preference - MIN_FOOD_PREFERENCE_WITHOUT_POISON, 3);
        }

        /**
         * TODO: Make the exponent a hyperparameter? (Would have to add the Math.abs() back in)
         * TODO: Move redundant calculations?
         * @param preference The preference value for a given {@link FoodType}
         * @return The factor that should be applied in the calculation of the energy value that a given {@link Food} should provide
         */
        private static double calculateCompatibility(double preference) {
            return Math.signum(preference - MIN_FOOD_PREFERENCE_WITHOUT_POISON) * Math.pow((preference - MIN_FOOD_PREFERENCE_WITHOUT_POISON) / (1 - MIN_FOOD_PREFERENCE_WITHOUT_POISON), 2);
        }

        @Contract(pure = true)
        private double getCompatibility(int foodTypeIndex) {
            return calculateCompatibility(preferences[foodTypeIndex]);
        }

        /**
         * @return How many foods this holds a preference for
         */
        public int size() {
            return preferences.length;
        }

        /**
         * @param foodTypeIndex The food type's position in the game's food types
         * @return How much this agent likes that food, from 0 to 1
         */
        public double getPreference(int foodTypeIndex) {
            return preferences[foodTypeIndex];
        }

        /**
         * @return A copy of every preference, indexed by the food type's position in the game's food types
         */
        @Override
        public double @NotNull [] preferences() {
            return preferences.clone();
        }

        /**
         * Writes how many preferences there are, then each one. Read back with {@link #readSavedValues(DataInputStream)},
         * then turned back into preferences with {@link #fromSavedValues}.
         */
        public void writeValues(@NotNull DataOutputStream out) throws IOException {
            out.writeInt(preferences.length);
            for (double preference : preferences) {
                out.writeDouble(preference);
            }
        }

        /**
         * Reads preferences written by {@link #writeValues}, as they were saved.
         */
        public static double @NotNull [] readSavedValues(@NotNull DataInputStream in) throws IOException {
            return readSavedValues(in, in.readInt());
        }

        /**
         * Reads {@code savedCount} preferences when the count isn't in the file, which is how files from before
         * {@link #writeValues} wrote the count store them.
         */
        public static double @NotNull [] readSavedValues(@NotNull DataInputStream in, int savedCount) throws IOException {
            if (savedCount < 0 || savedCount > MAX_SAVED_PREFERENCE_COUNT) {
                throw new IOException("Corrupt save file: bad number of food preferences.");
            }
            double[] savedPreferences = new double[savedCount];
            for (int savedIndex = 0; savedIndex < savedCount; savedIndex++) {
                savedPreferences[savedIndex] = in.readDouble();
            }
            return savedPreferences;
        }

        /**
         * Lines saved preferences up with {@code foodTypes}. A food the saved agent didn't know about gets a neutral
         * preference (no energy gained or lost), and preferences for foods that aren't in {@code foodTypes} are dropped.
         *
         * @param savedFoodNames The name of the food each saved preference was for, which matches them up by name.
         *                       {@code null} matches them up by position instead, for files that didn't save the names.
         */
        public static @NotNull FoodPreference fromSavedValues(double @NotNull [] savedPreferences, @Nullable List<String> savedFoodNames,
                                                              @NotNull List<FoodType> foodTypes) {
            double[] preferences = new double[foodTypes.size()];
            Arrays.fill(preferences, MIN_FOOD_PREFERENCE_WITHOUT_POISON);
            for (int savedIndex = 0; savedIndex < savedPreferences.length; savedIndex++) {
                int foodTypeIndex = (savedFoodNames == null)
                        ? savedIndex : indexOfFoodNamed(foodTypes, savedFoodNames.get(savedIndex));
                if (foodTypeIndex >= 0 && foodTypeIndex < preferences.length) {
                    preferences[foodTypeIndex] = Math.clamp(savedPreferences[savedIndex], 0, 1);
                }
            }
            return new FoodPreference(preferences);
        }

        /**
         * Calculates a balanced score for an array of values in range [0, 1].
         *
         * @return Score between 0.0 and 1.0.
         */
        public static double calculateBalancedScore(double @NotNull [] preferences) {
            double mean = 0;
            for (double preference : preferences) {
                mean += preference;
            }
            mean /= preferences.length;

            double sumSquaredDifferences = 0;
            for (double preference : preferences) {
                sumSquaredDifferences += Math.pow(preference - mean, 2);
            }

            double variance = sumSquaredDifferences / preferences.length;
            double standardDeviation = Math.sqrt(variance);

            double rawScore = mean - (INEQUALITY_PENALTY_WEIGHT * standardDeviation);

            // Clamp output to guarantee strict [0.0, 1.0] range against precision errors
            return rawScore; //Math.clamp(rawScore, 0.0, 1.0);
        }

        public double getTotalPreferenceAmount() {
            return balancedScore;
        }

        /**
         * Source: Google Gemini
         * @return
         */
        private static double calculatePreferenceConcentration(double @NotNull [] preferences) {
            double sum = 0;
            double maxVal = 0;
            for (double preference : preferences) {
                sum += preference;
                maxVal = Math.max(maxVal, preference);
            }
            if (sum <= 0.0) {
                return 0.0;
            }

            double topShare = maxVal / sum;

            return topShare;

//            // Maps [1/3, 1.0] -> [0.0, 1.0]; clamp just in case of floating-point rounding
//            double normalized = (3.0 * topShare - 1.0) / 2.0;
//            return Math.max(0.0, Math.min(1.0, normalized));
        }

        public double calculatePreferenceConcentration() {
            return calculatePreferenceConcentration(preferences);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof FoodPreference that
                    && Arrays.equals(preferences, that.preferences)
                    && Double.compare(balancedScore, that.balancedScore) == 0;
        }

        @Override
        public int hashCode() {
            return 31 * Arrays.hashCode(preferences) + Double.hashCode(balancedScore);
        }

        @Override
        public @NotNull String toString() {
            return "FoodPreference" + Arrays.toString(preferences);
        }
    }

    public Food(Vector position, double maxSize, @NotNull Environment env) {
        int foodTypeIndex = ThreadLocalRandom.current().nextInt(0, getFoodTypeCount());
        FoodType foodType = foodTypes.get(foodTypeIndex);
        super(position, 0, foodType.getColor(), env);
        this.foodType = foodType;
        this.foodTypeIndex = foodTypeIndex;
        this.maxSize = maxSize;
    }

    /**
     * Recreates a piece of food exactly as it was saved: same type and current size.
     *
     * @param foodTypeIndex The food type's position in the game's food types, as returned by {@link #getFoodTypeIndex()}
     */
    public Food(Vector position, double maxSize, double radius, int foodTypeIndex, @NotNull Environment env) {
        FoodType foodType = foodTypes.get(foodTypeIndex);
        super(position, 0, foodType.getColor(), env);
        this.foodType = foodType;
        this.foodTypeIndex = foodTypeIndex;
        this.maxSize = maxSize;
        setRadius(Math.clamp(radius, 0, maxSize));
    }

    /**
     * Creates a new piece of food of the given type, with a random max size from that type's size range.
     *
     * @param foodTypeIndex The food type's position in the game's food types
     */
    public Food(Vector position, int foodTypeIndex, @NotNull Environment env) {
        FoodType foodType = foodTypes.get(foodTypeIndex);
        double maxSize = foodType.pickRandomMaxSize();
        super(position, 0, foodType.getColor(), env);
        this.foodType = foodType;
        this.foodTypeIndex = foodTypeIndex;
        this.maxSize = maxSize;
    }

    /**
     * @return The food types of the game being played, in the order agents' preferences and saves refer to them by
     */
    public static @NotNull List<FoodType> getFoodTypes() {
        return foodTypes;
    }

    /**
     * Changes the food types the game is played with. Only call this between games, while there are no agents or food,
     * since every agent's preferences and every piece of food refer to food types by their position in this list.
     */
    public static void setFoodTypes(@NotNull List<FoodType> newFoodTypes) {
        if (newFoodTypes.isEmpty()) throw new IllegalArgumentException("A game needs at least one food type.");
        foodTypes = List.copyOf(newFoodTypes);
    }

    public static int getFoodTypeCount() {
        return foodTypes.size();
    }

    /**
     * @param foodTypeIndex The food type's position in the game's food types, as returned by {@link #getFoodTypeIndex()}
     * @return The color food of that type is drawn in
     */
    public static @NotNull Color getTypeColor(int foodTypeIndex) {
        return foodTypes.get(foodTypeIndex).getColor();
    }

    /**
     * @param foodTypeIndex The food type's position in the game's food types, as returned by {@link #getFoodTypeIndex()}
     * @return The name food of that type is shown with in the UI
     */
    public static @NotNull String getTypeName(int foodTypeIndex) {
        return foodTypes.get(foodTypeIndex).getDisplayName();
    }

    /**
     * @return The position of the food type named {@code name} (ignoring case) in {@code foodTypes}, or -1 if there isn't one
     */
    public static int indexOfFoodNamed(@NotNull List<FoodType> foodTypes, @NotNull String name) {
        for (int foodTypeIndex = 0; foodTypeIndex < foodTypes.size(); foodTypeIndex++) {
            if (foodTypes.get(foodTypeIndex).getDisplayName().equalsIgnoreCase(name.strip())) return foodTypeIndex;
        }
        return -1;
    }

    public int getFoodTypeIndex() {
        return foodTypeIndex;
    }

    /**
     * @return The radius this food grows back to
     */
    public double getMaxSize() {
        return maxSize;
    }

    public @NotNull FoodState captureState() {
        return new FoodState(x(), y(), maxSize, getRadius(), getFoodTypeIndex());
    }

    /**
     * @return Where each of the game's food types grows, indexed by the food type's position in the game's food types
     */
    public static @NotNull FoodHabitat @NotNull [] getHabitatsByType() {
        List<FoodType> currentFoodTypes = foodTypes;
        FoodHabitat[] habitatsByType = new FoodHabitat[currentFoodTypes.size()];
        for (int foodTypeIndex = 0; foodTypeIndex < habitatsByType.length; foodTypeIndex++) {
            habitatsByType[foodTypeIndex] = currentFoodTypes.get(foodTypeIndex).getFoodHabitat();
        }
        return habitatsByType;
    }

    @Override
    public void paint(@NotNull GraphicsContext gc, boolean isDebugMode) {
        gc.setFill(getColor());
        gc.fillOval(x() - getRadius(), y() - getRadius(), getRadius() * 2, getRadius() * 2);
    }

    @Override
    public void parallelStep() {
        double r = getRadius();
        if (r >= maxSize) return;
        r += foodType.getGrowthRatePerTick() * (maxSize - r);
        setRadius(maxSize - r < 1e-4 ? maxSize : r);
    }

    public double getValue(@NotNull FoodPreference foodPreference) {
        return getRadius() * RADIUS_VALUE_SCALE * getTerrainType().getFoodValue() * foodPreference.getCompatibility(foodTypeIndex);
    }

    /**
     * Source: Google Gemini
     * @param targetConsumptionFraction The amount of the Food intended to be eaten as a portion of its current size
     */
    public void getEaten(double targetConsumptionFraction) {
        double currentRadius = getRadius();
        double radiusRemoved = currentRadius * Math.min(1.0, targetConsumptionFraction);

        double newRadius = currentRadius - radiusRemoved;
        try {
            setRadius(Math.max(0, newRadius));
        } catch (IllegalArgumentException e) {
            System.out.println(currentRadius);
            System.out.println(radiusRemoved);
            throw e;
        }
    }

    @Override
    public void setRadius(double radius) {
        if (radius > maxSize) throw new IllegalArgumentException("radius > maxSize:" + radius);
        super.setRadius(radius);
    }

    public float getFoodType() {
        return (float) foodTypeIndex / getFoodTypeCount();
    }
}