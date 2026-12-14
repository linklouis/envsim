package edu.msoe.envsim.utilities.simutils.difficulty;

import edu.msoe.envsim.utilities.other.BoundedDoubleQueue;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;

/**
 * Turns the state of the world into the list of numbers the policy sees.
 * <p>
 * Every number is scaled so that ordinary values land between -1 and 1 and nothing goes past +-3, which keeps the
 * network well behaved and means a saved policy stays valid whatever the world size. The scales are fixed on purpose
 * (instead of learned from running statistics) because the world changes character as the difficulty rises, and
 * a policy has to keep meaning the same thing across games.
 * </p>
 * <p>
 * The policy only gets to look once per control interval, and the population answers a change in difficulty
 * slowly. So besides the state itself it gets the trends of the last few intervals, and what it did recently.
 * Without those it couldn't tell "I just raised the difficulty and the population hasn't reacted yet"
 * from "the difficulty is fine".
 * </p>
 * <p>
 * Not thread safe. The controller calls it from the simulation thread only.
 * </p>
 */
public final class DifficultyObserver {
    /**
     * Numbers describing the world and the run as a whole.
     */
    public enum Feature {
        /** How far the population is above (+) or below (-) its target. +-1 is a factor of four. */
        POPULATION_LEVEL,
        /** How fast the population has been changing over the last few intervals. */
        POPULATION_TREND_SHORT,
        /** The same over the last dozen intervals. */
        POPULATION_TREND_MEDIUM,
        /** The same over the last few dozen intervals. */
        POPULATION_TREND_LONG,
        /** How far the average radius is above (+) or below (-) its target. +-1 is a factor of 1.5. */
        SIZE_LEVEL,
        /** How fast the average radius has been changing. */
        SIZE_TREND, // TODO: Should probably have the multiple trends just like the population?
        NUM_SPECIES,
        LARGEST_SPECIES_SHARE_LEVEL,
        LARGEST_SPECIES_SHARE_TREND, // TODO: Should probably have the multiple trends just like the population?
        /** How full the agents' energy is on average. Low means they are going hungry. */
        ENERGY_LEVEL,
        /** How many agents are close to starving. */
        STARVING_SHARE,
        /** How much of the food is grown. Low means the world is being grazed bare. */
        FOOD_LEVEL,
        /** How hard the game really is, on the linear scale the stats screen shows. */
        DIFFICULTY_LEVEL,
        /** How far into the run the game is, which tells early settling-down apart from the real thing. */
        PHASE
    }

    /**
     * Numbers every {@link DifficultyKnob} gets.
     */
    public enum KnobFeature {
        /** Where the knob is between its limits, on a logarithmic scale. */
        POSITION,
        /** What the policy did to the knob in the previous interval. */
        LAST_ACTION,
        /** A running average of what the policy has been doing to the knob over the last ten or so intervals. */
        RECENT_ACTION
    }

    public static final int OBSERVATION_SIZE =
            Feature.values().length + DifficultyKnob.values().length * KnobFeature.values().length;

    private static final int SHORT_TREND_INTERVALS = 4;
    private static final int MEDIUM_TREND_INTERVALS = 20;
    private static final int LONG_TREND_INTERVALS = 64;
    private static final int MINIMUM_INTERVALS_FOR_TREND = 4;

    /** The population changing by this much (as a fraction) per interval counts as +-1 in the short trend. */
    private static final double SHORT_TREND_SCALE = 0.05;
    private static final double MEDIUM_TREND_SCALE = 0.02;
    private static final double LONG_TREND_SCALE = 0.01;
    private static final double SIZE_TREND_SCALE = 0.01;

    private static final double POPULATION_LEVEL_SCALE = Math.log(4);
    private static final double SIZE_LEVEL_SCALE = Math.log(1.5);
    private static final double TYPICAL_NUM_SPECIES = Math.log(5);
    private static final double TYPICAL_ENERGY_FRACTION = 0.5;
    private static final double TYPICAL_STARVING_SHARE = 0.25;
    private static final double TYPICAL_FOOD_FILL_FRACTION = 0.5;
    private static final int TICKS_UNTIL_SETTLED = 100_000;

    private static final double MAXIMUM_FEATURE_MAGNITUDE = 3.0;
    /** Each interval, the running average of the actions moves this far towards the newest action. */
    private static final double RECENT_ACTION_BLEND = 0.1;

    private final BoundedDoubleQueue logPopulationHistory = new BoundedDoubleQueue(LONG_TREND_INTERVALS);
    private final BoundedDoubleQueue logRadiusHistory = new BoundedDoubleQueue(MEDIUM_TREND_INTERVALS);
    private final BoundedDoubleQueue logSpeciesShareHistory = new BoundedDoubleQueue(MEDIUM_TREND_INTERVALS);
    private final double[] lastActions = new double[DifficultyKnob.values().length];
    private final double[] recentActions = new double[DifficultyKnob.values().length];
    /** The difficulty of the world being watched */
    private final Difficulty difficulty;

    /**
     * @param difficulty The difficulty of the world being watched
     */
    public DifficultyObserver(@NotNull Difficulty difficulty) {
        this.difficulty = difficulty;
    }

    /**
     * @return Where {@code feature} sits in an observation
     */
    public static int indexOf(@NotNull Feature feature) {
        return feature.ordinal();
    }

    /**
     * @return Where {@code knobFeature} of {@code knob} sits in an observation
     */
    public static int indexOf(@NotNull DifficultyKnob knob, @NotNull KnobFeature knobFeature) {
        return Feature.values().length + knob.ordinal() * KnobFeature.values().length + knobFeature.ordinal();
    }

