package edu.msoe.envsim.utilities.simutils;

import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.other.NeuralNetwork;
import edu.msoe.envsim.utilities.other.Vector;
import javafx.scene.paint.Color;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.*;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;


public record AgentData(Vector position, Color color, double energy, double maxAcceleration, double turnSpeed, double size,
                        double visionRadius, double healthRegenSpeed, double swimSkill, double attack, double defense,
                        double fieldOfView, Food.FoodPreference foodPreference, NeuralNetwork brain, int generation) {
    public static final double MUTATION_CHANCE = 0.1;
    public static final double NEURON_MUTATION_SIZE = 0.05;
    public static final double ATTRIBUTE_MUTATION_SIZE = 0.1;
    public static final double MAX_FOV = 2 * Math.PI;

    /**
     * The layout of an agent in a file. Version 1 had no header in agent files and wrote exactly three food preferences
     * with no count. Version 2 writes a count first, so adding a food type doesn't break saved agents.
     * Raise this when {@link #writeTo} changes, and keep reading the older layouts in {@link #readFrom(DataInputStream, int)}.
     */
    public static final int FORMAT_VERSION = 2;
    public static final int FIRST_FORMAT_VERSION_WITH_SIZED_FOOD_PREFERENCES = 2;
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
                data.foodPreference(), data.brain().copy(), data.generation());
    }

    @Contract(" -> new")
    public @NotNull AgentData mutate() {
        // Worked out first, so the child's vision radius is kept above the child's own size, not its parent's
        double childSize = Math.max(mutateAttribute(size), Agent.MIN_SIZE);
        return new AgentData(
                position().add(Vector.random(100 + size() * 2)),
                color(),
                energy, // TODO: Children should actually get the cost subtracted from each parent's health (What did I mean by this?)
                mutateAttribute(maxAcceleration),
                mutateAttribute(turnSpeed),
                childSize,
                Math.max(mutateAttribute(visionRadius), childSize),
                mutateAttribute(healthRegenSpeed),
                Math.clamp(mutateAttribute(swimSkill), 0, 1),
                mutateAttribute(attack),
                mutateAttribute(defense),
                Math.clamp(mutateAttribute(fieldOfView), 0, MAX_FOV),
                foodPreference.mutate(ATTRIBUTE_MUTATION_SIZE),
                this.brain.child(MUTATION_CHANCE, NEURON_MUTATION_SIZE),
                generation + 1
        );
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
        List<Float> brainWeights = brain.getWeights();
        float[] brainGenome = new float[brainWeights.size()];
        for (int weightIndex = 0; weightIndex < brainGenome.length; weightIndex++) {
            brainGenome[weightIndex] = brainWeights.get(weightIndex);
        }
        float[] brainProjection = SpeciesGenomeMapper.getGenomeProjection(brainGenome);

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
     * @throws IOException
     */
    public void saveToFile(@NotNull File file) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file)))) {
            out.writeInt(AGENT_FILE_MAGIC_NUMBER);
            out.writeInt(FORMAT_VERSION);
            writeTo(out);
        }
    }

    /**
     * Writes this agent's genes, brain, energy and position to {@code out} in the layout of {@link #FORMAT_VERSION}.
     * Used by {@link #saveToFile(File)} and by full game saves, which write many agents into one stream and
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
    }

    /**
     * Source: Google Gemini
     * @param file
     * @return
     * @throws IOException
     */
    public static @NotNull AgentData loadFromFile(@NotNull File file) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            in.mark(Integer.BYTES);
            if (in.readInt() != AGENT_FILE_MAGIC_NUMBER) {
                // A version 1 file has no header: what was just read is the first half of the agent's x position
                in.reset();
                return readFrom(in, 1);
            }

            int fileVersion = in.readInt();
            if (fileVersion < 1) {
                throw new IOException("Corrupt agent file: bad format version " + fileVersion + ".");
            }
            if (fileVersion > FORMAT_VERSION) {
                throw new IOException("This agent was saved by a newer version of the game (agent format "
                        + fileVersion + ", but this build reads up to " + FORMAT_VERSION + ").");
            }
            return readFrom(in, fileVersion);
        } catch (EOFException exception) {
            throw new IOException("This agent file is incomplete.", exception);
        }
    }

    /**
     * Reads one agent written by {@link #writeTo(DataOutputStream)} in the current layout.
     */
    public static @NotNull AgentData readFrom(@NotNull DataInputStream in) throws IOException {
        return readFrom(in, FORMAT_VERSION);
    }

    /**
     * Reads one agent written by {@link #writeTo(DataOutputStream)}.
     *
     * @param formatVersion The layout the agent was written in. Older layouts are converted as they are read.
     */
    public static @NotNull AgentData readFrom(@NotNull DataInputStream in, int formatVersion) throws IOException {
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
        // Version 1 didn't write how many preferences there were. Food types added since get a neutral preference.
        Food.FoodPreference foodPreference = (formatVersion >= FIRST_FORMAT_VERSION_WITH_SIZED_FOOD_PREFERENCES)
                ? Food.FoodPreference.readValues(in) : Food.FoodPreference.readValues(in, VERSION_1_FOOD_PREFERENCE_COUNT);
        int generation = in.readInt();

        NeuralNetwork brain = NeuralNetwork.load(in);

        return new AgentData(new Vector(px, py), color, energy, speed, turnSpeed, size,
                visionRadius, healthRegenSpeed, swimSkill, attack, defense, fieldOfView,
                foodPreference, brain, generation);
    }
}