package edu.msoe.envsim.utilities.apputils;

import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.other.Vector;
import edu.msoe.envsim.utilities.simutils.AgentData;
import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyKnob;
import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyOptions;
import edu.msoe.envsim.utilities.apputils.stats.StatsHistory;
import edu.msoe.envsim.utilities.simutils.TerrainGrid;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import edu.msoe.envsim.utilities.simutils.freezing.Lineage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Everything needed to bring a game back exactly as it was: the terrain, every food and living agent
 * (including their movement state), the tick counter, the difficulty, and the camera.
 * <p>
 * A snapshot is plain data. It is captured from an {@code Environment} (quick, under the simulation lock),
 * can then be written to disk on any thread, and can be read from disk on any thread before being applied.
 * </p>
 * <p>
 * <b>File layout</b> (all values big-endian, via {@link DataOutputStream}):
 * </p>
 * <ol>
 *     <li>{@link Header}, which is small enough to read on its own to list saves without loading them</li>
 *     <li>Terrain types: the game's terrain types (see {@link TerrainType#writeListTo}, version 11 and later). Older saves
 *         were played with the built-in terrain types.</li>
 *     <li>Terrain: one byte per tile holding its {@link TerrainType}'s place in the terrain types, in {@code terrainData[x][y]} order</li>
 *     <li>Food types: how many, then each one (version 10 and later). Older saves were played with the built-in foods.
 *         Version 10 gave each food a weight for each built-in terrain type, and later versions name the terrain types by id.</li>
 *     <li>Food: {@link Header#foodCount()} entries</li>
 *     <li>Freezes (version 13 and later): how many lineages, then each one's parent (by its place in the list, or -1),
 *         and then the traits frozen for the whole game</li>
 *     <li>Agents: {@link Header#agentCount()} entries, each an {@link AgentData} followed by its movement state, birth
 *         tick, and (version 13 and later) its lineage's place in the list, or -1</li>
 *     <li>Stats: the {@link StatsHistory} the stats screen draws (with food counts from version 6, genetic spread from version 7, trait ranges from version 9 and swim skill from version 12)</li>
 *     <li>Difficulty knobs: how many, then each knob's name and value</li>
 *     <li>Fertility: the seed of the ground, then the number of tiles (or -1 for no soil) and one float of soil per tile (version 4 and later)</li>
 *     <li>Difficulty options: how the player wants the difficulty to behave (version 14 and later). Older saves have the default ones.</li>
 *     <li>Whether crowding hurts agents (version 15 and later). It never does in older saves.</li>
 * </ol>
 * <p>
 * Bump {@link #FORMAT_VERSION} whenever the layout changes. Versions from {@link #MIN_SUPPORTED_FORMAT_VERSION} up can still
 * be read, and any other file is rejected with a clear message instead of being misread.
 * </p>
 *
 * @param header          Summary values, also written at the very start of the file
 * @param terrainTypes    The terrain types the game is played with. The terrain refers to them by their place in this list.
 * @param terrainOrdinals One byte per terrain tile
 * @param foodTypes       The foods the game is played with. Food and agents' preferences refer to them by their place in this list.
 * @param foods           Every piece of food
 * @param agents          Every living agent
 * @param stats           The history behind the stats screen's charts
 * @param difficultyKnobValues The value of every {@link DifficultyKnob}, by the knob's name
 * @param fertility       The ground's seed and how used up the soil is. Kept out of the {@link Header} because it is big,
 *                        and the header is read on its own to list saves.
 * @param globallyFrozenTraits Traits frozen for every agent in the game
 * @param difficultyOptions How the player wants the difficulty to behave
 * @param crowdingHurts   Whether agents in too tight a crowd get crushed
 */
public record GameSnapshot(@NotNull Header header, @NotNull List<TerrainType> terrainTypes, byte @NotNull [] terrainOrdinals,
                           @NotNull List<Food.FoodType> foodTypes,
                           @NotNull List<FoodState> foods, @NotNull List<AgentState> agents,
                           @NotNull StatsHistory stats, @NotNull Map<String, Double> difficultyKnobValues,
                           @NotNull FertilityState fertility, @NotNull FrozenTraits globallyFrozenTraits,
                           @NotNull DifficultyOptions difficultyOptions, boolean crowdingHurts) {
    public static final int FORMAT_VERSION = 16;
    /** Saves older than this are no longer read. Versions 1 and 2 had no difficulty knobs, and keeping their layouts around isn't worth it. */
    public static final int MIN_SUPPORTED_FORMAT_VERSION = 3;
    /** Older saves don't have the ground's seed or soil, so they get a new random seed and soil that hasn't been used up. */
    private static final int FIRST_FORMAT_VERSION_WITH_FERTILITY = 4;
    /** Older saves wrote their agents' food preferences without a count; {@link AgentData#readFrom(DataInputStream, int, List, List)} reads those. */
    private static final int FIRST_FORMAT_VERSION_WITH_SIZED_FOOD_PREFERENCES = 5;
    /** Older saves' stats samples don't have a food count, so the food chart has a gap where they are. */
    private static final int FIRST_FORMAT_VERSION_WITH_FOOD_COUNT_STATS = 6;
    /** Older saves' stats samples don't have a genetic spread, so the genome space chart has a gap where they are. */
    private static final int FIRST_FORMAT_VERSION_WITH_GENOME_SPREAD_STATS = 7;
    /** Older saves' stats samples don't have the smallest and largest value of each trait, so the charts' ranges have a gap where they are. */
    private static final int FIRST_FORMAT_VERSION_WITH_TRAIT_RANGE_STATS = 9;
    /** Older saves don't have their own food types, since they were all played with the built-in foods. */
    private static final int FIRST_FORMAT_VERSION_WITH_FOOD_TYPES = 10;
    /** Saves before this were played with the built-in terrain types, and their foods' terrain weights were in built-in order */
    private static final int FIRST_FORMAT_VERSION_WITH_TERRAIN_TYPES = 11;
    /** Older saves' stats samples don't have the swim skill, so the swim skill chart has a gap where they are. */
    private static final int FIRST_FORMAT_VERSION_WITH_SWIM_STATS = 12;
    /** Older saves' agents have no freezes, and there was nothing frozen for the whole game */
    private static final int FIRST_FORMAT_VERSION_WITH_FREEZES = 13;
    /** Older saves were played before the difficulty had options */
    private static final int FIRST_FORMAT_VERSION_WITH_DIFFICULTY_OPTIONS = 14;
    /** Older saves have agents packed far too tightly to survive it, so crowding stays harmless in them until the player turns it on */
    private static final int FIRST_FORMAT_VERSION_WITH_CROWDING = 15;
    /** Older saves don't know how big the view was, so their camera only makes sense in a window of the same size, and they show the whole world instead */
    private static final int FIRST_FORMAT_VERSION_WITH_VIEW_SIZE = 16;
    /** More lineages than this means the save is corrupt */
    private static final int MAX_LINEAGE_COUNT = 100_000_000;
    /** More food types than this means the save is corrupt */
    private static final int MAX_FOOD_TYPE_COUNT = 10_000;
    /** Older saves wrote a regrowth timer for every plant. A plant that is eaten is removed now, so newer saves don't have one. */
    private static final int FIRST_FORMAT_VERSION_WITHOUT_FOOD_REGROWTH_TIMER = 8;

    /** Spells "ENVS". Lets us reject files that aren't saves at all. */
    private static final int MAGIC_NUMBER = 0x454E5653;
    private static final int WRITE_BUFFER_BYTES = 1 << 16;
    private static final int MAX_TERRAIN_TILES = 100_000_000;
    private static final int MAX_INITIAL_LIST_CAPACITY = 1_000_000;
    private static final int MAX_DIFFICULTY_KNOB_COUNT = 1_000;

    /**
     * @param formatVersion       Which version of the file layout this is
     * @param savedAtEpochMillis  When the game was captured
     * @param worldWidth          World width in world units. A save only loads into a world of the same size.
     * @param worldHeight         World height in world units
     * @param terrainWidth        Number of terrain tiles along x
     * @param terrainHeight       Number of terrain tiles along y
     * @param brainInputCount     How many inputs the agents' brains take. A save only loads if this matches the current build.
     * @param tick                The simulation tick the game was on
     * @param energyLossFactor    The global energy loss factor, which is the difficulty
     * @param cameraScale         Camera zoom
     * @param cameraTranslateX    Camera x offset in screen pixels
     * @param cameraTranslateY    Camera y offset in screen pixels
     * @param cameraViewWidth     How wide the view of the world was, in screen pixels, or {@code NaN} in saves from before version 16
     * @param cameraViewHeight    How high the view of the world was, in screen pixels, or {@code NaN} in saves from before version 16
     * @param agentCount          Number of {@link AgentState}s in the file
     * @param foodCount           Number of {@link FoodState}s in the file
     */
    public record Header(int formatVersion, long savedAtEpochMillis, int worldWidth, int worldHeight,
                         int terrainWidth, int terrainHeight, int brainInputCount, int tick, double energyLossFactor,
                         double cameraScale, double cameraTranslateX, double cameraTranslateY,
                         double cameraViewWidth, double cameraViewHeight, int agentCount, int foodCount) {
    }

    /**
     * @param foodTypeIndex Which food type this is (its place in the snapshot's food types)
     */
    public record FoodState(double x, double y, double maxSize, double radius, int foodTypeIndex) {
    }

    /**
     * @param data       The agent's genes, brain, energy and position
     * @param health     The agent's current radius, which {@link AgentData} doesn't hold
     * @param direction  The way the agent is facing, as a unit vector
     * @param velocity   The agent's current velocity
     * @param speed      The agent's current speed
     * @param wanderOffset The agent's current random-wander offset
     * @param birthTick  The simulation tick the agent was born on, which is what its age is counted from
     * @param lineage    Where the agent is in its family tree, which only agents with a freeze have (see {@link Lineage})
     */
    public record AgentState(@NotNull AgentData data, double health, @NotNull Vector direction,
                             @NotNull Vector velocity, double speed, double wanderOffset, int birthTick,
                             @Nullable Lineage lineage) {
    }

    /**
     * @param seed          Decides the naturally rich and poor areas of the ground, so it has to be saved to get the same ground back
     * @param soilFertility How fertile every tile is right now, one value per terrain tile in the same order as the terrain,
     *                      or {@code null} to start with soil that hasn't been used up yet
     */
    public record FertilityState(long seed, float @Nullable [] soilFertility) {
    }


    /*
     * Writing:
     */

    /**
     * Writes {@code snapshot} to {@code file}. The data goes to a temporary file first and replaces the real one
     * only once everything has been written, so a failure part way through can't destroy an existing save.
     */
    public static void write(@NotNull GameSnapshot snapshot, @NotNull File file) throws IOException {
        Header header = snapshot.header();
        if (header.agentCount() != snapshot.agents().size() || header.foodCount() != snapshot.foods().size()) {
            throw new IllegalArgumentException("Snapshot header counts don't match its contents.");
        }
        if (header.terrainWidth() * header.terrainHeight() != snapshot.terrainOrdinals().length) {
            throw new IllegalArgumentException("Snapshot terrain size doesn't match its header.");
        }
        float[] soilFertility = snapshot.fertility().soilFertility();
        if (soilFertility != null && soilFertility.length != snapshot.terrainOrdinals().length) {
            throw new IllegalArgumentException("Snapshot soil size doesn't match its terrain.");
        }

        File directory = file.getAbsoluteFile().getParentFile();
        if (directory != null) {
            Files.createDirectories(directory.toPath());
        }

        Path temporaryPath = Path.of(file.getPath() + ".tmp");
        try {
            try (DataOutputStream out = new DataOutputStream(
                    new BufferedOutputStream(Files.newOutputStream(temporaryPath), WRITE_BUFFER_BYTES))) {
                writeHeader(out, header);
                TerrainType.writeListTo(out, snapshot.terrainTypes());
                out.write(snapshot.terrainOrdinals());

                out.writeInt(snapshot.foodTypes().size());
                for (Food.FoodType foodType : snapshot.foodTypes()) {
                    foodType.writeTo(out);
                }

                for (FoodState food : snapshot.foods()) {
                    out.writeDouble(food.x());
                    out.writeDouble(food.y());
                    out.writeDouble(food.maxSize());
                    out.writeDouble(food.radius());
                    out.writeInt(food.foodTypeIndex());
                }

                // Every lineage the agents are part of, parents before children, so the family trees can be put back
                List<Lineage> lineages = collectLineages(snapshot.agents());
                Map<Lineage, Integer> lineageIndices = new IdentityHashMap<>();
                out.writeInt(lineages.size());
                for (Lineage lineage : lineages) {
                    Lineage parent = lineage.getParent();
                    out.writeInt(parent == null ? -1 : lineageIndices.get(parent));
                    lineageIndices.put(lineage, lineageIndices.size());
                }
                snapshot.globallyFrozenTraits().writeTo(out);

                for (AgentState agent : snapshot.agents()) {
                    agent.data().writeTo(out);
                    out.writeDouble(agent.health());
                    out.writeDouble(agent.direction().x());
                    out.writeDouble(agent.direction().y());
                    out.writeDouble(agent.velocity().x());
                    out.writeDouble(agent.velocity().y());
                    out.writeDouble(agent.speed());
                    out.writeDouble(agent.wanderOffset());
                    out.writeInt(agent.birthTick());
                    out.writeInt(agent.lineage() == null ? -1 : lineageIndices.get(agent.lineage()));
                }

                snapshot.stats().writeTo(out);

                out.writeInt(snapshot.difficultyKnobValues().size());
                for (Map.Entry<String, Double> knobValue : snapshot.difficultyKnobValues().entrySet()) {
                    out.writeUTF(knobValue.getKey());
                    out.writeDouble(knobValue.getValue());
                }

                out.writeLong(snapshot.fertility().seed());
                out.writeInt(soilFertility == null ? -1 : soilFertility.length);
                if (soilFertility != null) {
                    for (float tileSoilFertility : soilFertility) {
                        out.writeFloat(tileSoilFertility);
                    }
                }

                snapshot.difficultyOptions().writeTo(out);
                out.writeBoolean(snapshot.crowdingHurts());
            }
            Files.move(temporaryPath, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException exception) {
            Files.deleteIfExists(temporaryPath);
            throw exception;
        }
    }

    private static void writeHeader(@NotNull DataOutputStream out, @NotNull Header header) throws IOException {
        out.writeInt(MAGIC_NUMBER);
        out.writeInt(header.formatVersion());
        out.writeLong(header.savedAtEpochMillis());
        out.writeInt(header.worldWidth());
        out.writeInt(header.worldHeight());
        out.writeInt(header.terrainWidth());
        out.writeInt(header.terrainHeight());
        out.writeInt(header.brainInputCount());
        out.writeInt(header.tick());
        out.writeDouble(header.energyLossFactor());
        out.writeDouble(header.cameraScale());
        out.writeDouble(header.cameraTranslateX());
        out.writeDouble(header.cameraTranslateY());
        out.writeDouble(header.cameraViewWidth());
        out.writeDouble(header.cameraViewHeight());
        out.writeInt(header.agentCount());
        out.writeInt(header.foodCount());
    }


    /*
     * Reading:
     */

    /**
     * Reads only the header, which is fast. Use it to list saves and check whether they can be loaded.
     *
     * @throws IOException if the file isn't a readable save of a supported version
     */
    public static @NotNull Header readHeader(@NotNull File file) throws IOException {
        try (DataInputStream in = openForReading(file)) {
            return readHeader(in);
        }
    }

    /**
     * Reads just enough of a save to draw a small picture of its terrain. Safe to call on a background thread.
     *
     * @return The same as {@link TerrainGrid#loadThumbnailPixels}
     */
    public static int @Nullable [] loadThumbnailPixels(@NotNull File file, int thumbnailWidth, int thumbnailHeight) {
        try (FileChannel channel = FileChannel.open(file.toPath(), StandardOpenOption.READ)) {
            // Not buffered, so the channel's position is exactly where the terrain starts
            DataInputStream in = new DataInputStream(Channels.newInputStream(channel));
            Header header = readHeader(in);
            List<TerrainType> terrainTypes = (header.formatVersion() >= FIRST_FORMAT_VERSION_WITH_TERRAIN_TYPES)
                    ? TerrainType.readListFrom(in) : TerrainType.BUILT_IN_TERRAIN_TYPES;
            int[] colorByOrdinal = terrainTypes.stream().mapToInt(TerrainType::getArgbColor).toArray();
            return TerrainGrid.readThumbnailPixels(channel, header.terrainWidth(), header.terrainHeight(), false, colorByOrdinal,
                    thumbnailWidth, thumbnailHeight);
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    /**
     * Reads a whole save. Nothing in the game is touched, so this is safe to call on a background thread.
     *
     * @param expectedBrainInputCount The brain input count of the running build; saves with a different one are rejected
     * @throws IOException if the file is corrupt, from another version, or from a build with different brains
     */
    public static @NotNull GameSnapshot read(@NotNull File file, int expectedBrainInputCount) throws IOException {
        try (DataInputStream in = openForReading(file)) {
            Header header = readHeader(in);
            if (header.brainInputCount() != expectedBrainInputCount) {
                throw new IOException("This save was made with a different agent brain size ("
                        + header.brainInputCount() + " inputs, but this build uses " + expectedBrainInputCount + ").");
            }

            boolean hasTerrainTypes = header.formatVersion() >= FIRST_FORMAT_VERSION_WITH_TERRAIN_TYPES;
            List<TerrainType> terrainTypes = hasTerrainTypes ? TerrainType.readListFrom(in) : TerrainType.BUILT_IN_TERRAIN_TYPES;
            byte[] terrainOrdinals = readTerrain(in, header, terrainTypes.size());

            List<Food.FoodType> foodTypes = (header.formatVersion() >= FIRST_FORMAT_VERSION_WITH_FOOD_TYPES)
                    ? readFoodTypes(in, hasTerrainTypes) : Food.BUILT_IN_FOOD_TYPES;

            List<FoodState> foods = new ArrayList<>(Math.min(header.foodCount(), MAX_INITIAL_LIST_CAPACITY));
            int foodTypeCount = foodTypes.size();
            for (int foodIndex = 0; foodIndex < header.foodCount(); foodIndex++) {
                double x = in.readDouble();
                double y = in.readDouble();
                double maxSize = in.readDouble();
                double radius = in.readDouble();
                int foodTypeIndex = in.readInt();
                if (header.formatVersion() < FIRST_FORMAT_VERSION_WITHOUT_FOOD_REGROWTH_TIMER) {
                    in.readInt();   // The regrowth timer, which nothing uses anymore
                }
                if (foodTypeIndex < 0 || foodTypeIndex >= foodTypeCount) {
                    throw new IOException("Corrupt save file: unknown food type " + foodTypeIndex + ".");
                }
                foods.add(new FoodState(x, y, maxSize, radius, foodTypeIndex));
            }

            boolean hasFreezes = header.formatVersion() >= FIRST_FORMAT_VERSION_WITH_FREEZES;
            List<Lineage> lineages = hasFreezes ? readLineages(in) : List.of();
            FrozenTraits globallyFrozenTraits = hasFreezes ? FrozenTraits.readFrom(in, null) : FrozenTraits.NONE;

            List<AgentState> agents = new ArrayList<>(Math.min(header.agentCount(), MAX_INITIAL_LIST_CAPACITY));
            // The agents were written in the layout of agent files of the same time, which got freezes at the same time
            int agentFormatVersion = hasFreezes ? AgentData.FIRST_FORMAT_VERSION_WITH_FREEZES
                    : (header.formatVersion() >= FIRST_FORMAT_VERSION_WITH_SIZED_FOOD_PREFERENCES) ? AgentData.FIRST_FORMAT_VERSION_WITH_FOOD_NAMES : 1;
            for (int agentIndex = 0; agentIndex < header.agentCount(); agentIndex++) {
                // The agents' preferences are in the order of the save's own food types
                AgentData data = AgentData.readFrom(in, agentFormatVersion, null, foodTypes);
                double health = in.readDouble();
                Vector direction = new Vector(in.readDouble(), in.readDouble());
                Vector velocity = new Vector(in.readDouble(), in.readDouble());
                double speed = in.readDouble();
                double wanderOffset = in.readDouble();
                int birthTick = in.readInt();
                Lineage lineage = null;
                if (hasFreezes) {
                    int lineageIndex = in.readInt();
                    if (lineageIndex < -1 || lineageIndex >= lineages.size()) throw new IOException("Corrupt save file: unknown lineage.");
                    if (lineageIndex >= 0) lineage = lineages.get(lineageIndex);
                }
                agents.add(new AgentState(data, health, direction, velocity, speed, wanderOffset, birthTick, lineage));
            }

            StatsHistory stats = StatsHistory.readFrom(in, header.formatVersion() >= FIRST_FORMAT_VERSION_WITH_FOOD_COUNT_STATS,
                    header.formatVersion() >= FIRST_FORMAT_VERSION_WITH_GENOME_SPREAD_STATS,
                    header.formatVersion() >= FIRST_FORMAT_VERSION_WITH_TRAIT_RANGE_STATS,
                    header.formatVersion() >= FIRST_FORMAT_VERSION_WITH_SWIM_STATS);

            Map<String, Double> difficultyKnobValues = readDifficultyKnobValues(in);

            FertilityState fertility = (header.formatVersion() >= FIRST_FORMAT_VERSION_WITH_FERTILITY)
                    ? readFertilityState(in, header) : new FertilityState(ThreadLocalRandom.current().nextLong(), null);

            DifficultyOptions difficultyOptions = (header.formatVersion() >= FIRST_FORMAT_VERSION_WITH_DIFFICULTY_OPTIONS)
                    ? DifficultyOptions.readFrom(in) : DifficultyOptions.DEFAULT;
            boolean crowdingHurts = header.formatVersion() >= FIRST_FORMAT_VERSION_WITH_CROWDING && in.readBoolean();

            return new GameSnapshot(header, terrainTypes, terrainOrdinals, foodTypes, foods, agents, stats, difficultyKnobValues,
                    fertility, globallyFrozenTraits, difficultyOptions, crowdingHurts);
        }
    }

    /**
     * @return Every lineage the agents are in, and every one those come from, each once, with each one's parent before it
     */
    private static @NotNull List<Lineage> collectLineages(@NotNull List<AgentState> agents) {
        List<Lineage> lineages = new ArrayList<>();
        Map<Lineage, Boolean> collected = new IdentityHashMap<>();
        List<Lineage> notYetCollected = new ArrayList<>();
        for (AgentState agent : agents) {
            // Up the tree until one already collected, then added from the top down
            notYetCollected.clear();
            for (Lineage lineage = agent.lineage(); lineage != null && !collected.containsKey(lineage); lineage = lineage.getParent()) {
                notYetCollected.add(lineage);
            }
            for (int index = notYetCollected.size() - 1; index >= 0; index--) {
                collected.put(notYetCollected.get(index), true);
                lineages.add(notYetCollected.get(index));
            }
        }
        return lineages;
    }

    private static @NotNull List<Lineage> readLineages(@NotNull DataInputStream in) throws IOException {
        int lineageCount = in.readInt();
        if (lineageCount < 0 || lineageCount > MAX_LINEAGE_COUNT) throw new IOException("Corrupt save file: bad number of lineages.");
        List<Lineage> lineages = new ArrayList<>(Math.min(lineageCount, MAX_INITIAL_LIST_CAPACITY));
        for (int lineageIndex = 0; lineageIndex < lineageCount; lineageIndex++) {
            int parentIndex = in.readInt();
            if (parentIndex < -1 || parentIndex >= lineageIndex) throw new IOException("Corrupt save file: bad lineage.");
            lineages.add(parentIndex < 0 ? Lineage.createRoot() : lineages.get(parentIndex).createChild());
        }
        return lineages;
    }

    private static @NotNull List<Food.FoodType> readFoodTypes(@NotNull DataInputStream in, boolean terrainTypesById) throws IOException {
        int foodTypeCount = in.readInt();
        if (foodTypeCount < 1 || foodTypeCount > MAX_FOOD_TYPE_COUNT) {
            throw new IOException("Corrupt save file: bad number of food types.");
        }
        List<Food.FoodType> foodTypes = new ArrayList<>(foodTypeCount);
        for (int foodTypeIndex = 0; foodTypeIndex < foodTypeCount; foodTypeIndex++) {
            foodTypes.add(Food.FoodType.readFrom(in, terrainTypesById));
        }
        return List.copyOf(foodTypes);
    }

    private static @NotNull Map<String, Double> readDifficultyKnobValues(@NotNull DataInputStream in) throws IOException {
        int knobCount = in.readInt();
        if (knobCount < 0 || knobCount > MAX_DIFFICULTY_KNOB_COUNT) {
            throw new IOException("Corrupt save file: bad number of difficulty knobs.");
        }

        Map<String, Double> difficultyKnobValues = new LinkedHashMap<>();
        for (int knobIndex = 0; knobIndex < knobCount; knobIndex++) {
            String knobName = in.readUTF();
            double knobValue = in.readDouble();
            if (!Double.isFinite(knobValue)) {
                throw new IOException("Corrupt save file: the difficulty knob " + knobName + " is not a number.");
            }
            difficultyKnobValues.put(knobName, knobValue);
        }
        return difficultyKnobValues;
    }

    private static @NotNull FertilityState readFertilityState(@NotNull DataInputStream in, @NotNull Header header) throws IOException {
        long seed = in.readLong();
        int tileCount = in.readInt();
        if (tileCount == -1) {
            return new FertilityState(seed, null);
        }
        if (tileCount != header.terrainWidth() * header.terrainHeight()) {
            throw new IOException("Corrupt save file: the soil doesn't match the terrain size.");
        }

        float[] soilFertility = new float[tileCount];
        for (int tileIndex = 0; tileIndex < tileCount; tileIndex++) {
            float tileSoilFertility = in.readFloat();
            if (!Float.isFinite(tileSoilFertility) || tileSoilFertility < 0) {
                throw new IOException("Corrupt save file: bad soil fertility " + tileSoilFertility + ".");
            }
            soilFertility[tileIndex] = tileSoilFertility;
        }
        return new FertilityState(seed, soilFertility);
    }

    private static @NotNull Header readHeader(@NotNull DataInputStream in) throws IOException {
        if (in.readInt() != MAGIC_NUMBER) {
            throw new IOException("Not a MicroLife save file.");
        }
        int formatVersion = in.readInt();
        if (formatVersion < MIN_SUPPORTED_FORMAT_VERSION || formatVersion > FORMAT_VERSION) {
            throw new IOException("Unsupported save format version " + formatVersion
                    + " (this build reads versions " + MIN_SUPPORTED_FORMAT_VERSION + " to " + FORMAT_VERSION + ").");
        }

        boolean hasViewSize = formatVersion >= FIRST_FORMAT_VERSION_WITH_VIEW_SIZE;
        Header header = new Header(
                formatVersion,
                in.readLong(),
                in.readInt(),
                in.readInt(),
                in.readInt(),
                in.readInt(),
                in.readInt(),
                in.readInt(),
                in.readDouble(),
                in.readDouble(),
                in.readDouble(),
                in.readDouble(),
                hasViewSize ? in.readDouble() : Double.NaN,
                hasViewSize ? in.readDouble() : Double.NaN,
                in.readInt(),
                in.readInt()
        );
        if (header.agentCount() < 0 || header.foodCount() < 0) {
            throw new IOException("Corrupt save file: negative entity count.");
        }
        return header;
    }

    private static byte @NotNull [] readTerrain(@NotNull DataInputStream in, @NotNull Header header, int terrainTypeCount) throws IOException {
        long tileCount = (long) header.terrainWidth() * header.terrainHeight();
        if (tileCount <= 0 || tileCount > MAX_TERRAIN_TILES) {
            throw new IOException("Corrupt save file: bad terrain size " + header.terrainWidth() + "x" + header.terrainHeight() + ".");
        }

        byte[] terrainOrdinals = new byte[(int) tileCount];
        in.readFully(terrainOrdinals);

        for (byte ordinal : terrainOrdinals) {
            if (ordinal < 0 || ordinal >= terrainTypeCount) {
                throw new IOException("Corrupt save file: unknown terrain type " + ordinal + ".");
            }
        }
        return terrainOrdinals;
    }

    private static @NotNull DataInputStream openForReading(@NotNull File file) throws IOException {
        return new DataInputStream(new BufferedInputStream(Files.newInputStream(file.toPath()), WRITE_BUFFER_BYTES));
    }
}