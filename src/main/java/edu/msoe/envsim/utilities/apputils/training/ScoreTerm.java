package edu.msoe.envsim.utilities.apputils.training;

import org.jetbrains.annotations.NotNull;

/**
 * One of the things the Lab's training can reward a brain for. Each is measured for every copy of the agent being
 * trained, and averaged over them (see {@link Performance}).
 */
public enum ScoreTerm {
    STAYING_ALIVE("Staying alive", "How much of the trial it lives through, from 0 to 1"),
    NOT_GETTING_EATEN("Not getting eaten", "1 unless another agent eats it or kills it in a fight"),
    EATING_FOOD("Eating plants", "The energy it gets from plants, counted in full stomachs"),
    CATCHING_PREY("Catching prey", "How many other agents it eats"),
    HAVING_CHILDREN("Having children", "How many children it has");

    private final String displayName;
    private final String description;

    ScoreTerm(@NotNull String displayName, @NotNull String description) {
        this.displayName = displayName;
        this.description = description;
    }

    public @NotNull String getDisplayName() {
        return displayName;
    }

    public @NotNull String getDescription() {
        return description;
    }
}
