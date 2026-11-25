package edu.msoe.envsim.utilities.simutils.difficulty;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * The brains of the difficulty controller: an actor that says what to do, and a critic that says how well things are going.
 * <p>
 * The <b>actor</b> maps an observation to the average of a bell curve for every action, and the spread of each curve
 * is its own learned number. During training the action is drawn from that curve, which is how the policy explores.
 * The <b>critic</b> maps an observation to the value of that state: the reward it expects to collect from there on.
 * They share nothing, which keeps the critic's mistakes from dragging the actor around.
 * </p>
 * <p>
 * This class only holds the parameters and does the calculus. Deciding when and how to learn is up to {@link PpoTrainer}.
 * The parameters can be saved to a file and loaded again, so what is learned in one game carries into the next.
 * </p>
 * Not thread safe.
 */
public final class ActorCriticPolicy {
    public static final int HIDDEN_NEURONS = 32;

    private static final double INITIAL_STANDARD_DEVIATION = 0.3;
    private static final double MINIMUM_LOG_STANDARD_DEVIATION = Math.log(0.05);
    private static final double MAXIMUM_LOG_STANDARD_DEVIATION = Math.log(1.0);
    private static final double HALF_LOG_TWO_PI = 0.5 * Math.log(2.0 * Math.PI);

    /** Spells "DIFF". Lets us reject files that aren't policies at all. */
    private static final int FILE_MAGIC_NUMBER = 0x44494646;
    private static final int FILE_FORMAT_VERSION = 1;

    /**
     * What the policy decided for one observation.
     *
     * @param rawActions     One number per knob, as drawn from the actor's bell curves. Not limited to -1 to 1, because
     *                       the learning needs the number that was really drawn. The controller limits it before use.
     * @param logProbability How likely the actor was to draw exactly these actions
     * @param value          What the critic thought the observation was worth
     */
    public record Decision(double @NotNull [] rawActions, double logProbability, double value) {
    }

    private final int observationSize;
    private final int actionSize;
    private final DenseNetwork actor;
    private final DenseNetwork critic;
    private final double[] logStandardDeviations;
    private final double[] logStandardDeviationGradients;
    private final AdamOptimizer actorOptimizer;
    private final AdamOptimizer criticOptimizer;
    private int completedUpdates = 0;

    public ActorCriticPolicy(int observationSize, int actionSize, @NotNull RandomGenerator random) {
        this.observationSize = observationSize;
        this.actionSize = actionSize;
        // The actor starts out predicting close to zero everywhere. The critic starts at zero.
        this.actor = new DenseNetwork(new int[]{observationSize, HIDDEN_NEURONS, HIDDEN_NEURONS, actionSize}, 0.01, random);
        this.critic = new DenseNetwork(new int[]{observationSize, HIDDEN_NEURONS, HIDDEN_NEURONS, 1}, 0.1, random);

        this.logStandardDeviations = new double[actionSize];
        this.logStandardDeviationGradients = new double[actionSize];
        Arrays.fill(logStandardDeviations, Math.log(INITIAL_STANDARD_DEVIATION));

        List<double[]> actorParameters = new ArrayList<>(actor.getParameterArrays());
        actorParameters.add(logStandardDeviations);
        List<double[]> actorGradients = new ArrayList<>(actor.getGradientArrays());
        actorGradients.add(logStandardDeviationGradients);
        this.actorOptimizer = new AdamOptimizer(actorParameters, actorGradients);
        this.criticOptimizer = new AdamOptimizer(critic.getParameterArrays(), critic.getGradientArrays());
    }


    /*
     * Acting:
     */

    /**
     * @param explore Whether to draw the actions from the bell curves (training), or to take their averages (playing it safe)
     */
    public @NotNull Decision decide(double @NotNull [] observation, boolean explore, @NotNull RandomGenerator random) {
        double[] meanActions = actor.forward(observation);
        double[] rawActions = meanActions.clone();
        if (explore) {
            for (int actionIndex = 0; actionIndex < actionSize; actionIndex++) {
                rawActions[actionIndex] += Math.exp(logStandardDeviations[actionIndex]) * random.nextGaussian();
            }
        }
        return new Decision(rawActions, logProbabilityOf(rawActions, meanActions), estimateValue(observation));
    }