    /**
     * Forgets everything about the run so far. Call when a new game starts or a save is loaded.
     */
    public void reset() {
        logPopulationHistory.clear();
        logRadiusHistory.clear();
        logSpeciesShareHistory.clear();
        Arrays.fill(lastActions, 0.0);
        Arrays.fill(recentActions, 0.0);
    }

    /**
     * Adds the world as it is now to the history, and describes it. Call exactly once per control interval.
     *
     * @return A new observation, {@link #OBSERVATION_SIZE} long
     */
    public double @NotNull [] observe(@NotNull WorldSummary summary, int tick) {
        logPopulationHistory.push(Math.log(Math.max(summary.population(), 1)));
        logRadiusHistory.push(Math.log(Math.max(summary.averageRadius(), 1e-3)));
        logSpeciesShareHistory.push(Math.log(Math.max(summary.largestSpeciesShare(), 1e-3)));

        double[] observation = new double[OBSERVATION_SIZE];
        put(observation, Feature.POPULATION_LEVEL,
                Math.log(Math.max(summary.population(), 1) / DifficultyGoals.POPULATION_TARGET) / POPULATION_LEVEL_SCALE);
        put(observation, Feature.POPULATION_TREND_SHORT,
                trendPerInterval(logPopulationHistory, SHORT_TREND_INTERVALS) / SHORT_TREND_SCALE);
        put(observation, Feature.POPULATION_TREND_MEDIUM,
                trendPerInterval(logPopulationHistory, MEDIUM_TREND_INTERVALS) / MEDIUM_TREND_SCALE);
        put(observation, Feature.POPULATION_TREND_LONG,
                trendPerInterval(logPopulationHistory, LONG_TREND_INTERVALS) / LONG_TREND_SCALE);
        put(observation, Feature.SIZE_LEVEL,
                Math.log(Math.max(summary.averageRadius(), 1e-3) / DifficultyGoals.TARGET_AVERAGE_RADIUS) / SIZE_LEVEL_SCALE);
        put(observation, Feature.SIZE_TREND,
                trendPerInterval(logRadiusHistory, MEDIUM_TREND_INTERVALS) / SIZE_TREND_SCALE);

        put(observation, Feature.NUM_SPECIES,
                Math.log(Math.max(summary.speciesCount(), 1.0) / DifficultyGoals.TARGET_SPECIES_COUNT) / TYPICAL_NUM_SPECIES);
        put(observation, Feature.LARGEST_SPECIES_SHARE_LEVEL,
                Math.log(Math.max(summary.largestSpeciesShare(), 1e-3) / DifficultyGoals.TARGET_LARGEST_SPECIES_SHARE)); // No scaling since it's already [0, 1]
        put(observation, Feature.LARGEST_SPECIES_SHARE_TREND,
                trendPerInterval(logSpeciesShareHistory, MEDIUM_TREND_INTERVALS)); // TODO: Does this need an equivalent to SIZE_TREND_SCALE?

        put(observation, Feature.ENERGY_LEVEL, (summary.averageEnergyFraction() - TYPICAL_ENERGY_FRACTION) * 4.0);
        put(observation, Feature.STARVING_SHARE, (summary.starvingShare() - TYPICAL_STARVING_SHARE) * 4.0);
        put(observation, Feature.FOOD_LEVEL, (summary.foodFillFraction() - TYPICAL_FOOD_FILL_FRACTION) * 2.0);
        put(observation, Feature.DIFFICULTY_LEVEL, difficulty.getLevel() * 2.0 - 1.0);
        put(observation, Feature.PHASE, Math.min((double) tick / TICKS_UNTIL_SETTLED, 1.0) * 2.0 - 1.0);

        for (DifficultyKnob knob : DifficultyKnob.values()) {
            int knobIndex = knob.ordinal();
            observation[indexOf(knob, KnobFeature.POSITION)] = knob.getLogarithmicPosition(difficulty) * 2.0 - 1.0;
            observation[indexOf(knob, KnobFeature.LAST_ACTION)] = lastActions[knobIndex];
            observation[indexOf(knob, KnobFeature.RECENT_ACTION)] = recentActions[knobIndex];
        }
        return observation;
    }

    /**
     * Tells the observer what was done to the knobs in this interval, so the next observation can say so.
     *
     * @param appliedActions One action per knob, in the order of {@link DifficultyKnob#values()}
     */
    public void recordActions(double @NotNull [] appliedActions) {
        for (int knobIndex = 0; knobIndex < appliedActions.length; knobIndex++) {
            lastActions[knobIndex] = appliedActions[knobIndex];
            recentActions[knobIndex] += RECENT_ACTION_BLEND * (appliedActions[knobIndex] - recentActions[knobIndex]);
        }
    }

    private static void put(double @NotNull [] observation, @NotNull Feature feature, double value) {
        observation[indexOf(feature)] = Math.clamp(value, -MAXIMUM_FEATURE_MAGNITUDE, MAXIMUM_FEATURE_MAGNITUDE);
    }

    /**
     * @return How much the logarithm of the value has been changing per interval over the newest {@code intervals}
     * intervals (a fitted line, so one noisy sample doesn't throw it), or 0 while there is too little history.
     */
    private static double trendPerInterval(@NotNull BoundedDoubleQueue history, int intervals) {
        if (history.size() < MINIMUM_INTERVALS_FOR_TREND) return 0.0;
        return history.fitTrend(intervals).slopePerSample();
    }
}
