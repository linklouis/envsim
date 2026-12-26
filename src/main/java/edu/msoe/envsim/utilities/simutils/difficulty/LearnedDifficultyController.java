package edu.msoe.envsim.utilities.simutils.difficulty;

import edu.msoe.envsim.entities.MobileEntity;
import edu.msoe.envsim.entities.StationaryEntity;
import edu.msoe.envsim.utilities.simutils.difficulty.PpoTrainer.Ending;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.Locale;
import java.util.function.DoubleSupplier;
import java.util.random.RandomGenerator;

/**
 * Controls the {@link DifficultyKnob difficulty knobs} with a policy that learns from reinforcement.
 * <p>
 * <b>The loop.</b> Every {@link #CONTROL_INTERVAL_TICKS} ticks the controller looks at the world
 * ({@link WorldScanner}), turns it into numbers ({@link DifficultyObserver}), and lets the policy
 * ({@link ActorCriticPolicy}) pick how far to move each knob. The move is small and bounded, and the world answers
 * it slowly, so the reward for a decision shows up over many later decisions, which is what the learning ({@link PpoTrainer})
 * is built to handle. Between decisions the controller costs one integer comparison per tick.
 * </p>
 * <p>
 * <b>The goal.</b> Get the energy loss up to its final value as fast as the population allows, without letting the
 * population collapse or explode, while keeping the average size near its target. That is the same job the rule-based
 * annealing in {@code Difficulty.update} does. How well the world is doing at any moment is its
 * <i>quality</i> (see {@link #calculateQuality}): it rises with how far the energy loss has come, but only while the population is
 * healthy, and falls for a population that is too small, too large, or made of the wrong size of agent. Having more
 * species adds to it. The reward for a decision is how much the quality changed by the next one.
 * </p>
 * <p>
 * Rewarding the change, instead of the quality itself, is the same goal in a form that is much easier to learn from.
 * The quality is dominated by how far along the game already is, which says nothing about whether the last decision was
 * a good one, and the critic would have to predict that far-along number to a precision finer than what one decision
 * changes. The change is the part the decision can affect.
 * </p>
 * <p>
 * <b>Safety.</b> A learning policy has to make mistakes to learn, so it can't be allowed to end a game with one.
 * Every move is limited in size, a population in an emergency forces the energy loss down whatever the policy wants,
 * and a new policy starts out imitating a sensible rule ({@link DifficultyTeacher}) instead of acting randomly.
 * </p>
 * <p>
 * <b>Learning across games.</b> The policy is saved after every round of learning and loaded at the next start, so it keeps
 * improving over many games. A game is one run from the start to either the final difficulty (a success), or
 * every agent dying (a failure). Reaching the final energy loss isn't enough to count as a success: the population has to stay
 * healthy there for {@link #FINAL_HOLD_INTERVALS} intervals, because the population answers slowly and a world that is
 * about to collapse at the final difficulty hasn't been won. During that time the policy is still in charge,
 * so it can back off if it must. After that the controller has done its job and leaves the knobs alone,
 * like the rule-based annealing does once it is done.
 * </p>
 * <p>
 * Only games with the default {@link DifficultyOptions} are learned from. In any other game the same decision has a
 * different effect, so the policy plays it as it is, without exploring, and nothing about it is remembered. The same goes
 * for the rest of a game once the player has killed or added a good part of the population (see {@link #recordPlayerChange}).
 * </p>
 * <p>
 * Everything here must be called from the simulation thread, while holding the simulation lock.
 * Only the getters that feed the telemetry may be called from anywhere.
 * </p>
 */
public final class LearnedDifficultyController {
    /**
     * How many ticks pass between decisions.
     */
    public static final int CONTROL_INTERVAL_TICKS = 1000;
    /**
     * How many intervals a game must run, from the start or a load, before the controller starts moving the knobs.
     * The observer needs some history first, and a new world spends its first few thousand ticks settling down.
     */
    private static final int WARM_UP_INTERVALS = 10;
    /**
     * How many intervals in a row the energy loss must be at its final value, with the population healthy, for the game to count as won.
     */
    public static final int FINAL_HOLD_INTERVALS = 50;

    /**
     * Once the player has killed or added more agents than this share of the population, how the population does says more
     * about the player than about the policy's decisions, so the policy stops learning from the game.
     */
    private static final double LARGEST_PLAYER_CHANGE_SHARE = 0.05;

