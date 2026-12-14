package edu.msoe.envsim.entities;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.utilities.apputils.CauseOfDeath;
import edu.msoe.envsim.utilities.other.*;
import edu.msoe.envsim.utilities.other.Vector;
import edu.msoe.envsim.utilities.simutils.*;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import edu.msoe.envsim.utilities.simutils.freezing.Lineage;
import edu.msoe.envsim.utilities.simutils.freezing.TraitFreeze;
import edu.msoe.envsim.utilities.apputils.GameSnapshot.AgentState;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiPredicate;

import static edu.msoe.envsim.utilities.simutils.PhysicsMath.*;

public class Agent extends MobileEntity {
    // WEIGHT PARAMETERS
    public static final double MIN_SIZE = 1;
    /**
     * The minimum portion of its max health an agent must have to be eligible for reproduction.
     */
    private static final double MIN_HEALTH_FOR_REPRODUCTION = 0.8;
    /**
     * The energy at which an entity will clone.
     * The actual threshold is calculated using this and radius.
     */
    private static final int BASE_CLONE_THRESHOLD = 20;
    /**
     * In the real world, this should likely be proportional to mass, so this should be 3.
     * However, reproduction and mutation happen significantly faster here, and having this be any value above 1 causes
     * the smaller agents to reproduce, and therefore evolve, much faster than the large ones, giving them a significant advantage.
     */
    private static final double CLONE_THRESHOLD_EXPONENT = 0.8;
    /**
     * Sets the max energy at a clone event to be the clone threshold times this value.
     */
    private static final int SINGLE_CLONE_ENERGY_LIMIT = 3;
    /**
     * The size of bite an Agent can take relative to its radius.
     */
    private static final double MAX_BITE_SIZE = 0.8;
    /**
     * The portion of max energy wasted when catching and eating prey.
     * <p>
     * Scales with the size ratio (so it's easier to eat something smaller.)
     * </p>
     */
    private static final double PREDATION_COST_FACTOR = 0.05;    // TODO: Can maybe get rid of since we have predation efficiency?
    /**
     * The portion of the prey's energy that the predator actually receives.
     */
    private static final double PREDATION_EFFICIENCY = 0.99;
    /**
     * The portion of energy to spend when trying to attempt predation and not touching another agent
     */
    private static final double FALSE_PREDATION_PUNISHMENT_FACTOR = 0.0005;
    /**
     * The portion of total energy an agent needs to start regenerating health.
     */
    private static final double HEALTH_REGENERATION_THRESHOLD = 0.4;
    /**
     * The energy an agent spends to regain a single pixel of radius.
     */
    private static final double HEALTH_REGEN_COST = 1.3;
    /**
     * The amount of energy cost per time step per pixel of vision radius
     */
    private static final double PASSIVE_VISION_QUALITY_COST = 0.0002;
    /**
     * The energy cost per time step per point of defense
     */
    private static final double PASSIVE_DEFENSE_COST = 0.003;
    /**
     * The passive energy an Agent loses each tick per pixel of its radius squared.
     */
    private static final double PASSIVE_SIZE_COST = 0.00007;
    /**
     * Kleiber's Law dictates that basal metabolic rate scales with mass to the 3/4 power.
     * In 3D, mass scales with R^3.
     * So basal metabolic rate should scale to R^{9/4} = R^2.25
     */
    private static final double PASSIVE_SIZE_EXPONENT = 2.25;
    /**
     * The amount of energy lost each tick regardless of the Agent's actions.
     */
    public static final double PASSIVE_LIFE_COST = 0.022;
    /**
     * The amount of energy lost each tick per unit of max turn speed the Agent is capable of.
     */
    public static final double PASSIVE_TURN_SPEED_COST = 0.000003;
    /**
     * The cost per tick of having a 100% preference for a single food type.
     */
    private static final double PASSIVE_FOOD_PREFERENCE_COST = 50;
    private static final double PASSIVE_FOOD_PREFERENCE_EXPONENT = 50;
    /**
     * TODO: Actually acceleration now
     */
    private static final double SPEED_COST = 0.12;
    /**
     * The exponent the effort the Agent puts into accelerating is raised to when calculating the energy cost
     */
    private static final int EFFORT_COST_EXPONENT = 2;
    /**
     * The exponent the Agents' turn choice is raised to when calculating the energy cost
     */
    private static final int TURN_COST_EXPONENT = 2;
    /**
     * The turn, in degrees per tick, that {@link #ENERGY_COST_OF_REFERENCE_TURN} is the cost of.
     * 180 is the largest turn speed an agent starts with.
     */
    private static final double REFERENCE_TURN_DEGREES = 180;
    /**
     * The energy it costs to turn {@link #REFERENCE_TURN_DEGREES} in one tick, which is about what full thrust costs an agent of
     * average acceleration. Smaller turns cost less, by {@link #TURN_COST_EXPONENT}. Keeps turning on the same scale as thrust
     * and the passive costs, instead of dwarfing them.
     */
    private static final double ENERGY_COST_OF_REFERENCE_TURN = 0.5;
    /**
     * The number of energy points it costs an Agent to attack per attack point
     */
    private static final double ATTACK_COST = 0.22;


    // DIFFICULTY PARAMETERS
    public static final double INITIAL_GELF = 0.00000000001;//0.00001;//
    /**
     * The multiplier for how much energy an Agent actually loses each tick.
     * Allows for overall simulation difficulty control without messing with other parameters
     */
    private static double globalEnergyLossFactor = INITIAL_GELF;
    public final static double FINAL_GLOBAL_ENERGY_LOSS_FACTOR = 0.009;//0.013;
    private final static int TARGET_GLOBAL_ENERGY_LOSS_ANNEALING_TIME = 100000;
    private final static double GELF_ANNEALING_RATE = (FINAL_GLOBAL_ENERGY_LOSS_FACTOR - INITIAL_GELF) / TARGET_GLOBAL_ENERGY_LOSS_ANNEALING_TIME;
    private final static int MIN_NUM_AGENTS_WHILE_ANNEALING = 800;


    // AGENT STATE PARAMETERS
    private static final AtomicLong NEXT_ID = new AtomicLong(1);
    public final static double MAX_BODY_ELONGATION = 2.5;
    public final static double MIN_BODY_ELONGATION = 0.15;
    /**
     * The maximum number of degrees that an Agent's wander offset can be randomly changed by each tick.
     * Prevents looping.
     */
    private static final double RANDOM_WANDER_CHANGE_SPEED = 0.17;
    private static final double MAX_WANDER_ANGLE = 0.8;
    /**
     * How far off to the side of an agent's heading the nearest edge of something can be for the agent to eat or attack it.
     */
    private static final double MOUTH_HALF_ANGLE = Math.toRadians(70);


    // ARCHITECTURE PARAMETERS
    private static final int NUM_RAYS = 11;
    public static final int NUM_INPUTS = 4 + NUM_RAYS * 7;
    /**
     * The smallest value the NN can output that's still considered true for a boolean output
     */
    private static final double BOOLEAN_DECISION_THRESHOLD = 0.32;
    private static final int BITE_COOLDOWN = 20;
    /** How much of the energy it needs to reproduce an agent has after the player feeds it */
    private static final double ENERGY_FRACTION_AFTER_FEEDING = 0.9;


    // SIM PARAMETERS
    private static final double SPECIES_SIMILARITY_EXPONENTIAL_DECAY_FACTOR = 2;
    private static final double SPECIES_SIMILARITY_THRESHOLD = 0.999;
    private static final double SPECIES_MAX_DIFFERENCE = Math.sqrt(-Math.log(SPECIES_SIMILARITY_THRESHOLD) / SPECIES_SIMILARITY_EXPONENTIAL_DECAY_FACTOR);
    /**
     * How far apart two species genomes can be and still be the same species. Set by the brain part of the genome, so
     * adding body traits to the genome didn't loosen the limit. See {@link AgentData#extractGenome()}.
     */
    private static final double SPECIES_MAX_DISTANCE = SPECIES_MAX_DIFFERENCE * Math.sqrt(SpeciesGenomeMapper.getProjectionSize());
    private static final double SPECIES_MAX_SQUARED_DISTANCE = SPECIES_MAX_DISTANCE * SPECIES_MAX_DISTANCE;


    // MISC VALUES
    private final @NotNull Environment environment;
    private final double baseHue;
    private final double baseSaturation;
    private final int generation;
    private final long id;
    /**
     * The simulation tick this agent was created on. How many ticks have passed since is its age.
     * Not final because {@link #restore} puts back the birth tick an agent had when it was saved.
     */
    private int birthTick;


