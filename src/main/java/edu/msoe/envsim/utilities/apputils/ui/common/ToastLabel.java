package edu.msoe.envsim.utilities.apputils.ui.common;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;
import org.jetbrains.annotations.NotNull;

/**
 * A short message that appears at the bottom of the game pane and fades away by itself. For confirming something
 * that has no window of its own, such as a quick save.
 * <p>
 * This node is meant to be added to the game pane. It positions itself at the bottom center.
 * </p>
 */
public class ToastLabel extends Label {
    private static final double SECONDS_BEFORE_FADING = 1.5;
    private static final double SECONDS_TO_FADE = 0.5;
    private static final double BOTTOM_MARGIN = 30;

    private final SequentialTransition fadeAway;

    public ToastLabel() {
        getStyleClass().addAll("panel", "value-label");
        setStyle("-fx-padding: 8 16;");
        setVisible(false);
        // Clicks on the message fall through to the world
        setMouseTransparent(true);
        StackPane.setAlignment(this, Pos.BOTTOM_CENTER);
        StackPane.setMargin(this, new Insets(0, 0, BOTTOM_MARGIN, 0));

        FadeTransition fade = new FadeTransition(Duration.seconds(SECONDS_TO_FADE), this);
        fade.setFromValue(1.0);
        fade.setToValue(0.0);
        fadeAway = new SequentialTransition(new PauseTransition(Duration.seconds(SECONDS_BEFORE_FADING)), fade);
        fadeAway.setOnFinished(_ -> setVisible(false));
    }

    /**
     * Shows {@code message}, replacing the one that is showing if there is one.
     */
    public void show(@NotNull String message) {
        setText(message);
        setOpacity(1.0);
        setVisible(true);
        fadeAway.playFromStart();
    }
}