package edu.msoe.envsim.utilities.simutils;

import javafx.scene.paint.Color;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import static edu.msoe.envsim.utilities.simutils.PhysicsMath.AIR_DENSITY;
import static edu.msoe.envsim.utilities.simutils.PhysicsMath.WATER_DENSITY;

/**
 * One kind of terrain: how it looks, how agents move on it, and how much the food on it is worth.
 * <p>
 * There are four built-in terrain types, which the player can edit but never remove, and the player can add more in the
 * terrain library. Each one has an id that never changes, even when it is renamed, which is what terrain files, saves,
 * foods and settings refer to it by. Tiles refer to their terrain type by its place in a list of terrain types (its
 * {@link #ordinal()}), and every list starts with the four built-in ones, in the same order, so they are always 0 to 3.
 * </p>
 * <p>
 * Terrain types never change once made, so the terrain library makes a new one whenever the player edits one.
 * </p>
 */
public final class TerrainType {
    /*
     * The built-in terrain types, as they are before the player edits them.
     */
    // Turning resistance has to be >= 1 because the division by radius already takes so much away from the turn.
    public static final TerrainType DESERT = new TerrainType(0, "DESERT", "Desert", new Color(0.6, 0.54, 0.30, 1), 1.2, 0.8, 0.01, 0.0, AIR_DENSITY, 0.5, false);
    public static final TerrainType STANDARD = new TerrainType(1, "STANDARD", "Grass", new Color(0.1, 0.45, 0.2, 1), 1.5, 0.9, 0.01, 0.0, AIR_DENSITY, 1.0, false);
    public static final TerrainType MARSH = new TerrainType(2, "MARSH", "Marsh", new Color(0.22, 0.28, 0.14, 1), 1.8, 1.0, 0.08, 0.1, AIR_DENSITY, 1.3, false);
    public static final TerrainType WATER = new TerrainType(3, "WATER", "Water", new Color(0.004, 0.329, 0.6, 1), 1.0, 0.0, 0.0, 1.0, WATER_DENSITY, 1.1, true);

    /** The terrain types every list starts with, in this order */
    public static final List<TerrainType> BUILT_IN_TERRAIN_TYPES = List.of(DESERT, STANDARD, MARSH, WATER);

    /** Tiles keep their terrain type in a byte, so a list can't hold more than this */
    public static final int MAX_TERRAIN_TYPE_COUNT = 127;
    /** Turning resistance below this would let agents turn faster than the turning code was made for */
    public static final double MIN_TURNING_RESISTANCE = 1.0;
    private static final String CUSTOM_ID_PREFIX = "CUSTOM_";

    /**
     * The terrain types of the game being played. It only changes between games, or grows when a terrain with
     * terrain types the game doesn't have yet is loaded into it, so the tiles already painted never change type.
     */
    private static volatile List<TerrainType> terrainTypes = BUILT_IN_TERRAIN_TYPES;

    private final int ordinal;
    private final String id;
    private final String displayName;
    private final Color color;
    /** The color as one ARGB number, the form pixels are written in */
    private final int argbColor;
    private final double turningResistance;
    /**
     * The portion of sideways velocity removed each tick by contact friction with the ground.
     * 1 = perfect traction, so the agent can only move the way it faces. Water has no traction.
     */
    private final double lateralGrip;
    private final double walkingResistance;
    private final double swimSkillRequired;
    private final double fluidDensity;
    // TODO: Maybe add a variable for a modifier for how valuable food is in an area? Swamps can be more valuable, deserts can be less?
    private final double foodValue;
    /** Whether food that grows along water grows along the edges of this terrain */
    private final boolean countsAsWater;

