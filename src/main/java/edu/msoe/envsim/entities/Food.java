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

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;

public class Food extends StationaryEntity {
    private final static double RADIUS_VALUE_SCALE = 2;
    private static final double MIN_FOOD_PREFERENCE_WITHOUT_POISON = 0.3;

    private static final double MAX_SIZE_SKEW_EXPONENT = 4;   // Higher means most food is near the smallest size

    /** Kept so hot code doesn't copy the enum's values array every time it needs the count. */
    private static final int FOOD_TYPE_COUNT = FoodType.values().length;

    private final double maxSize;
    private final FoodType foodType;

    /**
     * Every kind of food. <b>To add a new food, add a constant here and nothing else.</b> Agents' preferences, saving,
     * spawning and the food type brain input all size themselves to this list.
     * <p>
     * Add new foods at the <b>end</b>. A food's position in this list is what saves and agents refer to it by,
     * so inserting or reordering foods changes which food old saves think they have.
     * </p>
     */
    // TODO: Might make actual types W/ names in the future, but this works for now
    public enum FoodType {
        CARROT(new Color(0.93, 0.6, 0.13, 1),
                FoodHabitat.builder()
                        .growsOn(TerrainType.STANDARD, 1.0)
                        .growsOn(TerrainType.MARSH, 1.0)
                        .growsOn(TerrainType.DESERT, 0.1)
                        .build(),
                700, 10, 45),
        RASPBERRY(new Color(0.6, 0.05, 0.18, 1),
                FoodHabitat.builder()
                        .growsOn(TerrainType.STANDARD, 1.0)
                        .growsOn(TerrainType.MARSH, 1.0)
                        .growsAlongWaterOn(TerrainType.DESERT, 10.0)
                        .withWaterEdgeShape(2, 5)
                        .build(),
                300, 8, 30),
        REEDS(new Color(0.2, 0.35, 0.2, 1),
                FoodHabitat.builder()
                        .growsOn(TerrainType.MARSH, 1.0)
                        .growsAlongWaterOn(TerrainType.STANDARD, 50.0) // A thin strip along the shore, so it needs a big weight to still be common
                        .growsAlongWaterOn(TerrainType.DESERT, 15.0)
                        .withWaterEdgeShape(1, 1)
                        .build(),
                150, 6, 15),
        CACTUS(new Color(0.3, 0.45, 0.22, 1),
                FoodHabitat.builder()
                        .growsOn(TerrainType.DESERT, 0.5)
                        .build(),
                500, 12, 60),
        SEAWEED(new Color(0.0003, 0.25, 0.1608, 1),
                FoodHabitat.builder()
                        .growsOn(TerrainType.WATER, 1.0)
                        .build(),
                300, 12, 30),
        KELP(new Color(0.2, 0.5, 0.16, 1),
                FoodHabitat.builder()
                        .growsOn(TerrainType.WATER, 1.0)
                        .build(),
                100, 6, 50);

        private final String displayName;
        private final Color color;
        private final FoodHabitat foodHabitat;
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
        FoodType(final Color color,  final FoodHabitat foodHabitat, final int ticksToGrowHalfway, final double smallestMaxSize, final double largestMaxSize) {
            this.displayName = name().charAt(0) + name().substring(1).toLowerCase();   // CARROT becomes Carrot
            this.color = color;
            this.foodHabitat = foodHabitat;
            this.growthRatePerTick = 1 - Math.pow(0.5, 1.0 / ticksToGrowHalfway);
            this.smallestMaxSize = smallestMaxSize;
            this.largestMaxSize = largestMaxSize;
        }

        public double pickRandomMaxSize() {
            double skewedRandom = Math.pow(ThreadLocalRandom.current().nextDouble(), MAX_SIZE_SKEW_EXPONENT);
            return smallestMaxSize + skewedRandom * (largestMaxSize - smallestMaxSize);
        }

        /**
         * @return The name to show in the UI, made from the constant's name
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

        public double getGrowthRatePerTick() {
            return growthRatePerTick;
        }

        public double getSmallestMaxSize() {
            return smallestMaxSize;
        }

        public double getLargestMaxSize() {
            return largestMaxSize;
        }
    }

    /**
     * How much an agent likes each {@link FoodType}, from 0 to 1, indexed by the food type's ordinal.
     * It sizes itself to the number of food types, so adding a food type needs nothing changed here.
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

        public FoodPreference {
            if (preferences.length != FOOD_TYPE_COUNT) {
                throw new IllegalArgumentException("Expected " + FOOD_TYPE_COUNT + " food preferences, got " + preferences.length + ".");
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
            double[] randomPreferences = new double[FOOD_TYPE_COUNT];
            for (int foodTypeIndex = 0; foodTypeIndex < FOOD_TYPE_COUNT; foodTypeIndex++) {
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
            double[] mutatedPreferences = new double[preferences.length];
            for (int foodTypeIndex = 0; foodTypeIndex < mutatedPreferences.length; foodTypeIndex++) {
                mutatedPreferences[foodTypeIndex] = mutateOne(preferences[foodTypeIndex], mutationSize);
            }

            // TODO: Eventually replace with making it more likely for more concentrated setups to happen, but generalists still possible
            double threshold = POLARIZATION_THRESHOLD;
            int iterations = 0;
            while (calculatePreferenceConcentration(mutatedPreferences) < MIN_PREFERENCE_CONCENTRATION && iterations++ < 25) {
                for (int foodTypeIndex = 0; foodTypeIndex < mutatedPreferences.length; foodTypeIndex++) {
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
        private double getCompatibility(@NotNull FoodType foodType) {
            return calculateCompatibility(preferences[foodType.ordinal()]);
        }

        /**
         * @param foodTypeIndex The food type's ordinal
         * @return How much this agent likes that food, from 0 to 1
         */
        public double getPreference(int foodTypeIndex) {
            return preferences[foodTypeIndex];
        }