    // GENETIC ATTRIBUTES
    /**
     * The maximum distance an Agent can move each time step in pixels.
     * <p>Higher values consume more {@link #energy} each time step.</p>
     * <p>The Agent can decide to move any maxAcceleration from 0 to this value.</p>
     */
    private final double maxAcceleration;
    /**
     * The "Max Health" of the Agent.
     * The actual size gene that gets passed to descendants.
     * Higher values consume more {@link #energy} each time step.
     */
    private final double size;
    /**
     * How close an entity must be for the Agent to see it.
     * Higher values consume more {@link #energy} each time step.
     */
    private final double visionRadius;
    /**
     * Caching the squared radius so it doesn't have to be recalculated in {@link Environment#visitEntitiesInRange(Entity, double, double, SpatialGrid.Visitor, SpatialGrid.Visitor)} every tick.
     */
    private final double visionRadiusSquared;
    private final double healthRegenSpeed;
    private final double turnSpeed;
    private final double swimSkill;
    private final double attack;
    private final double defense;
    private final double fieldOfView;
    private final Food.FoodPreference foodPreference;

    private final @NotNull NeuralNetwork brain;

    private final float[] genome;
    private final float genomeNormSq;


    // STATE
    /**
     * Should always be a unit vector
     */
    private Vector direction;
    private Vector velocity = Vector.ZERO;
    private double speed;
    /**
     * The amount of energy the Agent currently has.
     * Energy is consumed passively each time step based on the {@link #size} and {@link #visionRadius} attributes,
     * and actively consumed by the moving and reproducing.
     * When reproducing, half of the Agent's current energy is passed to the child.
     * Can be replenished by eating.
     */
    private double energy;
    private boolean alive = true;
    private @Nullable CauseOfDeath causeOfDeath = null;

    private record AgentDecision(double speed, double turn, boolean desiresPredation) {}
    private AgentDecision decision = new AgentDecision(0, 0, false);
    private String priority = "WANDER";
    private double jitterRequested = 0;
    private double currentWanderOffset = 0;
    private int biteCooldown = 0;

    /*
     * LINEAGE
     * Only used so the inspector can jump from a dead agent to whatever its line became. Both are weak, so a
     * lineage that has died out can still be garbage collected, and neither is saved.
     */
    /** The agent this one was born from, or {@code null} if it wasn't born in this run (it was spawned or loaded from a save). */
    private @Nullable WeakReference<Agent> parentReference = null;
    /** The newest child of this agent that hasn't died, or if every child has, the newest child's own newest child, and so on. Written when agents die, which can be off the simulation thread. */
    private volatile @Nullable WeakReference<Agent> mostRecentChildReference = null;

    // FREEZES
    /**
     * Freezes the player put on this agent or one of its ancestors, which stop some traits from changing in its children.
     * Only changed on the simulation thread, but the inspector reads it.
     */
    private volatile List<TraitFreeze> freezes;
    /** Where this agent is in its family tree, while it has a freeze. See {@link Lineage}. */
    private @Nullable Lineage lineage;

    // COLLISION HANDLING
    private final List<Entity> collisions = new ArrayList<>();
    // TODO: Do we need this? What is it doing?
    private static final BiPredicate<Entity, Entity> STILL_PRESENT = (_, other) -> other.getRadius() > 0;

    // CACHES
    private TerrainType cachedTerrain;
    private final RayCaster rayCaster;
//    private final Map<Long, Double> genomeComparisonCache = new HashMap<>();
    private final long[] genomeComparisonIds = new long[256];     // ids start at 1, so 0 = empty
    private final boolean[] genomeComparisonValues = new boolean[256];
    private final float[] inputBuffer = new float[NUM_INPUTS];
    private final double perTickFoodPreferenceCost;
    private final double bodyElongation;

    // INSPECTOR VALUES
    private double mass = 0;
    private double movementEffort = 0;
    private double acceleration = 0;
    /**
     * How far the agent actually turned last tick, in degrees. Unlike {@link #turnSpeed}, which is the most it
     * <i>can</i> ask to turn, this is after terrain resistance and body size are applied. Only used for display.
     */
    private double currentTurnRate = 0;


    public Agent(double radius, Color color, @NotNull Environment env) {
//        Vector position = Vector.random(new Vector(env.getSize().x() / 2, 0), env.getSize());
        Vector position = Vector.random(new Vector(0, 0), env.getSize());
        AgentData agentData = createRandomData(position, color, radius);

        this(agentData, env);
    }

    /**
     * @return Everything about a brand-new agent with random traits, random food preferences and a random brain,
     * the way the first agents of a game are made
     */
    public static @NotNull AgentData createRandomData(@NotNull Vector position, @NotNull Color color, double radius) {
        return new AgentData(
                position,
                color,
                calculateCloneThreshold(radius) - 1,
                Math.random() * 2.5 + 0.6,
                Math.random() * (180 - 50) + 50,
                radius,
                Math.random() * 1000 + 400,
                Math.random(),
//                Math.pow(Math.random(), 0.2),
                Math.random(),
                Math.random() * 10,
                Math.random() * 5,
                Math.random() * (Math.PI - 0.5) + 0.5,
                Food.FoodPreference.random(),
                new NeuralNetwork(new int[] {NUM_INPUTS, 16, 4}),
                0,
                List.of()
        );
    }

    public Agent(@NotNull AgentData agentData, @NotNull Environment env) {
        this(agentData, env, agentData.position().add(Vector.random(20)));
    }

    /**
     * @param spawnPosition Where the agent is placed. The public constructor passes a slightly jittered position
     *                      so that children don't stack on top of their parent; {@link #restore} passes the exact one.
     */
    private Agent(@NotNull AgentData agentData, @NotNull Environment env, @NotNull Vector spawnPosition) {
        // Checked before the agent adds itself to the world, since every food is looked up by its place in the game's food types
        if (agentData.foodPreference().size() != Food.getFoodTypeCount()) {
            throw new IllegalArgumentException("This agent has preferences for " + agentData.foodPreference().size()
                    + " foods, but the game has " + Food.getFoodTypeCount() + ".");
        }
        super(spawnPosition, agentData.size(), agentData.color(), env);

        this.id = NEXT_ID.getAndIncrement();

        cachedTerrain = env.getTerrainType(this);

        environment = env;
        energy = agentData.energy();
        maxAcceleration = agentData.maxAcceleration();
        turnSpeed = agentData.turnSpeed();
        size = agentData.size();
        visionRadius = agentData.visionRadius();
        visionRadiusSquared = visionRadius * visionRadius;
        healthRegenSpeed = agentData.healthRegenSpeed();
        swimSkill = agentData.swimSkill();
        bodyElongation = calculateBodyElongation(swimSkill);
        attack = agentData.attack();
        defense = agentData.defense();
        fieldOfView = agentData.fieldOfView();
        foodPreference = agentData.foodPreference();
        brain =  agentData.brain();

        perTickFoodPreferenceCost = calculateFoodPreferenceCost(foodPreference);

        generation = agentData.generation();
        freezes = List.copyOf(agentData.freezes());
        lineage = freezes.isEmpty() ? null : Lineage.createRoot();
        birthTick = env.getCurrentTick();

        direction = Vector.random(1);

//        rayDirections = RayCaster.calculateRayDirections(fieldOfView, NUM_RAYS);
        rayCaster = new RayCaster(getPosition(), fieldOfView, NUM_RAYS, visionRadius, direction.angle(),
                environment::getTerrainType, this::isSameSpecies, environment.getSize());

        genome = agentData.extractGenome();
        float norm = 0;
        for (float val : genome) { norm += val * val; }
        this.genomeNormSq = norm;

        Color baseColor = SpeciesColorMapper.getBaseSpeciesColor(genome);
        this.baseHue = baseColor.getHue();
        this.baseSaturation = baseColor.getSaturation();
        updateColor();
    }

    /**
     *
     * @param other The other {@link Agent} to compare genomes with.
     * @return The Root Mean Squared proportional difference between the genes of the two {@link Agent}s.
     */
    private double compareGenomeNormalized(@NotNull Agent other) {
        // TODO: This was updated to make each gene matter equally, which makes sense for the species check,
        //  but less sense for the color. I think physical traits should probably matter more for that.
        double totalRelativeDiff = 0;
        for (int i = 0; i < this.genome.length; i++) {
            float val1 = this.genome[i];
            float val2 = other.genome[i];

            // Proportional difference formula that handles any magnitude gracefully
            double diff = (val1 - val2) / (Math.abs(val1) + Math.abs(val2) + 1e-5);
            totalRelativeDiff += diff * diff;
        }

        // Return RMS of the relative differences
        return Math.sqrt(totalRelativeDiff / this.genome.length);
    }

