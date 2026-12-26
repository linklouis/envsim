package edu.msoe.envsim.utilities.simutils;

import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.other.NeuralNetwork;
import edu.msoe.envsim.utilities.other.Vector;
import edu.msoe.envsim.utilities.simutils.freezing.FreezableTrait;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import edu.msoe.envsim.utilities.simutils.freezing.TraitFreeze;
import javafx.scene.paint.Color;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;


/**
 * @param freezes The freezes the player put on the agent or one of its ancestors, which stop some of its traits from
 *                changing in its children. Its children get them too.
 */
public record AgentData(Vector position, Color color, double energy, double maxAcceleration, double turnSpeed, double size,
                        double visionRadius, double healthRegenSpeed, double swimSkill, double attack, double defense,
                        double fieldOfView, Food.FoodPreference foodPreference, NeuralNetwork brain, int generation,
                        List<TraitFreeze> freezes) {
    public static final double MUTATION_CHANCE = 0.1;
    public static final double NEURON_MUTATION_SIZE = 0.05;
    public static final double ATTRIBUTE_MUTATION_SIZE = 0.1;
    public static final double MAX_FOV = 2 * Math.PI;

    /**
     * The layout of an agent in a file. Version 1 had no header in agent files and wrote exactly three food preferences
     * with no count. Version 2 writes a count first, so adding a food type doesn't break saved agents. Version 3 agent
     * files also write the name of each food before the agent, so its preferences still match up after the player
     * edits the food types. The agent itself is laid out the same as in version 2. Version 4 adds the agent's freezes
     * after its brain.
     * Raise this when {@link #writeTo} changes, and keep reading the older layouts in {@link #readFrom(DataInputStream, int, List, List)}.
     */
    public static final int FORMAT_VERSION = 4;
    public static final int FIRST_FORMAT_VERSION_WITH_SIZED_FOOD_PREFERENCES = 2;
    public static final int FIRST_FORMAT_VERSION_WITH_FOOD_NAMES = 3;
    public static final int FIRST_FORMAT_VERSION_WITH_FREEZES = 4;
    /** More freezes than this on one agent means the file is corrupt */
    private static final int MAX_FREEZE_COUNT = 10_000;
    /** More foods than this in an agent file means the file is corrupt */
    private static final int MAX_FOOD_NAME_COUNT = 10_000;
    /** How many food preferences version 1 files hold. */
    private static final int VERSION_1_FOOD_PREFERENCE_COUNT = 3;
    /** Spells "ENVA". Starts every agent file written since the format got a version, which tells them from version 1 files. */
    private static final int AGENT_FILE_MAGIC_NUMBER = 0x454E5641;

    /*
     * How much each body trait counts in the species check. Each is set by a difference that should take up some
     * portion of the species limit on its own, in squared distance, which is what the species check adds up.
     */
    /** One of the traits measured on a log scale being three times the other's takes up half of the species limit */
    private static final double LOG_TRAIT_WEIGHT = Math.sqrt(0.5) / Math.log(3);
    /** Swim skill going all the way from 0 to 1 takes up the whole species limit */
    private static final double SWIM_SKILL_WEIGHT = 1.0;
    /** Two agents that each eat only one food, and not the same one, take up the whole species limit */
    private static final double FOOD_PREFERENCE_WEIGHT = Math.sqrt(0.5);
    /**
     * Traits on a log scale are counted as at least this. Attack, defense and health regeneration can get close to 0,
     * where a log scale would make the difference between two tiny values look enormous.
     */
    private static final double SMALLEST_LOGGED_TRAIT = 0.05;

    private double mutateAttribute(double attribute) {
        return attribute + (attribute * (ThreadLocalRandom.current().nextDouble() - 0.5) * ATTRIBUTE_MUTATION_SIZE);
    }

    public AgentData(@NotNull AgentData data, Vector position) {
        this(position, data.color(), data.energy(), data.maxAcceleration(),
                data.turnSpeed(), data.size(), data.visionRadius(), data.healthRegenSpeed(),
                data.swimSkill(), data.attack(), data.defense(), data.fieldOfView(),
                data.foodPreference(), data.brain().copy(), data.generation(), data.freezes());
    }

    @Contract(" -> new")
    public @NotNull AgentData mutate() {
        return mutate(FrozenTraits.NONE);
    }

    /**
     * @param alsoFrozen Traits to keep the same on top of the ones this agent's own {@link #freezes} keep the same,
     *                   like the ones frozen for the whole game
     * @return A child of this agent, which has its freezes too
     */
    @Contract("_ -> new")
    public @NotNull AgentData mutate(@NotNull FrozenTraits alsoFrozen) {
        FrozenTraits frozen = FrozenTraits.unionOf(freezes).union(alsoFrozen);
        // Worked out first, so the child's vision radius is kept above the child's own size, not its parent's
        double childSize = frozen.isFrozen(FreezableTrait.SIZE) ? size : Math.max(mutateAttribute(size), Agent.MIN_SIZE);
        return new AgentData(
                position().add(Vector.random(100 + size() * 2)),
                color(),
                energy, // TODO: Children should actually get the cost subtracted from each parent's health (What did I mean by this?)
                mutateUnlessFrozen(maxAcceleration, FreezableTrait.MAX_ACCELERATION, frozen),
                mutateUnlessFrozen(turnSpeed, FreezableTrait.TURN_SPEED, frozen),
                childSize,
                frozen.isFrozen(FreezableTrait.VISION_RADIUS) ? visionRadius : Math.max(mutateAttribute(visionRadius), childSize),
                mutateUnlessFrozen(healthRegenSpeed, FreezableTrait.HEALTH_REGEN_SPEED, frozen),
                frozen.isFrozen(FreezableTrait.SWIM_SKILL) ? swimSkill : Math.clamp(mutateAttribute(swimSkill), 0, 1),
                mutateUnlessFrozen(attack, FreezableTrait.ATTACK, frozen),
                mutateUnlessFrozen(defense, FreezableTrait.DEFENSE, frozen),
                frozen.isFrozen(FreezableTrait.FIELD_OF_VIEW) ? fieldOfView : Math.clamp(mutateAttribute(fieldOfView), 0, MAX_FOV),
                foodPreference.mutate(ATTRIBUTE_MUTATION_SIZE, frozen.foodTypeIndices()),
                frozen.isFrozen(FreezableTrait.BRAIN) ? brain.copy() : this.brain.child(MUTATION_CHANCE, NEURON_MUTATION_SIZE),
                generation + 1,
                freezes
        );
    }

    private double mutateUnlessFrozen(double attribute, @NotNull FreezableTrait trait, @NotNull FrozenTraits frozen) {
        return frozen.isFrozen(trait) ? attribute : mutateAttribute(attribute);
    }

    /**
     * @return The same agent with different freezes
     */
    public @NotNull AgentData withFreezes(@NotNull List<TraitFreeze> newFreezes) {
        return new AgentData(position, color, energy, maxAcceleration, turnSpeed, size, visionRadius, healthRegenSpeed,
                swimSkill, attack, defense, fieldOfView, foodPreference, brain, generation, List.copyOf(newFreezes));
    }

    /**
     * @return The same agent with a different brain
     */
    public @NotNull AgentData withBrain(@NotNull NeuralNetwork newBrain) {
        return new AgentData(position, color, energy, maxAcceleration, turnSpeed, size, visionRadius, healthRegenSpeed,
                swimSkill, attack, defense, fieldOfView, foodPreference, newBrain, generation, freezes);
    }

    /**
     * @return This agent with another amount of energy
     */
    public @NotNull AgentData withEnergy(double newEnergy) {
        return new AgentData(position, color, newEnergy, maxAcceleration, turnSpeed, size, visionRadius, healthRegenSpeed,
                swimSkill, attack, defense, fieldOfView, foodPreference, brain, generation, freezes);
    }

    /**
     * The genome the species check compares: the brain, projected down to {@link SpeciesGenomeMapper#getProjectionSize()}
     * numbers, followed by the body traits.
     * <p>
     * The body traits are scaled so a difference in them counts as much as the weights above say, measured in the same
     * distance as the brain. That way the brain and the body both count towards the same species limit. Before, the body
     * traits were squashed in with the brain's weights, where there were too few of them, and their values were too big,
     * to make any difference.
     * </p>
     */
    public float @NotNull [] extractGenome() {
        float[] brainProjection = SpeciesGenomeMapper.getGenomeProjection(brain.copyWeights());

        // These change by a portion of themselves when they mutate, so a log scale makes a change count the same at any size
        double[] traitsOnLogScale = {maxAcceleration, turnSpeed, size, visionRadius, healthRegenSpeed, attack, defense, fieldOfView};
        double[] foodPreferences = foodPreference.preferences();
        float[] genome = Arrays.copyOf(brainProjection,
                brainProjection.length + traitsOnLogScale.length + 1 + foodPreferences.length);

        double speciesDistanceLimit = Agent.getSpeciesDistanceLimit();
        int geneIndex = brainProjection.length;
        for (double trait : traitsOnLogScale) {
            genome[geneIndex++] = (float) (Math.log(Math.max(trait, SMALLEST_LOGGED_TRAIT)) * LOG_TRAIT_WEIGHT * speciesDistanceLimit);
        }
        genome[geneIndex++] = (float) (swimSkill * SWIM_SKILL_WEIGHT * speciesDistanceLimit);
        for (double preference : foodPreferences) {
            genome[geneIndex++] = (float) (preference * FOOD_PREFERENCE_WEIGHT * speciesDistanceLimit);
        }
        return genome;
    }

    /**
     * Source: Google Gemini
     * @param file
     * @param foodTypes The food types of the agent's game, which its preferences are in the order of
     * @throws IOException
     */
    public void saveToFile(@NotNull File file, @NotNull List<Food.FoodType> foodTypes) throws IOException {
        // Written next to the file first, so a save that fails part of the way through can't leave a broken agent file behind
        Path temporaryPath = Path.of(file.getPath() + ".tmp");
        try {
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temporaryPath)))) {
                out.writeInt(AGENT_FILE_MAGIC_NUMBER);
                out.writeInt(FORMAT_VERSION);
                // The game's foods, which the preferences are in the order of
                out.writeInt(foodTypes.size());
                for (Food.FoodType foodType : foodTypes) {
                    out.writeUTF(foodType.getDisplayName());
                }
                writeTo(out);
            }
            Files.move(temporaryPath, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException exception) {
            Files.deleteIfExists(temporaryPath);
            throw exception;
        }
    }

    /**
     * Writes this agent's genes, brain, energy and position to {@code out} in the layout of {@link #FORMAT_VERSION}.
     * Used by {@link #saveToFile(File, List)} and by full game saves, which write many agents into one stream and
     * record the layout's version once in their own header.
     */
    public void writeTo(@NotNull DataOutputStream out) throws IOException {
        out.writeDouble(position.x());
        out.writeDouble(position.y());

        out.writeDouble(color.getRed());
        out.writeDouble(color.getGreen());
        out.writeDouble(color.getBlue());
        out.writeDouble(color.getOpacity());

        out.writeDouble(energy);
        out.writeDouble(maxAcceleration);
        out.writeDouble(turnSpeed);
        out.writeDouble(size);
        out.writeDouble(visionRadius);
        out.writeDouble(healthRegenSpeed);
        out.writeDouble(swimSkill);
        out.writeDouble(attack);
        out.writeDouble(defense);
        out.writeDouble(fieldOfView);
        foodPreference.writeValues(out);
        out.writeInt(generation);

        // Serialize Neural Networks
        brain.save(out);

        out.writeInt(freezes.size());
        for (TraitFreeze freeze : freezes) {
            freeze.writeTo(out);
        }
    }

    /**
     * Source: Google Gemini
     * <p>
     * Reads an agent saved with {@link #saveToFile}. Its food preferences are matched up with {@code foodTypes}, by name,
     * so a food the agent didn't know about gets a neutral preference.
     * </p>
     *
     * @param foodTypes The food types of the game the agent is going into
     */
    public static @NotNull AgentData loadFromFile(@NotNull File file, @NotNull List<Food.FoodType> foodTypes) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            in.mark(Integer.BYTES);
            if (in.readInt() != AGENT_FILE_MAGIC_NUMBER) {
                // A version 1 file has no header: what was just read is the first half of the agent's x position
                in.reset();
                return readFrom(in, 1, namesOfBuiltInFoods(VERSION_1_FOOD_PREFERENCE_COUNT), foodTypes);
            }

            int fileVersion = in.readInt();
            if (fileVersion < 1) {
                throw new IOException("Corrupt agent file: bad format version " + fileVersion + ".");
            }
            if (fileVersion > FORMAT_VERSION) {
                throw new IOException("This agent was saved by a newer version of the game (agent format "
                        + fileVersion + ", but this build reads up to " + FORMAT_VERSION + ").");
            }

            List<String> savedFoodNames = null;   // Older files didn't save them, and readFrom works out what they were
            if (fileVersion >= FIRST_FORMAT_VERSION_WITH_FOOD_NAMES) {
                int foodNameCount = in.readInt();
                if (foodNameCount < 0 || foodNameCount > MAX_FOOD_NAME_COUNT) {
                    throw new IOException("Corrupt agent file: bad number of foods.");
                }
                savedFoodNames = new ArrayList<>(foodNameCount);
                for (int foodIndex = 0; foodIndex < foodNameCount; foodIndex++) {
                    savedFoodNames.add(in.readUTF());
                }
            }
            return readFrom(in, fileVersion, savedFoodNames, foodTypes);
        } catch (EOFException exception) {
            throw new IOException("This agent file is incomplete.", exception);
        }
    }

    /**
     * Reads one agent written by {@link #writeTo(DataOutputStream)} in the current layout, whose food preferences are
     * in the order of {@code foodTypes}.
     */
    public static @NotNull AgentData readFrom(@NotNull DataInputStream in, @NotNull List<Food.FoodType> foodTypes) throws IOException {
        return readFrom(in, FORMAT_VERSION, null, foodTypes);
    }

    /**
     * Reads one agent written by {@link #writeTo(DataOutputStream)}.
     *
     * @param formatVersion  The layout the agent was written in. Older layouts are converted as they are read.
     * @param savedFoodNames The name of the food each of the agent's saved preferences is for, or {@code null} if the
     *                       preferences are already in the order of {@code foodTypes}. Agents from before foods could be
     *                       edited only ever had the built-in foods, so they are matched up as those if this is
     *                       {@code null} and the format is older than {@link #FIRST_FORMAT_VERSION_WITH_FOOD_NAMES}.
     * @param foodTypes      The food types the agent's preferences are put in the order of
     */
    public static @NotNull AgentData readFrom(@NotNull DataInputStream in, int formatVersion, @Nullable List<String> savedFoodNames,
                                              @NotNull List<Food.FoodType> foodTypes) throws IOException {
        double px = in.readDouble();
        double py = in.readDouble();

        Color color = new Color(in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble());

        double energy = in.readDouble();
        double speed = in.readDouble();
        double turnSpeed = in.readDouble();
        double size = in.readDouble();
        double visionRadius = in.readDouble();
        double healthRegenSpeed = in.readDouble();
        double swimSkill = in.readDouble();
        double attack = in.readDouble();
        double defense = in.readDouble();
        double fieldOfView = in.readDouble();
        // Version 1 didn't write how many preferences there were. Foods the agent didn't know about get a neutral preference.
        double[] savedPreferences = (formatVersion >= FIRST_FORMAT_VERSION_WITH_SIZED_FOOD_PREFERENCES)
                ? Food.FoodPreference.readSavedValues(in) : Food.FoodPreference.readSavedValues(in, VERSION_1_FOOD_PREFERENCE_COUNT);
        if (savedFoodNames == null && formatVersion < FIRST_FORMAT_VERSION_WITH_FOOD_NAMES) {
            savedFoodNames = namesOfBuiltInFoods(savedPreferences.length);
        }
        if (savedFoodNames != null && savedFoodNames.size() != savedPreferences.length) {
            throw new IOException("Corrupt agent: " + savedPreferences.length + " food preferences for " + savedFoodNames.size() + " foods.");
        }
        Food.FoodPreference foodPreference = Food.FoodPreference.fromSavedValues(savedPreferences, savedFoodNames, foodTypes);
        int generation = in.readInt();

        NeuralNetwork brain = NeuralNetwork.load(in);

        List<TraitFreeze> freezes = List.of();
        if (formatVersion >= FIRST_FORMAT_VERSION_WITH_FREEZES) {
            int freezeCount = in.readInt();
            if (freezeCount < 0 || freezeCount > MAX_FREEZE_COUNT) throw new IOException("Corrupt agent: bad number of freezes.");
            int[] currentIndexOfSavedFood = (savedFoodNames == null) ? null : findCurrentFoodIndices(savedFoodNames, foodTypes);
            List<TraitFreeze> readFreezes = new ArrayList<>(freezeCount);
            for (int freezeIndex = 0; freezeIndex < freezeCount; freezeIndex++) {
                readFreezes.add(TraitFreeze.readFrom(in, currentIndexOfSavedFood));
            }
            freezes = List.copyOf(readFreezes);
        }

        return new AgentData(new Vector(px, py), color, energy, speed, turnSpeed, size,
                visionRadius, healthRegenSpeed, swimSkill, attack, defense, fieldOfView,
                foodPreference, brain, generation, freezes);
    }

    /**
     * @return Where each of the saved foods is in {@code foodTypes}, by name, or -1 for one that isn't there
     */
    private static int @NotNull [] findCurrentFoodIndices(@NotNull List<String> savedFoodNames, @NotNull List<Food.FoodType> foodTypes) {
        int[] currentIndices = new int[savedFoodNames.size()];
        for (int savedIndex = 0; savedIndex < currentIndices.length; savedIndex++) {
            currentIndices[savedIndex] = -1;
            for (int foodTypeIndex = 0; foodTypeIndex < foodTypes.size(); foodTypeIndex++) {
                if (foodTypes.get(foodTypeIndex).getDisplayName().equals(savedFoodNames.get(savedIndex))) {
                    currentIndices[savedIndex] = foodTypeIndex;
                    break;
                }
            }
        }
        return currentIndices;
    }

    /**
     * @return The names of the first {@code count} built-in foods, which is what agents saved before foods could be
     * edited had preferences for. {@code null} if there were never that many, so they can only be matched up by position.
     */
    private static @Nullable List<String> namesOfBuiltInFoods(int count) {
        if (count > Food.BUILT_IN_FOOD_TYPES.size()) return null;
        return Food.BUILT_IN_FOOD_TYPES.subList(0, count).stream().map(Food.FoodType::getDisplayName).toList();
    }
}
