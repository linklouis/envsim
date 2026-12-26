package edu.msoe.envsim.utilities.apputils.stats;

import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.entities.MobileEntity;
import edu.msoe.envsim.utilities.simutils.SpeciesGenomeMapper;
import edu.msoe.envsim.utilities.simutils.difficulty.Difficulty;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.LongAdder;

/**
 * Keeps the history of a run that the stats screen draws: a {@link StatsSample} every so often, holding the
 * population, how old and how evolved the agents are, how many species there are, and how many births, deaths
 * and predations happened since the last sample.
 * <p>
 * A run can last for tens of millions of ticks, so the history can't keep every sample. Once there are
 * {@link #MAX_SAMPLES} of them, neighboring samples are merged into one and samples are taken half as often.
 * That keeps the whole run on the charts, at a resolution that gets coarser the longer the run goes on.
 * </p>
 * <p>
 * <b>Threading:</b> {@link #recordBirth()}, {@link #recordDeath(int)} and {@link #recordPredation()} can be called
 * from any thread, including the parallel part of a simulation step. Everything that records or replaces the history
 * has to be called while holding the environment's simulation lock, so it never overlaps a step.
 * The getters hand out immutable data and can be called from any thread.
 * </p>
 */
public class StatsRecorder {
    public static final int INITIAL_SAMPLE_INTERVAL_TICKS = 50;
    public static final int MAX_SAMPLES = 800;
    /**
     * The most agents the species count looks at. Comparing genomes is the expensive part of taking a sample,
     * so a big population is sampled instead of counted agent by agent.
     */
    public static final int SPECIES_SAMPLE_SIZE = 600;

    /**
     * The newest sample exactly as it was taken (samples in the history may have been merged),
     * together with the agents that hold its records, so the stats screen can take the player to them.
     * An agent may have died since the sample was taken.
     */
    public record Census(@NotNull StatsSample sample, @Nullable Agent oldestAgent,
                         @Nullable Agent earliestGenerationAgent, @Nullable Agent latestGenerationAgent) {
    }

    private record PopulationScan(int population, int earliestGeneration, double averageGeneration, int latestGeneration,
                                  int oldestAge, double averageAge, double averageRadius, double averageVisionRadius,
                                  double averageFOV, double averageFoodPrefConcentration,
                                  double averageAttack, double averageDefense, @Nullable Agent oldestAgent,
                                  @Nullable Agent earliestGenerationAgent, @Nullable Agent latestGenerationAgent,
                                  @NotNull StatsSample.ValueRange sizeRange, @NotNull StatsSample.ValueRange visionRadiusRange,
                                  @NotNull StatsSample.ValueRange fovRange, @NotNull StatsSample.ValueRange foodPrefConcentrationRange,
                                  @NotNull StatsSample.ValueRange attackRange, @NotNull StatsSample.ValueRange defenseRange,
                                  double averageSwimSkill, @NotNull StatsSample.ValueRange swimSkillRange, double inLiquidShare) {
    }

    /**
     * Keeps the smallest and largest of the values it is given.
     */
    private static final class RangeTracker {
        private double minimum = Double.POSITIVE_INFINITY;
        private double maximum = Double.NEGATIVE_INFINITY;

        private void add(double value) {
            minimum = Math.min(minimum, value);
            maximum = Math.max(maximum, value);
        }

        private @NotNull StatsSample.ValueRange toRange() {
            return (minimum <= maximum) ? new StatsSample.ValueRange(minimum, maximum) : new StatsSample.ValueRange(0, 0);
        }
    }

    private record SpeciesCensus(int speciesCount, double largestSpeciesShare) {
    }

    /**
     * @param geneticSpread        See {@link StatsSample#geneticSpread()}
     * @param genomeSpaceUsedShare See {@link StatsSample#genomeSpaceUsedShare()}
     */
    private record GenomeSpread(double geneticSpread, double genomeSpaceUsedShare) {
    }

    // Counted as things happen, and handed over to the next sample
    private final LongAdder birthCounter = new LongAdder();
    private final LongAdder deathCounter = new LongAdder();
    private final LongAdder deathAgeCounter = new LongAdder();
    private final LongAdder predationCounter = new LongAdder();

    // Only touched while holding the simulation lock
    private final List<StatsSample> samples = new ArrayList<>();
    private final List<Agent> speciesCandidates = new ArrayList<>();
    private int sampleIntervalTicks = INITIAL_SAMPLE_INTERVAL_TICKS;
    private int lastSampleTick = 0;

    // What the JavaFX thread reads. Replaced as a whole every time a sample is taken.
    private volatile @NotNull List<StatsSample> publishedSamples = List.of();
    private volatile @Nullable Census publishedCensus = null;

    /** The difficulty of the world being recorded, which each sample notes */
    private final Difficulty difficulty;