    /**
     * Source: Claude
     * @param other The other {@link Agent} to compare genomes with.
     * @return A `double` representing the similarity score between the genetics of the two {@link Agent}s.
     */
    private double compareGenome(@NotNull Agent other) {
        float[] g1 = this.genome;
        float[] g2 = other.genome;

        double d0 = 0, d1 = 0, d2 = 0, d3 = 0;
        int i = 0;
        for (; i <= g1.length - 4; i += 4) {
            d0 += g1[i] * g2[i];
            d1 += g1[i + 1] * g2[i + 1];
            d2 += g1[i + 2] * g2[i + 2];
            d3 += g1[i + 3] * g2[i + 3];
        }
        for (; i < g1.length; i++) d0 += g1[i] * g2[i];
        double dot = d0 + d1 + d2 + d3;

        double squaredDistance = this.genomeNormSq + other.genomeNormSq - (2 * dot);

        // Normalize by dividing by the number of genes to get RMS distance
        return Math.sqrt(Math.max(0.0, squaredDistance) / g1.length);
    }

//    private double getGenomeComparisonOld(@NotNull Agent other) {
//        Double cached = genomeComparisonCache.get(other.id);
//        if (cached != null) return cached;
//
//        double comparison = compareGenome(other);
//        genomeComparisonCache.put(other.id, comparison);
//
//        return comparison;
//    }

//    private double getGenomeComparison(@NotNull Agent other) {
//        int slot = (int) (other.id & 255);
//        if (genomeComparisonIds[slot] == other.id) {
//            return genomeComparisonValues[slot];
//        }
//        double comparison = compareGenome(other);
//        genomeComparisonIds[slot] = other.id;
//        genomeComparisonValues[slot] = comparison;
//        return comparison;
//    }

    private boolean isGenomeWithinSpeciesLimit(@NotNull Agent other) {
        double squaredDistance = 0;
        for (int geneIndex = 0; geneIndex < genome.length; geneIndex++) {
            double difference = genome[geneIndex] - other.genome[geneIndex];
            squaredDistance += difference * difference;
            if (squaredDistance >= SPECIES_MAX_SQUARED_DISTANCE) return false;
        }
        return true;
    }


    public boolean isSameSpecies(@NotNull Agent other) {
//        return getGenomeComparison(other) < SPECIES_MAX_DIFFERENCE;
        int slot = (int) (other.id & 255);
        if (genomeComparisonIds[slot] == other.id) {
            return genomeComparisonValues[slot];
        }
        boolean comparison = isGenomeWithinSpeciesLimit(other);
        genomeComparisonIds[slot] = other.id;
        genomeComparisonValues[slot] = comparison;
        return comparison;
    }

    /**
     * @return The genome the species check compares, as it is, so don't change it. Used by the stats screen to measure
     * how genetically spread out the agents are.
     */
    public float @NotNull [] getSpeciesGenome() {
        return genome;
    }

    /**
     * @return How far apart (in straight-line distance) two species genomes can be and still be the same species
     */
    public static double getSpeciesDistanceLimit() {
        return SPECIES_MAX_DISTANCE;
    }

    public void parallelStep() {
        if (!alive) return;

        movementEffort = decision.speed() * maxAcceleration;
        move(decision.turn(), movementEffort);
        changeEnergy(-getPassiveEnergyCost());

        //if (reproductionDesire > 0.6 && energy > 80) {
        if (energy > calculateCloneThreshold() && getRadius() / size > MIN_HEALTH_FOR_REPRODUCTION) {
            reproduce();
        }

        // TODO: Health regen could instead be something the NN can decide to consume energy to do.
        if (energy > HEALTH_REGENERATION_THRESHOLD * calculateCloneThreshold() && getRadius() < size) {
            // TODO: Have passive health regen speed be partially based on how low health is?
            double newRadius = getRadius() + (ThreadLocalRandom.current().nextDouble() * healthRegenSpeed); // TODO: Should this really even be random?
            setRadius(Math.min(newRadius, size));
            changeEnergy(-(HEALTH_REGEN_COST * healthRegenSpeed)); // TODO: Have the cost be based on how successful the regen was?
        }
    }

    @Override
    public void findCollisions() {
        collisions.clear();
        environment.collectCollisions(this, STILL_PRESENT, collisions, other -> isSameSpecies((Agent) other));
    }

    @Override
    public void step() {
        if (!alive) return;

        if (biteCooldown > 0) biteCooldown--;

        // in step()
        int agentInteractionsThisTick = 0;
        for (Entity entity : collisions) {
            if (entity.getRadius() <= 0) continue;
            if (!isFacing(entity)) continue;   // Agents can only eat or attack what's in front of them
            if (entity instanceof Food food) {
                if (biteCooldown <= 0) {
                    eat(food);
                    if (!alive) return;
                    biteCooldown = BITE_COOLDOWN;
                }
            } else if (entity instanceof Agent agent) {
//                if (agentInteractionsThisTick < MAX_AGENT_INTERACTIONS_PER_TICK) {
                // Only hunting another species counts, so bumping into your own kind doesn't excuse a false attack
                if (interact(agent)) agentInteractionsThisTick++;
//                }
            }
        }

        if (agentInteractionsThisTick == 0 && desiresPredation()) {
            changeEnergy(-FALSE_PREDATION_PUNISHMENT_FACTOR * getRadius());
        }

//        if (energy <= 0 || getRadius() <= 0) die();
    }

    private void move(double turnAmount, double thrustEffort) {
        double energyCostOfMoving = SPEED_COST * Math.pow(thrustEffort, EFFORT_COST_EXPONENT)
                + ENERGY_COST_OF_REFERENCE_TURN * Math.pow(Math.abs(turnAmount) / REFERENCE_TURN_DEGREES, TURN_COST_EXPONENT);
        changeEnergy(-energyCostOfMoving);

        if (!alive) return;

        double bodyVolume = (4.0 / 3.0) * Math.PI * Math.pow(getRadius(), 3);
        mass = bodyVolume * WATER_DENSITY;

        double terrainThrustModifier = calculateTerrainThrustModifier(cachedTerrain, swimSkill);
        double thrustAcceleration = thrustEffort * Math.pow(getRadius(), 2) * terrainThrustModifier / mass;
        acceleration = Math.abs(thrustAcceleration);

        double effectiveTurnAmount = turnAmount * cachedTerrain.getTurningResistance() / getRadius();
        direction = direction.turn(effectiveTurnAmount);
        currentTurnRate = effectiveTurnAmount;

        velocity = velocity.add(direction.scale(thrustAcceleration));

        // Anisotropic drag: the fluid resists sideways motion more than forward motion.
        double frontalArea = Math.PI * Math.pow(getRadius(), 2);
        double sidewaysArea = frontalArea * bodyElongation; // TODO: Is this math really right?
        double forwardDragPerSpeed = 0.5 * cachedTerrain.getFluidDensity() * calculateForwardDragCoefficient(bodyElongation) * frontalArea / mass;
        double sidewaysDragPerSpeed = 0.5 * cachedTerrain.getFluidDensity() * calculateSidewaysDragCoefficient(bodyElongation) * sidewaysArea / mass;
        double walkingDragPerSpeed = cachedTerrain.getWalkingResistance();
        forwardDragPerSpeed += walkingDragPerSpeed;

        double totalSpeed = velocity.magnitude();
        double forwardSpeed = velocity.dot(direction);
        Vector forwardVelocity = direction.scale(forwardSpeed);
        Vector sidewaysVelocity = velocity.subtract(forwardVelocity);

        double forwardSpeedAfterDrag = forwardSpeed / (1 + forwardDragPerSpeed * totalSpeed);
        forwardVelocity = direction.scale(forwardSpeedAfterDrag);
        sidewaysVelocity = sidewaysVelocity.scale(1.0 / (1 + sidewaysDragPerSpeed * totalSpeed));

        sidewaysVelocity = sidewaysVelocity.scale(1.0 - cachedTerrain.getLateralGrip());

        velocity = forwardVelocity.add(sidewaysVelocity);
        speed = forwardSpeedAfterDrag;   // Only used for display. Will be one tick behind if the bounding code fires, but that's an acceptable loss to avoid an extra sqrt each tick

        double dx = velocity.x();
        double dy = velocity.y();
        double nx = getPosition().x() + dx;
        double  ny = getPosition().y() + dy;
        if (nx < 0) {
            nx = 0;
            dx = 0;
        } else if (nx > getBounds().x()) {
            nx = getBounds().x();
            dx = 0;
        }
        if (ny < 0) {
            ny = 0;
            dy = 0;
        } else if (ny > getBounds().y()) {
            ny = getBounds().y();
            dy = 0;
        }

        if (dx != velocity.x() || dy != velocity.y()) {
            velocity = new  Vector(dx, dy);
        }

        setPosition(new Vector(nx, ny));
    }

