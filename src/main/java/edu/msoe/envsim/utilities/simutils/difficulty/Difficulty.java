package edu.msoe.envsim.utilities.simutils.difficulty;

import edu.msoe.envsim.utilities.other.BoundedDoubleQueue;
import edu.msoe.envsim.utilities.other.PopulationTrendTracker;
import org.jetbrains.annotations.NotNull;

/**
 * How hard one world is right now: how much of every energy cost its agents really pay (the global energy loss
 * factor), and how expensive it is to be big (the size difficulty). Both start out easy and anneal up as the game goes on,
 * either by the rule-based annealing in {@link #update}, or by the {@link LearnedDifficultyController} turning the
 * {@link DifficultyKnob knobs}.
 * <p>
 * Each world has its own, so worlds running side by side (like a test world in the Lab) don't share a difficulty.
 * </p>
 */
public class Difficulty {
    // DIFFICULTY PARAMETERS
    public static final double INITIAL_GELF = 0.00000000001;//0.00001;//
    /**
     * The multiplier for how much energy an Agent actually loses each tick.
     * Allows for overall simulation difficulty control without messing with other parameters
     */
    private double globalEnergyLossFactor = INITIAL_GELF;
    public final static double FINAL_GLOBAL_ENERGY_LOSS_FACTOR = 0.009;//0.013;
    private final static int TARGET_GLOBAL_ENERGY_LOSS_ANNEALING_TIME = 100000;
    private final static double GELF_ANNEALING_RATE = (FINAL_GLOBAL_ENERGY_LOSS_FACTOR - INITIAL_GELF) / TARGET_GLOBAL_ENERGY_LOSS_ANNEALING_TIME;
    private final static int MIN_NUM_AGENTS_WHILE_ANNEALING = 800;

    //    /**
//     * TODO: Make constants / hyperparameters
//     * @param numAgents
//     * @param step
//     */
//    public static void updateDifficulty(double numAgents, double step) {
//        if (step < 50000 && numAgents > MIN_NUM_AGENTS_WHILE_ANNEALING) return;
//        if (GLOBAL_ENERGY_LOSS_FACTOR < FINAL_GLOBAL_ENERGY_LOSS_FACTOR) {
//            double sizeFactor = Environment.getAverageSize() / TARGET_MEAN_RADIUS_WHILE_ANNEALING;
//            System.out.println(sizeFactor + ", " + GLOBAL_ENERGY_LOSS_ANNEALING_RATE);
//            double populationFactor = (Math.min(numAgents * sizeFactor, 5000) - MIN_NUM_AGENTS_WHILE_ANNEALING)/TARGET_NUM_AGENTS_WHILE_ANNEALING;
//            double change = (GLOBAL_ENERGY_LOSS_ANNEALING_RATE) * Math.signum(populationFactor) * Math.pow(Math.abs(populationFactor), 0.6);
//            GLOBAL_ENERGY_LOSS_FACTOR = Math.max(GLOBAL_ENERGY_LOSS_FACTOR + change, INITIAL_GELF);
//        }
//    }
    private static final double MAX_EXPECTED_AVERAGE_SIZE_WHILE_ANNEALING = 23;
    private static final double TARGET_AVERAGE_SIZE_WHILE_ANNEALING = 15;   // TODO: Make smaller? There's a lot more bugs & rodents than elephants, and this allows for some too big stuff
    private static final double SIZE_DIFFICULTY_CHANGE_SPEED = 10000 * GELF_ANNEALING_RATE;
    // TODO: Get rid of these two if we keep them at infinity
    private static final double MIN_SIZE_DIFF_FACTOR = Double.NEGATIVE_INFINITY;//0.4;
    private static final double MAX_SIZE_DIFF_FACTOR = Double.POSITIVE_INFINITY;//2;
    public static final double TARGET_SIZE_DIFFICULTY_FACTOR = 1;
    private double sizeDifficultyFactor = TARGET_SIZE_DIFFICULTY_FACTOR;
    private double difficultyVelocity = 0;
    private int ticksUntilUpdateAllowed = 100;