    /**
     * @param difficulty The difficulty of the world being recorded
     */
    public StatsRecorder(@NotNull Difficulty difficulty) {
        this.difficulty = difficulty;
    }


    /*
     * Counting. Safe to call from any thread.
     */

    public void recordBirth() {
        birthCounter.increment();
    }

    /**
     * @param ageInTicks How old the agent was when it died
     */
    public void recordDeath(int ageInTicks) {
        deathCounter.increment();
        deathAgeCounter.add(ageInTicks);
    }

    public void recordPredation() {
        predationCounter.increment();
    }


    /*
     * Recording. Hold the simulation lock.
     */

    /**
     * Throws away the old history and starts a new one with a sample of the world as it is right now.
     * Meant for a world that has just been populated, so the births counted while populating it are discarded.
     */
    public void startNewHistory(int tick, @NotNull Collection<MobileEntity> mobileEntities, int foodCount) {
        samples.clear();
        sampleIntervalTicks = INITIAL_SAMPLE_INTERVAL_TICKS;
        resetCounters();
        lastSampleTick = tick;
        recordSample(tick, mobileEntities, foodCount);
    }

    /**
     * Replaces the history with one that was saved, and carries on from the world as it is right now.
     * Meant for a world that has just been loaded. A history with no samples (such as from an old save) starts fresh.
     */
    public void continueHistory(@NotNull StatsHistory history, int tick, @NotNull Collection<MobileEntity> mobileEntities, int foodCount) {
        if (history.samples().isEmpty()) {
            startNewHistory(tick, mobileEntities, foodCount);
            return;
        }

        samples.clear();
        samples.addAll(history.samples());
        sampleIntervalTicks = history.sampleIntervalTicks();
        resetCounters();
        // The counts from before the save weren't kept, so the next window starts now instead of at the last sample
        lastSampleTick = tick;
        recordSample(tick, mobileEntities, foodCount);
    }

    /**
     * Takes a sample if it has been long enough since the last one. Cheap to call every tick.
     * Call it when every entity in {@code mobileEntities} is alive and every newborn is in it.
     */
    public void recordSampleIfDue(int tick, @NotNull Collection<MobileEntity> mobileEntities, int foodCount) {
        if (tick - lastSampleTick >= sampleIntervalTicks) {
            recordSample(tick, mobileEntities, foodCount);
        }
    }

    private void recordSample(int tick, @NotNull Collection<MobileEntity> mobileEntities, int foodCount) {
        PopulationScan scan = scanPopulation(mobileEntities);
        SpeciesCensus speciesCensus = takeSpeciesCensus();
        GenomeSpread genomeSpread = measureGenomeSpread();

        StatsSample sample = new StatsSample(
                tick, tick - lastSampleTick, scan.population(),
                difficulty.getLevelComparedToUsual(), difficulty.getSizeDifficulty(),
                (int) birthCounter.sumThenReset(),
                (int) deathCounter.sumThenReset(),
                (int) predationCounter.sumThenReset(),
                deathAgeCounter.sumThenReset(),
                scan.earliestGeneration(), scan.averageGeneration(), scan.latestGeneration(),
                scan.oldestAge(), scan.averageAge(),
                speciesCensus.speciesCount(), speciesCensus.largestSpeciesShare(),
                scan.averageRadius(), scan.averageVisionRadius(), scan.averageFOV(), scan.averageFoodPrefConcentration(),
                scan.averageAttack(), scan.averageDefense(), foodCount,
                genomeSpread.geneticSpread(), genomeSpread.genomeSpaceUsedShare(),
                scan.sizeRange(), scan.visionRadiusRange(), scan.fovRange(),
                scan.foodPrefConcentrationRange(), scan.attackRange(), scan.defenseRange(),
                scan.averageSwimSkill(), scan.swimSkillRange(), scan.inLiquidShare());

        samples.add(sample);
        lastSampleTick = tick;
        if (samples.size() >= MAX_SAMPLES) {
            mergeNeighbouringSamples();
        }

        publishedSamples = List.copyOf(samples);
        publishedCensus = new Census(sample, scan.oldestAgent(), scan.earliestGenerationAgent(), scan.latestGenerationAgent());
    }