    private void eat(@NotNull Food food) {
        double desiredFraction = (getRadius() * MAX_BITE_SIZE) / food.getRadius();
        double actualFraction = Math.min(1.0, desiredFraction);

        // The value has to be found before the bite shrinks the food. The bite is the same size whatever the agent's
        // preference is. The preference only changes how much the agent gets out of it.
        double energyGained = actualFraction * food.getValue(foodPreference);
        try {
            food.getEaten(desiredFraction);
        } catch (Exception e) {
            System.out.println(getRadius());
            throw e;
        }
        // A plant that's eaten down to nothing dies, and new ones grow wherever the soil is good (see Environment#growNewFood)
        if (food.getRadius() <= 0) environment.removeEntity(food); // TODO: Move this into getEaten()?

        if (energyGained > 0) {
            energy += energyGained;
        } else {
            setRadius(getRadius() + energyGained * 0.75); // TODO:Constant/hyperparameter
        }
    }

    /**
     * @return Whether this agent hunted {@code other}, which only happens if it wants to and {@code other} is another species
     */
    private boolean interact(Agent other) {
        if (!this.alive || !other.alive) return false;
        if (!desiresPredation() || isSameSpecies(other)) return false;

        // When both are hunting and facing each other, it is one fight, but both of their steps find it.
        // Only the one with the lower id fights it, so it isn't fought twice in one tick.
        boolean otherIsFightingBack = other.desiresPredation() && other.isFacing(this);
        if (otherIsFightingBack && this.id > other.id) return true;

        attemptPredation(other);
        return true;
    }

    /**
     * @param prey The {@link Agent} to attempt to predate upon.
     */
    private void attemptPredation(@NotNull Agent prey) {
//        if (this.parent == prey || prey.parent == this) return;  // Should be covered by the genome comparison
        if (isSameSpecies(prey)) return;

        double selfCost = getPredationCost(prey);
        double selfAttack = this.attack / prey.defense * Math.pow(this.getRadius() / prey.getRadius(), 0.5);

        double otherAttack = 0;
        if (prey.desiresPredation() && prey.isFacing(this)) {
            if (wouldThisEnergyCostKillMe(selfCost)) {
                // If the other wants to eat me, and the energy cost of attempting predation kills me,
                // the other gets the food without spending energy, since I'm already dead.
                prey.succeedPredation(this);
                die(CauseOfDeath.EATEN);
                return;
            }
            double preyCost = prey.getPredationCost(this);
            if (prey.wouldThisEnergyCostKillMe(preyCost)) {
                // If the energy cost of fighting back killed the prey,
                // I get the food for free, since the prey is already dead.
                this.succeedPredation(prey);
                prey.die(CauseOfDeath.EATEN);
                return;
            }
            prey.changeEnergy(preyCost);
            otherAttack = prey.attack / this.defense * Math.pow(prey.getRadius() / this.getRadius(), 0.5);
        }

        changeEnergy(selfCost);
        // Paying for the attack can starve the attacker, and a dead agent can't win a fight
        if (!alive) return;

        double selfHealth = this.getRadius() - otherAttack;
        double otherHealth = prey.getRadius() - selfAttack;

        if (selfHealth <= 0 && otherHealth <= 0) {
            die(CauseOfDeath.KILLED_IN_FIGHT);
            prey.die(CauseOfDeath.KILLED_IN_FIGHT);
        } else if (selfHealth <= 0) {
            if (otherHealth > 0 && prey.desiresPredation()) {
                prey.succeedPredation(this);
                die(CauseOfDeath.EATEN);
            } else {
                die(CauseOfDeath.KILLED_IN_FIGHT);
            }
        } else if (otherHealth <= 0) {
            succeedPredation(prey);
            prey.die(CauseOfDeath.EATEN);
        } else {
            this.setRadius(selfHealth);
            prey.setRadius(otherHealth);
        }
    }

    private void succeedPredation(@NotNull Agent prey) {
        if (!prey.alive) return;
//        System.out.println("Predation!");
        energy += prey.energy * PREDATION_EFFICIENCY;
        environment.countPredation();
    }

    private double getPredationCost(@NotNull Agent prey) {
        return -(PREDATION_COST_FACTOR * calculateCloneThreshold() * prey.getRadius() / getRadius() + ATTACK_COST * attack);
    }

    private void reproduce() {
        energy = Math.min(energy, calculateCloneThreshold() * SINGLE_CLONE_ENERGY_LIMIT) / 2;
        // Traits frozen for this agent's line or for the whole game stay the same
        Agent child = new Agent(getAgentData().mutate(environment.getGloballyFrozenTraits()), environment);
        if (lineage != null) child.lineage = lineage.createChild();
        child.parentReference = new WeakReference<>(this);
        mostRecentChildReference = new WeakReference<>(child);
    }


    private RayCaster.RayData @NotNull [] doRaycasts() {
        rayCaster.reset(getPosition(), this.direction);
        environment.visitEntitiesInRange(this, visionRadius, visionRadiusSquared, rayCaster.getStationaryVisitor(), rayCaster.getMobileVisitor());

        return rayCaster.getRayData(this == environment.getSelectedAgent());
    }

    /**
     * Inputs (For now): energy, health, bestFood, bestPrey, worstThreat, currentTerrain
     * Outputs (For now): speed, repDesire, predDesire, targetFood, targetPrey, runFromThreat, turn
     */
    @Contract(" -> new")
    private float @NotNull [] getInput() {
        inputBuffer[0] = (float) (energy / calculateCloneThreshold());
        inputBuffer[1] = (float) (getRadius() / size);
        inputBuffer[2] = cachedTerrain.ordinal();
        inputBuffer[3] = (float) speed;

        RayCaster.RayData[] rayData = doRaycasts();
        for (int i = 0; i < NUM_RAYS * 7; i += 7) {
            RayCaster.RayData ray = rayData[i/7];
            Entity entity = ray.entity();

            float sizeRatio = 0;
            // A ray that hits nothing goes as far as the agent can see, or stops at the edge of the world, so walls can be seen too
            float distance = (float) (ray.distance() / visionRadius);
            float attackDefenseRatio = 0;
            float defenseAttackRatio = 0;
            int entityType = 0;
            float foodType = -1;

            if (entity != null) {
                sizeRatio = (float) (entity.getRadius() / this.getRadius());

                if (entity instanceof Agent agent) {
                    attackDefenseRatio = (float) (this.attack / agent.defense);
                    defenseAttackRatio = (float) (this.defense / agent.attack);
                    entityType = 1;
                } else if (entity instanceof Food food) {
                    foodType = food.getFoodType();
                    // entityType = 0
                } else {
                    entityType = -1;
                }
            }

            inputBuffer[4 + i] = sizeRatio;
            inputBuffer[5 + i] = distance;
            inputBuffer[6 + i] = attackDefenseRatio;
            inputBuffer[7 + i] = defenseAttackRatio;
            inputBuffer[8 + i] = ray.terrain().ordinal();
            inputBuffer[9 + i] = entityType;    // TODO: Maybe make two, one for isAgent, one for isFood?
            inputBuffer[10 + i] = foodType;
        }
        return inputBuffer;
    }

    @Override
    public void getDecision() {
        float[] inputs = getInput();
        float[] output = brain.predictFast(inputs);

        double targetPrey = output[1];
        boolean desiresPredation;
        if (targetPrey > BOOLEAN_DECISION_THRESHOLD) {
            desiresPredation = true;
            priority = "HUNT";
        } else {
            desiresPredation = false;
            priority = "WANDER";
        }

        currentWanderOffset += ThreadLocalRandom.current().nextDouble(-RANDOM_WANDER_CHANGE_SPEED, RANDOM_WANDER_CHANGE_SPEED);
        currentWanderOffset = Math.clamp(currentWanderOffset, -MAX_WANDER_ANGLE, MAX_WANDER_ANGLE);

        double nnTurn = (output[2] * 2 - 1) * turnSpeed;

        jitterRequested = output[3];
        double turn = nnTurn * (1 - jitterRequested) + (currentWanderOffset * turnSpeed) * jitterRequested;
        turn = Math.clamp(turn, -turnSpeed, turnSpeed);

        this.decision = new AgentDecision(output[0] * 1.75 - 0.75, turn, desiresPredation);
    }


