package edu.msoe.envsim.utilities.apputils;

import edu.msoe.envsim.entities.Agent;
import org.jetbrains.annotations.NotNull;

/**
 * How an {@link Agent} died. Only used to tell the player what happened to an agent they are watching.
 */
public enum CauseOfDeath {
    STARVED("ran out of energy"),
    EATEN("was eaten by another agent"),
    POISONED("was poisoned by food"),
    KILLED_IN_FIGHT("was killed in a fight"),
    CRUSHED("was crushed in a crowd"),
    KILLED_BY_PLAYER("was killed by you"),
    REPLACED_BY_EDITED_COPY("was replaced by your edited copy of it");

    private final String description;

    CauseOfDeath(@NotNull String description) {
        this.description = description;
    }

    /**
     * @return What happened, worded to follow "This agent", such as "was poisoned by food"
     */
    public @NotNull String getDescription() {
        return description;
    }
}