    /**
     * Goes through every agent once, working out the population, the generation and age records, and picking
     * a random handful of agents for the species count to look at.
     */
    private @NotNull PopulationScan scanPopulation(@NotNull Collection<MobileEntity> mobileEntities) {
        speciesCandidates.clear();
        double speciesKeepProbability = Math.min(1.0, (double) SPECIES_SAMPLE_SIZE / Math.max(mobileEntities.size(), 1));
        ThreadLocalRandom random = ThreadLocalRandom.current();

        int population = 0;
        long generationTotal = 0;
        long ageTotal = 0;
        int oldestAge = 0;
        double sizeTotal = 0;
        double visionSizeTotal = 0;
        double fovTotal = 0;
        double foodPrefConcentrationTotal = 0;
        double attackTotal = 0;
        double defenseTotal = 0;
        double swimSkillTotal = 0;
        int inLiquidCount = 0;
        Agent oldestAgent = null;
        Agent earliestGenerationAgent = null;
        Agent latestGenerationAgent = null;
        RangeTracker sizeRange = new RangeTracker();
        RangeTracker visionRadiusRange = new RangeTracker();
        RangeTracker fovRange = new RangeTracker();
        RangeTracker foodPrefConcentrationRange = new RangeTracker();
        RangeTracker attackRange = new RangeTracker();
        RangeTracker defenseRange = new RangeTracker();
        RangeTracker swimSkillRange = new RangeTracker();

        for (MobileEntity entity : mobileEntities) {
            if (entity instanceof Agent agent && agent.isAlive()) {
                population++;

                int generation = agent.getGeneration();
                generationTotal += generation;
                if (earliestGenerationAgent == null || generation < earliestGenerationAgent.getGeneration()) {
                    earliestGenerationAgent = agent;
                }
                if (latestGenerationAgent == null || generation > latestGenerationAgent.getGeneration()) {
                    latestGenerationAgent = agent;
                }

                int age = agent.getAgeInTicks();
                ageTotal += age;
                if (oldestAgent == null || age > oldestAge) {
                    oldestAge = age;
                    oldestAgent = agent;
                }

                sizeTotal += agent.getRadius();
                visionSizeTotal += agent.getVisionRadius();
                fovTotal += agent.getFieldOfView();
                foodPrefConcentrationTotal += agent.getFoodPrefConcentration();
                attackTotal += agent.getAttack();
                defenseTotal += agent.getDefense();
                sizeRange.add(agent.getRadius());
                visionRadiusRange.add(agent.getVisionRadius());
                fovRange.add(agent.getFieldOfView());
                foodPrefConcentrationRange.add(agent.getFoodPrefConcentration());
                attackRange.add(agent.getAttack());
                defenseRange.add(agent.getDefense());
                swimSkillTotal += agent.getSwimSkill();
                swimSkillRange.add(agent.getSwimSkill());
                if (agent.getTerrainType().isLiquid()) inLiquidCount++;

                if (random.nextDouble() < speciesKeepProbability) {
                    speciesCandidates.add(agent);
                }
            }
        }

        if (population == 0) {
            return new PopulationScan(0, 0, 0, 0, 0,
                    0, 0, 0, 0, 0,
                    0, 0, null, null, null,
                    sizeRange.toRange(), visionRadiusRange.toRange(), fovRange.toRange(),
                    foodPrefConcentrationRange.toRange(), attackRange.toRange(), defenseRange.toRange(),
                    0, swimSkillRange.toRange(), 0);
        }
        return new PopulationScan(population,
                earliestGenerationAgent.getGeneration(), (double) generationTotal / population,
                latestGenerationAgent.getGeneration(),
                oldestAge, (double) ageTotal / population, sizeTotal / population,
                visionSizeTotal / population, fovTotal / population,
                foodPrefConcentrationTotal / population, attackTotal / population,
                defenseTotal / population,
                oldestAgent, earliestGenerationAgent, latestGenerationAgent,
                sizeRange.toRange(), visionRadiusRange.toRange(), fovRange.toRange(),
                foodPrefConcentrationRange.toRange(), attackRange.toRange(), defenseRange.toRange(),
                swimSkillTotal / population, swimSkillRange.toRange(), (double) inLiquidCount / population);
    }

    /**
     * Counts the species among the agents that {@link #scanPopulation} picked.
     * <p>
     * Each agent joins the first species whose founder it is the same species as, using the same rule the agents
     * use to decide who they can hunt. An agent that matches nobody founds a new species.
     * </p>
     */
    private @NotNull SpeciesCensus takeSpeciesCensus() {
        if (speciesCandidates.isEmpty()) {
            return new SpeciesCensus(0, 0);
        }

        List<Agent> speciesFounders = new ArrayList<>();
        int[] memberCounts = new int[speciesCandidates.size()];
        for (Agent candidate : speciesCandidates) {
            boolean joinedExistingSpecies = false;
            for (int founderIndex = 0; founderIndex < speciesFounders.size(); founderIndex++) {
                if (speciesFounders.get(founderIndex).isSameSpecies(candidate)) {
                    memberCounts[founderIndex]++;
                    joinedExistingSpecies = true;
                    break;
                }
            }
            if (!joinedExistingSpecies) {
                speciesFounders.add(candidate);
                memberCounts[speciesFounders.size() - 1] = 1;
            }
        }

        int largestSpeciesSize = 0;
        for (int founderIndex = 0; founderIndex < speciesFounders.size(); founderIndex++) {
            largestSpeciesSize = Math.max(largestSpeciesSize, memberCounts[founderIndex]);
        }
        return new SpeciesCensus(speciesFounders.size(), (double) largestSpeciesSize / speciesCandidates.size());
    }

