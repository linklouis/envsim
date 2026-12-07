package edu.msoe.envsim.utilities.simutils.difficulty;

import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyObserver.Feature;
import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyObserver.KnobFeature;
import org.jetbrains.annotations.NotNull;

import java.util.random.RandomGenerator;

/**
 * A simple hand-written rule for what to do, which a brand new policy learns to imitate before it starts learning from
 * rewards. Without it a new policy would drift randomly until the rewards taught it to raise the difficulty,
 * which would waste the first several hundred thousand ticks of a game.
 * <p>
 * The rule is deliberately modest: raise the energy loss steadily while the population is comfortable, ease off
 * as it shrinks, and steer the size difficulty in proportion to how far the average radius is from its target.
 * The learning then improves on it. It only ever sees the same observation the policy sees.
 * </p>
 * <p>
 * A knob without a case in {@link #suggestedActions} is simply held where it is.
 * </p>
 */
public final class DifficultyTeacher {
    private static final int IMITATION_STEPS = 1500;
    private static final int IMITATION_BATCH_SIZE = 32;
    private static final double IMITATION_LEARNING_RATE = 2e-3;
    private static final double IMITATION_MAXIMUM_GRADIENT_NORM = 1.0;

    private DifficultyTeacher() {
    }

    /**
     * @return What the rule would do to each knob, between -1 and 1, in the order of {@link DifficultyKnob#values()}
     */
    public static double @NotNull [] suggestedActions(double @NotNull [] observation) {
        double[] actions = new double[DifficultyKnob.values().length];
        for (DifficultyKnob knob : DifficultyKnob.values()) {
            actions[knob.ordinal()] = switch (knob) {
                case ENERGY_LOSS_FACTOR -> suggestEnergyLossAction(observation);
                case SIZE_DIFFICULTY -> suggestSizeDifficultyAction(observation);
                default -> 0.0;
            };
        }
        return actions;
    }

    private static double suggestEnergyLossAction(double @NotNull [] observation) {
        double populationLevel = observation[DifficultyObserver.indexOf(Feature.POPULATION_LEVEL)];
        double population = DifficultyGoals.POPULATION_TARGET * Math.exp(populationLevel * Math.log(4));
        // A trend of -1 is the population shrinking by 2% per interval
        double shortTrend = observation[DifficultyObserver.indexOf(Feature.POPULATION_TREND_SHORT)];
        double mediumTrend = observation[DifficultyObserver.indexOf(Feature.POPULATION_TREND_MEDIUM)];
        double longTrend = observation[DifficultyObserver.indexOf(Feature.POPULATION_TREND_LONG)];
        double phase =  observation[DifficultyObserver.indexOf(Feature.PHASE)];

        if (phase < 0) return 0.0; // Fuck it just don't do anything before the population settles


        double action;
        if (population < DifficultyGoals.POPULATION_HEALTHY_MINIMUM) {
            // Back off harder the further below the healthy minimum the population has fallen
            double shortfall = Math.log(DifficultyGoals.POPULATION_HEALTHY_MINIMUM / population) / Math.log(2);
            action = -0.5 - 0.5 * Math.clamp(shortfall, 0.0, 1.0);
        } else {
            // Raise it at a steady pace, more cautiously the closer the population is to its minimum, and not while it shrinks
            double comfort = Math.log(population / DifficultyGoals.POPULATION_HEALTHY_MINIMUM)
                    / Math.log(DifficultyGoals.POPULATION_TARGET / DifficultyGoals.POPULATION_HEALTHY_MINIMUM);
            if (mediumTrend > 0.0) {
                if (shortTrend > 0.0) {
                    action = (0.0 * Math.log(Math.clamp(comfort, 0.0, 1.0)) + shortTrend + mediumTrend + longTrend) * Math.clamp((phase + 1) / 1.5, 0.0, 1);
                    action /= longTrend > 0.0 ? 15 : 25;
                } else {
                    action = (0.0 * Math.log(Math.clamp(comfort, 0.0, 1.0)) + shortTrend + mediumTrend) * Math.clamp((phase + 1) / 1.5, 0.0, 1) / 80;
                }
            } else {
                action = 0.0;
            }

            if (population > DifficultyGoals.POPULATION_OVERFLOW && mediumTrend >= 0 && shortTrend >= 0 && phase > -0.15) {
                action = Math.max(action, 0.8);
            }
        }
        return Math.clamp(action, -1.0, 1.0);
    }