    private static final File DEFAULT_POLICY_FILE = new File("controllers", "difficulty.policy");

    /**
     * The most quality a collapsing population can cost.
     */
    private static final double LOW_POPULATION_PENALTY_WEIGHT = 0.5;
    private static final double OVERPOPULATION_PENALTY_WEIGHT = 0.3;
    private static final double SIZE_PENALTY_WEIGHT = 0.1;
    /**
     * The most quality having species can add is this times {@link #SPECIES_SCORE_CAP}. Kept small, since the controller only
     * influences the number of species indirectly, and species shouldn't be worth stalling the difficulty for.
     */
    private static final double SPECIES_WEIGHT = 0.1;
    /** The species score (1 at {@link DifficultyGoals#TARGET_SPECIES_COUNT}) stops growing here, which is 25 species. */
    private static final double SPECIES_SCORE_CAP = 2.0;
    /** The species count is a noisy estimate, so each newest reading moves the count the reward uses this far. */
    private static final double SPECIES_AVERAGING = 0.1;
    /** The size error (see {@link #calculateQuality}) stops costing more once its square reaches this. */
    private static final double MAXIMUM_SIZE_ERROR_SQUARED = 4.0;
    /**
     * What the move that killed every agent costs beyond the quality it throws away: all of the progress that was still to come.
     */
    private static final double EXTINCTION_PENALTY = 1.0;
    /**
     * What the critic is told the rest of a finished game is worth. Nothing: there is no more progress to make.
     */
    private static final double FINISHED_VALUE = 0.0;
    /** How quickly the quality shown in the telemetry follows the newest quality. */
    private static final double QUALITY_AVERAGING = 0.02;

    private enum Phase {
        /** Not controlling anything: nothing is running, or it finished, or every agent died. */
        IDLE,
        /** Watching the world to build up history, without touching the knobs. */
        WARMING_UP,
        CONTROLLING
    }

    /**
     * A decision that has been made but whose reward isn't known yet.
     */
    private record PendingDecision(double @NotNull [] observation, @NotNull ActorCriticPolicy.Decision decision) {
    }

    private final DifficultyControlMode mode;
    private final File policyFile;
    private final RandomGenerator random;
    private final @Nullable ActorCriticPolicy policy;
    private final @Nullable PpoTrainer trainer;
    /** The difficulty of the world being controlled, which the knobs turn */
    private final Difficulty difficulty;
    private final DifficultyObserver observer;

    private Phase phase = Phase.IDLE;
    private int lastDecisionTick = 0;
    private int warmUpIntervalsRemaining = 0;
    private @Nullable PendingDecision pendingDecision = null;
    private double previousQuality = 0.0;
    private double smoothedSpeciesCount = Double.NaN;
    private double smoothedSpeciesShare = Double.NaN;
    private int intervalsHeldAtFinalValue = 0;
    /** Whether the game being played is one the policy explores in and learns from */
    private boolean learningFromThisGame = false;
    /** How many agents the player has killed or added in this game */
    private int agentsChangedByPlayer = 0;

    // Read by the telemetry on the JavaFX thread
    private volatile double recentQuality = 0.0;
    private volatile double latestQuality = 0.0;
    private volatile int completedUpdates = 0;

    /**
     * @param difficulty The difficulty of the world being controlled
     */
    public LearnedDifficultyController(@NotNull DifficultyControlMode mode, @NotNull Difficulty difficulty) {
        this(mode, difficulty, DEFAULT_POLICY_FILE, RandomGenerator.getDefault());
    }