    /**
     * Measures how spread out the genomes of the agents that {@link #scanPopulation} picked are, in the same genome space
     * the species check compares them in.
     * <p>
     * The spread is the root mean square of the distance between every pair of agents. Working that out pair by pair
     * would mean comparing every agent with every other one, but it is exactly the distance from the center of all
     * the genomes, times a constant, so one pass to find the center and one to measure from it is enough.
     * </p>
     */
    private @NotNull GenomeSpread measureGenomeSpread() {
        int candidateCount = speciesCandidates.size();
        // One agent has nobody to differ from
        if (candidateCount < 2) {
            return new GenomeSpread(0, 0);
        }

        int genomeLength = speciesCandidates.getFirst().getSpeciesGenome().length;
        double[] centerOfGenomes = new double[genomeLength];
        for (Agent candidate : speciesCandidates) {
            float[] genome = candidate.getSpeciesGenome();
            for (int geneIndex = 0; geneIndex < genomeLength; geneIndex++) {
                centerOfGenomes[geneIndex] += genome[geneIndex];
            }
        }
        for (int geneIndex = 0; geneIndex < genomeLength; geneIndex++) {
            centerOfGenomes[geneIndex] /= candidateCount;
        }

        // The brain part is the only part with a largest possible size, so it is the only part the space used can be measured in
        int brainGenomeLength = SpeciesGenomeMapper.getProjectionSize();
        double totalSquaredDistanceFromCenter = 0;
        double totalSquaredBrainDistanceFromCenter = 0;
        for (Agent candidate : speciesCandidates) {
            float[] genome = candidate.getSpeciesGenome();
            for (int geneIndex = 0; geneIndex < genomeLength; geneIndex++) {
                double differenceFromCenter = genome[geneIndex] - centerOfGenomes[geneIndex];
                double squaredDifference = differenceFromCenter * differenceFromCenter;
                totalSquaredDistanceFromCenter += squaredDifference;
                if (geneIndex < brainGenomeLength) {
                    totalSquaredBrainDistanceFromCenter += squaredDifference;
                }
            }
        }

        // Averaged over every pair of two different agents, the squared distance between them is
        // 2n / (n - 1) times the average squared distance from the center
        double typicalDistanceBetweenAgents = Math.sqrt(2.0 * totalSquaredDistanceFromCenter / (candidateCount - 1));
        double typicalBrainDistanceFromCenter = Math.sqrt(totalSquaredBrainDistanceFromCenter / candidateCount);

        // Every brain projection is within the mapper's maximum radius of the origin, so that is as far from their center as they can typically be
        return new GenomeSpread(typicalDistanceBetweenAgents / Agent.getSpeciesDistanceLimit(),
                Math.min(1.0, typicalBrainDistanceFromCenter / SpeciesGenomeMapper.getMaxRadius()));
    }

    /**
     * Halves the number of samples by merging each pair, and takes new samples half as often from now on.
     */
    private void mergeNeighbouringSamples() {
        List<StatsSample> mergedSamples = new ArrayList<>(samples.size() / 2 + 1);
        for (int sampleIndex = 0; sampleIndex + 1 < samples.size(); sampleIndex += 2) {
            mergedSamples.add(samples.get(sampleIndex).mergedWith(samples.get(sampleIndex + 1)));
        }
        if (samples.size() % 2 == 1) {
            mergedSamples.add(samples.getLast());
        }

        samples.clear();
        samples.addAll(mergedSamples);
        sampleIntervalTicks *= 2;
    }

    private void resetCounters() {
        birthCounter.reset();
        deathCounter.reset();
        deathAgeCounter.reset();
        predationCounter.reset();
    }


    /*
     * Reading
     */

    /**
     * @return The history, oldest sample first. A new list every time a sample is taken, so it is safe to hold on to,
     * and comparing it with the one you drew last tells you whether there is anything new to draw.
     */
    public @NotNull List<StatsSample> getSamples() {
        return publishedSamples;
    }

    /**
     * @return The newest sample, or {@code null} if nothing has been recorded yet
     */
    public @Nullable Census getLatestCensus() {
        return publishedCensus;
    }

    /**
     * @return The history in the form that goes into a save file. Hold the simulation lock.
     */
    public @NotNull StatsHistory captureHistory() {
        return new StatsHistory(sampleIntervalTicks, publishedSamples);
    }
}