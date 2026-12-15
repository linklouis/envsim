package edu.msoe.envsim.utilities.apputils.training;

import org.jetbrains.annotations.NotNull;

import java.util.EnumMap;
import java.util.Map;

/**
 * What the Lab's training is after: how much each {@link ScoreTerm} counts towards a brain's score. A brain's score is
 * each term of its {@link Performance} times that term's weight, all added up.
 */
public record TrainingGoal(@NotNull Map<ScoreTerm, Double> weights) {
    public static final double HEAVIEST_WEIGHT = 5;

    public TrainingGoal {
        EnumMap<ScoreTerm, Double> allWeights = new EnumMap<>(ScoreTerm.class);
        for (ScoreTerm term : ScoreTerm.values()) {
            allWeights.put(term, weights.getOrDefault(term, 0.0));
        }
        weights = Map.copyOf(allWeights);
    }

    public double weightOf(@NotNull ScoreTerm term) {
        return weights.get(term);
    }

    public double score(@NotNull Performance performance) {
        double score = 0;
        for (ScoreTerm term : ScoreTerm.values()) {
            score += weightOf(term) * performance.valueOf(term);
        }
        return score;
    }

    public boolean rewardsAnything() {
        return weights.values().stream().anyMatch(weight -> weight > 0);
    }
}