    @Override
    public void paint(@NotNull GraphicsContext gc, boolean drawVisionRadius) {
        updateColor();
        gc.setFill(getColor());
        gc.fillOval(x() - getRadius(), y() - getRadius(), getDiameter(), getDiameter());
        gc.strokeOval(x() - getRadius(), y() - getRadius(), getDiameter(), getDiameter());

        if (drawVisionRadius) {
            gc.setLineWidth(1);
            gc.strokeOval(x() - visionRadius, y() - visionRadius, visionRadius * 2, visionRadius * 2);
            gc.setLineWidth(3); // Reset the line width for the outlines
        }

        if (this == environment.getSelectedAgent()) {
            gc.setLineWidth(7);
            for (RayCaster.RaySnapshot ray : rayCaster.getRaySnapshots()) {
                if (ray == null) continue;
                Vector start = getPosition();
                Vector end = start.add(ray.direction().scale(ray.distance()));

                if (ray.entity() != null) {
                    // Hit an entity: draw a bright red/orange line and a yellow intersection dot
                    gc.setStroke(Color.TOMATO);
                    gc.strokeLine(start.x(), start.y(), end.x(), end.y());
                    gc.setFill(Color.YELLOW);
                    gc.fillOval(end.x() - 2, end.y() - 2, 4, 4);
                } else {
                    // Miss (max distance): draw a translucent blue/gray line
                    gc.setStroke(Color.web("#4a90e2", 0.6));
                    gc.strokeLine(start.x(), start.y(), end.x(), end.y());
                }
            }
            gc.setStroke(Color.WHITE); // Reset the stroke color for the outlines
            gc.setLineWidth(3); // Reset the line width for the outlines
        }
    }

    private void updateColor() {
        double brightness = Math.clamp(energy / calculateCloneThreshold(), 0.0, 1.0);
        setColor(Color.hsb(baseHue, baseSaturation, brightness));
    }

    protected void die(@NotNull CauseOfDeath cause) {
        if (!alive) return;
        causeOfDeath = cause;
        environment.removeEntity(this);
        alive = false;
        removeFromLineage();
    }

    /**
     * Takes this agent out of the line of most recent children, so the line only ever passes through agents that are still around.
     * If this agent was its parent's most recent child, the parent's line carries on through this agent's own most recent
     * child, which now has the parent as its parent too.
     * Two agents dying on the same tick can occasionally leave a dead agent in the line. That only means the line gets
     * cut short when that agent is garbage collected.
     */
    private void removeFromLineage() {
        Agent parent = (parentReference != null) ? parentReference.get() : null;
        if (parent == null) return;

        WeakReference<Agent> parentsMostRecentChildReference = parent.mostRecentChildReference;
        if (parentsMostRecentChildReference == null || parentsMostRecentChildReference.get() != this) return;

        WeakReference<Agent> myMostRecentChildReference = mostRecentChildReference;
        Agent myMostRecentChild = (myMostRecentChildReference != null) ? myMostRecentChildReference.get() : null;
        if (myMostRecentChild != null) myMostRecentChild.parentReference = parentReference;
        parent.mostRecentChildReference = myMostRecentChildReference;
    }


    /*
     * Getters and Setters
     */

    @Override
    public Vector getPosition() {
        return super.getPosition();
    }

    @Override
    public void setRadius(double radius) {
        double oldRadius = getRadius();
        super.setRadius(radius);
        // Outside of a fight, the only way to lose all of its health is to eat poison
        if (getRadius() <= 0) die(CauseOfDeath.POISONED); // TODO: Could this cause issues with parallel stuff?

        // The clone threshold shrinks with the agent, so losing health (being bitten or poisoned) could leave it with
        // more energy than its new threshold and make it clone straight away. What no longer fits is lost instead.
        if (getRadius() < oldRadius) energy = Math.min(energy, calculateCloneThreshold());
    }

    private Vector getBounds() {
        return environment.getSize();
    }

    private double getPassiveEnergyCost() {
        return calculatePassiveEnergyCost(getRadius(), turnSpeed, visionRadius, defense, perTickFoodPreferenceCost);
    }

    private static double calculatePassiveEnergyCost(double radius, double turnSpeed, double visionRadius, double defense,
                                                     double perTickFoodPreferenceCost) {
        return PASSIVE_LIFE_COST
                + turnSpeed * radius * PASSIVE_TURN_SPEED_COST
                + visionRadius * PASSIVE_VISION_QUALITY_COST
                + Math.pow(radius, PASSIVE_SIZE_EXPONENT) * PASSIVE_SIZE_COST * sizeDifficultyFactor
                + defense * PASSIVE_DEFENSE_COST
                + perTickFoodPreferenceCost;// / Math.pow(globalEnergyLossFactor / FINAL_GLOBAL_ENERGY_LOSS_FACTOR, 0.5);
    }

    private static double calculateFoodPreferenceCost(@NotNull Food.FoodPreference foodPreference) {
        return Math.pow(foodPreference.getTotalPreferenceAmount(), PASSIVE_FOOD_PREFERENCE_EXPONENT) * PASSIVE_FOOD_PREFERENCE_COST;
    }

    /**
     * @return How much of its thrust an agent with {@code swimSkill} keeps on {@code terrainType}. A perfect match keeps all of it.
     */
    public static double calculateTerrainThrustModifier(@NotNull TerrainType terrainType, double swimSkill) {
        return Math.pow(1.0 - Math.abs(terrainType.getSwimSkillRequired() - swimSkill), 3);   // TODO: Make the exponent a hyperparameter
    }

    /**
     * @return How long an agent's body is for its width. Better swimmers are more streamlined.
     */
    public static double calculateBodyElongation(double swimSkill) {
        return (MAX_BODY_ELONGATION - MIN_BODY_ELONGATION) * Math.pow(swimSkill, 2) + MIN_BODY_ELONGATION;
    }


    /*
     * What an agent's traits work out to, without making the agent. The Lab uses these to explain its numbers.
     */

    /**
     * @return The fastest an agent with these traits and full health can go in a straight line on {@code terrainType},
     * in pixels per tick. This is where the thrust it adds each tick in {@link #move} is matched by the drag it loses,
     * so it has to be kept in step with {@link #move}.
     */
    public static double calculateTopSpeed(@NotNull AgentData agentData, @NotNull TerrainType terrainType) {
        double radius = agentData.size();
        double mass = (4.0 / 3.0) * Math.PI * Math.pow(radius, 3) * WATER_DENSITY;
        double thrustAcceleration = agentData.maxAcceleration() * Math.pow(radius, 2)
                * calculateTerrainThrustModifier(terrainType, agentData.swimSkill()) / mass;
        if (thrustAcceleration <= 0) return 0;

        double frontalArea = Math.PI * Math.pow(radius, 2);
        double forwardDragPerSpeed = 0.5 * terrainType.getFluidDensity()
                * calculateForwardDragCoefficient(calculateBodyElongation(agentData.swimSkill())) * frontalArea / mass
                + terrainType.getWalkingResistance();
        if (forwardDragPerSpeed <= 0) return Double.POSITIVE_INFINITY;

        // Each tick the speed v becomes (v + a) / (1 + k(v + a)), which stops changing where k v^2 + k a v - a = 0
        double dragTimesThrust = forwardDragPerSpeed * thrustAcceleration;
        return (-dragTimesThrust + Math.sqrt(dragTimesThrust * dragTimesThrust + 4 * dragTimesThrust)) / (2 * forwardDragPerSpeed);
    }

    /**
     * @param thrustShare How hard the agent is pushing, from 0 (standing still) to 1 (its max acceleration)
     * @return How much energy an agent with these traits and full health uses each tick once the game is at its full
     * difficulty, not counting turning, attacking or healing
     */
    public static double estimateEnergyUsePerTick(@NotNull AgentData agentData, double thrustShare) {
        double passiveCost = calculatePassiveEnergyCost(agentData.size(), agentData.turnSpeed(), agentData.visionRadius(),
                agentData.defense(), calculateFoodPreferenceCost(agentData.foodPreference()));
        double movingCost = SPEED_COST * Math.pow(thrustShare * agentData.maxAcceleration(), EFFORT_COST_EXPONENT);
        return (passiveCost + movingCost) * FINAL_GLOBAL_ENERGY_LOSS_FACTOR;
    }

    @Contract(" -> new")
    public @NotNull AgentData getAgentData() {
        return new AgentData(
                getPosition(),
                getColor(),
                this.energy,
                this.maxAcceleration,
                this.turnSpeed,
                this.size,
                this.visionRadius,
                this.healthRegenSpeed,
                this.swimSkill,
                this.attack,
                this.defense,
                this.fieldOfView,
                this.foodPreference,
                this.brain,
                this.generation,
                this.freezes
        );
    }

    private boolean wouldThisEnergyCostKillMe(double cost) {
        return Math.abs(calculateEffectiveEnergyCost(cost)) >= energy;
    }

