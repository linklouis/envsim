package edu.msoe.envsim.utilities.apputils;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.entities.MobileEntity;
import edu.msoe.envsim.utilities.apputils.GameSnapshot.AgentState;
import edu.msoe.envsim.utilities.other.Vector;
import edu.msoe.envsim.utilities.simutils.AgentData;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import edu.msoe.envsim.utilities.simutils.freezing.Lineage;
import edu.msoe.envsim.utilities.simutils.freezing.TraitFreeze;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * Everything the player can do to agents: feeding, healing, cloning, moving and editing one agent, highlighting or
 * killing a whole species, and selecting every agent in an area to act on them all at once.
 * <p>
 * Changes to agents are made on the simulation thread (see {@link Environment#callOnSimulationThread}), so they can't
 * clash with a step that is in progress. Everything else here happens on the JavaFX thread.
 * </p>
 * <p>
 * Two tools work with the mouse on the world: holding Shift and dragging draws a box that selects every agent in it,
 * and after {@link #startMoving} the next click puts the agent being moved down there.
 * </p>
 */
public class AgentInteractions {
    /** How far from the original agent copies of it are spread, on top of a few of its own widths */
    private static final double COPY_SPREAD_DISTANCE = 100;
    private static final double COPY_SPREAD_PER_SIZE = 3;
    /** How often the agents of a highlighted species are looked for again, so newborns join and the dead drop out */
    private static final Duration SPECIES_HIGHLIGHT_REFRESH_INTERVAL = Duration.millis(500);

    private static final Color SPECIES_HIGHLIGHT_COLOR = Color.web("#ebcb8b");
    private static final Color GROUP_SELECTION_COLOR = Color.web("#88c0d0");
    private static final Color SELECTION_BOX_FILL_COLOR = Color.web("#88c0d0", 0.12);
    private static final Color MOVE_PREVIEW_COLOR = Color.web("#a3be8c");
    /** How far outside an agent its highlight ring is drawn, in screen pixels */
    private static final double RING_GAP_PIXELS = 4;
    /** The smallest a highlight ring is drawn, in screen pixels, so tiny agents can still be spotted when zoomed out */
    private static final double SMALLEST_RING_RADIUS_PIXELS = 6;
    private static final double RING_WIDTH_PIXELS = 2;
    /** A drag shorter than this many screen pixels is treated as a click, which clears the selection */
    private static final double SMALLEST_SELECTION_BOX_PIXELS = 4;

    private final Environment environment;

    /** The agent whose species is highlighted, or {@code null} if no species is. It can die without ending the highlight. */
    private @Nullable Agent speciesRepresentative = null;
    /** The living members of the highlighted species, as of the last time they were looked for */
    private List<Agent> highlightedSpecies = List.of();
    private boolean speciesRefreshInProgress = false;
    private final Timeline speciesHighlightRefresher;

    /** The agents picked with the selection box. Some may have died since. */
    private List<Agent> groupSelection = List.of();
    private @Nullable Runnable onGroupSelectionChanged = null;

    private boolean drawingSelectionBox = false;
    private double selectionBoxStartX, selectionBoxStartY, selectionBoxEndX, selectionBoxEndY;

    /** The agent that the next click will put down, or {@code null} if none is being moved */
    private @Nullable Agent agentBeingMoved = null;
    private @Nullable Consumer<Agent> onAgentMoved = null;
    private double mouseX, mouseY;

    public AgentInteractions(@NotNull Environment environment) {
        this.environment = environment;

        speciesHighlightRefresher = new Timeline(new KeyFrame(SPECIES_HIGHLIGHT_REFRESH_INTERVAL, _ -> refreshHighlightedSpecies()));
        speciesHighlightRefresher.setCycleCount(Animation.INDEFINITE);

        environment.setWorldOverlayPainter(this::paintOverlay);
        installMouseTools();
    }

    /**
     * @return The world these interactions act on
     */
    public @NotNull Environment getEnvironment() {
        return environment;
    }

    /**
     * Forgets every highlight, selection and move. Call when a different world is started or loaded, since the agents
     * they refer to are gone.
     */
    public void reset() {
        clearSpeciesHighlight();
        clearGroupSelection();
        cancelMoving();
    }


    /*
     * One agent:
     */

    public void feed(@NotNull Agent agent) {
        environment.runOnSimulationThread(agent::feedByPlayer);
    }

    public void heal(@NotNull Agent agent) {
        environment.runOnSimulationThread(agent::healByPlayer);
    }

    /**
     * Makes the agent reproduce now, splitting its energy with a mutated child like it would on its own.
     */
    public void reproduce(@NotNull Agent agent) {
        environment.runOnSimulationThread(agent::reproduceByPlayer);
    }

    /**
     * Spawns clones of the agent around it: exact copies, which cost it nothing, unlike reproducing. They are
     * newborns, but have its genes, brain and energy.
     *
     * @return Completes on the JavaFX thread with the clones
     */
    public @NotNull CompletableFuture<List<Agent>> spawnClones(@NotNull Agent agent, int cloneCount) {
        return environment.callOnSimulationThread(() -> {
            AgentData agentData = agent.getAgentData();
            List<Agent> clones = createCopies(agentData, agentData.position(), cloneCount);
            // The clones have its freezes, and count as its descendants when one is lifted from it and its descendants
            clones.forEach(clone -> clone.joinLineageAsChildOf(agent));
            return clones;
        });
    }

    /**
     * Spawns {@code copyCount} agents made from {@code agentData}, spread around {@code center}.
     *
     * @return Completes on the JavaFX thread with the new agents
     */
    public @NotNull CompletableFuture<List<Agent>> spawnCopies(@NotNull AgentData agentData, @NotNull Vector center, int copyCount) {
        return environment.callOnSimulationThread(() -> createCopies(agentData, center, copyCount));
    }

    /**
     * Spawns {@code copyCount} agents made from {@code agentData}, each somewhere random in the world.
     *
     * @return Completes on the JavaFX thread with the new agents
     */
    public @NotNull CompletableFuture<List<Agent>> spawnCopiesAtRandomPlaces(@NotNull AgentData agentData, int copyCount) {
        return environment.callOnSimulationThread(() -> {
            List<Agent> copies = new ArrayList<>(copyCount);
            for (int copyIndex = 0; copyIndex < copyCount; copyIndex++) {
                Vector randomPosition = Vector.random(Vector.ZERO, environment.getSize());
                copies.add(new Agent(new AgentData(agentData, randomPosition), environment));
            }
            environment.recordPlayerPopulationChange(copyCount);
            return copies;
        });
    }

    /**
     * Must be called on the simulation thread.
     */
    private @NotNull List<Agent> createCopies(@NotNull AgentData agentData, @NotNull Vector center, int copyCount) {
        double spreadDistance = COPY_SPREAD_DISTANCE + agentData.size() * COPY_SPREAD_PER_SIZE;
        Vector worldSize = environment.getSize();
        List<Agent> copies = new ArrayList<>(copyCount);
        for (int copyIndex = 0; copyIndex < copyCount; copyIndex++) {
            // Spread evenly over a circle, so the copies don't bunch up in the middle
            double distanceFromCenter = spreadDistance * Math.sqrt(ThreadLocalRandom.current().nextDouble());
            Vector position = center.add(Vector.random(distanceFromCenter));
            Vector positionInsideWorld = new Vector(Math.clamp(position.x(), 0, worldSize.x()), Math.clamp(position.y(), 0, worldSize.y()));
            copies.add(new Agent(new AgentData(agentData, positionInsideWorld), environment));
        }
        environment.recordPlayerPopulationChange(copyCount);
        return copies;
    }

    /**
     * Swaps the agent for one made from {@code editedData}. It keeps the agent's place, heading, speed, age, family and
     * share of its health, and is selected in its place if the agent was selected.
     *
     * @return Completes on the JavaFX thread with the edited agent
     */
    public @NotNull CompletableFuture<Agent> replaceWithEditedCopy(@NotNull Agent agent, @NotNull AgentData editedData) {
        return environment.callOnSimulationThread(() -> {
            AgentState originalState = agent.captureState();
            double healthShare = originalState.health() / originalState.data().size();
            AgentData editedDataInPlace = new AgentData(editedData, agent.getPosition());
            // It is the same agent, so it stays where it was in its family tree
            AgentState editedState = new AgentState(editedDataInPlace, healthShare * editedDataInPlace.size(),
                    originalState.direction(), originalState.velocity(), originalState.speed(),
                    originalState.wanderOffset(), originalState.birthTick(), originalState.lineage());

            boolean agentWasSelected = environment.getSelectedAgent() == agent;
            Agent editedAgent = Agent.restore(editedState, environment);
            editedAgent.takeFamilyPlaceOf(agent);
            agent.removeAfterEditing();
            if (agentWasSelected) environment.selectAgent(editedAgent);
            return editedAgent;
        });
    }


    /*
     * Moving an agent:
     */

    /**
     * Waits for the player to click where {@code agent} should go. A right click, or {@link #cancelMoving}, stops waiting.
     *
     * @param onAgentMoved Called once the agent has been put down
     */
    public void startMoving(@NotNull Agent agent, @Nullable Consumer<Agent> onAgentMoved) {
        agentBeingMoved = agent;
        this.onAgentMoved = onAgentMoved;
        environment.setCursor(Cursor.CROSSHAIR);
    }

    public boolean isMovingAnAgent() {
        return agentBeingMoved != null;
    }

    public void cancelMoving() {
        agentBeingMoved = null;
        onAgentMoved = null;
        environment.setCursor(Cursor.DEFAULT);
    }

    private void putMovedAgentDown(@NotNull Vector worldPosition) {
        Agent movedAgent = agentBeingMoved;
        Consumer<Agent> movedCallback = onAgentMoved;
        cancelMoving();
        if (movedAgent == null) return;

        environment.runOnSimulationThread(() -> movedAgent.moveByPlayer(worldPosition)).thenRun(() -> {
            if (movedCallback != null) movedCallback.accept(movedAgent);
        });
    }


    /*
     * Species:
     */

    /**
     * Highlights every agent of {@code agent}'s species, or stops highlighting if that species is already highlighted.
     * Agents born into the species later are highlighted too.
     */
    public void toggleSpeciesHighlight(@NotNull Agent agent) {
        if (speciesRepresentative == agent) {
            clearSpeciesHighlight();
            return;
        }
        speciesRepresentative = agent;
        highlightedSpecies = List.of();
        refreshHighlightedSpecies();
        speciesHighlightRefresher.play();
    }

    /**
     * @return Whether {@code agent}'s species is the one being highlighted, because it was picked through {@code agent}
     */
    public boolean isHighlightingSpeciesOf(@NotNull Agent agent) {
        return speciesRepresentative == agent;
    }

    public boolean isHighlightingAnySpecies() {
        return speciesRepresentative != null;
    }

    /**
     * @return How many living agents are highlighted, as of the last time they were looked for
     */
    public int getHighlightedSpeciesCount() {
        return highlightedSpecies.size();
    }

    public void clearSpeciesHighlight() {
        speciesRepresentative = null;
        highlightedSpecies = List.of();
        speciesHighlightRefresher.stop();
    }

    private void refreshHighlightedSpecies() {
        Agent representative = speciesRepresentative;
        if (representative == null || speciesRefreshInProgress) return;

        // Only one look at a time, so a slow simulation can't pile them up
        speciesRefreshInProgress = true;
        environment.readOnSimulationThread(() -> findLivingMembersOfSpecies(representative))
                .whenComplete((members, _) -> {
                    speciesRefreshInProgress = false;
                    // Ignored if the highlight was turned off or moved to another species in the meantime
                    if (members != null && speciesRepresentative == representative) highlightedSpecies = members;
                });
    }

    /**
     * @return Completes on the JavaFX thread with how many living agents are the same species as {@code agent}, itself included
     */
    public @NotNull CompletableFuture<Integer> countSpecies(@NotNull Agent agent) {
        return environment.readOnSimulationThread(() -> findLivingMembersOfSpecies(agent).size());
    }

    /**
     * Kills every living agent of {@code agent}'s species, {@code agent} included.
     *
     * @return Completes on the JavaFX thread with how many were killed
     */
    public @NotNull CompletableFuture<Integer> killSpecies(@NotNull Agent agent) {
        return environment.callOnSimulationThread(() -> {
            List<Agent> members = findLivingMembersOfSpecies(agent);
            members.forEach(Agent::killByPlayer);
            return members.size();
        });
    }

    /**
     * Uses the same species check the agents use to decide who they can hunt. Must be called on the simulation thread,
     * since the check keeps a cache in each agent that isn't safe to touch while the simulation is using it.
     */
    private @NotNull List<Agent> findLivingMembersOfSpecies(@NotNull Agent representative) {
        List<Agent> members = new ArrayList<>();
        for (MobileEntity mobileEntity : environment.getMobileEntities()) {
            if (mobileEntity instanceof Agent agent && agent.isAlive() && representative.isSameSpecies(agent)) {
                members.add(agent);
            }
        }
        return members;
    }


    /*
     * Freezing traits:
     */

    /**
     * Freezes traits of {@code agent} and its descendants.
     *
     * @return Completes on the JavaFX thread
     */
    public @NotNull CompletableFuture<Void> freezeLineOf(@NotNull Agent agent, @NotNull FrozenTraits frozenTraits) {
        return environment.callOnSimulationThread(() -> {
            if (agent.isAlive()) {
                agent.addFreeze(TraitFreeze.create("A generation " + agent.getAgentData().generation()
                        + " agent and its descendants", frozenTraits));
            }
            return null;
        });
    }

    /**
     * Freezes traits of every living member of {@code agent}'s species, and their descendants, with one freeze.
     *
     * @return Completes on the JavaFX thread with how many agents were frozen
     */
    public @NotNull CompletableFuture<Integer> freezeSpeciesOf(@NotNull Agent agent, @NotNull FrozenTraits frozenTraits) {
        return environment.callOnSimulationThread(() -> {
            List<Agent> members = findLivingMembersOfSpecies(agent);
            TraitFreeze freeze = TraitFreeze.create("A species of " + members.size() + " agents and their descendants", frozenTraits);
            members.forEach(member -> member.addFreeze(freeze));
            return members.size();
        });
    }

    /**
     * Freezes traits of every selected agent that is still alive, and their descendants, with one freeze.
     *
     * @return Completes on the JavaFX thread with how many agents were frozen
     */
    public @NotNull CompletableFuture<Integer> freezeGroupSelection(@NotNull FrozenTraits frozenTraits) {
        List<Agent> agents = groupSelection;
        return environment.callOnSimulationThread(() -> {
            List<Agent> livingAgents = agents.stream().filter(Agent::isAlive).toList();
            TraitFreeze freeze = TraitFreeze.create(livingAgents.size() + " selected agents and their descendants", frozenTraits);
            livingAgents.forEach(agent -> agent.addFreeze(freeze));
            return livingAgents.size();
        });
    }

    /**
     * Lifts a freeze from every living agent that has it.
     *
     * @return Completes on the JavaFX thread with how many agents it was lifted from
     */
    public @NotNull CompletableFuture<Integer> liftFreeze(@NotNull TraitFreeze freeze) {
        return environment.callOnSimulationThread(() -> {
            int[] liftedCount = {0};
            environment.forEachLivingAgent(agent -> {
                if (agent.removeFreeze(freeze.id())) liftedCount[0]++;
            });
            return liftedCount[0];
        });
    }

    /**
     * Lifts a freeze from {@code agent} and its living descendants, and nobody else.
     *
     * @return Completes on the JavaFX thread with how many agents it was lifted from
     */
    public @NotNull CompletableFuture<Integer> liftFreezeFromLineOf(@NotNull Agent agent, @NotNull TraitFreeze freeze) {
        return environment.callOnSimulationThread(() -> {
            Lineage ancestor = agent.getLineage();
            if (ancestor == null) return agent.removeFreeze(freeze.id()) ? 1 : 0;
            // Found before any freeze is taken away, since taking away an agent's last freeze also takes away its lineage
            List<Agent> line = new ArrayList<>();
            environment.forEachLivingAgent(other -> {
                Lineage otherLineage = other.getLineage();
                if (otherLineage != null && otherLineage.isWithin(ancestor)) line.add(other);
            });
            int liftedCount = 0;
            for (Agent member : line) {
                if (member.removeFreeze(freeze.id())) liftedCount++;
            }
            return liftedCount;
        });
    }


    /*
     * Selecting every agent in an area:
     */

    /**
     * @param onGroupSelectionChanged Called whenever agents are selected with the box or the selection is cleared
     */
    public void setOnGroupSelectionChanged(@Nullable Runnable onGroupSelectionChanged) {
        this.onGroupSelectionChanged = onGroupSelectionChanged;
    }

    public boolean hasGroupSelection() {
        return !groupSelection.isEmpty();
    }

    /**
     * @return How many of the selected agents are still alive
     */
    public int countLivingInGroupSelection() {
        int livingCount = 0;
        for (Agent agent : groupSelection) {
            if (agent.isAlive()) livingCount++;
        }
        return livingCount;
    }

    public void clearGroupSelection() {
        setGroupSelection(List.of());
    }

    private void setGroupSelection(@NotNull List<Agent> agents) {
        boolean changed = !(groupSelection.isEmpty() && agents.isEmpty());
        groupSelection = agents;
        if (changed && onGroupSelectionChanged != null) onGroupSelectionChanged.run();
    }

    public void feedGroupSelection() {
        List<Agent> agents = groupSelection;
        environment.runOnSimulationThread(() -> agents.forEach(Agent::feedByPlayer));
    }

    public void healGroupSelection() {
        List<Agent> agents = groupSelection;
        environment.runOnSimulationThread(() -> agents.forEach(Agent::healByPlayer));
    }

    /**
     * Kills every selected agent that is still alive, then clears the selection.
     */
    public void killGroupSelection() {
        List<Agent> agents = groupSelection;
        environment.runOnSimulationThread(() -> {
            for (Agent agent : agents) {
                if (agent.isAlive()) agent.killByPlayer();
            }
        });
        clearGroupSelection();
    }

    /**
     * Selects every living agent whose center is inside the box between the two corners, in world coordinates.
     * Positions are only read, so this doesn't need the simulation thread. At worst an agent is a tick out of date.
     */
    private void selectAgentsInBox(@NotNull Vector firstCorner, @NotNull Vector secondCorner) {
        double left = Math.min(firstCorner.x(), secondCorner.x());
        double right = Math.max(firstCorner.x(), secondCorner.x());
        double top = Math.min(firstCorner.y(), secondCorner.y());
        double bottom = Math.max(firstCorner.y(), secondCorner.y());

        List<Agent> agentsInBox = new ArrayList<>();
        for (MobileEntity mobileEntity : environment.getMobileEntities()) {
            if (mobileEntity instanceof Agent agent && agent.isAlive()
                    && agent.x() >= left && agent.x() <= right && agent.y() >= top && agent.y() <= bottom) {
                agentsInBox.add(agent);
            }
        }
        setGroupSelection(List.copyOf(agentsInBox));
    }


    /*
     * Mouse tools. These are event filters, so they get the mouse before the world does, and can stop the world from
     * also panning or selecting an agent.
     */

    private void installMouseTools() {
        environment.addEventFilter(MouseEvent.MOUSE_MOVED, event -> {
            mouseX = event.getX();
            mouseY = event.getY();
        });

        environment.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            mouseX = event.getX();
            mouseY = event.getY();
            if (environment.isEditMode()) return;

            if (agentBeingMoved != null) {
                if (event.getButton() == MouseButton.PRIMARY) {
                    putMovedAgentDown(environment.screenToWorld(event.getX(), event.getY()));
                } else {
                    cancelMoving();
                }
                event.consume();
            } else if (event.isShiftDown() && event.getButton() == MouseButton.PRIMARY) {
                drawingSelectionBox = true;
                selectionBoxStartX = selectionBoxEndX = event.getX();
                selectionBoxStartY = selectionBoxEndY = event.getY();
                event.consume();
            }
        });

        environment.addEventFilter(MouseEvent.MOUSE_DRAGGED, event -> {
            mouseX = event.getX();
            mouseY = event.getY();
            if (!drawingSelectionBox) return;
            selectionBoxEndX = event.getX();
            selectionBoxEndY = event.getY();
            event.consume();
        });

        environment.addEventFilter(MouseEvent.MOUSE_RELEASED, event -> {
            if (!drawingSelectionBox) return;
            drawingSelectionBox = false;
            event.consume();

            boolean boxIsTooSmall = Math.abs(selectionBoxEndX - selectionBoxStartX) < SMALLEST_SELECTION_BOX_PIXELS
                    && Math.abs(selectionBoxEndY - selectionBoxStartY) < SMALLEST_SELECTION_BOX_PIXELS;
            if (boxIsTooSmall) {
                clearGroupSelection();
                return;
            }

            // The group gets its own panel, so the single agent's inspector makes way for it
            environment.clearSelectedAgent();
            selectAgentsInBox(environment.screenToWorld(selectionBoxStartX, selectionBoxStartY),
                    environment.screenToWorld(selectionBoxEndX, selectionBoxEndY));
        });
    }


    /*
     * Drawing:
     */

    /**
     * Called by the environment each frame, with the camera's transform applied, so this draws in world coordinates.
     */
    private void paintOverlay(@NotNull GraphicsContext gc) {
        double pixelSize = 1.0 / environment.getZoom();   // How much of the world one screen pixel covers
        gc.save();
        gc.setLineWidth(RING_WIDTH_PIXELS * pixelSize);

        gc.setStroke(SPECIES_HIGHLIGHT_COLOR);
        for (Agent agent : highlightedSpecies) {
            if (agent.isAlive()) strokeRingAround(gc, agent.x(), agent.y(), agent.getRadius(), pixelSize);
        }

        gc.setStroke(GROUP_SELECTION_COLOR);
        gc.setLineDashes(4 * pixelSize, 3 * pixelSize);
        for (Agent agent : groupSelection) {
            if (agent.isAlive()) strokeRingAround(gc, agent.x(), agent.y(), agent.getRadius(), pixelSize);
        }
        gc.setLineDashes();

        Agent movedAgent = agentBeingMoved;
        if (movedAgent != null) {
            // Where the agent is now, and a ghost of it where it would be put down
            Vector mouseInWorld = environment.screenToWorld(mouseX, mouseY);
            gc.setStroke(MOVE_PREVIEW_COLOR);
            strokeRingAround(gc, movedAgent.x(), movedAgent.y(), movedAgent.getRadius(), pixelSize);
            gc.setLineDashes(4 * pixelSize, 3 * pixelSize);
            gc.strokeLine(movedAgent.x(), movedAgent.y(), mouseInWorld.x(), mouseInWorld.y());
            gc.setLineDashes();
            gc.setFill(Color.web("#a3be8c", 0.35));
            double ghostRadius = movedAgent.getRadius();
            gc.fillOval(mouseInWorld.x() - ghostRadius, mouseInWorld.y() - ghostRadius, ghostRadius * 2, ghostRadius * 2);
        }

        if (drawingSelectionBox) {
            Vector startInWorld = environment.screenToWorld(selectionBoxStartX, selectionBoxStartY);
            Vector endInWorld = environment.screenToWorld(selectionBoxEndX, selectionBoxEndY);
            double left = Math.min(startInWorld.x(), endInWorld.x());
            double top = Math.min(startInWorld.y(), endInWorld.y());
            double width = Math.abs(endInWorld.x() - startInWorld.x());
            double height = Math.abs(endInWorld.y() - startInWorld.y());
            gc.setFill(SELECTION_BOX_FILL_COLOR);
            gc.fillRect(left, top, width, height);
            gc.setStroke(GROUP_SELECTION_COLOR);
            gc.setLineWidth(pixelSize);
            gc.strokeRect(left, top, width, height);
        }
        gc.restore();
    }

    private static void strokeRingAround(@NotNull GraphicsContext gc, double centerX, double centerY, double radius, double pixelSize) {
        double ringRadius = Math.max(radius + RING_GAP_PIXELS * pixelSize, SMALLEST_RING_RADIUS_PIXELS * pixelSize);
        gc.strokeOval(centerX - ringRadius, centerY - ringRadius, ringRadius * 2, ringRadius * 2);
    }
}
