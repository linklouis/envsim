package edu.msoe.envsim.utilities.apputils.ui.inspector;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.utilities.apputils.AgentInteractions;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import edu.msoe.envsim.utilities.apputils.ui.common.Popups;
import edu.msoe.envsim.utilities.simutils.freezing.TraitFreeze;
import org.jetbrains.annotations.NotNull;

import java.util.function.Consumer;

/**
 * What the buttons in an agent inspector's Actions section do, for the agents of one world. The game's inspector and
 * the Lab's test world each have their own.
 */
public class InspectorAgentActions {
    /** How many clones the agent inspector's Spawn 10 button makes */
    private static final int INSPECTOR_SPAWNED_CLONE_COUNT = 10;

    private final AgentInteractions agentInteractions;
    private final AgentEditorPane agentEditorPane;
    private final Consumer<String> showMessage;

    /**
     * @param agentInteractions What acts on the world's agents
     * @param agentEditorPane   Where the world's agents are edited
     * @param showMessage       Shows a short message over the world
     */
    public InspectorAgentActions(@NotNull AgentInteractions agentInteractions, @NotNull AgentEditorPane agentEditorPane,
                                 @NotNull Consumer<String> showMessage) {
        this.agentInteractions = agentInteractions;
        this.agentEditorPane = agentEditorPane;
        this.showMessage = showMessage;
    }

    /**
     * @return What the buttons in the agent inspector's Actions section do
     */
    public @NotNull AgentInspectorPane.AgentActions create() {
        return new AgentInspectorPane.AgentActions() {
            @Override
            public void feed(@NotNull Agent agent) {
                agentInteractions.feed(agent);
            }

            @Override
            public void heal(@NotNull Agent agent) {
                agentInteractions.heal(agent);
            }

            @Override
            public void move(@NotNull Agent agent) {
                agentInteractions.startMoving(agent, null);
                showMessage.accept("Click where to put the agent down. Right-click or press Esc to cancel.");
            }

            @Override
            public void cloneAgent(@NotNull Agent agent) {
                agentInteractions.spawnClones(agent, 1);
            }

            @Override
            public void spawnClones(@NotNull Agent agent) {
                agentInteractions.spawnClones(agent, INSPECTOR_SPAWNED_CLONE_COUNT)
                        .thenAccept(clones -> showMessage.accept("Spawned " + clones.size() + " clones"));
            }

            @Override
            public void reproduce(@NotNull Agent agent) {
                agentInteractions.reproduce(agent);
            }

            @Override
            public void edit(@NotNull Agent agent) {
                agentEditorPane.openForAgent(agent);
            }

            @Override
            public void toggleSpeciesHighlight(@NotNull Agent agent) {
                agentInteractions.toggleSpeciesHighlight(agent);
            }

            @Override
            public boolean isHighlightingSpeciesOf(@NotNull Agent agent) {
                return agentInteractions.isHighlightingSpeciesOf(agent);
            }

            @Override
            public void killSpecies(@NotNull Agent agent) {
                killSpeciesAfterAsking(agent);
            }

            @Override
            public void freeze(@NotNull Agent agent) {
                freezeAfterAsking(agent);
            }

            @Override
            public void liftFreeze(@NotNull TraitFreeze freeze) {
                agentInteractions.liftFreeze(freeze).thenAccept(liftedCount ->
                        showMessage.accept("Lifted the freeze from " + UnitSystem.formatWholeNumber(liftedCount) + " agents"));
            }

            @Override
            public void liftFreezeFromLine(@NotNull Agent agent, @NotNull TraitFreeze freeze) {
                agentInteractions.liftFreezeFromLineOf(agent, freeze).thenAccept(liftedCount ->
                        showMessage.accept("Lifted the freeze from this agent and " + UnitSystem.formatWholeNumber(liftedCount - 1)
                                + " of its descendants"));
            }
        };
    }

    /**
     * Asks which traits to freeze, and whether for the agent's line or its whole species, then freezes them.
     */
    private void freezeAfterAsking(@NotNull Agent agent) {
        FreezeDialog.Choice choice = FreezeDialog.askForAgent(agent.getEnvironment().getFoodTypes()).orElse(null);
        if (choice == null || choice.frozenTraits().isEmpty()) return;
        if (choice.scope() == FreezeDialog.Scope.SPECIES) {
            agentInteractions.freezeSpeciesOf(agent, choice.frozenTraits()).thenAccept(frozenCount ->
                    showMessage.accept("Froze the traits of " + UnitSystem.formatWholeNumber(frozenCount) + " agents"));
        } else {
            agentInteractions.freezeLineOf(agent, choice.frozenTraits())
                    .thenRun(() -> showMessage.accept("Froze the traits of this agent and its descendants"));
        }
    }

    /**
     * Counts the agent's species, asks the player whether to kill all of them, and does it if they say so.
     * The simulation is paused until they answer, so the ones that die are the ones that were counted.
     */
    private void killSpeciesAfterAsking(@NotNull Agent agent) {
        Environment environment = agent.getEnvironment();
        boolean simulationWasRunning = environment.isSimulationRunning();
        if (simulationWasRunning) environment.pauseSimulation();

        agentInteractions.countSpecies(agent).thenAccept(memberCount -> {
            boolean confirmed = Popups.confirm("Kill Species",
                    "Kill all " + UnitSystem.formatWholeNumber(memberCount) + " agents of this species?",
                    "Every living agent of the same species as this one dies, this one included. This can't be undone.");
            if (!confirmed) return;
            agentInteractions.killSpecies(agent)
                    .thenAccept(killedCount -> showMessage.accept("Killed " + UnitSystem.formatWholeNumber(killedCount) + " agents"));
        }).whenComplete((_, _) -> {
            if (simulationWasRunning) environment.startSimulation();
        });
    }

}