    /**
     * @param ordinal           Its place in the list of terrain types it belongs to
     * @param id                What files and settings refer to it by. Never changes, even when it is renamed.
     * @param turningResistance At least {@link #MIN_TURNING_RESISTANCE}
     * @param lateralGrip       From 0 (sliding sideways freely, like in water) to 1 (only moving the way it faces)
     * @param swimSkillRequired From 0 (anyone can cross it) to 1 (only the best swimmers can)
     * @param fluidDensity      What agents move through on it: {@code PhysicsMath.AIR_DENSITY} or {@code PhysicsMath.WATER_DENSITY}
     * @param foodValue         How much the food growing on it is worth, compared with ordinary ground at 1
     * @param countsAsWater     Whether food that grows along water grows along the edges of this terrain
     */
    public TerrainType(int ordinal, @NotNull String id, @NotNull String displayName, @NotNull Color color, double turningResistance,
                       double lateralGrip, double walkingResistance, double swimSkillRequired, double fluidDensity,
                       double foodValue, boolean countsAsWater) {
        if (ordinal < 0 || ordinal >= MAX_TERRAIN_TYPE_COUNT) throw new IllegalArgumentException("Bad terrain type ordinal: " + ordinal);
        if (id.isBlank() || id.contains(".")) throw new IllegalArgumentException("Bad terrain type id: '" + id + "'");
        if (displayName.isBlank()) throw new IllegalArgumentException("A terrain type needs a name.");
        if (!(turningResistance >= MIN_TURNING_RESISTANCE)) {
            throw new IllegalArgumentException("Turning resistance must be at least " + MIN_TURNING_RESISTANCE + ": " + turningResistance);
        }
        requireBetween("Lateral grip", lateralGrip, 0, 1);
        requireBetween("Swim skill required", swimSkillRequired, 0, 1);
        if (!(walkingResistance >= 0)) throw new IllegalArgumentException("Walking resistance can't be negative: " + walkingResistance);
        if (!(fluidDensity > 0)) throw new IllegalArgumentException("Fluid density must be positive: " + fluidDensity);
        if (!(foodValue >= 0)) throw new IllegalArgumentException("Food value can't be negative: " + foodValue);

        this.ordinal = ordinal;
        this.id = id;
        this.displayName = displayName.strip();
        this.color = color;
        this.argbColor = toArgb(color);
        this.turningResistance = turningResistance;
        this.lateralGrip = lateralGrip;
        this.walkingResistance = walkingResistance;
        this.swimSkillRequired = swimSkillRequired;
        this.fluidDensity = fluidDensity;
        this.foodValue = foodValue;
        this.countsAsWater = countsAsWater;
    }


    /*
     * The game's terrain types:
     */

    /**
     * @return The terrain types of the game being played, by ordinal
     */
    public static @NotNull List<TerrainType> getTerrainTypes() {
        return terrainTypes;
    }

    /**
     * @return The terrain types of the game being played, by ordinal, as a new array
     */
    public static TerrainType @NotNull [] values() {
        return terrainTypes.toArray(TerrainType[]::new);
    }

    /**
     * Makes {@code newTerrainTypes} the game's terrain types. Only the {@code Environment} should call this, since the
     * tiles, the soil and the brushes all have to follow.
     */
    public static void setTerrainTypes(@NotNull List<TerrainType> newTerrainTypes) {
        terrainTypes = requireValidList(newTerrainTypes);
    }

    /**
     * @return The game's version of {@code terrainType}, which is the same kind of terrain at the same place in the list.
     * Lets code use the built-in constants (like {@link #WATER}) when the player may have edited them.
     */
    public static @NotNull TerrainType inGame(@NotNull TerrainType terrainType) {
        return inList(terrainTypes, terrainType);
    }


    /*
     * Lists of terrain types:
     */

    /**
     * @return {@code terrainTypes} with each one's ordinal set to its place in the list
     */
    public static @NotNull List<TerrainType> numbered(@NotNull List<TerrainType> terrainTypes) {
        List<TerrainType> numbered = new ArrayList<>(terrainTypes.size());
        for (int index = 0; index < terrainTypes.size(); index++) {
            numbered.add(terrainTypes.get(index).withOrdinal(index));
        }
        return List.copyOf(numbered);
    }

    /**
     * @throws IllegalArgumentException unless the list starts with the four built-in terrain types, has no id twice,
     *                                  isn't too long, and each one's ordinal is its place in the list
     */
    public static @NotNull List<TerrainType> requireValidList(@NotNull List<TerrainType> terrainTypes) {
        if (terrainTypes.size() < BUILT_IN_TERRAIN_TYPES.size() || terrainTypes.size() > MAX_TERRAIN_TYPE_COUNT) {
            throw new IllegalArgumentException("Bad number of terrain types: " + terrainTypes.size());
        }
        for (int index = 0; index < terrainTypes.size(); index++) {
            TerrainType terrainType = terrainTypes.get(index);
            if (terrainType.ordinal != index) throw new IllegalArgumentException(terrainType.id + " is numbered " + terrainType.ordinal + " but is at " + index);
            if (index < BUILT_IN_TERRAIN_TYPES.size() && !terrainType.isSameKindAs(BUILT_IN_TERRAIN_TYPES.get(index))) {
                throw new IllegalArgumentException("The built-in terrain types must come first, in order.");
            }
            if (indexOfId(terrainTypes.subList(0, index), terrainType.id) >= 0) {
                throw new IllegalArgumentException("Two terrain types have the id " + terrainType.id);
            }
        }
        return List.copyOf(terrainTypes);
    }