    private double calculateEffectiveEnergyCost(double cost) {
        return cost * globalEnergyLossFactor;
    }

    private void changeEnergy(double change) {
        energy += calculateEffectiveEnergyCost(change);
        if (energy <= 0) die(CauseOfDeath.STARVED); // TODO: Could this cause issues with parallel stuff?
    }

    /**
     * @return Whether {@code entity} is within {@link #MOUTH_HALF_ANGLE} of the way this agent is heading.
     * Agents only eat or attack what they are touching, and the part of a touching entity that is closest is straight
     * towards its center, so the angle to its center is what counts. Something the agent's center is inside of always
     * counts, since it isn't on any one side.
     */
    private boolean isFacing(@NotNull Entity entity) {
        Vector towardEntity = entity.getPosition().subtract(getPosition());
        double distanceToCenter = towardEntity.magnitude();
        if (distanceToCenter <= entity.getRadius()) return true;

        double angleToCenter = Math.acos(Math.clamp(direction.dot(towardEntity) / distanceToCenter, -1.0, 1.0));
        return angleToCenter <= MOUTH_HALF_ANGLE;
    }

    /**
     * @return The amount of energy at which an Agent with this much health will automatically clone
     */
    public static double calculateCloneThreshold(double radius) {
        return BASE_CLONE_THRESHOLD * Math.pow(radius, CLONE_THRESHOLD_EXPONENT);
    }

    /**
     * @return The amount of energy at which an Agent will automatically clone.
     * Can also be thought of as the "maximum possible energy."
     */
    public double calculateCloneThreshold() {
        return calculateCloneThreshold(getRadius());
    }

    public boolean desiresPredation() {
        return decision != null && decision.desiresPredation();
    }

    public String getPriority() {
        return priority;
    }

    @Override
    public TerrainType getTerrainType() {
        return cachedTerrain;
    }

    protected void setPosition(Vector position) {
        super.setPosition(position);
        cachedTerrain = environment.getTerrainType(this);
    }

    //    /**
//     * TODO: Make constants / hyperparameters
//     * @param numAgents
//     * @param step
//     */
//    public static void updateDifficulty(double numAgents, double step) {
//        if (step < 50000 && numAgents > MIN_NUM_AGENTS_WHILE_ANNEALING) return;
//        if (GLOBAL_ENERGY_LOSS_FACTOR < FINAL_GLOBAL_ENERGY_LOSS_FACTOR) {
//            double sizeFactor = Environment.getAverageSize() / TARGET_MEAN_RADIUS_WHILE_ANNEALING;
//            System.out.println(sizeFactor + ", " + GLOBAL_ENERGY_LOSS_ANNEALING_RATE);
//            double populationFactor = (Math.min(numAgents * sizeFactor, 5000) - MIN_NUM_AGENTS_WHILE_ANNEALING)/TARGET_NUM_AGENTS_WHILE_ANNEALING;
//            double change = (GLOBAL_ENERGY_LOSS_ANNEALING_RATE) * Math.signum(populationFactor) * Math.pow(Math.abs(populationFactor), 0.6);
//            GLOBAL_ENERGY_LOSS_FACTOR = Math.max(GLOBAL_ENERGY_LOSS_FACTOR + change, INITIAL_GELF);
//        }
//    }
    private static final double MAX_EXPECTED_AVERAGE_SIZE_WHILE_ANNEALING = 23;
    private static final double TARGET_AVERAGE_SIZE_WHILE_ANNEALING = 15;   // TODO: Make smaller? There's a lot more bugs & rodents than elephants, and this allows for some too big stuff
    private static final double SIZE_DIFFICULTY_CHANGE_SPEED = 10000 * GELF_ANNEALING_RATE;
    // TODO: Get rid of these two if we keep them at infinity
    private static final double MIN_SIZE_DIFF_FACTOR = Double.NEGATIVE_INFINITY;//0.4;
    private static final double MAX_SIZE_DIFF_FACTOR = Double.POSITIVE_INFINITY;//2;
    public static final double TARGET_SIZE_DIFFICULTY_FACTOR = 1;
    private static double sizeDifficultyFactor = TARGET_SIZE_DIFFICULTY_FACTOR;
    private static double difficultyVelocity = 0;
    private static int ticksUntilUpdateAllowed = 100;

    public static final int TICKS_PER_BLOCK = 5000;
    public static final int MAX_BLOCKS_PER_TREND = 200;   // up to 1M ticks of history
    private static final int SETTLE_BLOCKS = 20;          // 100k ticks, 1-2 cycles
    private static final double CONFIDENCE_MULTIPLIER = 2.0;
    /** Shrinking by ~10% per 100,000 ticks is tolerated; expressed per block, in log space. */
    private static final double ALLOWED_SLOPE_PER_BLOCK = Math.log(0.9) / (100_000.0 / TICKS_PER_BLOCK);
    private static final double DIFFICULTY_STEP = (FINAL_GLOBAL_ENERGY_LOSS_FACTOR - INITIAL_GELF) * 100 / TARGET_GLOBAL_ENERGY_LOSS_ANNEALING_TIME;
    private static final double DIFFICULTY_GROWTH_PER_STEP = 1.5; // 2% full-speed multiplicative step per block; tune as needed
    private static final double DIFFICULTY_BACKOFF_STEP = DIFFICULTY_STEP / 2;
    private static final double EXTINCTION_FLOOR = 200;

    private static final double POPULATION_LOW = 800;        // increases are slowest here
    private static final double POPULATION_TARGET = 3000;    // increases are at full speed from here up
    private static final double POPULATION_OVERFLOW = 5000;  // above this, always increase
    private static final double SLOWEST_INCREASE_FRACTION = 0.25;
    private static final int OVERFLOW_COOLDOWN_TICKS = TICKS_PER_BLOCK;
    private static long lastOverflowIncreaseTick = -OVERFLOW_COOLDOWN_TICKS;

    private static double increaseSpeedFraction(double population) {
        double position = (Math.log(Math.max(population, 1.0)) - Math.log(POPULATION_LOW))
                / (Math.log(POPULATION_TARGET) - Math.log(POPULATION_LOW));
        return SLOWEST_INCREASE_FRACTION + (1.0 - SLOWEST_INCREASE_FRACTION) * Math.clamp(position, 0.0, 1.0);
    }

    private static void raiseDifficulty(double speedFraction, @NotNull PopulationTrendTracker tracker) {
        double growthPerStep = 1.0 + (DIFFICULTY_GROWTH_PER_STEP - 1.0) * speedFraction;
        globalEnergyLossFactor = Math.clamp(globalEnergyLossFactor * growthPerStep,
                INITIAL_GELF, FINAL_GLOBAL_ENERGY_LOSS_FACTOR);
        tracker.markDifficultyChanged();
    }

    private static final double STABLE_SLOPE_TOLERANCE = 0.002; // adjust if flat populations need a gentler nudge
    private static final double FLAT_POPULATION_SPEED_SCALE = 0.5;

    public static void updateDifficulty(PopulationTrendTracker tracker, int population, long tick) {
        // TODO: Also take into account the size of the largest agents?
        // TODO: Base difficulty also on trying not to kill off a species?
        if (tick < 30000 && population > MIN_NUM_AGENTS_WHILE_ANNEALING) return;

        boolean finishedMainAnnealing = globalEnergyLossFactor >= FINAL_GLOBAL_ENERGY_LOSS_FACTOR;

        double sizeDifficultyChange = getSizeDifficultyChange(finishedMainAnnealing);
        sizeDifficultyFactor = Math.clamp(sizeDifficultyFactor + sizeDifficultyChange,
                MIN_SIZE_DIFF_FACTOR,
                MAX_SIZE_DIFF_FACTOR);

        boolean blockCompleted = tracker.addTick(population);

        // Overflow override: always push difficulty up when population spikes past the cap
        if (population > POPULATION_OVERFLOW && globalEnergyLossFactor < FINAL_GLOBAL_ENERGY_LOSS_FACTOR) {
            if (tick - lastOverflowIncreaseTick >= OVERFLOW_COOLDOWN_TICKS) {
                double overshootFraction = 1.0 + Math.log(population / POPULATION_OVERFLOW);
                raiseDifficulty(overshootFraction, tracker);
                lastOverflowIncreaseTick = tick;
            }
            return;
        }

        if (!blockCompleted) return;   // decide once per block
        if (globalEnergyLossFactor >= FINAL_GLOBAL_ENERGY_LOSS_FACTOR) return;

        if (tracker.getLatestBlockMean() < EXTINCTION_FLOOR) {
            changeGlobalEnergyLossFactor(-DIFFICULTY_BACKOFF_STEP, tracker);
            return;
        }

        BoundedDoubleQueue.Trend trend = tracker.getTrendSinceChange(SETTLE_BLOCKS);
        if (trend == null) return;

        double slope = trend.slopePerSample();
        double margin = CONFIDENCE_MULTIPLIER * trend.slopeStandardError();
        boolean confidentlyDeclining = slope + margin < ALLOWED_SLOPE_PER_BLOCK;

        if (confidentlyDeclining) {
            changeGlobalEnergyLossFactor(-DIFFICULTY_BACKOFF_STEP, tracker);
            return;
        }

        // Population is stable or growing: raise difficulty, slightly gentler if flat/uncertain
        double baseSpeed = increaseSpeedFraction(tracker.getLatestBlockMean());
        boolean clearlyGrowingOrAboveFloor = slope - margin > ALLOWED_SLOPE_PER_BLOCK + STABLE_SLOPE_TOLERANCE;
        double effectiveSpeed = clearlyGrowingOrAboveFloor ? baseSpeed : baseSpeed * FLAT_POPULATION_SPEED_SCALE;
        raiseDifficulty(effectiveSpeed, tracker);
    }