    /**
     * @param difficulty The difficulty of the world being controlled
     * @param policyFile Where the policy is loaded from, and saved to if the mode learns
     * @param random     Where the exploring and the shuffling of the learning gets its randomness. A fixed seed makes a run repeatable.
     */
    public LearnedDifficultyController(@NotNull DifficultyControlMode mode, @NotNull Difficulty difficulty,
                                       @NotNull File policyFile, @NotNull RandomGenerator random) {
        this.mode = mode;
        this.difficulty = difficulty;
        this.observer = new DifficultyObserver(difficulty);
        this.policyFile = policyFile;
        this.random = random;

        if (!mode.isControlledByPolicy()) {
            policy = null;
            trainer = null;
            return;
        }

        int knobCount = DifficultyKnob.values().length;
        ActorCriticPolicy loadedPolicy = ActorCriticPolicy.load(policyFile, DifficultyObserver.OBSERVATION_SIZE, knobCount, random);
        if (loadedPolicy != null) {
            policy = loadedPolicy;
            completedUpdates = policy.getCompletedUpdates();
            System.out.println("[DifficultyController] Loaded the policy from " + policyFile + " (" + completedUpdates + " updates so far).");
        } else {
            policy = new ActorCriticPolicy(DifficultyObserver.OBSERVATION_SIZE, knobCount, random);
            double imitationError = DifficultyTeacher.pretrain(policy, random);
            System.out.printf(Locale.US, "[DifficultyController] Started a new policy by imitating the teacher (error %.4f).%n", imitationError);
            if (mode.isTraining()) {
                savePolicy();
            }
        }
        trainer = mode.isTraining() ? new PpoTrainer(random) : null;
    }


    /*
     * Lifecycle:
     */

    /**
     * Call when a game starts or a save has been loaded, once the world and the knobs are in the state the game
     * will continue from. Ends whatever the controller was doing and starts again.
     *
     * @param currentTick The tick the game is on
     */
    public void startNewEpisode(int currentTick) {
        // The newest stored transition led to the state that the pending decision was made in, and that is the last
        // thing it will ever lead to. Without this the next game's first decision would count as its consequence.
        if (trainer != null && pendingDecision != null) {
            trainer.truncateNewestTransition(pendingDecision.decision().value());
        }
        pendingDecision = null;
        observer.reset();
        lastDecisionTick = currentTick;
        warmUpIntervalsRemaining = WARM_UP_INTERVALS;
        intervalsHeldAtFinalValue = 0;
        smoothedSpeciesCount = Double.NaN;
        smoothedSpeciesShare = Double.NaN;
        recentQuality = 0.0;
        agentsChangedByPlayer = 0;
        learningFromThisGame = mode.isTraining() && difficulty.getOptions().equals(DifficultyOptions.DEFAULT);

        boolean finished = DifficultyKnob.ENERGY_LOSS_FACTOR.isAtFinalValue(difficulty);
        phase = (mode.isControlledByPolicy() && !finished) ? Phase.WARMING_UP : Phase.IDLE;
    }

    /**
     * Call when the player kills or adds agents, so the policy isn't rewarded or penalized for it.
     */
    public void recordPlayerChange(int agentCount) {
        agentsChangedByPlayer += agentCount;
    }

    private void stopLearningIfPlayerInterfered(int population) {
        if (!learningFromThisGame || agentsChangedByPlayer <= population * LARGEST_PLAYER_CHANGE_SHARE) return;

        learningFromThisGame = false;
        if (trainer != null && pendingDecision != null) {
            trainer.truncateNewestTransition(pendingDecision.decision().value());
        }
        pendingDecision = null;
        System.out.println("[DifficultyController] The player changed the population, so the policy isn't learning from the rest of this game.");
    }

    /**
     * Call the moment the last agent has died. The game is lost, even if the player adds new agents before the next decision.
     */
    public void onEveryAgentDied() {
        if (phase == Phase.IDLE || policy == null) return;
        stopLearningIfPlayerInterfered(0);
        endEpisodeByExtinction();
    }

    /**
     * Call once per simulation tick. Does nothing until it is time for a decision.
     *
     * @param speciesCountSupplier Where to get the number of species when it is time for a decision, or {@code NaN} if
     *                             it isn't known. Only asked then, so it can do some work.
     */
    public void update(int currentTick, @NotNull Collection<MobileEntity> mobileEntities,
                       @NotNull Collection<StationaryEntity> stationaryEntities, @NotNull DoubleSupplier speciesCountSupplier, @NotNull DoubleSupplier largestSpeciesShareSupplier) {
        if (phase == Phase.IDLE || currentTick - lastDecisionTick < CONTROL_INTERVAL_TICKS) return;

        lastDecisionTick = currentTick;
        WorldSummary summary = WorldScanner.scan(mobileEntities, stationaryEntities);
        updateFromSummary(currentTick, summary.withSpeciesCount(speciesCountSupplier.getAsDouble(),  largestSpeciesShareSupplier.getAsDouble()));
    }