        /**
         * @return A copy of every preference, indexed by the food type's ordinal
         */
        @Override
        public double @NotNull [] preferences() {
            return preferences.clone();
        }

        /**
         * Writes how many preferences there are, then each one. The count lets a save made before a food was added
         * still be read afterwards, see {@link #readValues}.
         */
        public void writeValues(@NotNull DataOutputStream out) throws IOException {
            out.writeInt(preferences.length);
            for (double preference : preferences) {
                out.writeDouble(preference);
            }
        }

        /**
         * Reads preferences written by {@link #writeValues}. If food types have been added since, the agent gets a
         * neutral preference (no energy gained or lost) for the new ones. If any were removed, the extras are dropped.
         */
        public static @NotNull FoodPreference readValues(@NotNull DataInputStream in) throws IOException {
            return readValues(in, in.readInt());
        }

        /**
         * Reads {@code savedCount} preferences when the count isn't in the file, which is how files from before
         * {@link #writeValues} wrote the count store them. Handles added and removed food types like {@link #readValues(DataInputStream)}.
         */
        public static @NotNull FoodPreference readValues(@NotNull DataInputStream in, int savedCount) throws IOException {
            if (savedCount < 0) {
                throw new IOException("Corrupt save file: negative number of food preferences.");
            }

            double[] loadedPreferences = new double[FOOD_TYPE_COUNT];
            Arrays.fill(loadedPreferences, MIN_FOOD_PREFERENCE_WITHOUT_POISON);
            for (int savedIndex = 0; savedIndex < savedCount; savedIndex++) {
                double savedPreference = in.readDouble();
                if (savedIndex < FOOD_TYPE_COUNT) {
                    loadedPreferences[savedIndex] = savedPreference;
                }
            }
            return new FoodPreference(loadedPreferences);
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
        FoodType foodType = FoodType.values()[ThreadLocalRandom.current().nextInt(0, FOOD_TYPE_COUNT)];
        super(position, 0, foodType.getColor(), env);
        this.foodType = foodType;
        this.maxSize = maxSize;
    }

    /**
     * Recreates a piece of food exactly as it was saved: same type and current size.
     *
     * @param foodTypeIndex The food type's ordinal, as returned by {@link #getFoodTypeIndex()}
     */
    public Food(Vector position, double maxSize, double radius, int foodTypeIndex, @NotNull Environment env) {
        FoodType foodType = FoodType.values()[foodTypeIndex];
        super(position, 0, foodType.getColor(), env);
        this.foodType = foodType;
        this.maxSize = maxSize;
        setRadius(Math.clamp(radius, 0, maxSize));
    }

    /**
     * Creates a new piece of food of the given type, with a random max size from that type's size range.
     */
    public Food(Vector position, @NotNull FoodType foodType, @NotNull Environment env) {
        double maxSize = foodType.pickRandomMaxSize();
        super(position, 0, foodType.getColor(), env);
        this.foodType = foodType;
        this.maxSize = maxSize;
    }

    public static int getFoodTypeCount() {
        return FOOD_TYPE_COUNT;
    }

    /**
     * @param foodTypeIndex The food type's ordinal, as returned by {@link #getFoodTypeIndex()}
     * @return The color food of that type is drawn in
     */
    public static @NotNull Color getTypeColor(int foodTypeIndex) {
        return FoodType.values()[foodTypeIndex].getColor();
    }

    /**
     * @param foodTypeIndex The food type's ordinal, as returned by {@link #getFoodTypeIndex()}
     * @return The name food of that type is shown with in the UI
     */
    public static @NotNull String getTypeName(int foodTypeIndex) {
        return FoodType.values()[foodTypeIndex].getDisplayName();
    }

    public int getFoodTypeIndex() {
        return foodType.ordinal();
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
     * @return Where each type of food grows, indexed by the food type's ordinal
     */
    public static @NotNull FoodHabitat @NotNull [] getHabitatsByType() {
        FoodType[] foodTypes = FoodType.values();
        FoodHabitat[] habitatsByType = new FoodHabitat[foodTypes.length];
        for (int foodTypeIndex = 0; foodTypeIndex < foodTypes.length; foodTypeIndex++) {
            habitatsByType[foodTypeIndex] = foodTypes[foodTypeIndex].getFoodHabitat();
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
        return getRadius() * RADIUS_VALUE_SCALE * getTerrainType().getFoodValue() * foodPreference.getCompatibility(foodType);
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
        return (float) foodType.ordinal() / FOOD_TYPE_COUNT;
    }
}