    /**
     * @return What the critic thinks the observation is worth
     */
    public double estimateValue(double @NotNull [] observation) {
        return critic.forward(observation)[0];
    }

    /**
     * @return The actor's average action for every knob, for an observation
     */
    public double @NotNull [] getMeanActions(double @NotNull [] observation) {
        return actor.forward(observation);
    }

    /**
     * @return How likely the actor, as it is now, is to draw {@code rawActions} when it sees {@code observation}
     */
    public double getLogProbability(double @NotNull [] observation, double @NotNull [] rawActions) {
        return logProbabilityOf(rawActions, actor.forward(observation));
    }

    private double logProbabilityOf(double @NotNull [] rawActions, double @NotNull [] meanActions) {
        double logProbability = 0;
        for (int actionIndex = 0; actionIndex < actionSize; actionIndex++) {
            double standardDeviation = Math.exp(logStandardDeviations[actionIndex]);
            double standardScore = (rawActions[actionIndex] - meanActions[actionIndex]) / standardDeviation;
            logProbability += -0.5 * standardScore * standardScore - logStandardDeviations[actionIndex] - HALF_LOG_TWO_PI;
        }
        return logProbability;
    }

    /**
     * @return How widely the actor spreads each action while exploring
     */
    public double @NotNull [] getStandardDeviations() {
        double[] standardDeviations = new double[actionSize];
        for (int actionIndex = 0; actionIndex < actionSize; actionIndex++) {
            standardDeviations[actionIndex] = Math.exp(logStandardDeviations[actionIndex]);
        }
        return standardDeviations;
    }


    /*
     * Learning. The accumulate methods add to the gradients, and the apply methods take a step and clear them.
     */

    /**
     * Adds to the actor's gradients, for one example.
     *
     * @param lossGradientOfLogProbability How the loss being minimized changes as the log probability of
     *                                     {@code rawActions} goes up
     * @param entropyCoefficient           How much the loss rewards a wider spread of actions
     * @param sampleWeight                 How much this example counts. One over the batch size, for an average.
     */
    public void accumulatePolicyGradient(double @NotNull [] observation, double @NotNull [] rawActions,
                                         double lossGradientOfLogProbability, double entropyCoefficient, double sampleWeight) {
        double[] meanActions = actor.forward(observation);
        double[] meanActionGradients = new double[actionSize];
        for (int actionIndex = 0; actionIndex < actionSize; actionIndex++) {
            double variance = Math.exp(2.0 * logStandardDeviations[actionIndex]);
            double difference = rawActions[actionIndex] - meanActions[actionIndex];

            meanActionGradients[actionIndex] = sampleWeight * lossGradientOfLogProbability * difference / variance;
            logStandardDeviationGradients[actionIndex] += sampleWeight
                    * (lossGradientOfLogProbability * (difference * difference / variance - 1.0) - entropyCoefficient);
        }
        actor.backward(meanActionGradients);
    }

    /**
     * Adds to the critic's gradients, for one example, so that its estimate moves towards {@code targetValue}.
     *
     * @return The squared error of the estimate, for reporting
     */
    public double accumulateValueGradient(double @NotNull [] observation, double targetValue, double sampleWeight) {
        double error = critic.forward(observation)[0] - targetValue;
        critic.backward(new double[]{sampleWeight * error});
        return error * error;
    }

    /**
     * Adds to the actor's gradients, for one example, so that its average actions move towards {@code targetActions}.
     * Used to start the actor out imitating the teacher.
     *
     * @return The mean squared error of the actions, for reporting
     */
    public double accumulateImitationGradient(double @NotNull [] observation, double @NotNull [] targetActions, double sampleWeight) {
        double[] meanActions = actor.forward(observation);
        double[] meanActionGradients = new double[actionSize];
        double squaredError = 0;
        for (int actionIndex = 0; actionIndex < actionSize; actionIndex++) {
            double error = meanActions[actionIndex] - targetActions[actionIndex];
            meanActionGradients[actionIndex] = sampleWeight * 2.0 * error / actionSize;
            squaredError += error * error / actionSize;
        }
        actor.backward(meanActionGradients);
        return squaredError;
    }

    public void applyActorGradients(double learningRate, double maximumGradientNorm) {
        actorOptimizer.step(learningRate, maximumGradientNorm);
        for (int actionIndex = 0; actionIndex < actionSize; actionIndex++) {
            logStandardDeviations[actionIndex] = Math.clamp(logStandardDeviations[actionIndex],
                    MINIMUM_LOG_STANDARD_DEVIATION, MAXIMUM_LOG_STANDARD_DEVIATION);
        }
    }