    public static final int TICKS_PER_BLOCK = 5000;
    public static final int MAX_BLOCKS_PER_TREND = 200;   // up to 1M ticks of history
    private static final int SETTLE_BLOCKS = 20;          // 100k ticks, 1-2 cycles
    private static final double CONFIDENCE_MULTIPLIER = 2.0;
    /** Shrinking by ~10% per 100,000 ticks is tolerated; expressed per block, in log space. */
    private static final double ALLOWED_SLOPE_PER_BLOCK = Math.log(0.9) / (100_000.0 / TICKS_PER_BLOCK);
    private static final double DIFFICULTY_STEP = (FINAL_GLOBAL_ENERGY_LOSS_FACTOR - INITIAL_GELF) * 100 / TARGET_GLOBAL_ENERGY_LOSS_ANNEALING_TIME;
    private static final double DIFFICULTY_GROWTH_PER_STEP = 1.5; // 2% full-speed multiplicative step per block; tune as needed
    private static final double DIFFICULTY_BACKOFF_STEP = DIFFICULTY_STEP / 2;
    private static final double EXTINCTION_FLOOR = 200;

    private static final double POPULATION_LOW = 800;        // increases are slowest here
    private static final double POPULATION_TARGET = 3000;    // increases are at full speed from here up
    private static final double POPULATION_OVERFLOW = 5000;  // above this, always increase
    private static final double SLOWEST_INCREASE_FRACTION = 0.25;
    private static final int OVERFLOW_COOLDOWN_TICKS = TICKS_PER_BLOCK;
    private long lastOverflowIncreaseTick = -OVERFLOW_COOLDOWN_TICKS;

    private static double increaseSpeedFraction(double population) {
        double position = (Math.log(Math.max(population, 1.0)) - Math.log(POPULATION_LOW))
                / (Math.log(POPULATION_TARGET) - Math.log(POPULATION_LOW));
        return SLOWEST_INCREASE_FRACTION + (1.0 - SLOWEST_INCREASE_FRACTION) * Math.clamp(position, 0.0, 1.0);
    }

    private void raiseDifficulty(double speedFraction, @NotNull PopulationTrendTracker tracker) {
        double growthPerStep = 1.0 + (DIFFICULTY_GROWTH_PER_STEP - 1.0) * speedFraction;
        globalEnergyLossFactor = Math.clamp(globalEnergyLossFactor * growthPerStep,
                INITIAL_GELF, FINAL_GLOBAL_ENERGY_LOSS_FACTOR);
        tracker.markDifficultyChanged();
    }

    private static final double STABLE_SLOPE_TOLERANCE = 0.002; // adjust if flat populations need a gentler nudge
    private static final double FLAT_POPULATION_SPEED_SCALE = 0.5;

    /**
     * The rule-based annealing: raises the difficulty while the population holds up, and backs off when it declines.
     * Call once per tick, unless the learned controller is in charge of the difficulty.
     *
     * @param averageSize The agents' average radius this tick, which the size difficulty steers
     */
    public void update(@NotNull PopulationTrendTracker tracker, int population, double averageSize, long tick) {
        // TODO: Also take into account the size of the largest agents?
        // TODO: Base difficulty also on trying not to kill off a species?
        if (tick < 30000 && population > MIN_NUM_AGENTS_WHILE_ANNEALING) return;

        boolean finishedMainAnnealing = globalEnergyLossFactor >= FINAL_GLOBAL_ENERGY_LOSS_FACTOR;

        double sizeDifficultyChange = getSizeDifficultyChange(finishedMainAnnealing, averageSize);
        sizeDifficultyFactor = Math.clamp(sizeDifficultyFactor + sizeDifficultyChange,
                MIN_SIZE_DIFF_FACTOR,
                MAX_SIZE_DIFF_FACTOR);

        boolean blockCompleted = tracker.addTick(population);

        // Overflow override: always push difficulty up when population spikes past the cap
        if (population > POPULATION_OVERFLOW && globalEnergyLossFactor < FINAL_GLOBAL_ENERGY_LOSS_FACTOR) {
            if (tick - lastOverflowIncreaseTick >= OVERFLOW_COOLDOWN_TICKS) {
                double overshootFraction = 1.0 + Math.log(population / POPULATION_OVERFLOW);
                raiseDifficulty(overshootFraction, tracker);
                lastOverflowIncreaseTick = tick;
            }
            return;
        }

        if (!blockCompleted) return;   // decide once per block
        if (globalEnergyLossFactor >= FINAL_GLOBAL_ENERGY_LOSS_FACTOR) return;

        if (tracker.getLatestBlockMean() < EXTINCTION_FLOOR) {
            changeGlobalEnergyLossFactor(-DIFFICULTY_BACKOFF_STEP, tracker);
            return;
        }

        BoundedDoubleQueue.Trend trend = tracker.getTrendSinceChange(SETTLE_BLOCKS);
        if (trend == null) return;

        double slope = trend.slopePerSample();
        double margin = CONFIDENCE_MULTIPLIER * trend.slopeStandardError();
        boolean confidentlyDeclining = slope + margin < ALLOWED_SLOPE_PER_BLOCK;

        if (confidentlyDeclining) {
            changeGlobalEnergyLossFactor(-DIFFICULTY_BACKOFF_STEP, tracker);
            return;
        }

        // Population is stable or growing: raise difficulty, slightly gentler if flat/uncertain
        double baseSpeed = increaseSpeedFraction(tracker.getLatestBlockMean());
        boolean clearlyGrowingOrAboveFloor = slope - margin > ALLOWED_SLOPE_PER_BLOCK + STABLE_SLOPE_TOLERANCE;
        double effectiveSpeed = clearlyGrowingOrAboveFloor ? baseSpeed : baseSpeed * FLAT_POPULATION_SPEED_SCALE;
        raiseDifficulty(effectiveSpeed, tracker);
    }

