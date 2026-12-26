package edu.msoe.envsim.utilities.apputils.training;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.utilities.apputils.CauseOfDeath;
import edu.msoe.envsim.utilities.other.NeuralNetwork;
import edu.msoe.envsim.utilities.other.Vector;
import edu.msoe.envsim.utilities.simutils.AgentData;
import edu.msoe.envsim.utilities.simutils.difficulty.Difficulty;
import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyControlMode;
import javafx.application.Platform;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Trains the brain of one agent design for the Lab, by evolution: a population of brains is tried out, the best are
 * kept, and the rest are replaced with changed copies of the best, generation after generation.
 * <p>
 * Each brain is tried in an arena of its own, made from a {@link WorldPlan}: several copies of the agent, each with the
 * brain, go into the arena with its food and other agents, and the world runs for the trial's length as fast as it
 * can. What the copies did is scored by the {@link TrainingGoal}. The arenas are worlds that are never shown, and
 * several trials run at once, one on each worker thread.
 * </p>
 * <p>
 * One trial is mostly luck, so the top brains of each generation are tried again right away, until the ones at the top
 * have each had {@link #TRIALS_TO_PROVE_A_BRAIN} (see {@link #proveTopBrains}). The ones that are kept are tried again in
 * every generation after that too. A brain's score is the average of all its trials.
 * </p>
 */
public final class BrainTrainer {
    /**
     * Hears how training goes. Everything is called on the JavaFX thread.
     */
    public interface Listener {
        void onGenerationFinished(@NotNull GenerationResult result);

        /**
         * Called once, when training has stopped for good.
         *
         * @param error What went wrong, or {@code null} if it stopped because it was asked to or reached its last generation
         */
        void onTrainingStopped(@Nullable Throwable error);
    }

    /**
     * How a generation went
     *
     * @param bestTrialCount  How many trials the best brain's score is the average of
     * @param secondsTaken    How long the generation took to try out
     */
    public record GenerationResult(int generation, double bestScore, double averageScore, double worstScore,
                                   @NotNull Performance bestPerformance, int bestTrialCount, @NotNull NeuralNetwork bestBrain,
                                   double secondsTaken) {
    }

    /** The share of each generation that is kept as it is, to be tried again in the next */
    private static final double SHARE_KEPT = 0.15;
    /** The share of each generation, from the top, that the new brains are copied from */
    private static final double SHARE_THAT_HAS_CHILDREN = 0.35;
    /** How many trials a brain needs before its score counts as proven */
    private static final int TRIALS_TO_PROVE_A_BRAIN = 4;
    /** Trying the top brains again can drop some and bring others to the top, which then need proving too. This is how often that is done. */
    private static final int MOST_PROVING_ROUNDS = 2;
    /** Hungry copies start with the energy to stand still for this share of the trial. Moving takes several times as much, so they have to eat to live through it. */
    private static final double HUNGRY_SHARE_OF_TRIAL = 0.5;
    /** How often a trial checks which copies have died, and whether it should stop */
    private static final int TICKS_BETWEEN_CHECKS = 30;
    /** How long training waits, once it has stopped, for the trials still running to stop too */
    private static final long TRIAL_STOP_TIMEOUT_SECONDS = 60;
    /** The arenas are only ever resized to their terrain, so they start out tiny */
    private static final int STARTING_ARENA_SIZE = 20 * Environment.TERRAIN_RESOLUTION_RATIO;
    private static final int MOST_WORKERS = 8;

    /**
     * The arenas, which are kept and used again for every training run, since a world can't be thrown away
     * (its simulation thread lives as long as the app). Only one training run can use them at a time.
     */
    private static final List<Environment> ARENAS = new ArrayList<>();
    private static final AtomicBoolean ARENAS_IN_USE = new AtomicBoolean(false);

    /**
     * A brain being tried, with what it has done in all of its trials so far
     */
    private static final class Candidate {
        private final NeuralNetwork brain;
        private double totalScore = 0;
        private Performance totalPerformance = Performance.NOTHING;
        private int trialCount = 0;

        private Candidate(@NotNull NeuralNetwork brain) {
            this.brain = brain;
        }

        /** Synchronized, since a brain can be in several trials at once */
        private synchronized void recordTrial(double score, @NotNull Performance performance) {
            totalScore += score;
            totalPerformance = totalPerformance.plus(performance);
            trialCount++;
        }

        private double getAverageScore() {
            return (trialCount == 0) ? 0 : totalScore / trialCount;
        }

        private @NotNull Performance getAveragePerformance() {
            return (trialCount == 0) ? Performance.NOTHING : totalPerformance.dividedBy(trialCount);
        }
    }

    private final AgentData trainee;
    private final WorldPlan arenaPlan;
    private final TrainingGoal goal;
    private final TrainingSettings settings;
    private final Listener listener;

    private volatile boolean stopRequested = false;
    private final Object pauseLock = new Object();
    private boolean paused = false;
    private boolean started = false;

    /**
     * @param trainee   The agent being trained, whose brain training starts from. Its body stays the same.
     *                  Its food preferences must be in the order of the arena's foods.
     * @param arenaPlan The arena every trial is in, without the agent being trained, which goes in on top
     */
    public BrainTrainer(@NotNull AgentData trainee, @NotNull WorldPlan arenaPlan, @NotNull TrainingGoal goal,
                        @NotNull TrainingSettings settings, @NotNull Listener listener) {
        this.trainee = trainee;
        this.arenaPlan = arenaPlan;
        this.goal = goal;
        this.settings = settings;
        this.listener = listener;
    }

    /**
     * @return Whether a training run is still using the arenas, in which case another can't start yet
     */
    public static boolean isAnyTrainingRunning() {
        return ARENAS_IN_USE.get();
    }

    /**
     * Starts training in the background. Must be called on the JavaFX thread, since the arenas are made and given their
     * terrain there.
     *
     * @throws IllegalStateException if another training run hasn't finished stopping yet
     */
    public void start() {
        if (started) throw new IllegalStateException("This training run has already been started.");
        if (!ARENAS_IN_USE.compareAndSet(false, true)) {
            throw new IllegalStateException("Another training run is still stopping.");
        }
        started = true;

        int workerCount = Math.min(chooseWorkerCount(), settings.populationSize());
        List<Environment> arenas;
        try {
            arenas = prepareArenas(workerCount);
        } catch (RuntimeException exception) {
            ARENAS_IN_USE.set(false);
            throw exception;
        }

        Thread trainingThread = new Thread(() -> train(arenas), "Brain training");
        trainingThread.setDaemon(true);
        trainingThread.start();
    }

    /**
     * Asks training to stop. Trials that are under way are dropped, and {@link Listener#onTrainingStopped} is called once it has.
     */
    public void stop() {
        stopRequested = true;
        setPaused(false);
    }

    /**
     * Pauses or resumes training. Trials that are under way finish first.
     */
    public void setPaused(boolean paused) {
        synchronized (pauseLock) {
            this.paused = paused;
            pauseLock.notifyAll();
        }
    }

    public boolean isPaused() {
        synchronized (pauseLock) {
            return paused;
        }
    }

    private static int chooseWorkerCount() {
        // One processor is left for the window, and the simulation steps themselves spread out over the rest too
        return Math.clamp(Runtime.getRuntime().availableProcessors() - 1, 1, MOST_WORKERS);
    }

    /**
     * Makes sure there are enough arenas, and gives each the arena's terrain and foods.
     */
    private @NotNull List<Environment> prepareArenas(int arenaCount) {
        while (ARENAS.size() < arenaCount) {
            Environment arena = new Environment(1, 1, STARTING_ARENA_SIZE, STARTING_ARENA_SIZE, 1, false,
                    () -> { }, () -> { }, () -> { }, _ -> { },
                    // So the arenas never touch the learned difficulty policy, which belongs to the game
                    DifficultyControlMode.HEURISTIC);
            arena.setDifficultyHeld(true);
            ARENAS.add(arena);
        }
        List<Environment> arenas = List.copyOf(ARENAS.subList(0, arenaCount));
        for (Environment arena : arenas) {
            arena.startNewWorld(arenaPlan.terrain(), arenaPlan.foodTypes(), arenaPlan.terrainTypes(), () -> { });
        }
        return arenas;
    }


    /*
     * Training, on its own thread:
     */

    private void train(@NotNull List<Environment> arenas) {
        Throwable failure = null;
        ExecutorService workers = Executors.newFixedThreadPool(arenas.size(), runnable -> {
            Thread worker = new Thread(runnable, "Brain training trial");
            worker.setDaemon(true);
            return worker;
        });
        LinkedBlockingQueue<Environment> freeArenas = new LinkedBlockingQueue<>(arenas);

        try {
            List<Candidate> population = createFirstGeneration();
            for (int generation = 1; !stopRequested; generation++) {
                if (settings.generationLimit() > 0 && generation > settings.generationLimit()) break;

                long startTime = System.nanoTime();
                tryOut(population, workers, freeArenas);
                if (stopRequested) break;
                proveTopBrains(population, workers, freeArenas);
                if (stopRequested) break;

                GenerationResult result = describeGeneration(generation, population, (System.nanoTime() - startTime) / 1e9);
                Platform.runLater(() -> listener.onGenerationFinished(result));
                population = createNextGeneration(population);
            }
        } catch (Throwable error) {
            failure = error;
            // The other trials of this generation may still be running, and they have to stop before the arenas are handed on
            stopRequested = true;
        } finally {
            workers.shutdownNow();
            waitForTrialsToStop(workers);
            ARENAS_IN_USE.set(false);
            Throwable finalFailure = failure;
            Platform.runLater(() -> listener.onTrainingStopped(finalFailure));
        }
    }

    /**
     * Waits for the trials that are still running to notice training has stopped, which they do every
     * {@link #TICKS_BETWEEN_CHECKS} ticks. Otherwise the next training run could be given an arena one of them is still running.
     */
    private static void waitForTrialsToStop(@NotNull ExecutorService workers) {
        try {
            if (!workers.awaitTermination(TRIAL_STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                System.out.println("[BrainTrainer] A trial didn't stop in time. Its arena is being handed on anyway.");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private @NotNull List<Candidate> createFirstGeneration() {
        List<Candidate> population = new ArrayList<>();
        // The brain training starts from is tried as it is too, so training never ends up worse than it started
        population.add(new Candidate(trainee.brain().copy()));
        while (population.size() < settings.populationSize()) {
            population.add(new Candidate(trainee.brain().child(settings.mutationChance(), settings.mutationSize())));
        }
        return population;
    }

    /**
     * Sorts the population, best first, after trying the brains that would be kept until each has had enough trials to
     * trust its score. Otherwise whichever brain got luckiest in its only trial would be at the top.
     */
    private void proveTopBrains(@NotNull List<Candidate> population, @NotNull ExecutorService workers,
                                @NotNull LinkedBlockingQueue<Environment> freeArenas) throws InterruptedException, ExecutionException {
        sortBestFirst(population);
        for (int round = 0; round < MOST_PROVING_ROUNDS && !stopRequested; round++) {
            List<Candidate> trialsNeeded = new ArrayList<>();
            for (Candidate candidate : population.subList(0, getKeptCount())) {
                for (int trial = candidate.trialCount; trial < TRIALS_TO_PROVE_A_BRAIN; trial++) trialsNeeded.add(candidate);
            }
            if (trialsNeeded.isEmpty()) return;

            tryOut(trialsNeeded, workers, freeArenas);
            sortBestFirst(population);
        }
    }

    private static void sortBestFirst(@NotNull List<Candidate> population) {
        population.sort(Comparator.comparingDouble(Candidate::getAverageScore).reversed());
    }

    /**
     * Gives every brain in the list one more trial for each time it is in it, as many at once as there are arenas.
     */
    private void tryOut(@NotNull List<Candidate> candidates, @NotNull ExecutorService workers,
                        @NotNull LinkedBlockingQueue<Environment> freeArenas) throws InterruptedException, ExecutionException {
        List<Future<?>> trials = new ArrayList<>();
        for (Candidate candidate : candidates) {
            trials.add(workers.submit(() -> {
                waitWhilePaused();
                if (stopRequested) return null;
                Environment arena = freeArenas.take();
                try {
                    Performance performance = runTrial(arena, candidate.brain);
                    if (performance != null) candidate.recordTrial(goal.score(performance), performance);
                } finally {
                    freeArenas.put(arena);
                }
                return null;
            }));
        }
        for (Future<?> trial : trials) {
            trial.get();
        }
    }

    private void waitWhilePaused() throws InterruptedException {
        synchronized (pauseLock) {
            while (paused && !stopRequested) {
                pauseLock.wait();
            }
        }
    }

    /**
     * @return {@code trainee} with the energy its copies start each trial with
     */
    public static @NotNull AgentData createTrialAgent(@NotNull AgentData trainee, @NotNull WorldPlan arenaPlan, @NotNull TrainingSettings settings) {
        if (!settings.startsHungry()) return trainee;

        // The estimate is for the hardest difficulty, and every energy cost goes up and down with the arena's
        double difficultyShare = arenaPlan.energyLossFactor() / Difficulty.FINAL_GLOBAL_ENERGY_LOSS_FACTOR;
        double idleEnergyUsePerTick = Agent.estimateEnergyUsePerTick(trainee, 0) * difficultyShare;
        double hungryEnergy = idleEnergyUsePerTick * settings.trialLengthInTicks() * HUNGRY_SHARE_OF_TRIAL;
        return trainee.withEnergy(Math.min(hungryEnergy, trainee.energy()));
    }

    /**
     * Puts copies of the agent with {@code brain} into the arena, runs it, and measures what they did.
     *
     * @return What the copies did, or {@code null} if training was stopped part of the way through
     */
    private @Nullable Performance runTrial(@NotNull Environment arena, @NotNull NeuralNetwork brain) {
        AgentData traineeWithBrain = createTrialAgent(trainee, arenaPlan, settings).withBrain(brain);
        List<Agent> copies = new ArrayList<>();
        arena.startOverWithoutDrawing(() -> {
            arenaPlan.populate(arena);
            Vector arenaSize = arena.getSize();
            for (int copyIndex = 0; copyIndex < settings.copiesPerTrial(); copyIndex++) {
                copies.add(new Agent(new AgentData(traineeWithBrain, Vector.random(Vector.ZERO, arenaSize)), arena));
            }
        });
        arenaPlan.applySettings(arena);

        // Their energy right at the start, at full health, is what a full stomach is counted as
        double[] fullStomachs = copies.stream().mapToDouble(Agent::calculateReproductionThreshold).toArray();
        int[] ticksSurvived = new int[copies.size()];
        boolean[] died = new boolean[copies.size()];
        int trialLength = settings.trialLengthInTicks();
        int ticksRun = 0;
        while (ticksRun < trialLength) {
            if (stopRequested) return null;
            int ticksToRun = Math.min(TICKS_BETWEEN_CHECKS, trialLength - ticksRun);
            arena.runTicksOnThisThread(ticksToRun);
            ticksRun += ticksToRun;

            boolean anyCopyAlive = false;
            for (int copyIndex = 0; copyIndex < copies.size(); copyIndex++) {
                if (died[copyIndex]) continue;
                if (copies.get(copyIndex).isAlive()) {
                    anyCopyAlive = true;
                } else {
                    died[copyIndex] = true;
                    ticksSurvived[copyIndex] = ticksRun;
                }
            }
            // Nothing that counts can happen once they are all dead
            if (!anyCopyAlive) break;
        }

        Performance totalPerformance = Performance.NOTHING;
        for (int copyIndex = 0; copyIndex < copies.size(); copyIndex++) {
            Agent copy = copies.get(copyIndex);
            double shareSurvived = died[copyIndex] ? (double) ticksSurvived[copyIndex] / trialLength : 1;
            CauseOfDeath causeOfDeath = copy.getCauseOfDeath();
            boolean killedByAnotherAgent = causeOfDeath == CauseOfDeath.EATEN || causeOfDeath == CauseOfDeath.KILLED_IN_FIGHT;
            totalPerformance = totalPerformance.plus(new Performance(shareSurvived, killedByAnotherAgent ? 0 : 1,
                    copy.getEnergyFromFood() / fullStomachs[copyIndex], copy.getPreyCaught(), copy.getChildCount()));
        }
        return totalPerformance.dividedBy(Math.max(1, copies.size()));
    }

    private @NotNull GenerationResult describeGeneration(int generation, @NotNull List<Candidate> sortedPopulation, double secondsTaken) {
        // A brain that has had fewer trials may just have been lucky, so the best is the top one that is proven
        Candidate best = sortedPopulation.stream()
                .filter(candidate -> candidate.trialCount >= TRIALS_TO_PROVE_A_BRAIN)
                .findFirst()
                .orElse(sortedPopulation.getFirst());
        double averageScore = sortedPopulation.stream().mapToDouble(Candidate::getAverageScore).average().orElse(0);
        return new GenerationResult(generation, best.getAverageScore(), averageScore, sortedPopulation.getLast().getAverageScore(),
                best.getAveragePerformance(), best.trialCount, best.brain.copy(), secondsTaken);
    }

    private int getKeptCount() {
        return Math.max(1, (int) Math.round(settings.populationSize() * SHARE_KEPT));
    }

    /**
     * Keeps the best brains as they are, and fills the rest of the generation with changed copies of the top ones.
     */
    private @NotNull List<Candidate> createNextGeneration(@NotNull List<Candidate> sortedPopulation) {
        int populationSize = settings.populationSize();
        int keptCount = getKeptCount();
        int parentCount = Math.max(keptCount, (int) Math.round(populationSize * SHARE_THAT_HAS_CHILDREN));

        List<Candidate> nextGeneration = new ArrayList<>(sortedPopulation.subList(0, Math.min(keptCount, sortedPopulation.size())));
        while (nextGeneration.size() < populationSize) {
            Candidate parent = sortedPopulation.get(ThreadLocalRandom.current().nextInt(Math.min(parentCount, sortedPopulation.size())));
            nextGeneration.add(new Candidate(parent.brain.child(settings.mutationChance(), settings.mutationSize())));
        }
        return nextGeneration;
    }
}
