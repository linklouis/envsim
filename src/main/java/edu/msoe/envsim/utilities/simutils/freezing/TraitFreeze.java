package edu.msoe.envsim.utilities.simutils.freezing;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.concurrent.ThreadLocalRandom;

/**
 * A freeze the player put on some agents, which stops some of their traits from changing when they have children.
 * Their children get it too, so it covers their descendants. An agent can have more than one, and then everything any
 * of them freezes is frozen.
 * <p>
 * Every agent a freeze was put on at once (one agent, a species, or a group of selected agents) has the same freeze,
 * which is how it can be lifted from all of them together, by its id.
 * </p>
 *
 * @param id           Tells this freeze apart from every other, even once saved and loaded again
 * @param description  Who it was put on, for the player, like "Agent #1234 and its descendants"
 * @param frozenTraits What it freezes
 */
public record TraitFreeze(long id, @NotNull String description, @NotNull FrozenTraits frozenTraits) {

    /**
     * @return A new freeze, with an id no other freeze has
     */
    public static @NotNull TraitFreeze create(@NotNull String description, @NotNull FrozenTraits frozenTraits) {
        return new TraitFreeze(ThreadLocalRandom.current().nextLong(), description, frozenTraits);
    }

    public void writeTo(@NotNull DataOutputStream out) throws IOException {
        out.writeLong(id);
        out.writeUTF(description);
        frozenTraits.writeTo(out);
    }

    /**
     * @param currentIndexOfSavedFood See {@link FrozenTraits#readFrom}
     */
    public static @NotNull TraitFreeze readFrom(@NotNull DataInputStream in, int @Nullable [] currentIndexOfSavedFood) throws IOException {
        long id = in.readLong();
        String description = in.readUTF();
        return new TraitFreeze(id, description, FrozenTraits.readFrom(in, currentIndexOfSavedFood));
    }
}