    private void changeGlobalEnergyLossFactor(double change, @NotNull PopulationTrendTracker tracker) {
        globalEnergyLossFactor = Math.clamp(globalEnergyLossFactor + change,
                INITIAL_GELF, FINAL_GLOBAL_ENERGY_LOSS_FACTOR);
        tracker.markDifficultyChanged();
    }

    private double getSizeDifficultyChange(boolean finishedMainAnnealing, double averageSize) {
        double sizeFactor = 0;
        if (!finishedMainAnnealing) {
            sizeFactor = (averageSize - TARGET_AVERAGE_SIZE_WHILE_ANNEALING)/MAX_EXPECTED_AVERAGE_SIZE_WHILE_ANNEALING;
        }
        // Always trying to move it towards the intended value. The more progress the main difficulty makes, the less we want to rely on this.
        double correctionFactor = (TARGET_SIZE_DIFFICULTY_FACTOR - sizeDifficultyFactor) * getLevel();   // TODO: Should probably scale with the max/min size diff factors and/or their distance from 1.
        return (sizeFactor + correctionFactor) * SIZE_DIFFICULTY_CHANGE_SPEED;
    }

    /**
     * @return How far the difficulty has come, from 0 at the start of a game to 1 once the energy loss factor is at its final value
     */
    public double getLevel() {
        return (globalEnergyLossFactor - INITIAL_GELF) / (FINAL_GLOBAL_ENERGY_LOSS_FACTOR - INITIAL_GELF);
    }

//    public static void updateDifficulty(double numAgents, double step) {
//        if (step < 50000 && numAgents > MIN_NUM_AGENTS_WHILE_ANNEALING) return;
//
//        if (GLOBAL_ENERGY_LOSS_FACTOR < FINAL_GLOBAL_ENERGY_LOSS_FACTOR) {
//            double sizeFactor = Environment.getAverageSize() / TARGET_MEAN_RADIUS_WHILE_ANNEALING;
//            double populationFactor = (Math.min(numAgents, 50000) - MIN_NUM_AGENTS_WHILE_ANNEALING) / TARGET_NUM_AGENTS_WHILE_ANNEALING;
//
//            // 1. Your target instantaneous change based on current population
//            double targetChange = GLOBAL_ENERGY_LOSS_ANNEALING_RATE
//                    * Math.signum(populationFactor)
//                    * Math.pow(Math.abs(populationFactor), 0.6)
//                    * sizeFactor;
//
//            // 2. MOMENTUM / SMOOTHING COMPONENT (Exponential Moving Average / Low-Pass Filter)
//            // Adjust 'smoothingAlpha' to tune how sluggish or responsive it is:
//            // - 0.005 to 0.02 = Very heavy momentum, ultra-smooth, filters out all population jitter.
//            // - 0.05 to 0.1 = Faster response, but still dampens sudden spikes.
//            double smoothingAlpha = 0.02;
//            difficultyVelocity = (1.0 - smoothingAlpha) * difficultyVelocity + smoothingAlpha * targetChange;
//
//            // 3. Apply the smoothed velocity (allowing it to move both forward and backward smoothly)
//            GLOBAL_ENERGY_LOSS_FACTOR = Math.clamp(
//                    GLOBAL_ENERGY_LOSS_FACTOR + difficultyVelocity,
//                    INITIAL_GELF,
//                    FINAL_GLOBAL_ENERGY_LOSS_FACTOR
//            );
//        }
//    }
//    public static void updateDifficulty(double numAgents, double step) {
//        // TODO: Also take into account the size of the largest agents?
//        // TODO: INSTEAD OF HAVING A TARGET POPULATION, JUST WAIT UNTIL THE POPULATION STABELIZES, THEN INCREASE DIFFICULTY, WAIT UNTIL IT STABELIZES, ETC.
//        // TODO: Base difficulty also on trying not to kill off a species
//        if (step < 50000 && numAgents > MIN_NUM_AGENTS_WHILE_ANNEALING) return;
//
//        double sizeSizeFactor = (Environment.getAverageSize() - TARGET_AVERAGE_SIZE_WHILE_ANNEALING)/MAX_EXPECTED_AVERAGE_SIZE_WHILE_ANNEALING;
//        // Always trying to move it towards the intended value
//        double sizeDifficultyDisplacement = 1 - sizeDifficultyFactor;   // TODO: Should probably scale with the max/min size diff factors and/or their distance from 1.
//        double sizeDifficultyChange = (sizeSizeFactor + sizeDifficultyDisplacement * 0.1) * SIZE_DIFFICULTY_CHANGE_SPEED;
//        sizeDifficultyFactor = Math.clamp(sizeDifficultyFactor + sizeDifficultyChange,
//                MIN_SIZE_DIFF_FACTOR,
//                MAX_SIZE_DIFF_FACTOR);
//
//        if (globalEnergyLossFactor < FINAL_GLOBAL_ENERGY_LOSS_FACTOR) {
//            double sizeFactor = Environment.getAverageSize() / TARGET_MEAN_RADIUS_WHILE_ANNEALING;
//
//            double populationFactor = (Math.min(numAgents/* * sizeFactor*/, 5000) - MIN_NUM_AGENTS_WHILE_ANNEALING)/TARGET_NUM_AGENTS_WHILE_ANNEALING;
//
//            // 1. Your target instantaneous change based on current population
//            double targetChange = GELF_ANNEALING_RATE
//                    * Math.signum(populationFactor)
//                    * Math.pow(Math.abs(populationFactor), 0.6);
//
//            // TODO: Remove momentum completely? Totally did the opposite of what it was supposed to do
//            // 2. MOMENTUM / SMOOTHING COMPONENT (Exponential Moving Average / Low-Pass Filter)
//            // Adjust 'smoothingAlpha' to tune how sluggish or responsive it is:
//            // - 0.005 to 0.02 = Very heavy momentum, ultra-smooth, filters out all population jitter.
//            // - 0.05 to 0.1 = Faster response, but still dampens sudden spikes.
//            double smoothingAlpha = 0.1;
//            difficultyVelocity = targetChange;//(1.0 - smoothingAlpha) * difficultyVelocity + smoothingAlpha * targetChange;
//
//            // 3. Apply the smoothed velocity (allowing it to move both forward and backward smoothly)
//            globalEnergyLossFactor = Math.clamp(
//                    globalEnergyLossFactor + difficultyVelocity,
//                    INITIAL_GELF,
//                    FINAL_GLOBAL_ENERGY_LOSS_FACTOR
//            );
//        }
//    }

    public double getSizeDifficulty() {
        return sizeDifficultyFactor;
    }

    public void setSizeDifficulty(double sizeDifficultyFactor) {
        this.sizeDifficultyFactor = sizeDifficultyFactor;
    }

    /**
     * Puts the difficulty back to where a brand new game starts.
     * A world keeps its difficulty from game to game, so without this a second game would begin at the difficulty the last one ended on.
     */
    public void reset() {
        globalEnergyLossFactor = INITIAL_GELF;
        sizeDifficultyFactor = TARGET_SIZE_DIFFICULTY_FACTOR;
        lastOverflowIncreaseTick = -OVERFLOW_COOLDOWN_TICKS;
    }

    public double getGlobalEnergyLossFactor() {
        return globalEnergyLossFactor;
    }

    public void setGlobalEnergyLossFactor(double globalEnergyLossFactor) {
        this.globalEnergyLossFactor = globalEnergyLossFactor;
    }
}
