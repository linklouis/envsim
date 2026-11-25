package edu.msoe.envsim.utilities.simutils.difficulty;

import org.jetbrains.annotations.NotNull;

/**
 * Who adjusts the difficulty knobs while a game runs. Saved in {@code settings.properties}.
 */
public enum DifficultyControlMode {
    /**
     * The original rule-based annealing in {@code Agent.updateDifficulty}. The learned controller stays out of the way.
     */
    HEURISTIC("Heuristic", false, false),
    /**
     * The learned controller. It explores a little, keeps improving itself as it plays, and saves what it learned.
     */
    LEARNING("Learning", true, true),
    /**
     * The learned controller exactly as it was last saved. It never explores and never changes.
     */
    LEARNED("Learned (frozen)", true, false);

    private final String displayName;
    private final boolean controlledByPolicy;
    private final boolean training;

    DifficultyControlMode(@NotNull String displayName, boolean controlledByPolicy, boolean training) {
        this.displayName = displayName;
        this.controlledByPolicy = controlledByPolicy;
        this.training = training;
    }

    public @NotNull String getDisplayName() {
        return displayName;
    }

    /**
     * @return Whether the learned policy decides the knobs, instead of the heuristic
     */
    public boolean isControlledByPolicy() {
        return controlledByPolicy;
    }

    /**
     * @return Whether the policy explores and learns while it plays
     */
    public boolean isTraining() {
        return training;
    }
}
