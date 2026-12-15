package edu.msoe.envsim.utilities.apputils.ui.menu;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.jetbrains.annotations.NotNull;

/**
 * Covers the whole game pane with a message and a spinner while something slow happens in the background, such as
 * creating a new world. It catches every click, so nothing underneath can be used until it is hidden.
 * <p>
 * This node adds itself to the game pane when shown, on top of everything else (the main menu included).
 * </p>
 */
public class LoadingPane extends StackPane {
    private static final double SPINNER_SIZE = 48;

    private final StackPane gamePane;
    private final Label messageLabel = new Label();

    /**
     * @param gamePane The pane this covers while it is showing
     */
    public LoadingPane(@NotNull StackPane gamePane) {
        this.gamePane = gamePane;

        // Opaque like the main menu, which it usually covers
        setStyle("-fx-background-color: #151515;");
        setAlignment(Pos.CENTER);
        setMaxWidth(Double.MAX_VALUE);
        setMaxHeight(Double.MAX_VALUE);

        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setMaxSize(SPINNER_SIZE, SPINNER_SIZE);
        messageLabel.getStyleClass().add("title-label");

        VBox content = new VBox(16, spinner, messageLabel);
        content.setAlignment(Pos.CENTER);
        getChildren().add(content);
    }

    /**
     * Shows {@code message}, replacing the one that is showing if there is one.
     */
    public void show(@NotNull String message) {
        messageLabel.setText(message);
        if (!isShowing()) {
            gamePane.getChildren().add(this);
        }
    }

    public void hide() {
        gamePane.getChildren().remove(this);
    }

    public boolean isShowing() {
        return getParent() != null;
    }
}