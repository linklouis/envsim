package edu.msoe.envsim.utilities.apputils.training;

import org.jetbrains.annotations.NotNull;

/**
 * What the copies of a brain did in training, averaged over the copies (and over the trials, once a brain has had more than one).
 *
 * @param shareOfTrialSurvived How much of the trial they lived through, from 0 to 1
 * @param shareNotEaten        How many of them weren't eaten or killed by another agent, from 0 to 1
 * @param foodEaten            The energy they got from plants, in full stomachs (the energy they need to have a child)
 * @param preyCaught           How many other agents they ate
 * @param childrenHad          How many children they had
 */
public record Performance(double shareOfTrialSurvived, double shareNotEaten, double foodEaten, double preyCaught, double childrenHad) {
    public static final Performance NOTHING = new Performance(0, 0, 0, 0, 0);

    public double valueOf(@NotNull ScoreTerm term) {
        return switch (term) {
            case STAYING_ALIVE -> shareOfTrialSurvived;
            case NOT_GETTING_EATEN -> shareNotEaten;
            case EATING_FOOD -> foodEaten;
            case CATCHING_PREY -> preyCaught;
            case HAVING_CHILDREN -> childrenHad;
        };
    }

    public @NotNull Performance plus(@NotNull Performance other) {
        return new Performance(shareOfTrialSurvived + other.shareOfTrialSurvived, shareNotEaten + other.shareNotEaten,
                foodEaten + other.foodEaten, preyCaught + other.preyCaught, childrenHad + other.childrenHad);
    }

    public @NotNull Performance dividedBy(double divisor) {
        return new Performance(shareOfTrialSurvived / divisor, shareNotEaten / divisor, foodEaten / divisor,
                preyCaught / divisor, childrenHad / divisor);
    }
}