    /**
     * Makes a decision for a world that has been summed up already. Public so the controller can be driven
     * without a real world, such as to test it.
     */
    public void updateFromSummary(int currentTick, @NotNull WorldSummary summary) {
        if (phase == Phase.IDLE || policy == null) return;

        stopLearningIfPlayerInterfered(summary.population());
        if (summary.population() == 0) {
            endEpisodeByExtinction();
            return;
        }

        double[] observation = observer.observe(summary, currentTick);
        trackSpeciesCount(summary.speciesCount());
        trackSpeciesShare(summary.largestSpeciesShare());
        double quality = calculateQuality(summary);
        double reward = quality - previousQuality;
        previousQuality = quality;
        latestQuality = quality;
        recentQuality += QUALITY_AVERAGING * (quality - recentQuality);

        if (phase == Phase.WARMING_UP) {
            warmUpIntervalsRemaining--;
            if (warmUpIntervalsRemaining <= 0) {
                phase = Phase.CONTROLLING;
            }
            return;
        }

        boolean holdingFinalDifficulty = DifficultyKnob.ENERGY_LOSS_FACTOR.isAtFinalValue(difficulty)
                && summary.population() >= DifficultyGoals.POPULATION_HEALTHY_MINIMUM;
        intervalsHeldAtFinalValue = holdingFinalDifficulty ? intervalsHeldAtFinalValue + 1 : 0;
        if (intervalsHeldAtFinalValue >= FINAL_HOLD_INTERVALS) {
            finishEpisode(reward);
            return;
        }

        if (pendingDecision != null) {
            recordTransition(reward, Ending.CONTINUES, 0.0, observation);
        }
        decideAndApply(observation, summary);
    }


    /*
     * Deciding:
     */

    private void decideAndApply(double @NotNull [] observation, @NotNull WorldSummary summary) {
        ActorCriticPolicy.Decision decision = policy.decide(observation, learningFromThisGame, random);
        double[] appliedActions = limitActions(decision.rawActions(), summary);

        for (DifficultyKnob knob : DifficultyKnob.values()) {
            knob.applyAction(difficulty, appliedActions[knob.ordinal()], CONTROL_INTERVAL_TICKS, difficulty.getLevel());
        }
        observer.recordActions(appliedActions);

        // Only a learning controller needs to remember what it did, to be able to learn from how it turned out
        pendingDecision = learningFromThisGame ? new PendingDecision(observation, decision) : null;
    }

    /**
     * Turns what the policy asked for into what is allowed. Actions are limited to -1 to 1 (the policy's exploring
     * can draw numbers beyond that), and a population in an emergency overrides the policy by forcing the
     * energy loss down at its fastest. The learning still sees what the policy asked for, so it gets to see the
     * consequences of its choice in an emergency, without ever having to survive them.
     */
    private double @NotNull [] limitActions(double @NotNull [] rawActions, @NotNull WorldSummary summary) {
        double[] appliedActions = new double[rawActions.length];
        for (int knobIndex = 0; knobIndex < rawActions.length; knobIndex++) {
            appliedActions[knobIndex] = Math.clamp(rawActions[knobIndex], -1.0, 1.0);
        }
        if (summary.population() < DifficultyGoals.POPULATION_EMERGENCY) {
            appliedActions[DifficultyKnob.ENERGY_LOSS_FACTOR.ordinal()] = -1.0;
        }
        return appliedActions;
    }


    /*
     * Quality and reward:
     */

