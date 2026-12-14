package edu.msoe.envsim.utilities.simutils.freezing;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Which traits don't change when an agent has children: some of its {@link FreezableTrait}s, and its preferences for
 * some foods. Never changes once made.
 *
 * @param traits          The frozen traits
 * @param foodTypeIndices The foods whose preference is frozen, by their place in the game's food types
 */
public record FrozenTraits(@NotNull Set<FreezableTrait> traits, @NotNull Set<Integer> foodTypeIndices) {
    /** Nothing frozen */
    public static final FrozenTraits NONE = new FrozenTraits(Set.of(), Set.of());

    /** More foods than this in a file means it is corrupt */
    private static final int MAX_SAVED_FOOD_COUNT = 10_000;

    public FrozenTraits {
        traits = traits.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(traits));
        foodTypeIndices = Set.copyOf(new TreeSet<>(foodTypeIndices));
    }

    public boolean isFrozen(@NotNull FreezableTrait trait) {
        return traits.contains(trait);
    }

    public boolean isFoodFrozen(int foodTypeIndex) {
        return foodTypeIndices.contains(foodTypeIndex);
    }

    public boolean isEmpty() {
        return traits.isEmpty() && foodTypeIndices.isEmpty();
    }

    /**
     * @return Everything frozen in this or {@code other}
     */
    public @NotNull FrozenTraits union(@NotNull FrozenTraits other) {
        if (other.isEmpty()) return this;
        if (isEmpty()) return other;
        Set<FreezableTrait> combinedTraits = EnumSet.noneOf(FreezableTrait.class);
        combinedTraits.addAll(traits);
        combinedTraits.addAll(other.traits);
        Set<Integer> combinedFoods = new TreeSet<>(foodTypeIndices);
        combinedFoods.addAll(other.foodTypeIndices);
        return new FrozenTraits(combinedTraits, combinedFoods);
    }

    /**
     * @return Everything frozen by any of the freezes
     */
    public static @NotNull FrozenTraits unionOf(@NotNull Collection<TraitFreeze> freezes) {
        FrozenTraits combined = NONE;
        for (TraitFreeze freeze : freezes) {
            combined = combined.union(freeze.frozenTraits());
        }
        return combined;
    }

    /**
     * @param foodNames The names of the game's foods, by index
     * @return What is frozen, in words, like "Size, Brain, Carrot", or "Nothing"
     */
    public @NotNull String describe(@NotNull List<String> foodNames) {
        List<String> names = new ArrayList<>();
        for (FreezableTrait trait : FreezableTrait.values()) {
            if (traits.contains(trait)) names.add(trait.getDisplayName());
        }
        int frozenFoodCount = 0;
        for (int foodTypeIndex : foodTypeIndices) {
            if (foodTypeIndex < foodNames.size()) frozenFoodCount++;
        }
        if (frozenFoodCount > 0 && frozenFoodCount == foodNames.size()) {
            names.add("All foods");
        } else {
            for (int foodTypeIndex : new TreeSet<>(foodTypeIndices)) {
                if (foodTypeIndex < foodNames.size()) names.add(foodNames.get(foodTypeIndex));
            }
        }
        return names.isEmpty() ? "Nothing" : String.join(", ", names);
    }

    /**
     * Writes the frozen traits by name, so adding a trait doesn't break files, and the foods by their place in the
     * game's food types. Read back with {@link #readFrom}.
     */
    public void writeTo(@NotNull DataOutputStream out) throws IOException {
        out.writeInt(traits.size());
        for (FreezableTrait trait : FreezableTrait.values()) {
            if (traits.contains(trait)) out.writeUTF(trait.name());
        }
        out.writeInt(foodTypeIndices.size());
        for (int foodTypeIndex : new TreeSet<>(foodTypeIndices)) {
            out.writeInt(foodTypeIndex);
        }
    }

    /**
     * Reads frozen traits written by {@link #writeTo}. Traits this version of the game doesn't have are skipped.
     *
     * @param currentIndexOfSavedFood Where each food it was saved with is in the game's food types now, by its place
     *                                when it was saved, or -1 if the game doesn't have it. {@code null} if they are the same.
     */
    public static @NotNull FrozenTraits readFrom(@NotNull DataInputStream in, int @Nullable [] currentIndexOfSavedFood) throws IOException {
        int traitCount = in.readInt();
        if (traitCount < 0 || traitCount > 1000) throw new IOException("Corrupt freeze: bad number of traits.");
        Set<FreezableTrait> traits = EnumSet.noneOf(FreezableTrait.class);
        for (int traitIndex = 0; traitIndex < traitCount; traitIndex++) {
            String traitName = in.readUTF();
            for (FreezableTrait trait : FreezableTrait.values()) {
                if (trait.name().equals(traitName)) traits.add(trait);
            }
        }

        int foodCount = in.readInt();
        if (foodCount < 0 || foodCount > MAX_SAVED_FOOD_COUNT) throw new IOException("Corrupt freeze: bad number of foods.");
        Set<Integer> foodTypeIndices = new TreeSet<>();
        for (int foodIndex = 0; foodIndex < foodCount; foodIndex++) {
            int savedFoodIndex = in.readInt();
            if (savedFoodIndex < 0) throw new IOException("Corrupt freeze: bad food " + savedFoodIndex + ".");
            if (currentIndexOfSavedFood == null) {
                foodTypeIndices.add(savedFoodIndex);
            } else if (savedFoodIndex < currentIndexOfSavedFood.length && currentIndexOfSavedFood[savedFoodIndex] >= 0) {
                foodTypeIndices.add(currentIndexOfSavedFood[savedFoodIndex]);
            }
        }
        return new FrozenTraits(traits, foodTypeIndices);
    }
}
