package edu.msoe.envsim.utilities.simutils;

import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.other.NeuralNetwork;
import edu.msoe.envsim.utilities.other.Vector;
import javafx.scene.paint.Color;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;


public record AgentData(Vector position, Color color, double energy, double maxAcceleration, double turnSpeed, double size,
                        double visionRadius, double healthRegenSpeed, double swimSkill, double attack, double defense,
                        double fieldOfView, Food.FoodPreference foodPreference, NeuralNetwork brain, int generation) {
    public static final double MUTATION_CHANCE = 0.1;
    public static final double NEURON_MUTATION_SIZE = 0.05;
    public static final double ATTRIBUTE_MUTATION_SIZE = 0.1;
    public static final double MAX_FOV = 2 * Math.PI;

    private double mutateAttribute(double attribute) {
        return attribute + (attribute * (ThreadLocalRandom.current().nextDouble() - 0.5) * ATTRIBUTE_MUTATION_SIZE);
    }

    public AgentData(@NotNull AgentData data, Vector position) {
        this(position, data.color(), data.energy(), data.maxAcceleration(),
                data.turnSpeed(), data.size(), data.visionRadius(), data.healthRegenSpeed(),
                data.swimSkill(), data.attack(), data.defense(), data.fieldOfView(),
                data.foodPreference(), data.brain(), data.generation());
    }

    @Contract(" -> new")
    public @NotNull AgentData mutate() {
        return new AgentData(
                position().add(Vector.random(100 + size() * 2)),
                color(),
                energy, // TODO: Children should actually get the cost subtracted from each parent's health (What did I mean by this?)
                mutateAttribute(maxAcceleration),
                mutateAttribute(turnSpeed),
                Math.max(mutateAttribute(size), Agent.MIN_SIZE),
                Math.max(mutateAttribute(visionRadius), size),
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

    public float @NotNull [] extractGenome() {
        List<Float> traits = new ArrayList<>();

        traits.add((float) maxAcceleration);
        traits.add((float) turnSpeed);
        traits.add((float) size);
        traits.add((float) visionRadius);
        traits.add((float) healthRegenSpeed);
        traits.add((float) swimSkill);
        traits.add((float) attack);
        traits.add((float) defense);
        traits.add((float) fieldOfView);
        traits.add((float) foodPreference.type1Preference());
        traits.add((float) foodPreference.type2Preference());
        traits.add((float) foodPreference.type3Preference());

        traits.addAll(brain.getWeights());

        float[] genome = new float[traits.size()];
        for (int i = 0; i < traits.size(); i++) {
            genome[i] = traits.get(i);
        }

//        System.out.println(SpeciesGenomeMapper.getGenomeProjection(genome).length);
        return SpeciesGenomeMapper.getGenomeProjection(genome);
    }

    /**
     * Source: Google Gemini
     * @param file
     * @throws IOException
     */
    public void saveToFile(@NotNull File file) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file)))) {
            writeTo(out);
        }
    }

    /**
     * Writes this agent's genes, brain, energy and position to {@code out}. Used by {@link #saveToFile(File)}
     * and by full game saves, which write many agents into one stream.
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
            return readFrom(in);
        }
    }

    /**
     * Reads one agent written by {@link #writeTo(DataOutputStream)}.
     */
    public static @NotNull AgentData readFrom(@NotNull DataInputStream in) throws IOException {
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
        Food.FoodPreference foodPreference = new Food.FoodPreference(in.readDouble(), in.readDouble(), in.readDouble());
        int generation = in.readInt();

        NeuralNetwork brain = NeuralNetwork.load(in);

        return new AgentData(new Vector(px, py), color, energy, speed, turnSpeed, size,
                visionRadius, healthRegenSpeed, swimSkill, attack, defense, fieldOfView,
                foodPreference, brain, generation);
    }
}