    /**
     * @return Where the terrain type with this id is in the list, or -1
     */
    public static int indexOfId(@NotNull List<TerrainType> terrainTypes, @NotNull String id) {
        for (int index = 0; index < terrainTypes.size(); index++) {
            if (terrainTypes.get(index).id.equals(id)) return index;
        }
        return -1;
    }

    /**
     * @return The terrain type in {@code terrainTypes} that is the same kind as {@code terrainType}, or the closest
     * built-in one if the list doesn't have it
     */
    public static @NotNull TerrainType inList(@NotNull List<TerrainType> terrainTypes, @NotNull TerrainType terrainType) {
        if (terrainType.ordinal < terrainTypes.size() && terrainTypes.get(terrainType.ordinal).isSameKindAs(terrainType)) {
            return terrainTypes.get(terrainType.ordinal);
        }
        int index = indexOfId(terrainTypes, terrainType.id);
        return terrainTypes.get(index >= 0 ? index : terrainType.closestBuiltInType().ordinal);
    }

    /**
     * @return {@code baseTypes} with whichever of {@code extraTypes} it doesn't have added to the end. Where both have
     * the same kind of terrain, {@code baseTypes}' version is kept.
     */
    public static @NotNull List<TerrainType> withExtraTypes(@NotNull List<TerrainType> baseTypes, @NotNull Collection<TerrainType> extraTypes) {
        List<TerrainType> combined = new ArrayList<>(baseTypes);
        for (TerrainType extraType : extraTypes) {
            if (combined.size() >= MAX_TERRAIN_TYPE_COUNT) break;
            if (indexOfId(combined, extraType.id) < 0) combined.add(extraType);
        }
        return numbered(combined);
    }


    /*
     * One terrain type:
     */

    /**
     * @return An id no other terrain type has, for a terrain type the player adds
     */
    public static @NotNull String createCustomId() {
        return CUSTOM_ID_PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }

    /**
     * @return The same terrain type at a different place in a list
     */
    public @NotNull TerrainType withOrdinal(int newOrdinal) {
        if (newOrdinal == ordinal) return this;
        return new TerrainType(newOrdinal, id, displayName, color, turningResistance, lateralGrip, walkingResistance,
                swimSkillRequired, fluidDensity, foodValue, countsAsWater);
    }

    /**
     * @return Its place in the list of terrain types it belongs to, which is what tiles refer to it by
     */
    public int ordinal() {
        return ordinal;
    }

    /**
     * @return What files and settings refer to it by. Never changes, even when it is renamed.
     */
    public @NotNull String getId() {
        return id;
    }

    /**
     * @return Whether this is one of the four built-in terrain types (or the player's edited version of one)
     */
    public boolean isBuiltIn() {
        return builtInVersion() != null;
    }

    /**
     * @return The built-in terrain type this is a version of, or {@code null} if the player made it
     */
    public @Nullable TerrainType builtInVersion() {
        for (TerrainType builtInType : BUILT_IN_TERRAIN_TYPES) {
            if (builtInType.id.equals(id)) return builtInType;
        }
        return null;
    }

    /**
     * @return The built-in terrain type that is most like this one, for when this one can't be used
     */
    public @NotNull TerrainType closestBuiltInType() {
        TerrainType builtInType = builtInVersion();
        if (builtInType != null) return builtInType;
        if (isLiquid()) return WATER;
        return (foodValue < 0.75) ? DESERT : (walkingResistance > 0.04 ? MARSH : STANDARD);
    }

    /**
     * @return Whether this and {@code other} are the same kind of terrain, even if one has been edited
     */
    public boolean isSameKindAs(@NotNull TerrainType other) {
        return id.equals(other.id);
    }

    public @NotNull String getDisplayName() {
        return displayName;
    }

    public Color getColor() {
        return color;
    }

    /**
     * @return The color as one ARGB number, the form pixels are written in
     */
    public int getArgbColor() {
        return argbColor;
    }

