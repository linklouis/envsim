package edu.msoe.envsim.utilities.apputils.stats;

import org.jetbrains.annotations.NotNull;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.function.DoubleUnaryOperator;

/**
 * One point in the history of a run, taken by the {@link StatsRecorder}.
 * <p>
 * The counts (births, deaths and predations) are totals over the {@code windowTicks} ticks leading up to this sample.
 * Everything else describes the world at the moment of the sample. Those are {@code double}s, even the ones that are
 * whole numbers for a single sample, because merging two samples averages them.
 * </p>
 *
 * @param tick                  The simulation tick the sample was taken on
 * @param windowTicks           How many ticks the counts cover. 0 for the very first sample of a history.
 * @param population            Living agents
 * @param difficulty            How far the energy loss has been ramped up, where 1 is the hardest a usual game gets
 * @param birthCount            Agents created during the window, including any the player spawned
 * @param deathCount            Agents that died during the window
 * @param predationCount        Successful predations during the window
 * @param totalAgeAtDeath       The ages, in ticks, of all the agents that died during the window added together
 * @param earliestGeneration    The lowest generation of any living agent
 * @param averageGeneration     The average generation of the living agents
 * @param latestGeneration      The highest generation of any living agent
 * @param oldestAge             The age, in ticks, of the longest-living agent
 * @param averageAge            The average age, in ticks, of the living agents
 * @param speciesCount          How many species the agents belong to (estimated from a sample of the agents)
 * @param largestSpeciesShare   The portion of agents in the biggest species, from 0 to 1
 * @param foodCount             How many plants there were. {@code NaN} for samples from saves made before it was recorded.
 * @param geneticSpread         How far apart two agents' genomes typically are, in multiples of the species limit, so
 *                              above 1 means two random agents are usually different species. Estimated from the same
 *                              sample of agents as the species count. {@code NaN} for samples from saves made before it was recorded.
 * @param genomeSpaceUsedShare  How spread out the agents' brains are compared to how spread out they could possibly be, from 0
 *                              (every agent has the same brain) to 1. Only the brain part of the genome has a largest possible
 *                              spread, so the body traits aren't part of this. {@code NaN} for samples from saves made before it was recorded.
 * @param sizeRange             The smallest and largest radius of any living agent. Both {@code NaN} for samples from saves made
 *                              before it was recorded, and so are the other ranges.
 * @param visionRadiusRange     The smallest and largest vision radius
 * @param fovRange              The smallest and largest field of view
 * @param foodPrefConcentrationRange The smallest and largest food preference concentration
 * @param attackRange           The smallest and largest attack
 * @param defenseRange          The smallest and largest defense
 * @param averageSwimSkill      The average swim skill, from 0 to 1. {@code NaN} for samples from saves made before it was
 *                              recorded, and so are the next two.
 * @param swimSkillRange        The smallest and largest swim skill
 * @param inLiquidShare         The portion of agents in water (or any terrain they swim through) at the moment of the sample, from 0 to 1
 */
