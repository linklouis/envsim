
package edu.msoe.envsim.entities;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.utilities.other.Vector;
import edu.msoe.envsim.utilities.apputils.GameSnapshot.FoodState;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.DataOutputStream;
import java.io.IOException;
import java.util.concurrent.ThreadLocalRandom;

public class Food extends StationaryEntity {
    private final static double RADIUS_VALUE_SCALE = 2;
    private static final double GROWTH_SPEED = 0.001;
    private static final int REGROWTH_TIME = 500;
    private static final double MIN_FOOD_PREFERENCE_WITHOUT_POISON = 0.3;

    private final double maxSize;
    private int regrowthTimer = 0;
    private final FoodType foodType;

    // TODO: Might make actual types W/ names in the future, but this works for now
    private enum FoodType {
        TYPE_1(new Color(0.82, 0.72, 0.16, 1)),
        TYPE_2(new Color(0.68, 0.14, 0.14, 1)),
        TYPE_3(new Color(0.16, 0.25, 0.55, 1));

        private final Color color;

        FoodType(final Color color) {
            this.color = color;
        }

        public Color getColor() {
            return color;
        }
    }

    public record FoodPreference(double type1Preference, double type2Preference, double type3Preference, double balancedScore) {
        // TODO: Could update a few of these functions to be general for any number of food types using arrays, but would technically be slower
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

        private static final double MIN_PREFERENCE_CONCENTRATION = 0.6;

        public FoodPreference(final double type1Preference, final double type2Preference, final double type3Preference) {
            double balanceScore = calculateBalancedScore(type1Preference, type2Preference, type3Preference);
            this(type1Preference, type2Preference, type3Preference, balanceScore);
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
            return new FoodPreference(
                    polarize(ThreadLocalRandom.current().nextDouble()),
                    polarize(ThreadLocalRandom.current().nextDouble()),
                    polarize(ThreadLocalRandom.current().nextDouble())
            );
        }

        private double mutateOne(double value, double mutationSize) {
            double change = value * (ThreadLocalRandom.current().nextDouble() - 0.5) * mutationSize;
            return Math.clamp(value + change, 0, 1);
        }

        @Contract("_ -> new")
        public @NotNull FoodPreference mutate(double mutationSize) {
            double p1 = mutateOne(type1Preference, mutationSize);
            double p2 = mutateOne(type2Preference, mutationSize);
            double p3 = mutateOne(type3Preference, mutationSize);

            // TODO: Eventually replace with making it more likely for more concentrated setups to happen, but generalists still possible
            double threshold = POLARIZATION_THRESHOLD;
            int iterations = 0;
            while (calculatePreferenceConcentration(p1, p2, p3) < MIN_PREFERENCE_CONCENTRATION && iterations++ < 25) {
                p1 = polarize(p1 * 0.99, threshold);
                p2 = polarize(p2 * 0.99, threshold);
                p3 = polarize(p3 * 0.99, threshold);
                threshold += (1.0 - threshold) / 2.0;
            }
            return new FoodPreference(p1, p2, p3, calculateBalancedScore(p1, p2, p3));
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
            return switch (foodType) {
                case TYPE_1 -> calculateCompatibility(type1Preference);
                case TYPE_2 -> calculateCompatibility(type2Preference);
                case TYPE_3 -> calculateCompatibility(type3Preference);
            };
        }

        public void writeValues(@NotNull DataOutputStream out) throws IOException {
            out.writeDouble(type1Preference);
            out.writeDouble(type2Preference);
            out.writeDouble(type3Preference);
        }

        /**
         * Calculates a balanced score for a 3-element array of values in range [0, 1].
         *
         * @return Score between 0.0 and 1.0.
         */
        public static double calculateBalancedScore(double type1Preference, double type2Preference,
                                                    double type3Preference) {
            double mean = (type1Preference + type2Preference + type3Preference) / 3.0;

            double sumSquaredDifferences = Math.pow(type1Preference - mean, 2)
                    + Math.pow(type2Preference - mean, 2)
                    + Math.pow(type3Preference - mean, 2);

            double variance = sumSquaredDifferences / 3.0;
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
        private static double calculatePreferenceConcentration(double type1Preference, double type2Preference,
                                                               double type3Preference) {
            double sum = type1Preference + type2Preference + type3Preference;
            if (sum <= 0.0) {
                return 0.0;
            }

            double maxVal = Math.max(
                    Math.max(type1Preference, type2Preference),
                    type3Preference
            );
            double topShare = maxVal / sum;

            return topShare;

//            // Maps [1/3, 1.0] -> [0.0, 1.0]; clamp just in case of floating-point rounding
//            double normalized = (3.0 * topShare - 1.0) / 2.0;
//            return Math.max(0.0, Math.min(1.0, normalized));
        }

        public double calculatePreferenceConcentration() {
            return calculatePreferenceConcentration(type1Preference, type2Preference, type3Preference);
        }
    }

    public Food(Vector position, double maxSize, @NotNull Environment env) {
        FoodType foodType = FoodType.values()[ThreadLocalRandom.current().nextInt(0, 3)];
        super(position, maxSize, foodType.getColor(), env);
        this.foodType = foodType;
        this.maxSize = maxSize;
    }

    /**
     * Recreates a piece of food exactly as it was saved: same type, current size and regrowth progress.
     *
     * @param foodTypeIndex The food type's ordinal, as returned by {@link #getFoodTypeIndex()}
     */
    public Food(Vector position, double maxSize, double radius, int foodTypeIndex, int regrowthTimer, @NotNull Environment env) {
        FoodType foodType = FoodType.values()[foodTypeIndex];
        super(position, maxSize, foodType.getColor(), env);
        this.foodType = foodType;
        this.maxSize = maxSize;
        setRadius(Math.clamp(radius, 0, maxSize));
        this.regrowthTimer = regrowthTimer;
    }

    public static int getFoodTypeCount() {
        return FoodType.values().length;
    }

    /**
     * @param foodTypeIndex The food type's ordinal, as returned by {@link #getFoodTypeIndex()}
     * @return The color food of that type is drawn in
     */
    public static @NotNull Color getTypeColor(int foodTypeIndex) {
        return FoodType.values()[foodTypeIndex].getColor();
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
        return new FoodState(x(), y(), maxSize, getRadius(), getFoodTypeIndex(), regrowthTimer);
    }

    @Override
    public void paint(@NotNull GraphicsContext gc, boolean isDebugMode) {
        gc.setFill(getColor());
        gc.fillOval(x() - getRadius(), y() - getRadius(), getRadius() * 2, getRadius() * 2);
    }

    @Override
    public void parallelStep() {
        if (regrowthTimer > 0) {
            regrowthTimer--;
            return;
        }
        double r = getRadius();
        if (r >= maxSize) return;
        r += GROWTH_SPEED * (maxSize - r);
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

        if (getRadius() <= 0) {
            regrowthTimer = REGROWTH_TIME;
        }
    }

    @Override
    public void setRadius(double radius) {
        if (radius > maxSize) throw new IllegalArgumentException("radius > maxSize:" + radius);
        super.setRadius(radius);
    }

    public float getFoodType() {
        return (float) foodType.ordinal() / FoodType.values().length;
    }
}
 