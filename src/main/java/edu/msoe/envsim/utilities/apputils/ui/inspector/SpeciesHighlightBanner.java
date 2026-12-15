package edu.msoe.envsim.utilities.apputils.ui.inspector;

import edu.msoe.envsim.utilities.apputils.AgentInteractions;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.util.Duration;
import org.jetbrains.annotations.NotNull;

/**
 * A small bar at the top of the world while a species is highlighted, saying how many agents are in it, with a button
 * to stop. It stays after the agent inspector is closed, so the highlight can always be turned off.
 */
public class SpeciesHighlightBanner extends HBox {
    /** The same color as the highlight rings, see {@link AgentInteractions} */
    private static final Color HIGHLIGHT_COLOR = Color.web("#ebcb8b");

    private final AgentInteractions agentInteractions;
    private final Label countLabel = new Label();

    public SpeciesHighlightBanner(@NotNull AgentInteractions agentInteractions) {
        super(10);
        this.agentInteractions = agentInteractions;

        getStyleClass().add("panel");
        setPadding(new Insets(6, 8, 6, 12));
        setAlignment(Pos.CENTER_LEFT);
        setMaxWidth(USE_PREF_SIZE);
        setMaxHeight(USE_PREF_SIZE);
        StackPane.setAlignment(this, Pos.TOP_CENTER);
        StackPane.setMargin(this, new Insets(15));

        Circle swatch = new Circle(5, HIGHLIGHT_COLOR);
        countLabel.getStyleClass().add("value-label");

        Button stopButton = new Button("Stop Highlighting");
        stopButton.getStyleClass().add("sim-button");
        stopButton.setFocusTraversable(false);
        stopButton.setStyle("-fx-font-size: 11px; -fx-padding: 3 10;");
        stopButton.setOnAction(_ -> agentInteractions.clearSpeciesHighlight());

        getChildren().addAll(swatch, countLabel, stopButton);

        setVisible(false);
        setManaged(false);
        Timeline refresher = new Timeline(new KeyFrame(Duration.millis(250), _ -> refresh()));
        refresher.setCycleCount(Animation.INDEFINITE);
        refresher.play();
    }

    private void refresh() {
        boolean show = agentInteractions.isHighlightingAnySpecies();
        setVisible(show);
        setManaged(show);
        if (show) {
            int memberCount = agentInteractions.getHighlightedSpeciesCount();
            countLabel.setText("Highlighting a species: " + UnitSystem.formatWholeNumber(memberCount)
                    + (memberCount == 1 ? " agent" : " agents"));
        }
    }
}
