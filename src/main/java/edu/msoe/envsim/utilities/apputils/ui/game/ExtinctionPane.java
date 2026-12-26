package edu.msoe.envsim.utilities.apputils.ui.game;

import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import edu.msoe.envsim.utilities.apputils.stats.StatsSample;
import edu.msoe.envsim.utilities.apputils.ui.common.UiControls;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Tells the player that every agent has died, how far they got, and what they can do now. It covers the world, but goes
 * under the menu and the stats screen, so it is still there when the player comes back from one of them.
 */
public class ExtinctionPane extends StackPane {
    private static final double DIALOG_WIDTH = 640;

    /**
     * What the player can do in a world where nobody is left
     */
    public interface Actions {
        /** Puts new random agents into the world */
        void addNewAgents();

        /** Carries on with the world as it is */
        void keepWatching();

        void openStats();

        void openMainMenu();
    }

    private final Label summaryLabel = new Label();

    public ExtinctionPane(@NotNull Actions actions) {
        getStyleClass().add("dialog-backdrop");
        setAlignment(Pos.CENTER);
        setVisible(false);

        Label titleLabel = new Label("Every Agent Has Died");
        titleLabel.getStyleClass().add("title-label");
        titleLabel.setStyle("-fx-font-size: 22px;");
        summaryLabel.getStyleClass().add("value-label");
        summaryLabel.setWrapText(true);
        Label hintLabel = UiControls.createHint("New agents are random, like in a new game. They get the plants and soil that are "
                + "left, and the difficulty starts over.");

        Button mainMenuButton = UiControls.createMediumButton("Main Menu", actions::openMainMenu);
        Button statsButton = UiControls.createMediumButton("Statistics", actions::openStats);
        Button keepWatchingButton = UiControls.createMediumButton("Keep Watching", actions::keepWatching);
        Button addAgentsButton = UiControls.createPrimaryButton("Add New Agents", actions::addNewAgents);
        HBox buttonRow = UiControls.createButtonRow(mainMenuButton, statsButton, keepWatchingButton, addAgentsButton);

        VBox dialog = new VBox(16, titleLabel, summaryLabel, hintLabel, buttonRow);
        dialog.setAlignment(Pos.CENTER_LEFT);
        dialog.setPadding(new Insets(25));
        dialog.getStyleClass().add("panel");
        dialog.setStyle("-fx-background-color: rgba(25, 25, 25, 0.95);");
        dialog.setPrefWidth(DIALOG_WIDTH);
        dialog.setMaxWidth(DIALOG_WIDTH);
        dialog.setMaxHeight(USE_PREF_SIZE);
        getChildren().add(dialog);
    }

    /**
     * @param extinctionTick The tick the last agent died on
     * @param samples        The game's stats history, for how well the agents did before that
     */
    public void show(int extinctionTick, @NotNull List<StatsSample> samples) {
        double largestPopulation = samples.stream().mapToDouble(StatsSample::population).max().orElse(0);
        double latestGeneration = samples.stream().mapToDouble(StatsSample::latestGeneration).max().orElse(0);
        summaryLabel.setText("The last one died after " + AppSettings.getUnitSystem().formatDuration(extinctionTick)
                + " (tick " + UnitSystem.formatWholeNumber(extinctionTick) + "). There were up to "
                + UnitSystem.formatWholeNumber(Math.round(largestPopulation)) + " agents at once, and they got as far as generation "
                + UnitSystem.formatWholeNumber(Math.round(latestGeneration)) + ".");
        setVisible(true);
    }

    public void hide() {
        setVisible(false);
    }

    public boolean isShowing() {
        return isVisible();
    }
}