    public void applyCriticGradients(double learningRate, double maximumGradientNorm) {
        criticOptimizer.step(learningRate, maximumGradientNorm);
    }

    /**
     * Makes the optimizers forget how the gradients have behaved so far. See {@link AdamOptimizer#reset()}.
     */
    public void resetOptimizers() {
        actorOptimizer.reset();
        criticOptimizer.reset();
    }

    /**
     * Throws away any gradients that have been added but not applied.
     */
    public void clearGradients() {
        actorOptimizer.clearGradients();
        criticOptimizer.clearGradients();
    }

    /**
     * @return How many times the policy has been through a round of learning, across every game it has played
     */
    public int getCompletedUpdates() {
        return completedUpdates;
    }

    public void countCompletedUpdate() {
        completedUpdates++;
    }

    public int getObservationSize() {
        return observationSize;
    }


    /*
     * Saving and loading:
     */

    /**
     * Writes the policy to {@code file}. The data goes to a temporary file first and replaces the real one only
     * once everything has been written, so a failure part way through can't destroy what was saved before.
     */
    public void save(@NotNull File file) throws IOException {
        File directory = file.getAbsoluteFile().getParentFile();
        if (directory != null) {
            Files.createDirectories(directory.toPath());
        }

        Path temporaryPath = Path.of(file.getPath() + ".tmp");
        try {
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temporaryPath)))) {
                out.writeInt(FILE_MAGIC_NUMBER);
                out.writeInt(FILE_FORMAT_VERSION);
                out.writeInt(observationSize);
                out.writeInt(actionSize);
                out.writeInt(HIDDEN_NEURONS);
                out.writeInt(completedUpdates);
                actor.writeTo(out);
                for (double logStandardDeviation : logStandardDeviations) {
                    out.writeDouble(logStandardDeviation);
                }
                critic.writeTo(out);
            }
            Files.move(temporaryPath, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException exception) {
            Files.deleteIfExists(temporaryPath);
            throw exception;
        }
    }

    /**
     * Reads a policy saved by {@link #save}.
     *
     * @return {@code null} if there is no file, or if it can't be used (it is damaged, or it was made for different
     * observations or actions, which happens when a knob is added). Why is printed.
     */
    public static @Nullable ActorCriticPolicy load(@NotNull File file, int observationSize, int actionSize,
                                                   @NotNull RandomGenerator random) {
        if (!file.isFile()) return null;

        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file.toPath())))) {
            if (in.readInt() != FILE_MAGIC_NUMBER) {
                throw new IOException("Not a difficulty policy file.");
            }
            int formatVersion = in.readInt();
            if (formatVersion != FILE_FORMAT_VERSION) {
                throw new IOException("Unsupported policy format version " + formatVersion + ".");
            }
            int savedObservationSize = in.readInt();
            int savedActionSize = in.readInt();
            int savedHiddenNeurons = in.readInt();
            if (savedObservationSize != observationSize || savedActionSize != actionSize || savedHiddenNeurons != HIDDEN_NEURONS) {
                throw new IOException("The policy was made for " + savedObservationSize + " observations and " + savedActionSize
                        + " actions, but this build needs " + observationSize + " and " + actionSize + ".");
            }

            ActorCriticPolicy policy = new ActorCriticPolicy(observationSize, actionSize, random);
            policy.completedUpdates = Math.max(0, in.readInt());
            policy.actor.readFrom(in);
            for (int actionIndex = 0; actionIndex < actionSize; actionIndex++) {
                double logStandardDeviation = in.readDouble();
                if (!Double.isFinite(logStandardDeviation)) {
                    throw new IOException("Corrupt policy file: a spread is not a number.");
                }
                policy.logStandardDeviations[actionIndex] = Math.clamp(logStandardDeviation,
                        MINIMUM_LOG_STANDARD_DEVIATION, MAXIMUM_LOG_STANDARD_DEVIATION);
            }
            policy.critic.readFrom(in);
            return policy;
        } catch (IOException exception) {
            System.out.println("[DifficultyController] Ignoring " + file + ": " + exception.getMessage());
            return null;
        }
    }
}
