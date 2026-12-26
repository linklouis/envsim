package edu.msoe.envsim.utilities.apputils.ui.common;

import javafx.application.Platform;
import javafx.scene.control.ColorPicker;

/**
 * A color picker that knows when Escape was pressed to close its colors, so the same press doesn't also close the page it is on.
 */
public class EscapableColorPicker extends ColorPicker {
    /** Whether the colors are open, or were when the key that is being handled right now was pressed */
    private boolean openForThisKey = false;

    public EscapableColorPicker() {
        showingProperty().addListener((_, _, showing) -> {
            if (showing) {
                openForThisKey = true;
            } else {
                // The colors close themselves on Escape before the page hears about the key, so this waits until it has
                Platform.runLater(() -> openForThisKey = isShowing());
            }
        });
    }

    /**
     * Call when Escape is pressed.
     *
     * @return Whether Escape was for the colors, which are closed now
     */
    public boolean onEscapePressed() {
        if (!openForThisKey) return false;
        hide();
        return true;
    }
}
