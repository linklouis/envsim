package edu.msoe.envsim.utilities.simutils.freezing;

import org.jetbrains.annotations.NotNull;

/**
 * The traits a {@link TraitFreeze} can stop from changing when an agent has children. Food preferences are frozen one
 * food at a time instead, see {@link FrozenTraits#foodTypeIndices()}.
 */
public enum FreezableTrait {
    MAX_ACCELERATION("Max acceleration"),
    TURN_SPEED("Turn speed"),
    SIZE("Size"),
    VISION_RADIUS("Vision radius"),
    FIELD_OF_VIEW("Field of view"),
    HEALTH_REGEN_SPEED("Health regeneration"),
    SWIM_SKILL("Swim skill"),
    ATTACK("Attack"),
    DEFENSE("Defense"),
    /** The whole brain, as one trait */
    BRAIN("Brain");

    private final String displayName;

    FreezableTrait(@NotNull String displayName) {
        this.displayName = displayName;
    }

    public @NotNull String getDisplayName() {
        return displayName;
    }
}
