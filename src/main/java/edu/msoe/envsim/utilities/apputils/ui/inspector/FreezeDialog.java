package edu.msoe.envsim.utilities.apputils.ui.inspector;

import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.apputils.ui.common.Popups;
import edu.msoe.envsim.utilities.simutils.freezing.FreezableTrait;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Asks the player which traits to freeze: any of the {@link FreezableTrait}s, and any of the food preferences. Both
 * can be ticked one at a time or all at once.
 */
public final class FreezeDialog {
    /** Who a freeze put on through one agent covers */
    public enum Scope {
        /** The agent and its descendants */
        LINE,
        /** Every living member of the agent's species, and their descendants */
        SPECIES
    }

    /**
     * What the player picked
     *
     * @param scope Who it covers, or {@code null} if they weren't asked
     */
    public record Choice(@NotNull FrozenTraits frozenTraits, @Nullable Scope scope) {
    }

    private static final ButtonType FREEZE = new ButtonType("Freeze", ButtonBar.ButtonData.OK_DONE);
    private static final int TRAIT_COLUMN_COUNT = 2;

    private FreezeDialog() {
    }

    /**
     * Asks what to freeze for one agent, and whether for just its line or its whole species.
     *
     * @param foodTypes The food types of the agent's game, one of which each food box is for
     */
    public static @NotNull Optional<Choice> askForAgent(@NotNull List<Food.FoodType> foodTypes) {
        return ask("Freeze Traits", "Freeze traits",
                "Frozen traits stay exactly the same in every child from now on. Lift the freeze from the inspector "
                        + "of any agent that has it.", FrozenTraits.NONE, true, FREEZE, foodTypes);
    }

    /**
     * Asks what to freeze for every agent selected
     *
     * @param foodTypes The food types of the agents' game, one of which each food box is for
     */
    public static @NotNull Optional<FrozenTraits> askForGroup(int agentCount, @NotNull List<Food.FoodType> foodTypes) {
        return ask("Freeze Traits", "Freeze traits of " + agentCount + " selected agents",
                "Frozen traits stay exactly the same in their children from now on. Lift the freeze from the inspector "
                        + "of any agent that has it.", FrozenTraits.NONE, false, FREEZE, foodTypes)
                .map(Choice::frozenTraits);
    }

    /**
     * Asks what to freeze for every agent in the game, starting with what is frozen now
     *
     * @param foodTypes The food types of the game, one of which each food box is for
     */
    public static @NotNull Optional<FrozenTraits> askForWholeGame(@NotNull FrozenTraits currentlyFrozen,
                                                                  @NotNull List<Food.FoodType> foodTypes) {
        ButtonType apply = new ButtonType("Apply", ButtonBar.ButtonData.OK_DONE);
        return ask("Freeze Traits for Everyone", "Freeze traits for every agent",
                "Ticked traits stay exactly the same in every agent's children, for the rest of this game, on top of any "
                        + "agent's own freezes. Untick them all to lift the freeze.", currentlyFrozen, false, apply, foodTypes)
                .map(Choice::frozenTraits);
    }