public record StatsSample(int tick, int windowTicks, double population, double difficulty, double sizeDifficulty,
                          int birthCount, int deathCount, int predationCount, long totalAgeAtDeath,
                          double earliestGeneration, double averageGeneration, double latestGeneration,
                          double oldestAge, double averageAge,
                          double speciesCount, double largestSpeciesShare, double averageSize,
                          double averageVisionRadius, double averageFOV, double averageFoodPrefConcentration,
                          double averageAttack, double averageDefense, double foodCount,
                          double geneticSpread, double genomeSpaceUsedShare,
                          @NotNull ValueRange sizeRange, @NotNull ValueRange visionRadiusRange, @NotNull ValueRange fovRange,
                          @NotNull ValueRange foodPrefConcentrationRange, @NotNull ValueRange attackRange,
                          @NotNull ValueRange defenseRange, double averageSwimSkill, @NotNull ValueRange swimSkillRange,
                          double inLiquidShare) {
    /**
     * The smallest and the largest value of something among the living agents at one moment, which the stats charts
     * can draw around the average. Both are {@code NaN} if they weren't recorded.
     */
    public record ValueRange(double minimum, double maximum) {
        public static final ValueRange UNKNOWN = new ValueRange(Double.NaN, Double.NaN);

        /**
         * @return This range in another unit
         */
        public @NotNull ValueRange convertedBy(@NotNull DoubleUnaryOperator converter) {
            return new ValueRange(converter.applyAsDouble(minimum), converter.applyAsDouble(maximum));
        }

        private @NotNull ValueRange mergedWith(@NotNull ValueRange later, double earlierWeight, double laterWeight) {
            return new ValueRange(weightedAverageOfKnownValues(minimum, later.minimum, earlierWeight, laterWeight),
                    weightedAverageOfKnownValues(maximum, later.maximum, earlierWeight, laterWeight));
        }

        private void writeTo(@NotNull DataOutputStream out) throws IOException {
            out.writeDouble(minimum);
            out.writeDouble(maximum);
        }

        private static @NotNull ValueRange readFrom(@NotNull DataInputStream in) throws IOException {
            return new ValueRange(in.readDouble(), in.readDouble());
        }
    }

    /**
     * Rates are shown per this many ticks, since per single tick they would all be tiny fractions.
     */
    private static final double TICKS_PER_RATE = 1000;

    /**
     * @return {@code NaN} if the window is empty, so there is no rate to report
     */
    public double birthsPerThousandTicks() {
        return perThousandTicks(birthCount);
    }

    public double deathsPerThousandTicks() {
        return perThousandTicks(deathCount);
    }

    public double predationsPerThousandTicks() {
        return perThousandTicks(predationCount);
    }

    /**
     * @return The portion of the population that died each {@link #TICKS_PER_RATE} ticks, as a percentage.
     * High turnover means agents are short-lived, low turnover means they live for a long time.
     */
    public double turnoverPercentPerThousandTicks() {
        return (population > 0) ? deathsPerThousandTicks() / population * 100.0 : Double.NaN;
    }

    /**
     * @return The average age, in ticks, that agents had when they died in this window.
     * {@code NaN} if none died.
     */
    public double averageLifespanAtDeath() {
        return (deathCount > 0) ? (double) totalAgeAtDeath / deathCount : Double.NaN;
    }

    /**
     * @return How many plants there were for each living agent, or {@code NaN} if there were no agents or the plants weren't counted
     */
    public double foodPerAgent() {
        return (population > 0) ? foodCount / population : Double.NaN;
    }

    private double perThousandTicks(double count) {
        return (windowTicks > 0) ? count * TICKS_PER_RATE / windowTicks : Double.NaN;
    }

    /**
     * Combines this sample with the one that came right after it, for when the history gets too long to keep as is.
     * Counts and windows are added together so rates stay correct, and everything else is averaged, weighted by how
     * long each sample's window was.
     *
     * @param later The sample directly after this one
     * @return A single sample that stands in for both, taken at the later one's tick
     */
    public @NotNull StatsSample mergedWith(@NotNull StatsSample later) {
        // The first sample of a history has no window, but it still has to count for something
        double earlierWeight = Math.max(windowTicks, 1);
        double laterWeight = Math.max(later.windowTicks, 1);

        return new StatsSample(
                later.tick,
                windowTicks + later.windowTicks,
                weightedAverage(population, later.population, earlierWeight, laterWeight),
                weightedAverage(difficulty, later.difficulty, earlierWeight, laterWeight),
                weightedAverage(sizeDifficulty, later.sizeDifficulty, earlierWeight, laterWeight),
                birthCount + later.birthCount,
                deathCount + later.deathCount,
                predationCount + later.predationCount,
                totalAgeAtDeath + later.totalAgeAtDeath,
                weightedAverage(earliestGeneration, later.earliestGeneration, earlierWeight, laterWeight),
                weightedAverage(averageGeneration, later.averageGeneration, earlierWeight, laterWeight),
                weightedAverage(latestGeneration, later.latestGeneration, earlierWeight, laterWeight),
                weightedAverage(oldestAge, later.oldestAge, earlierWeight, laterWeight),
                weightedAverage(averageAge, later.averageAge, earlierWeight, laterWeight),
                weightedAverage(speciesCount, later.speciesCount, earlierWeight, laterWeight),
                weightedAverage(largestSpeciesShare, later.largestSpeciesShare, earlierWeight, laterWeight),
                weightedAverage(averageSize, later.averageSize, earlierWeight, laterWeight),
                weightedAverage(averageVisionRadius, later.averageVisionRadius, earlierWeight, laterWeight),
                weightedAverage(averageFOV, later.averageFOV, earlierWeight, laterWeight),
                weightedAverage(averageFoodPrefConcentration, later.averageFoodPrefConcentration, earlierWeight, laterWeight),
                weightedAverage(averageAttack, later.averageAttack, earlierWeight, laterWeight),
                weightedAverage(averageDefense, later.averageDefense, earlierWeight, laterWeight),
                weightedAverageOfKnownValues(foodCount, later.foodCount, earlierWeight, laterWeight),
                weightedAverageOfKnownValues(geneticSpread, later.geneticSpread, earlierWeight, laterWeight),
                weightedAverageOfKnownValues(genomeSpaceUsedShare, later.genomeSpaceUsedShare, earlierWeight, laterWeight),
                sizeRange.mergedWith(later.sizeRange, earlierWeight, laterWeight),
                visionRadiusRange.mergedWith(later.visionRadiusRange, earlierWeight, laterWeight),
                fovRange.mergedWith(later.fovRange, earlierWeight, laterWeight),
                foodPrefConcentrationRange.mergedWith(later.foodPrefConcentrationRange, earlierWeight, laterWeight),
                attackRange.mergedWith(later.attackRange, earlierWeight, laterWeight),
                defenseRange.mergedWith(later.defenseRange, earlierWeight, laterWeight),
                weightedAverageOfKnownValues(averageSwimSkill, later.averageSwimSkill, earlierWeight, laterWeight),
                swimSkillRange.mergedWith(later.swimSkillRange, earlierWeight, laterWeight),
                weightedAverageOfKnownValues(inLiquidShare, later.inLiquidShare, earlierWeight, laterWeight)
        );
    }

    private static double weightedAverage(double earlierValue, double laterValue, double earlierWeight, double laterWeight) {
        return (earlierValue * earlierWeight + laterValue * laterWeight) / (earlierWeight + laterWeight);
    }

    /**
     * Like {@link #weightedAverage}, except that a value that wasn't recorded ({@code NaN}) is left out instead of making
     * the result {@code NaN} too. Needed where a loaded save's old samples, which lack the value, meet new ones that have it.
     */
    private static double weightedAverageOfKnownValues(double earlierValue, double laterValue, double earlierWeight, double laterWeight) {
        if (Double.isNaN(earlierValue)) return laterValue;
        if (Double.isNaN(laterValue)) return earlierValue;
        return weightedAverage(earlierValue, laterValue, earlierWeight, laterWeight);
    }

    public void writeTo(@NotNull DataOutputStream out) throws IOException {
        out.writeInt(tick);
        out.writeInt(windowTicks);
        out.writeDouble(population);
        out.writeDouble(difficulty);
        out.writeDouble(sizeDifficulty);
        out.writeInt(birthCount);
        out.writeInt(deathCount);
        out.writeInt(predationCount);
        out.writeLong(totalAgeAtDeath);
        out.writeDouble(earliestGeneration);
        out.writeDouble(averageGeneration);
        out.writeDouble(latestGeneration);
        out.writeDouble(oldestAge);
        out.writeDouble(averageAge);
        out.writeDouble(speciesCount);
        out.writeDouble(largestSpeciesShare);
        out.writeDouble(averageSize);
        out.writeDouble(averageVisionRadius);
        out.writeDouble(averageFOV);
        out.writeDouble(averageFoodPrefConcentration);
        out.writeDouble(averageAttack);
        out.writeDouble(averageDefense);
        out.writeDouble(foodCount);
        out.writeDouble(geneticSpread);
        out.writeDouble(genomeSpaceUsedShare);
        sizeRange.writeTo(out);
        visionRadiusRange.writeTo(out);
        fovRange.writeTo(out);
        foodPrefConcentrationRange.writeTo(out);
        attackRange.writeTo(out);
        defenseRange.writeTo(out);
        out.writeDouble(averageSwimSkill);
        swimSkillRange.writeTo(out);
        out.writeDouble(inLiquidShare);
    }

    /**
     * Reads one sample written by {@link #writeTo(DataOutputStream)} in the current layout.
     */
    public static @NotNull StatsSample readFrom(@NotNull DataInputStream in) throws IOException {
        return readFrom(in, true, true, true, true);
    }

    /**
     * Reads one sample written by {@link #writeTo(DataOutputStream)}.
     * Values that a sample was written without get {@code NaN}, which the charts leave a gap for.
     *
     * @param hasFoodCount    Whether the sample was written with its food count, which saves from before it was recorded weren't.
     * @param hasGenomeSpread Whether the sample was written with its genetic spread and genome space used,
     *                        which saves from before they were recorded weren't.
     * @param hasTraitRanges  Whether the sample was written with the smallest and largest value of each trait,
     *                        which saves from before they were recorded weren't.
     * @param hasSwimStats    Whether the sample was written with its swim skill and how many agents were in water,
     *                        which saves from before they were recorded weren't.
     */
    public static @NotNull StatsSample readFrom(@NotNull DataInputStream in, boolean hasFoodCount, boolean hasGenomeSpread,
                                                boolean hasTraitRanges, boolean hasSwimStats) throws IOException {
        return new StatsSample(
                in.readInt(),
                in.readInt(),
                in.readDouble(),
                in.readDouble(),
                in.readDouble(),
                in.readInt(),
                in.readInt(),
                in.readInt(),
                in.readLong(),
                in.readDouble(),
                in.readDouble(),
                in.readDouble(),
                in.readDouble(),
                in.readDouble(),
                in.readDouble(),
                in.readDouble(),
                in.readDouble(),
                in.readDouble(),
                in.readDouble(),
                in.readDouble(),
                in.readDouble(),
                in.readDouble(),
                hasFoodCount ? in.readDouble() : Double.NaN,
                hasGenomeSpread ? in.readDouble() : Double.NaN,
                hasGenomeSpread ? in.readDouble() : Double.NaN,
                hasTraitRanges ? ValueRange.readFrom(in) : ValueRange.UNKNOWN,
                hasTraitRanges ? ValueRange.readFrom(in) : ValueRange.UNKNOWN,
                hasTraitRanges ? ValueRange.readFrom(in) : ValueRange.UNKNOWN,
                hasTraitRanges ? ValueRange.readFrom(in) : ValueRange.UNKNOWN,
                hasTraitRanges ? ValueRange.readFrom(in) : ValueRange.UNKNOWN,
                hasTraitRanges ? ValueRange.readFrom(in) : ValueRange.UNKNOWN,
                hasSwimStats ? in.readDouble() : Double.NaN,
                hasSwimStats ? ValueRange.readFrom(in) : ValueRange.UNKNOWN,
                hasSwimStats ? in.readDouble() : Double.NaN
        );
    }
}