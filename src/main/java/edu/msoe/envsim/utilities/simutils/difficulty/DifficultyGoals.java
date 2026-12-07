package edu.msoe.envsim.utilities.simutils.difficulty;

/**
 * What a well-run simulation looks like while the difficulty anneals. The reward, the observations, the safety
 * rule and the teacher prior are all measured against these, so this is the place to change what "healthy" means.
 * <p>
 * The population numbers match the ones the rule-based annealing in {@code Agent} uses.
 * </p>
 */
public final class DifficultyGoals {
    /**
     * The population the annealing aims for.
     */
    public static final double POPULATION_TARGET = 2500;
    /**
     * Below this the population is in trouble. Reward starts to drop, and the energy loss is never pushed further up.
     */
    public static final double POPULATION_HEALTHY_MINIMUM = 800;
    /**
     * Above this the energy loss is too low for the world to hold, and the simulation gets slow.
     */
    public static final double POPULATION_OVERFLOW = 4500;
    /**
     * At or below this the population counts as collapsed, which is as bad as the reward can get for a living world.
     */
    public static final double POPULATION_COLLAPSE = 200;
    /**
     * Below this the energy loss is forced down at its fastest, whatever the policy wants.
     */
    public static final double POPULATION_EMERGENCY = 400;
    /**
     * The average radius the size difficulty steers towards while the main difficulty is still annealing.
     */
    public static final double TARGET_AVERAGE_RADIUS = 15;
    /**
     * The number of species that earns the full species reward. More is still better, but with less and less to gain,
     * since the reward follows the logarithm of the count.
     */
    public static final double TARGET_SPECIES_COUNT = 5;
    public static final double TARGET_LARGEST_SPECIES_SHARE = 0.2;

    private DifficultyGoals() {
    }
}