    /**
     * How well the world is doing right now, from about -1 to 1. The reward for a decision is how much this changed by
     * the next decision, so the policy is trained to move it up as much as it can, as early as it can, which is how it
     * learns that the way to do well is to get the difficulty up quickly and keep the population healthy.
     * <ul>
     *     <li><b>Progress</b> counts up to 1 for how far the energy loss has come (on a logarithmic scale, since it spans nine
     *         orders of magnitude), multiplied by the population's health. A collapsing population gets nothing from progress.</li>
     *     <li><b>Low population</b> costs up to {@link #LOW_POPULATION_PENALTY_WEIGHT} as the population falls from its target to
     *         a collapse, growing faster the lower it gets. That keeps the policy from running the population close to the
     *         edge, and makes dying out bad even early on, when there is little progress to lose.</li>
     *     <li><b>Overpopulation</b> costs up to {@link #OVERPOPULATION_PENALTY_WEIGHT} for a population above the overflow limit.</li>
     *     <li><b>Species</b> add up to {@link #SPECIES_WEIGHT} times {@link #SPECIES_SCORE_CAP}, following the logarithm of the
     *         number of species, so each doubling is worth the same. One species adds nothing, and
     *         {@link DifficultyGoals#TARGET_SPECIES_COUNT} adds {@link #SPECIES_WEIGHT}.</li>
     *     <li><b>Size</b> costs up to {@link #SIZE_PENALTY_WEIGHT} times {@link #MAXIMUM_SIZE_ERROR_SQUARED} for an average radius off
     *         its target, but less and less as the difficulty approaches its final value, since the size is then
     *         left to settle by itself.</li>
     * </ul>
     */
    private double calculateQuality(@NotNull WorldSummary summary) {
        double progress = DifficultyKnob.ENERGY_LOSS_FACTOR.getLogarithmicPosition(difficulty);

        double collapseToHealthy = Math.log(DifficultyGoals.POPULATION_HEALTHY_MINIMUM / DifficultyGoals.POPULATION_COLLAPSE);
        double populationHealth = smoothStep(Math.log(Math.max(summary.population(), 1) / DifficultyGoals.POPULATION_COLLAPSE) / collapseToHealthy);
        double shortfallBelowTarget = Math.log(DifficultyGoals.POPULATION_TARGET / Math.max(summary.population(), 1))
                / Math.log(DifficultyGoals.POPULATION_TARGET / DifficultyGoals.POPULATION_COLLAPSE);
        double lowPopulationPenalty = LOW_POPULATION_PENALTY_WEIGHT * Math.pow(Math.clamp(shortfallBelowTarget, 0.0, 1.0), 2);
        double populationQuality = progress * populationHealth - lowPopulationPenalty;

        if (summary.population() > DifficultyGoals.POPULATION_OVERFLOW) {
            double overflow = Math.log(summary.population() / DifficultyGoals.POPULATION_OVERFLOW) / Math.log(2);
            populationQuality -= OVERPOPULATION_PENALTY_WEIGHT * Math.min(overflow, 1.0);
        }

        // TODO: This probably isn't the best way to do this
        double speciesQuality = 0;
        if (!Double.isNaN(smoothedSpeciesCount) && !Double.isNaN(smoothedSpeciesShare)) {
            double speciesCountScore = Math.log(Math.max(smoothedSpeciesCount, 1.0)) / Math.log(DifficultyGoals.TARGET_SPECIES_COUNT);
            double speciesShareScore = Math.log(Math.max(smoothedSpeciesShare, 1e-3)) / Math.log(DifficultyGoals.TARGET_LARGEST_SPECIES_SHARE);
            double speciesScore = (speciesCountScore + speciesShareScore) / 2;
            speciesQuality = SPECIES_WEIGHT * Math.min(speciesScore, SPECIES_SCORE_CAP);
        }
        
        // 1 is an average radius a factor of 1.5 away from the target
        double sizeError = Math.log(Math.max(summary.averageRadius(), 1e-3) / DifficultyGoals.TARGET_AVERAGE_RADIUS) / Math.log(1.5);
        double sizeRelevance = 1.0 - difficulty.getLevel();
        double sizeQuality = SIZE_PENALTY_WEIGHT * sizeRelevance * Math.min(sizeError * sizeError, MAXIMUM_SIZE_ERROR_SQUARED);

        return populationQuality + speciesQuality - sizeQuality;
    }

    /**
     * Folds the newest reading of the number of species into the one the reward uses. A reading that isn't a number
     * is ignored, and the first real reading of a game is taken as it is.
     */
    private void trackSpeciesCount(double speciesCount) {
        if (Double.isNaN(speciesCount)) return;

        smoothedSpeciesCount = Double.isNaN(smoothedSpeciesCount)
                ? speciesCount
                : smoothedSpeciesCount + SPECIES_AVERAGING * (speciesCount - smoothedSpeciesCount);
    }

    /**
     * Folds the newest reading of the largest species share into the one the reward uses. A reading that isn't a number
     * is ignored, and the first real reading of a game is taken as it is.
     */
    private void trackSpeciesShare(double speciesShare) {
        if (Double.isNaN(speciesShare)) return;

        smoothedSpeciesShare = Double.isNaN(smoothedSpeciesShare)
                ? speciesShare
                : smoothedSpeciesShare + SPECIES_AVERAGING * (speciesShare - smoothedSpeciesShare);
    }

