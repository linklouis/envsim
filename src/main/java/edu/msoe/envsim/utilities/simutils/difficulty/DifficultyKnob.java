package edu.msoe.envsim.utilities.simutils.difficulty;

import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.ObjDoubleConsumer;
import java.util.function.ToDoubleFunction;

/**
 * Everything the difficulty controller is allowed to turn. Each knob is a number that lives in a world's
 * {@link Difficulty} (read by the simulation every tick) together with the rules for how it may be moved. The knobs
 * themselves hold no values, so the same knob turns the difficulty of whichever world it is given.
 * <p>
 * Knobs are changed multiplicatively: the controller picks an action between -1 and 1, and that becomes a change of
 * the knob's logarithm of at most {@link #maximumLogChangePerTick} per tick. That treats a move from 0.001 to 0.002
 * the same as a move from 0.01 to 0.02, which is how the energy loss factor behaves, since it spans nine orders of magnitude.
 * </p>
 * <p>
 * <b>To let the controller control another aspect of the energy loss:</b> give {@link Difficulty} a value with a getter
 * and setter (and use the value in the cost you want to control), then add a constant here. Observations, actions, the
 * policy's size, saving and loading of games, and the telemetry all follow from this list.
 * A policy saved before the new constant existed no longer fits and is replaced by a fresh one.
 * </p>
 */
public enum DifficultyKnob {
    /**
     * How much of every energy cost the agents really pay. Anneals from almost nothing up to its final value.
     */
    ENERGY_LOSS_FACTOR(Difficulty.INITIAL_GELF, Difficulty.FINAL_GLOBAL_ENERGY_LOSS_FACTOR,
            Difficulty.INITIAL_GELF, Difficulty.FINAL_GLOBAL_ENERGY_LOSS_FACTOR,
            8e-5, false,
            Difficulty::getGlobalEnergyLossFactor, Difficulty::setGlobalEnergyLossFactor),
    /**
     * How expensive it is to be big. A tool for steering the average size while the main difficulty anneals.
     * The more the main difficulty has progressed, the less this knob is allowed to stray from its final value,
     * so that the finished simulation runs with the intended costs.
     */
    SIZE_DIFFICULTY(0.1, 100.0,
            1.0, Difficulty.TARGET_SIZE_DIFFICULTY_FACTOR,
            1e-4, true,
            Difficulty::getSizeDifficulty, Difficulty::setSizeDifficulty);

    private final double minimumValue;
    private final double maximumValue;
    private final double startingValue;
    private final double finalValue;
    private final double maximumLogChangePerTick;
    private final boolean leashedToFinalValue;
    private final ToDoubleFunction<Difficulty> valueGetter;
    private final ObjDoubleConsumer<Difficulty> valueSetter;

    /**
     * @param minimumValue            The smallest the knob can ever be. Must be above 0, since knobs move multiplicatively.
     * @param maximumValue            The largest the knob can ever be
     * @param startingValue           What the knob is at the start of a new game
     * @param finalValue              What the knob must be once the annealing has finished
     * @param maximumLogChangePerTick The most the natural logarithm of the knob can change in a tick (an action of 1 or -1) at normal {@link DifficultyOptions.Speed speed}
     * @param leashedToFinalValue     Whether the room the controller has to move the knob shrinks to nothing as the
     *                                main difficulty reaches its final value, which makes the knob end up at {@code finalValue}
     */
    DifficultyKnob(double minimumValue, double maximumValue, double startingValue, double finalValue,
                   double maximumLogChangePerTick, boolean leashedToFinalValue,
                   @NotNull ToDoubleFunction<Difficulty> valueGetter, @NotNull ObjDoubleConsumer<Difficulty> valueSetter) {
        this.minimumValue = minimumValue;
        this.maximumValue = maximumValue;
        this.startingValue = startingValue;
        this.finalValue = finalValue;
        this.maximumLogChangePerTick = maximumLogChangePerTick;
        this.leashedToFinalValue = leashedToFinalValue;
        this.valueGetter = valueGetter;
        this.valueSetter = valueSetter;
    }

