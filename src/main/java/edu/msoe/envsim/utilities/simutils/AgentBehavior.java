package edu.msoe.envsim.utilities.simutils;

import org.jetbrains.annotations.NotNull;

/**
 * How an agent acts, on top of what its brain decides. Every agent in a game acts on its brain alone. The others are
 * for the Lab, which uses them to give the agents it tests and trains something to practice on. An agent's children
 * act the same way it does.
 */
public enum AgentBehavior {
    /** Does what its brain decides, like every agent in a game */
    OWN_BRAIN("Normal", "does what its brain decides"),
    /**
     * Stays where it is put and does nothing, and never runs out of energy. Something to hunt that can't run away or
     * starve, and doesn't eat the food.
     */
    TARGET_DUMMY("Target dummy", "stays still, and never eats or starves"),
    /** Moves the way its brain decides, but always wants to hunt. Something to get away from. */
    ALWAYS_HUNTS("Always hunts", "always tries to eat other agents");

    private final String displayName;
    private final String description;

    AgentBehavior(@NotNull String displayName, @NotNull String description) {
        this.displayName = displayName;
        this.description = description;
    }

    public @NotNull String getDisplayName() {
        return displayName;
    }

    /**
     * @return What it does, starting in lowercase, to follow its name
     */
    public @NotNull String getDescription() {
        return description;
    }
}
