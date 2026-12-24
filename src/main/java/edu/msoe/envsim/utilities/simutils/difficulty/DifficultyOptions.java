package edu.msoe.envsim.utilities.simutils.difficulty;

import org.jetbrains.annotations.NotNull;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * How the player wants a game's difficulty to behave. Never changes once made. Anything out of range is moved to the
 * closest value allowed.
 *
 * @param progression       Whether the difficulty rises as the game goes on
 * @param highestPercentage How much energy everything costs at the highest difficulty, as a percentage of the usual amount
 * @param speed             How quickly the difficulty moves. Makes no difference while it stays the same.
 */
public record DifficultyOptions(@NotNull Progression progression, int highestPercentage, @NotNull Speed speed) {
    public static final int MIN_HIGHEST_PERCENTAGE = 5;
    public static final int MAX_HIGHEST_PERCENTAGE = 200;

    /** How the difficulty behaves if the player doesn't change anything */
    public static final DifficultyOptions DEFAULT = new DifficultyOptions(Progression.RISES_OVER_TIME, 100, Speed.NORMAL);

    public enum Progression {
        /** The game starts out easy, and gets harder up to the highest difficulty */
        RISES_OVER_TIME("Rises Over Time"),
        /** The game is at the highest difficulty from the start */
        STAYS_THE_SAME("Stays the Same");

        private final String displayName;

        Progression(@NotNull String displayName) {
            this.displayName = displayName;
        }

        public @NotNull String getDisplayName() {
            return displayName;
        }
    }

    public enum Speed {
        SLOW("Slow", 0.5),
        NORMAL("Normal", 1.0),
        FAST("Fast", 2.0);

        private final String displayName;
        private final double multiplier;

        Speed(@NotNull String displayName, double multiplier) {
            this.displayName = displayName;
            this.multiplier = multiplier;
        }

        public @NotNull String getDisplayName() {
            return displayName;
        }

        /**
         * @return How quickly the difficulty moves, compared with the usual speed
         */
        public double getMultiplier() {
            return multiplier;
        }
    }

    public DifficultyOptions {
        highestPercentage = Math.clamp(highestPercentage, MIN_HIGHEST_PERCENTAGE, MAX_HIGHEST_PERCENTAGE);
    }

    public boolean staysTheSame() {
        return progression == Progression.STAYS_THE_SAME;
    }

    public void writeTo(@NotNull DataOutputStream out) throws IOException {
        out.writeUTF(progression.name());
        out.writeInt(highestPercentage);
        out.writeUTF(speed.name());
    }

    /**
     * @throws IOException if the options can't be understood, which means the file is corrupt
     */
    public static @NotNull DifficultyOptions readFrom(@NotNull DataInputStream in) throws IOException {
        try {
            return new DifficultyOptions(Progression.valueOf(in.readUTF()), in.readInt(), Speed.valueOf(in.readUTF()));
        } catch (IllegalArgumentException exception) {
            throw new IOException("Corrupt save file: unknown difficulty options.", exception);
        }
    }
}