    public double getValue(@NotNull Difficulty difficulty) {
        return valueGetter.applyAsDouble(difficulty);
    }

    public double getStartingValue() {
        return startingValue;
    }

    public double getFinalValue() {
        return finalValue;
    }

    /**
     * Sets the knob, keeping it between its absolute limits.
     */
    public void setValue(@NotNull Difficulty difficulty, double value) {
        valueSetter.accept(difficulty, Math.clamp(value, minimumValue, maximumValue));
    }

    /**
     * Moves the knob the way an action asks for.
     *
     * @param action            Between -1 (as far down as allowed in one control interval) and 1 (as far up as allowed)
     * @param intervalTicks     How many ticks the action will last, which sets how far the knob moves
     * @param difficultyReached How far the main difficulty has come, from 0 to 1. Decides how much room a leashed knob has.
     */
    public void applyAction(@NotNull Difficulty difficulty, double action, int intervalTicks, double difficultyReached) {
        double logChange = Math.clamp(action, -1.0, 1.0) * maximumLogChangePerTick * intervalTicks
                * difficulty.getOptions().speed().getMultiplier();
        double movedValue = getValue(difficulty) * Math.exp(logChange);
        setValue(difficulty, Math.clamp(movedValue, getAllowedMinimum(difficultyReached), getAllowedMaximum(difficultyReached)));
    }

    /**
     * @return The lowest value the knob may have right now. Equal to the absolute minimum, unless the knob is leashed.
     */
    public double getAllowedMinimum(double difficultyReached) {
        if (!leashedToFinalValue) return minimumValue;
        return finalValue * Math.pow(minimumValue / finalValue, 1.0 - Math.clamp(difficultyReached, 0.0, 1.0));
    }

    /**
     * @return The highest value the knob may have right now. Equal to the absolute maximum, unless the knob is leashed.
     */
    public double getAllowedMaximum(double difficultyReached) {
        if (!leashedToFinalValue) return maximumValue;
        return finalValue * Math.pow(maximumValue / finalValue, 1.0 - Math.clamp(difficultyReached, 0.0, 1.0));
    }

    /**
     * @return Where the knob is between its absolute limits on a logarithmic scale, from 0 (at the minimum) to 1 (at the maximum)
     */
    public double getLogarithmicPosition(@NotNull Difficulty difficulty) {
        double position = Math.log(getValue(difficulty) / minimumValue) / Math.log(maximumValue / minimumValue);
        return Math.clamp(position, 0.0, 1.0);
    }

    /**
     * @return Whether the knob is at the value it has to have once the annealing has finished
     */
    public boolean isAtFinalValue(@NotNull Difficulty difficulty) {
        return getValue(difficulty) >= finalValue * (1.0 - 1e-9) && getValue(difficulty) <= finalValue * (1.0 + 1e-9);
    }


    /*
     * Saving and loading the knobs, so a loaded game continues with the difficulty it was saved with:
     */

    /**
     * @return Every knob's current value in {@code difficulty}, by the knob's name
     */
    public static @NotNull Map<String, Double> captureValues(@NotNull Difficulty difficulty) {
        Map<String, Double> values = new LinkedHashMap<>();
        for (DifficultyKnob knob : values()) {
            values.put(knob.name(), knob.getValue(difficulty));
        }
        return values;
    }

    /**
     * Sets every knob of {@code difficulty} that has a value in {@code values}. Names that no longer match a knob are
     * ignored, and knobs without a value (a save from before the knob existed) are left alone.
     */
    public static void restoreValues(@NotNull Difficulty difficulty, @NotNull Map<String, Double> values) {
        for (DifficultyKnob knob : values()) {
            Double savedValue = values.get(knob.name());
            if (savedValue != null) {
                knob.setValue(difficulty, savedValue);
            }
        }
    }
}
