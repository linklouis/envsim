package edu.msoe.envsim.utilities.apputils.ui.common;

import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.StackPane;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Holds a button that explains why it can't be pressed. A disabled button doesn't hear the mouse, so it never shows a
 * tooltip of its own. This shows it instead.
 */
public class ExplainedButton extends StackPane {
    private final Button button;
    private @Nullable Tooltip explanation = null;

    public ExplainedButton(@NotNull Button button) {
        super(button);
        this.button = button;
        setMaxWidth(USE_PREF_SIZE);
        setMaxHeight(USE_PREF_SIZE);
    }

    /**
     * @param reason Why the button can't be pressed, or {@code null} if it can
     */
    public void setReasonDisabled(@Nullable String reason) {
        button.setDisable(reason != null);
        if (explanation != null) Tooltip.uninstall(this, explanation);
        explanation = (reason != null) ? new Tooltip(reason) : null;
        if (explanation != null) Tooltip.install(this, explanation);
    }
}