    private static void changeGlobalEnergyLossFactor(double change, @NotNull PopulationTrendTracker tracker) {
        globalEnergyLossFactor = Math.clamp(globalEnergyLossFactor + change,
                INITIAL_GELF, FINAL_GLOBAL_ENERGY_LOSS_FACTOR);
        tracker.markDifficultyChanged();
    }

    private static double getSizeDifficultyChange(boolean finishedMainAnnealing) {
        double sizeFactor = 0;
        if (!finishedMainAnnealing) {
            sizeFactor = (Environment.getAverageSize() - TARGET_AVERAGE_SIZE_WHILE_ANNEALING)/MAX_EXPECTED_AVERAGE_SIZE_WHILE_ANNEALING;
        }
        // Always trying to move it towards the intended value. The more progress the main difficulty makes, the less we want to rely on this.
        double correctionFactor = (TARGET_SIZE_DIFFICULTY_FACTOR - sizeDifficultyFactor) * getDifficulty();   // TODO: Should probably scale with the max/min size diff factors and/or their distance from 1.
        return (sizeFactor + correctionFactor) * SIZE_DIFFICULTY_CHANGE_SPEED;
    }

    public static double getDifficulty() {
        return (globalEnergyLossFactor - INITIAL_GELF) / (FINAL_GLOBAL_ENERGY_LOSS_FACTOR - INITIAL_GELF);
    }

//    public static void updateDifficulty(double numAgents, double step) {
//        if (step < 50000 && numAgents > MIN_NUM_AGENTS_WHILE_ANNEALING) return;
//
//        if (GLOBAL_ENERGY_LOSS_FACTOR < FINAL_GLOBAL_ENERGY_LOSS_FACTOR) {
//            double sizeFactor = Environment.getAverageSize() / TARGET_MEAN_RADIUS_WHILE_ANNEALING;
//            double populationFactor = (Math.min(numAgents, 50000) - MIN_NUM_AGENTS_WHILE_ANNEALING) / TARGET_NUM_AGENTS_WHILE_ANNEALING;
//
//            // 1. Your target instantaneous change based on current population
//            double targetChange = GLOBAL_ENERGY_LOSS_ANNEALING_RATE
//                    * Math.signum(populationFactor)
//                    * Math.pow(Math.abs(populationFactor), 0.6)
//                    * sizeFactor;
//
//            // 2. MOMENTUM / SMOOTHING COMPONENT (Exponential Moving Average / Low-Pass Filter)
//            // Adjust 'smoothingAlpha' to tune how sluggish or responsive it is:
//            // - 0.005 to 0.02 = Very heavy momentum, ultra-smooth, filters out all population jitter.
//            // - 0.05 to 0.1 = Faster response, but still dampens sudden spikes.
//            double smoothingAlpha = 0.02;
//            difficultyVelocity = (1.0 - smoothingAlpha) * difficultyVelocity + smoothingAlpha * targetChange;
//
//            // 3. Apply the smoothed velocity (allowing it to move both forward and backward smoothly)
//            GLOBAL_ENERGY_LOSS_FACTOR = Math.clamp(
//                    GLOBAL_ENERGY_LOSS_FACTOR + difficultyVelocity,
//                    INITIAL_GELF,
//                    FINAL_GLOBAL_ENERGY_LOSS_FACTOR
//            );
//        }
//    }
//    public static void updateDifficulty(double numAgents, double step) {
//        // TODO: Also take into account the size of the largest agents?
//        // TODO: INSTEAD OF HAVING A TARGET POPULATION, JUST WAIT UNTIL THE POPULATION STABELIZES, THEN INCREASE DIFFICULTY, WAIT UNTIL IT STABELIZES, ETC.
//        // TODO: Base difficulty also on trying not to kill off a species
//        if (step < 50000 && numAgents > MIN_NUM_AGENTS_WHILE_ANNEALING) return;
//
//        double sizeSizeFactor = (Environment.getAverageSize() - TARGET_AVERAGE_SIZE_WHILE_ANNEALING)/MAX_EXPECTED_AVERAGE_SIZE_WHILE_ANNEALING;
//        // Always trying to move it towards the intended value
//        double sizeDifficultyDisplacement = 1 - sizeDifficultyFactor;   // TODO: Should probably scale with the max/min size diff factors and/or their distance from 1.
//        double sizeDifficultyChange = (sizeSizeFactor + sizeDifficultyDisplacement * 0.1) * SIZE_DIFFICULTY_CHANGE_SPEED;
//        sizeDifficultyFactor = Math.clamp(sizeDifficultyFactor + sizeDifficultyChange,
//                MIN_SIZE_DIFF_FACTOR,
//                MAX_SIZE_DIFF_FACTOR);
//
//        if (globalEnergyLossFactor < FINAL_GLOBAL_ENERGY_LOSS_FACTOR) {
//            double sizeFactor = Environment.getAverageSize() / TARGET_MEAN_RADIUS_WHILE_ANNEALING;
//
//            double populationFactor = (Math.min(numAgents/* * sizeFactor*/, 5000) - MIN_NUM_AGENTS_WHILE_ANNEALING)/TARGET_NUM_AGENTS_WHILE_ANNEALING;
//
//            // 1. Your target instantaneous change based on current population
//            double targetChange = GELF_ANNEALING_RATE
//                    * Math.signum(populationFactor)
//                    * Math.pow(Math.abs(populationFactor), 0.6);
//
//            // TODO: Remove momentum completely? Totally did the opposite of what it was supposed to do
//            // 2. MOMENTUM / SMOOTHING COMPONENT (Exponential Moving Average / Low-Pass Filter)
//            // Adjust 'smoothingAlpha' to tune how sluggish or responsive it is:
//            // - 0.005 to 0.02 = Very heavy momentum, ultra-smooth, filters out all population jitter.
//            // - 0.05 to 0.1 = Faster response, but still dampens sudden spikes.
//            double smoothingAlpha = 0.1;
//            difficultyVelocity = targetChange;//(1.0 - smoothingAlpha) * difficultyVelocity + smoothingAlpha * targetChange;
//
//            // 3. Apply the smoothed velocity (allowing it to move both forward and backward smoothly)
//            globalEnergyLossFactor = Math.clamp(
//                    globalEnergyLossFactor + difficultyVelocity,
//                    INITIAL_GELF,
//                    FINAL_GLOBAL_ENERGY_LOSS_FACTOR
//            );
//        }
//    }

    public double getJitterRequested() {
        return jitterRequested;
    }

    public double getMass() {
        return mass;
    }

    public double getSpeed() {
        return speed;
    }

    public double getMovementEffort() {
        return movementEffort;
    }

    public double getAcceleration() {
        return acceleration;
    }

    /**
     * @return How far the agent turned last tick, in degrees. Positive and negative are opposite directions.
     */
    public double getTurnRate() {
        return currentTurnRate;
    }

    /**
     * @return Which way the agent is facing, in radians, measured the same way as {@link Vector#angle()}
     */
    public double getHeadingAngle() {
        return direction.angle();
    }

    /**
     * @return Which way and how hard the agent's random wander is pulling it right now, from -1 (as hard as it can
     * to one side) to 1 (as hard as it can to the other). Positive turns the same way as a positive turn in
     * {@link #move}. Only used for display.
     */
    public double getWanderPull() {
        return currentWanderOffset / MAX_WANDER_ANGLE;
    }