    private static double smoothStep(double fraction) {
        double clamped = Math.clamp(fraction, 0.0, 1.0);
        return clamped * clamped * (3.0 - 2.0 * clamped);
    }


    /*
     * Learning:
     */

    /**
     * Stores the outcome of the pending decision. If that fills the batch, learns from it.
     *
     * @param reward          How much the world's quality changed
     * @param nextObservation The observation that followed the decision, to find the value to continue from
     */
    private void recordTransition(double reward, @NotNull Ending ending, double endingValue, double @Nullable [] nextObservation) {
        if (trainer == null || pendingDecision == null) return;

        trainer.addTransition(pendingDecision.observation(), pendingDecision.decision(), reward, ending, endingValue);
        pendingDecision = null;
        if (trainer.isFull()) {
            learn(nextObservation == null ? 0.0 : policy.estimateValue(nextObservation));
        }
    }

    private void learn(double nextObservationValue) {
        PpoTrainer.UpdateReport report = trainer.update(policy, nextObservationValue);
        completedUpdates = policy.getCompletedUpdates();

        double[] standardDeviations = policy.getStandardDeviations();
        StringBuilder spreads = new StringBuilder();
        for (int knobIndex = 0; knobIndex < standardDeviations.length; knobIndex++) {
            spreads.append(knobIndex == 0 ? "" : ", ").append(String.format(Locale.US, "%.3f", standardDeviations[knobIndex]));
        }
        System.out.printf(Locale.US,
                "[DifficultyController] Update %d: reward %.3f, value loss %.5f, KL %.4f, clipped %.0f%%, epochs %d, %s, spreads [%s]%n",
                completedUpdates, report.averageReward(), report.valueLoss(), report.approximateKlDivergence(),
                report.clippedShare() * 100.0, report.epochsRun(),
                report.actorTrained() ? "actor and critic trained" : "critic only (warming up)", spreads);
        savePolicy();
    }

    private void savePolicy() {
        try {
            policy.save(policyFile);
        } catch (IOException exception) {
            System.out.println("[DifficultyController] Could not save the policy: " + exception.getMessage());
        }
    }


    /*
     * Ending a game:
     */

    /**
     * The energy loss has held its final value with a healthy population, so the annealing is done.
     * The knobs are set to their final values and left alone.
     */
    private void finishEpisode(double reward) {
        recordTransition(reward, Ending.TRUNCATED, FINISHED_VALUE, null);
        for (DifficultyKnob knob : DifficultyKnob.values()) {
            knob.setValue(difficulty, knob.getFinalValue());
        }
        phase = Phase.IDLE;
        System.out.println("[DifficultyController] The energy loss held its final value with a healthy population. Done controlling.");
    }

    private void endEpisodeByExtinction() {
        // The quality a world with nobody in it would have, and then all the progress that can no longer be made
        double collapsedQuality = -LOW_POPULATION_PENALTY_WEIGHT;
        recordTransition(collapsedQuality - previousQuality - EXTINCTION_PENALTY, Ending.TERMINATED, 0.0, null);
        phase = Phase.IDLE;
        System.out.println("[DifficultyController] Every agent died." + (learningFromThisGame ? " The policy was penalized for it." : ""));
    }


    /*
     * Reading, for the telemetry:
     */

    /**
     * @return Whether a game is being controlled right now. {@code false} before the first game starts, and once a game
     * has been won or lost.
     */
    public boolean isEpisodeRunning() {
        return phase != Phase.IDLE;
    }

    /**
     * @return Whether the learned policy, instead of the rule-based annealing, is in charge of the knobs
     */
    public boolean isControllingDifficulty() {
        return mode.isControlledByPolicy();
    }

    /**
     * @return The world's quality at the latest decision
     */
    public double getLatestQuality() {
        return latestQuality;
    }

    /**
     * @return A running average of the world's quality (about -1 to 1, higher is better), as it was at each decision
     */
    public double getRecentQuality() {
        return recentQuality;
    }

    /**
     * @return How many rounds of learning the policy has been through in total, across every game
     */
    public int getCompletedUpdates() {
        return completedUpdates;
    }
}
