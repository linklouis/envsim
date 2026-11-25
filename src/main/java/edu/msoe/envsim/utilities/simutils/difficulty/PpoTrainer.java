package edu.msoe.envsim.utilities.simutils.difficulty;

import org.jetbrains.annotations.NotNull;

import java.util.random.RandomGenerator;

/**
 * Teaches an {@link ActorCriticPolicy} from what it has experienced, using Proximal Policy Optimization (PPO).
 * <p>
 * The idea: collect a batch of experience ({@link #ROLLOUT_LENGTH} decisions and what came of them), work out for each
 * decision whether it turned out better or worse than the critic expected (the <i>advantage</i>), and nudge the actor
 * towards the decisions that beat expectations. PPO's trick is to cap how far one batch may move the actor, which keeps
 * a lucky or unlucky batch from wrecking a policy that took many games to learn. That matters here, because every
 * decision takes a thousand ticks and the world reacts to it slowly, so there is never much data.
 * </p>
 * Not thread safe.
 */
public final class PpoTrainer {
    /** How a transition ended. */
    public enum Ending {
        /** The next transition in the batch is where the world went from here. */
        CONTINUES,
        /** The world ended here (every agent died), so nothing more can be earned. */
        TERMINATED,
        /** The run was cut off or finished, but more could have been earned. The critic's value of what came next is used. */
        TRUNCATED
    }

    /**
     * What one round of learning did, for the log.
     */
    public record UpdateReport(double averageReward, double valueLoss, double policyLoss, double approximateKlDivergence,
                               double clippedShare, int epochsRun, boolean actorTrained) {
    }

    public static final int ROLLOUT_LENGTH = 128;
    /**
     * How often each transition's reward is discounted: a reward this many steps away is worth about a third as much.
     * Effective horizon: 100 steps, which is 100,000 ticks, about how long the population takes to answer a change.
     */
    public static final double DISCOUNT = 0.99;

    /**
     * How far back an advantage reaches: each decision shares in how the next few decisions turned out, fading by this
     * much per step. High, because the world takes tens of intervals to answer a decision.
     */
    private static final double ADVANTAGE_SMOOTHING = 0.97;
    private static final double CLIP_RANGE = 0.2;
    private static final double ENTROPY_COEFFICIENT = 0.001;
    private static final double ACTOR_LEARNING_RATE = 3e-4;
    private static final double CRITIC_LEARNING_RATE = 1e-3;
    private static final double MAXIMUM_GRADIENT_NORM = 0.5;
    private static final int EPOCHS = 4;
    private static final int MINIBATCH_SIZE = 32;
    /** An epoch that moves the actor further than this (measured as approximate KL divergence) is the last one. */
    private static final double TARGET_KL_DIVERGENCE = 0.02;
    /**
     * The critic starts from nothing, so its first advice is bad. The actor, which starts out imitating the teacher,
     * isn't allowed to learn from that advice until the critic has had this many rounds to catch up.
     */
    public static final int CRITIC_WARM_UP_UPDATES = 3;

    private final double[][] observations = new double[ROLLOUT_LENGTH][];
    private final double[][] rawActions = new double[ROLLOUT_LENGTH][];
    private final double[] logProbabilities = new double[ROLLOUT_LENGTH];
    private final double[] values = new double[ROLLOUT_LENGTH];
    private final double[] rewards = new double[ROLLOUT_LENGTH];
    private final Ending[] endings = new Ending[ROLLOUT_LENGTH];
    private final double[] endingValues = new double[ROLLOUT_LENGTH];
    private int size = 0;

    private final RandomGenerator random;

    public PpoTrainer(@NotNull RandomGenerator random) {
        this.random = random;
    }

    /**
     * Stores one decision and what came of it.
     *
     * @param observation What the policy saw
     * @param decision    What it did
     * @param reward      The reward that followed, as the controller computed it
     * @param ending      Whether this was the last transition of its run
     * @param endingValue For {@link Ending#TRUNCATED}, what the rest of the run was worth
     */
    public void addTransition(double @NotNull [] observation, @NotNull ActorCriticPolicy.Decision decision,
                              double reward, @NotNull Ending ending, double endingValue) {
        if (isFull()) {
            throw new IllegalStateException("The batch is full. Call update() first.");
        }
        observations[size] = observation;
        rawActions[size] = decision.rawActions();
        logProbabilities[size] = decision.logProbability();
        values[size] = decision.value();
        rewards[size] = reward;
        endings[size] = ending;
        endingValues[size] = endingValue;
        size++;
    }

    /**
     * Marks the newest transition as the last of its run. Used when a game ends or another is loaded, to stop the
     * next game's first decision from being counted as the consequence of this one's last.
     *
     * @param nextValue What the critic thought the state after the newest transition was worth
     */
    public void truncateNewestTransition(double nextValue) {
        if (size > 0 && endings[size - 1] == Ending.CONTINUES) {
            endings[size - 1] = Ending.TRUNCATED;
            endingValues[size - 1] = nextValue;
        }
    }

    public boolean isFull() {
        return size == ROLLOUT_LENGTH;
    }

    public int getSize() {
        return size;
    }