    /**
     * @return How far the agent is asking to turn this tick, from -1 (as hard as it can one way) to 1 (as hard as it can
     * the other), which is its brain's turn and its random wander blended together. Positive turns the same way as a
     * positive wander pull. Only used for display.
     */
    public double getRequestedTurnFraction() {
        return (turnSpeed > 0) ? Math.clamp(decision.turn() / turnSpeed, -1.0, 1.0) : 0;
    }

    public static double getSizeDifficulty() {
        return sizeDifficultyFactor;
    }

    public static void setSizeDifficulty(double sizeDifficultyFactor) {
        Agent.sizeDifficultyFactor = sizeDifficultyFactor;
    }

    /**
     * Puts the difficulty back to where a brand new game starts.
     * The difficulty is static, so without this a second game would begin at the difficulty the last one ended on.
     */
    public static void resetDifficulty() {
        globalEnergyLossFactor = INITIAL_GELF;
        sizeDifficultyFactor = TARGET_SIZE_DIFFICULTY_FACTOR;
        lastOverflowIncreaseTick = -OVERFLOW_COOLDOWN_TICKS;
    }

    public static double getGlobalEnergyLossFactor() {
        return globalEnergyLossFactor;
    }

    public static void setGlobalEnergyLossFactor(double globalEnergyLossFactor) {
        Agent.globalEnergyLossFactor = globalEnergyLossFactor;
    }

    /**
     * @return How many inputs the agents' brains take. Saves made with a different number can't be loaded.
     */
    public static int getExpectedBrainInputCount() {
        return NUM_INPUTS;
    }

    public boolean isAlive() {
        return alive;
    }

    /*
     * PLAYER ACTIONS
     * These change the agent on the player's say-so. Like killByPlayer, they must be called by the simulation thread
     * while it runs (see Environment#callOnSimulationThread).
     */

    /**
     * Fills the agent up to {@link #ENERGY_FRACTION_AFTER_FEEDING} of the energy it needs to reproduce, so feeding
     * it doesn't make it reproduce straight away. An agent that already has more keeps what it has.
     */
    public void feedByPlayer() {
        if (!alive) return;
        energy = Math.max(energy, calculateCloneThreshold() * ENERGY_FRACTION_AFTER_FEEDING);
        updateColor();
    }

    /**
     * Brings the agent's health back up to its full size.
     */
    public void healByPlayer() {
        if (!alive) return;
        setRadius(size);
    }

    /**
     * Makes the agent reproduce right now, the same way it does on its own: it splits its energy with a mutated child.
     */
    public void reproduceByPlayer() {
        if (!alive) return;
        reproduce();
    }

    /**
     * Picks the agent up and puts it down at {@code position}, standing still. Positions outside the world are moved
     * to its edge.
     */
    public void moveByPlayer(@NotNull Vector position) {
        if (!alive) return;
        velocity = Vector.ZERO;
        speed = 0;
        setPosition(new Vector(Math.clamp(position.x(), 0, getBounds().x()), Math.clamp(position.y(), 0, getBounds().y())));
    }

    /**
     * Takes the agent out of the world because the player has replaced it with an edited copy of itself.
     */
    public void removeAfterEditing() {
        die(CauseOfDeath.REPLACED_BY_EDITED_COPY);
    }

    /**
     * Kills the agent on the player's say-so. Like any other death, it is removed from the world at the start of the next step,
     * so while the simulation runs this has to be called by the simulation thread (see {@link Environment#killAgent}).
     */
    public void killByPlayer() {
        die(CauseOfDeath.KILLED_BY_PLAYER);
    }

    /**
     * @return How many ticks until the agent can bite again, or 0 if it can bite now. Only used for display.
     */
    public int getBiteCooldownTicks() {
        return biteCooldown;
    }

    /**
     * @return The newest agent that is still alive in the line that follows this agent's most recent child, then that
     * child's most recent child, and so on, or {@code null} if there is none. Lineages aren't saved, so agents from
     * before a save was loaded don't know their descendants.
     */
    public @Nullable Agent findMostRecentLivingDescendant() {
        Agent mostRecentLivingDescendant = null;
        WeakReference<Agent> descendantReference = mostRecentChildReference;
        while (descendantReference != null) {
            Agent descendant = descendantReference.get();
            if (descendant == null) break;
            if (descendant.alive) mostRecentLivingDescendant = descendant;
            descendantReference = descendant.mostRecentChildReference;
        }
        return mostRecentLivingDescendant;
    }

    /**
     * @return How the agent died, or {@code null} if it is still alive
     */
    public @Nullable CauseOfDeath getCauseOfDeath() {
        return causeOfDeath;
    }

    public int getGeneration() {
        return generation;
    }

    /**
     * @return How much of its maximum energy the agent has, from 0 (about to starve) to 1 (about to reproduce)
     */
    public double getEnergyFraction() {
        return energy / calculateCloneThreshold();
    }

    /**
     * @return How many simulation ticks have passed since this agent was born
     */
    public int getAgeInTicks() {
        return environment.getCurrentTick() - birthTick;
    }

    /**
     * @return Everything about this agent that has to be saved: its {@link AgentData} plus the state that
     * {@code AgentData} doesn't hold (current health, heading, velocity, speed, wander offset and birth tick).
     */
    public @NotNull AgentState captureState() {
        return new AgentState(getAgentData(), getRadius(), direction, velocity, speed, currentWanderOffset, birthTick, lineage);
    }

    /**
     * Creates an agent that continues exactly where {@code state} left off. Unlike the public constructor,
     * the position isn't jittered, and the agent keeps its health, heading and velocity.
     */
    public static @NotNull Agent restore(@NotNull AgentState state, @NotNull Environment env) {
        Agent agent = new Agent(state.data(), env, state.data().position());
        agent.restoreMovementState(state);
        if (state.lineage() != null && !agent.freezes.isEmpty()) agent.lineage = state.lineage();
        return agent;
    }


    /*
     * Freezes:
     */

    public @NotNull List<TraitFreeze> getFreezes() {
        return freezes;
    }

    /**
     * @return Everything frozen for this agent: by its own freezes, and for the whole game
     */
    public @NotNull FrozenTraits getFrozenTraits() {
        return FrozenTraits.unionOf(freezes).union(environment.getGloballyFrozenTraits());
    }

    /**
     * @return What is frozen for every agent in the game, on top of this agent's own freezes
     */
    public @NotNull FrozenTraits getGloballyFrozenTraits() {
        return environment.getGloballyFrozenTraits();
    }

    /**
     * @return Where this agent is in its family tree, or {@code null} if it has no freezes
     */
    public @Nullable Lineage getLineage() {
        return lineage;
    }

    /**
     * Puts a freeze on this agent, which its children will have too. An agent can have any number of freezes. Must be
     * called on the simulation thread while it runs.
     */
    public void addFreeze(@NotNull TraitFreeze freeze) {
        for (TraitFreeze existingFreeze : freezes) {
            if (existingFreeze.id() == freeze.id()) return;
        }
        List<TraitFreeze> newFreezes = new ArrayList<>(freezes);
        newFreezes.add(freeze);
        freezes = List.copyOf(newFreezes);
        if (lineage == null) lineage = Lineage.createRoot();
    }

    /**
     * Takes away the freeze with this id, if the agent has it. Children it has from now on won't have it either.
     * Must be called on the simulation thread while it runs.
     *
     * @return Whether it had the freeze
     */
    public boolean removeFreeze(long freezeId) {
        List<TraitFreeze> newFreezes = new ArrayList<>(freezes);
        boolean removed = newFreezes.removeIf(freeze -> freeze.id() == freezeId);
        if (!removed) return false;
        freezes = List.copyOf(newFreezes);
        if (freezes.isEmpty()) lineage = null;
        return true;
    }

    /**
     * Makes this agent part of {@code other}'s family tree as if it were its child, for copies of an agent the player
     * makes, so lifting a freeze from the agent and its descendants covers them too. Must be called on the simulation
     * thread while it runs.
     */
    public void joinLineageAsChildOf(@NotNull Agent other) {
        if (other.lineage != null && !freezes.isEmpty()) lineage = other.lineage.createChild();
    }

    private void restoreMovementState(@NotNull AgentState state) {
        setRadius(Math.min(state.health(), size));
        direction = state.direction();
        velocity = state.velocity();
        speed = state.speed();
        currentWanderOffset = state.wanderOffset();
        birthTick = state.birthTick();
        updateColor();
    }

    public double getVisionRadius() {
        return visionRadius;
    }

    public double getFieldOfView() {
        return fieldOfView;
    }

    public double getFoodPrefConcentration() {
        return foodPreference.calculatePreferenceConcentration();
    }

    public double getAttack() {
        return attack;
    }

    public double getDefense() {
        return defense;
    }

    public double getSwimSkill() {
        return swimSkill;
    }
}