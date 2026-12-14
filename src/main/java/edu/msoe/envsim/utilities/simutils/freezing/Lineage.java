package edu.msoe.envsim.utilities.simutils.freezing;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Where an agent with a freeze is in its family tree, so a freeze can be lifted from one agent and all of its
 * descendants, and nobody else. Each child of a frozen agent gets a new lineage whose parent is its parent's. Only
 * agents with a freeze have one, so the tree only goes back to when the freeze was put on.
 * <p>
 * Agents that died stay in the tree only as long as one of their descendants is alive, since nothing else holds
 * onto their lineage.
 * </p>
 */
public final class Lineage {
    private final @Nullable Lineage parent;

    private Lineage(@Nullable Lineage parent) {
        this.parent = parent;
    }

    /**
     * @return The start of a new family tree
     */
    public static @NotNull Lineage createRoot() {
        return new Lineage(null);
    }

    /**
     * @return The lineage of a child of the agent with this lineage
     */
    public @NotNull Lineage createChild() {
        return new Lineage(this);
    }

    public @Nullable Lineage getParent() {
        return parent;
    }

    /**
     * @return Whether this is {@code ancestor}, or comes from it
     */
    public boolean isWithin(@NotNull Lineage ancestor) {
        for (Lineage lineage = this; lineage != null; lineage = lineage.parent) {
            if (lineage == ancestor) return true;
        }
        return false;
    }
}