    /**
     * Learns from the batch, then empties it.
     *
     * @param nextObservationValue What the critic thinks the state after the newest transition is worth. Only matters if
     *                             the newest transition {@link Ending#CONTINUES}.
     */
    public @NotNull UpdateReport update(@NotNull ActorCriticPolicy policy, double nextObservationValue) {
        double[] advantages = new double[size];
        double[] returns = new double[size];
        calculateAdvantages(nextObservationValue, advantages, returns);
        normalize(advantages);

        boolean trainActor = policy.getCompletedUpdates() >= CRITIC_WARM_UP_UPDATES;
        int[] order = new int[size];
        for (int index = 0; index < size; index++) {
            order[index] = index;
        }

        double valueLossTotal = 0;
        double policyLossTotal = 0;
        double klDivergenceTotal = 0;
        int clippedCount = 0;
        int sampleCount = 0;
        int epochsRun = 0;

        for (int epoch = 0; epoch < EPOCHS; epoch++) {
            shuffle(order);
            double epochKlDivergence = 0;
            int epochSampleCount = 0;

            for (int batchStart = 0; batchStart < size; batchStart += MINIBATCH_SIZE) {
                int batchEnd = Math.min(batchStart + MINIBATCH_SIZE, size);
                double sampleWeight = 1.0 / (batchEnd - batchStart);

                for (int orderIndex = batchStart; orderIndex < batchEnd; orderIndex++) {
                    int sampleIndex = order[orderIndex];
                    valueLossTotal += 0.5 * policy.accumulateValueGradient(observations[sampleIndex], returns[sampleIndex], sampleWeight);

                    double logProbabilityChange = policy.getLogProbability(observations[sampleIndex], rawActions[sampleIndex])
                            - logProbabilities[sampleIndex];
                    double probabilityRatio = Math.exp(Math.clamp(logProbabilityChange, -20.0, 20.0));
                    double advantage = advantages[sampleIndex];
                    double clippedRatio = Math.clamp(probabilityRatio, 1.0 - CLIP_RANGE, 1.0 + CLIP_RANGE);
                    policyLossTotal += -Math.min(probabilityRatio * advantage, clippedRatio * advantage);

                    // The loss only has a gradient where the clipping isn't holding the ratio back
                    boolean clipped = (advantage >= 0) ? probabilityRatio > 1.0 + CLIP_RANGE : probabilityRatio < 1.0 - CLIP_RANGE;
                    if (clipped) clippedCount++;
                    if (trainActor) {
                        double lossGradientOfLogProbability = clipped ? 0.0 : -advantage * probabilityRatio;
                        policy.accumulatePolicyGradient(observations[sampleIndex], rawActions[sampleIndex],
                                lossGradientOfLogProbability, ENTROPY_COEFFICIENT, sampleWeight);
                    }

                    epochKlDivergence += (probabilityRatio - 1.0) - logProbabilityChange;
                    epochSampleCount++;
                    sampleCount++;
                }

                policy.applyCriticGradients(CRITIC_LEARNING_RATE, MAXIMUM_GRADIENT_NORM);
                if (trainActor) {
                    policy.applyActorGradients(ACTOR_LEARNING_RATE, MAXIMUM_GRADIENT_NORM);
                } else {
                    policy.clearGradients();
                }
            }

            epochsRun++;
            klDivergenceTotal += epochKlDivergence / epochSampleCount;
            if (trainActor && epochKlDivergence / epochSampleCount > 1.5 * TARGET_KL_DIVERGENCE) break;
        }

        double rewardTotal = 0;
        for (int index = 0; index < size; index++) {
            rewardTotal += rewards[index];
        }
        UpdateReport report = new UpdateReport(rewardTotal / size, valueLossTotal / sampleCount, policyLossTotal / sampleCount,
                klDivergenceTotal / epochsRun, (double) clippedCount / sampleCount, epochsRun, trainActor);

        policy.countCompletedUpdate();
        size = 0;
        return report;
    }

    /**
     * Generalized advantage estimation: for each decision, how much better the reward plus the critic's view of what
     * came next was than the critic's view of the decision's own state, blended over the next few decisions so that one
     * noisy critic estimate doesn't decide everything.
     */
    private void calculateAdvantages(double nextObservationValue, double @NotNull [] advantages, double @NotNull [] returns) {
        double followingAdvantage = 0;
        for (int index = size - 1; index >= 0; index--) {
            double nextValue;
            boolean chainsToNext;
            switch (endings[index]) {
                case CONTINUES -> {
                    nextValue = (index == size - 1) ? nextObservationValue : values[index + 1];
                    chainsToNext = true;
                }
                case TRUNCATED -> {
                    nextValue = endingValues[index];
                    chainsToNext = false;
                }
                default -> {
                    nextValue = 0.0;
                    chainsToNext = false;
                }
            }

            double surprise = rewards[index] + DISCOUNT * nextValue - values[index];
            advantages[index] = surprise + (chainsToNext ? DISCOUNT * ADVANTAGE_SMOOTHING * followingAdvantage : 0.0);
            returns[index] = advantages[index] + values[index];
            followingAdvantage = advantages[index];
        }
    }

    private static void normalize(double @NotNull [] numbers) {
        double mean = 0;
        for (double number : numbers) {
            mean += number;
        }
        mean /= numbers.length;

        double variance = 0;
        for (double number : numbers) {
            variance += (number - mean) * (number - mean);
        }
        double standardDeviation = Math.sqrt(variance / numbers.length);

        for (int index = 0; index < numbers.length; index++) {
            numbers[index] = (numbers[index] - mean) / (standardDeviation + 1e-8);
        }
    }

    private void shuffle(int @NotNull [] order) {
        for (int index = order.length - 1; index > 0; index--) {
            int swapIndex = random.nextInt(index + 1);
            int temporary = order[index];
            order[index] = order[swapIndex];
            order[swapIndex] = temporary;
        }
    }
}