    public double getTurningResistance() {
        return turningResistance;
    }

    public double getLateralGrip() {
        return lateralGrip;
    }

    public double getWalkingResistance() {
        return walkingResistance;
    }

    public double getSwimSkillRequired() {
        return swimSkillRequired;
    }

    public double getFluidDensity() {
        return fluidDensity;
    }

    /**
     * @return Whether agents move through it like water rather than like air
     */
    public boolean isLiquid() {
        return fluidDensity > (AIR_DENSITY + WATER_DENSITY) / 2;
    }

    public double getFoodValue() {
        return foodValue;
    }

    /**
     * @return Whether food that grows along water grows along the edges of this terrain
     */
    public boolean countsAsWater() {
        return countsAsWater;
    }

    /**
     * Writes everything about this terrain type except its place in a list, for terrain files and saves to keep their
     * own copy of the terrain types they use. Read back with {@link #readFrom}.
     */
    public void writeTo(@NotNull DataOutputStream out) throws IOException {
        out.writeUTF(id);
        out.writeUTF(displayName);
        out.writeDouble(color.getRed());
        out.writeDouble(color.getGreen());
        out.writeDouble(color.getBlue());
        out.writeDouble(turningResistance);
        out.writeDouble(lateralGrip);
        out.writeDouble(walkingResistance);
        out.writeDouble(swimSkillRequired);
        out.writeDouble(fluidDensity);
        out.writeDouble(foodValue);
        out.writeBoolean(countsAsWater);
    }

    /**
     * Reads a terrain type written by {@link #writeTo}.
     *
     * @param ordinal Its place in the list it is being read into
     */
    public static @NotNull TerrainType readFrom(@NotNull DataInputStream in, int ordinal) throws IOException {
        String id = in.readUTF();
        String displayName = in.readUTF();
        double red = in.readDouble();
        double green = in.readDouble();
        double blue = in.readDouble();
        double turningResistance = in.readDouble();
        double lateralGrip = in.readDouble();
        double walkingResistance = in.readDouble();
        double swimSkillRequired = in.readDouble();
        double fluidDensity = in.readDouble();
        double foodValue = in.readDouble();
        boolean countsAsWater = in.readBoolean();
        try {
            return new TerrainType(ordinal, id, displayName, new Color(red, green, blue, 1), turningResistance, lateralGrip,
                    walkingResistance, swimSkillRequired, fluidDensity, foodValue, countsAsWater);
        } catch (IllegalArgumentException exception) {
            throw new IOException("Corrupt terrain type '" + displayName + "': " + exception.getMessage(), exception);
        }
    }

    /**
     * Writes a whole list of terrain types. Read back with {@link #readListFrom}.
     */
    public static void writeListTo(@NotNull DataOutputStream out, @NotNull List<TerrainType> terrainTypes) throws IOException {
        out.writeInt(terrainTypes.size());
        for (TerrainType terrainType : terrainTypes) {
            terrainType.writeTo(out);
        }
    }

    /**
     * Reads a list written by {@link #writeListTo}.
     *
     * @throws IOException if it is corrupt, or isn't a usable list (see {@link #requireValidList})
     */
    public static @NotNull List<TerrainType> readListFrom(@NotNull DataInputStream in) throws IOException {
        int count = in.readInt();
        if (count < BUILT_IN_TERRAIN_TYPES.size() || count > MAX_TERRAIN_TYPE_COUNT) {
            throw new IOException("Corrupt file: bad number of terrain types (" + count + ").");
        }
        List<TerrainType> terrainTypes = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            terrainTypes.add(readFrom(in, index));
        }
        try {
            return requireValidList(terrainTypes);
        } catch (IllegalArgumentException exception) {
            throw new IOException("Corrupt file: " + exception.getMessage(), exception);
        }
    }

    private static void requireBetween(@NotNull String what, double value, double minimum, double maximum) {
        if (!(value >= minimum && value <= maximum)) {
            throw new IllegalArgumentException(what + " must be between " + minimum + " and " + maximum + ": " + value);
        }
    }

    private static int toArgb(@NotNull Color color) {
        return 0xFF000000
                | ((int) Math.round(color.getRed() * 255) << 16)
                | ((int) Math.round(color.getGreen() * 255) << 8)
                | (int) Math.round(color.getBlue() * 255);
    }

    @Override
    public @NotNull String toString() {
        return displayName;
    }
}