    private static double suggestSizeDifficultyAction(double @NotNull [] observation) {
        double populationLevel = observation[DifficultyObserver.indexOf(Feature.POPULATION_LEVEL)];
        double population = DifficultyGoals.POPULATION_TARGET * Math.exp(populationLevel * Math.log(4));
        // A trend of -1 is the population shrinking by 2% per interval
        double mediumTrend = observation[DifficultyObserver.indexOf(Feature.POPULATION_TREND_MEDIUM)];
        double longTrend = observation[DifficultyObserver.indexOf(Feature.POPULATION_TREND_LONG)];
        double sizeTrend = observation[DifficultyObserver.indexOf(Feature.SIZE_TREND)];
        double phase =  observation[DifficultyObserver.indexOf(Feature.PHASE)];
        double sizeLevel = observation[DifficultyObserver.indexOf(Feature.SIZE_LEVEL)];

        double action;
        if (population < DifficultyGoals.POPULATION_HEALTHY_MINIMUM) {
            double shortfall = Math.log(DifficultyGoals.POPULATION_HEALTHY_MINIMUM / population) / Math.log(2);
            action = -0.5 - 0.5 * Math.clamp(shortfall, 0.0, 1.0);
        } else {
            if ((sizeLevel > 0.0 && sizeTrend < 0.0) || (sizeLevel < 0.0 && sizeTrend > 0.0)) {
                action = 0;
            } else {
                action = 1.5 * sizeLevel * Math.clamp((phase + 1) / 1.5, 0.0, 1) / 30;
            }
            if (action > 0) {
                if (longTrend < -0.2 || mediumTrend < -0.2) {
                    action = 0.0;
                }
            }
        }

        return Math.clamp(action, -1.0, 1.0);
    }


    /*
     * Imitation:
     */

    /**
     * Trains the actor of a new policy to do what {@link #suggestedActions} does, on made-up observations
     * that cover the range of values real observations take.
     *
     * @return The mean squared difference between the actor and the rule at the end
     */
    public static double pretrain(@NotNull ActorCriticPolicy policy, @NotNull RandomGenerator random) {
        double finalError = 0;
        for (int step = 0; step < IMITATION_STEPS; step++) {
            double errorTotal = 0;
            for (int sampleIndex = 0; sampleIndex < IMITATION_BATCH_SIZE; sampleIndex++) {
                double[] observation = createRandomObservation(random);
                errorTotal += policy.accumulateImitationGradient(observation, suggestedActions(observation), 1.0 / IMITATION_BATCH_SIZE);
            }
            policy.applyActorGradients(IMITATION_LEARNING_RATE, IMITATION_MAXIMUM_GRADIENT_NORM);
            finalError = errorTotal / IMITATION_BATCH_SIZE;
        }
        policy.resetOptimizers();
        return finalError;
    }

    private static double @NotNull [] createRandomObservation(@NotNull RandomGenerator random) {
        double[] observation = new double[DifficultyObserver.OBSERVATION_SIZE];
        for (Feature feature : Feature.values()) {
            double[] range = plausibleRangeOf(feature);
            observation[DifficultyObserver.indexOf(feature)] = range[0] + random.nextDouble() * (range[1] - range[0]);
        }
        for (DifficultyKnob knob : DifficultyKnob.values()) {
            for (KnobFeature knobFeature : KnobFeature.values()) {
                observation[DifficultyObserver.indexOf(knob, knobFeature)] = random.nextDouble() * 2.0 - 1.0;
            }
        }
        return observation;
    }

    /**
     * @return The lowest and highest value a feature plausibly takes in a real game
     */
    private static double @NotNull [] plausibleRangeOf(@NotNull Feature feature) {
        return switch (feature) {
            case POPULATION_LEVEL -> new double[]{-2.2, 1.4};
            case STARVING_SHARE -> new double[]{-1.0, 3.0};
            case FOOD_LEVEL, DIFFICULTY_LEVEL, PHASE -> new double[]{-1.0, 1.0};
            default -> new double[]{-2.0, 2.0};
        };
    }
}