    private static @NotNull Optional<Choice> ask(@NotNull String title, @NotNull String header, @NotNull String message,
                                                 @NotNull FrozenTraits initiallyFrozen, boolean askForScope,
                                                 @NotNull ButtonType acceptButton, @NotNull List<Food.FoodType> foodTypes) {
        // ---- Traits, one at a time or all at once ----
        Map<FreezableTrait, CheckBox> traitCheckBoxes = new EnumMap<>(FreezableTrait.class);
        GridPane traitGrid = new GridPane();
        traitGrid.setHgap(18);
        traitGrid.setVgap(6);
        FreezableTrait[] traits = FreezableTrait.values();
        for (int traitIndex = 0; traitIndex < traits.length; traitIndex++) {
            CheckBox checkBox = createCheckBox(traits[traitIndex].getDisplayName(), initiallyFrozen.isFrozen(traits[traitIndex]));
            traitCheckBoxes.put(traits[traitIndex], checkBox);
            traitGrid.add(checkBox, traitIndex % TRAIT_COLUMN_COUNT, traitIndex / TRAIT_COLUMN_COUNT);
        }
        VBox traitBox = createTickAllBox("All traits", List.copyOf(traitCheckBoxes.values()), traitGrid);

        // ---- Food preferences, one at a time or all at once ----
        List<CheckBox> foodCheckBoxes = new ArrayList<>();
        GridPane foodGrid = new GridPane();
        foodGrid.setHgap(18);
        foodGrid.setVgap(6);
        for (int foodTypeIndex = 0; foodTypeIndex < foodTypes.size(); foodTypeIndex++) {
            CheckBox checkBox = createCheckBox(foodTypes.get(foodTypeIndex).getDisplayName(), initiallyFrozen.isFoodFrozen(foodTypeIndex));
            foodCheckBoxes.add(checkBox);
            foodGrid.add(checkBox, foodTypeIndex % TRAIT_COLUMN_COUNT, foodTypeIndex / TRAIT_COLUMN_COUNT);
        }
        VBox foodBox = createTickAllBox("All food preferences", foodCheckBoxes, foodGrid);

        VBox body = new VBox(10, Popups.createMessageNode(message), createHeading("Traits"), traitBox,
                createHeading("Food preferences"), foodBox);

        // ---- Who it covers ----
        ToggleGroup scopeGroup = new ToggleGroup();
        RadioButton lineButton = new RadioButton("This agent and its descendants");
        RadioButton speciesButton = new RadioButton("Every agent of its species, and their descendants");
        if (askForScope) {
            for (RadioButton button : List.of(lineButton, speciesButton)) {
                button.setToggleGroup(scopeGroup);
                button.getStyleClass().add("value-label");
                button.setFocusTraversable(false);
            }
            lineButton.setSelected(true);
            body.getChildren().addAll(createHeading("Freeze for"), new VBox(6, lineButton, speciesButton));
        }

        Dialog<ButtonType> dialog = Popups.createDialog(title, header, body, acceptButton, ButtonType.CANCEL);
        Optional<ButtonType> answer = dialog.showAndWait();
        if (answer.isEmpty() || answer.get() != acceptButton) return Optional.empty();

        Set<FreezableTrait> frozenTraits = EnumSet.noneOf(FreezableTrait.class);
        traitCheckBoxes.forEach((trait, checkBox) -> {
            if (checkBox.isSelected()) frozenTraits.add(trait);
        });
        Set<Integer> frozenFoods = new TreeSet<>();
        for (int foodTypeIndex = 0; foodTypeIndex < foodCheckBoxes.size(); foodTypeIndex++) {
            if (foodCheckBoxes.get(foodTypeIndex).isSelected()) frozenFoods.add(foodTypeIndex);
        }
        Scope scope = askForScope ? (speciesButton.isSelected() ? Scope.SPECIES : Scope.LINE) : null;
        return Optional.of(new Choice(new FrozenTraits(frozenTraits, frozenFoods), scope));
    }

    /**
     * Puts a check box over {@code checkBoxGrid} that ticks or unticks all of {@code checkBoxes} at once. It is ticked
     * while all of them are, and half ticked while only some are.
     */
    private static @NotNull VBox createTickAllBox(@NotNull String text, @NotNull List<CheckBox> checkBoxes, @NotNull GridPane checkBoxGrid) {
        CheckBox tickAllCheckBox = createCheckBox(text, false);
        boolean[] updatingCheckBoxes = {false};
        Runnable showWhetherAllAreTicked = () -> {
            long tickedCount = checkBoxes.stream().filter(CheckBox::isSelected).count();
            updatingCheckBoxes[0] = true;
            tickAllCheckBox.setIndeterminate(tickedCount > 0 && tickedCount < checkBoxes.size());
            tickAllCheckBox.setSelected(tickedCount == checkBoxes.size());
            updatingCheckBoxes[0] = false;
        };
        tickAllCheckBox.selectedProperty().addListener((_, _, isSelected) -> {
            if (updatingCheckBoxes[0]) return;
            updatingCheckBoxes[0] = true;
            tickAllCheckBox.setIndeterminate(false);
            checkBoxes.forEach(checkBox -> checkBox.setSelected(isSelected));
            updatingCheckBoxes[0] = false;
        });
        for (CheckBox checkBox : checkBoxes) {
            checkBox.selectedProperty().addListener((_, _, _) -> {
                if (!updatingCheckBoxes[0]) showWhetherAllAreTicked.run();
            });
        }
        showWhetherAllAreTicked.run();
        checkBoxGrid.setPadding(new Insets(0, 0, 0, 22));
        return new VBox(6, tickAllCheckBox, checkBoxGrid);
    }

    private static @NotNull CheckBox createCheckBox(@NotNull String text, boolean selected) {
        CheckBox checkBox = new CheckBox(text);
        checkBox.getStyleClass().add("value-label");
        checkBox.setSelected(selected);
        checkBox.setFocusTraversable(false);
        return checkBox;
    }

    private static @NotNull Label createHeading(@NotNull String text) {
        Label heading = new Label(text.toUpperCase());
        heading.getStyleClass().add("telemetry-category-label");
        return heading;
    }
}
