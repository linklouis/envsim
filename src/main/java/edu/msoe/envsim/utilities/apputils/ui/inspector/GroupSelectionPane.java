package edu.msoe.envsim.utilities.apputils.ui.inspector;

import edu.msoe.envsim.utilities.apputils.AgentInteractions;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import edu.msoe.envsim.utilities.apputils.ui.common.UiControls;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.jetbrains.annotations.NotNull;

/**
 * The panel in the top right corner that shows while agents are selected with the selection box (Shift and drag),
 * with what can be done to all of them at once. It takes the agent inspector's place, which closes when a box is drawn.
 */
public class GroupSelectionPane extends VBox {
    private static final double PANEL_WIDTH = 260;

    private final AgentInteractions agentInteractions;
    private final Label countLabel = new Label();
    private final Timeline countRefresher;

    public GroupSelectionPane(@NotNull AgentInteractions agentInteractions) {
        super(10);
        this.agentInteractions = agentInteractions;

        getStyleClass().add("panel");
        setPadding(new Insets(12));
        setPrefWidth(PANEL_WIDTH);
        setMaxWidth(PANEL_WIDTH);
        setMaxHeight(USE_PREF_SIZE);
        StackPane.setAlignment(this, Pos.TOP_RIGHT);
        StackPane.setMargin(this, new Insets(15));

        Label titleLabel = new Label("Selected Agents");
        titleLabel.getStyleClass().add("title-label");
        countLabel.getStyleClass().add("telemetry-category-label");
        HBox spacer = new HBox();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox headerRow = new HBox(10, titleLabel, spacer, countLabel);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        Button feedButton = createStretchedButton("Feed", agentInteractions::feedGroupSelection);
        Button healButton = createStretchedButton("Heal", agentInteractions::healGroupSelection);
        Button killButton = createStretchedButton("Kill All  (K)", agentInteractions::killGroupSelection);
        killButton.setStyle("-fx-text-fill: #ff8888;");
        HBox actionRow = new HBox(8, feedButton, healButton, killButton);

        Button freezeButton = createStretchedButton("Freeze...", this::freezeAfterAsking);
        Button clearButton = createStretchedButton("Clear Selection", agentInteractions::clearGroupSelection);
        HBox clearRow = new HBox(8, freezeButton, clearButton);

        Label hintLabel = new Label("Hold Shift and drag over the world to select a different area.");
        hintLabel.getStyleClass().add("caption-label");
        hintLabel.setStyle("-fx-font-size: 10px; -fx-font-weight: normal;");
        hintLabel.setWrapText(true);

        getChildren().addAll(headerRow, actionRow, clearRow, hintLabel);

        // Agents in the selection keep dying, so the count is kept up to date while the panel is showing
        countRefresher = new Timeline(new KeyFrame(Duration.millis(250), _ -> updateCountLabel()));
        countRefresher.setCycleCount(Animation.INDEFINITE);

        setVisible(false);
        setManaged(false);
        agentInteractions.setOnGroupSelectionChanged(this::onGroupSelectionChanged);
    }

    private void onGroupSelectionChanged() {
        boolean show = agentInteractions.hasGroupSelection();
        setVisible(show);
        setManaged(show);
        if (show) {
            updateCountLabel();
            countRefresher.play();
        } else {
            countRefresher.stop();
        }
    }

    /**
     * Asks which traits to freeze, then freezes them for every selected agent that is still alive, and their descendants
     */
    private void freezeAfterAsking() {
        FreezeDialog.askForGroup(agentInteractions.countLivingInGroupSelection(), agentInteractions.getEnvironment().getFoodTypes())
                .filter(frozenTraits -> !frozenTraits.isEmpty())
                .ifPresent(agentInteractions::freezeGroupSelection);
    }

    private void updateCountLabel() {
        countLabel.setText(UnitSystem.formatWholeNumber(agentInteractions.countLivingInGroupSelection()) + " alive");
    }

    /**
     * @return A button that shares its row's width with the others
     */
    private static @NotNull Button createStretchedButton(@NotNull String text, @NotNull Runnable action) {
        Button button = UiControls.createButton(text, action);
        UiControls.stretch(button);
        return button;
    }
}
