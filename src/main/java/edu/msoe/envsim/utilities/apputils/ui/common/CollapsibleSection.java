package edu.msoe.envsim.utilities.apputils.ui.common;

import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.jetbrains.annotations.NotNull;

/**
 * A titled card whose contents can be folded away by clicking the header. Matches the look of the
 * collapsible sections in the agent inspector.
 * <p>
 * When it is inside an {@link HBox}, it shares the row with its neighbors while it is open, and shrinks to just its
 * header when it is folded away, so the neighbors can use the room.
 * </p>
 */
public class CollapsibleSection extends VBox {
    private static final String ARROW_EXPANDED = "▼";
    private static final String ARROW_COLLAPSED = "▶";

    private final Label arrowLabel = new Label();
    private final Label titleLabel;
    private final HBox header;
    private final VBox contentBox = new VBox(10);

    public CollapsibleSection(@NotNull String title, boolean expanded, @NotNull Node... contents) {
        setStyle("-fx-background-color: rgba(40, 40, 40, 0.6); -fx-background-radius: 6; -fx-border-color: #444; -fx-border-radius: 6;");

        arrowLabel.getStyleClass().add("telemetry-category-label");
        arrowLabel.setStyle("-fx-font-size: 9px;");

        titleLabel = new Label(title);
        titleLabel.getStyleClass().add("telemetry-category-label");

        HBox spacer = new HBox();
        spacer.setMinWidth(6);

        header = new HBox(arrowLabel, spacer, titleLabel);
        header.setStyle("-fx-padding: 8 10; -fx-cursor: hand;");
        header.setOnMouseClicked(_ -> setExpanded(!isExpanded()));

        contentBox.setStyle("-fx-padding: 0 10 10 10;");
        contentBox.getChildren().addAll(contents);

        getChildren().addAll(header, contentBox);
        setExpanded(expanded);
    }

    /**
     * Makes the header bigger, for a section that holds other sections, so it stands out from them.
     */
    public void makeLarge() {
        titleLabel.setStyle("-fx-font-size: 14px;");
        arrowLabel.setStyle("-fx-font-size: 12px;");
        header.setStyle("-fx-padding: 12 14; -fx-cursor: hand;");
        contentBox.setStyle("-fx-padding: 0 14 14 14;");
        setStyle("-fx-background-color: rgba(50, 50, 50, 0.55); -fx-background-radius: 8; -fx-border-color: #555; -fx-border-radius: 8;");
    }

    public boolean isExpanded() {
        return contentBox.isVisible();
    }

    public void setExpanded(boolean expanded) {
        contentBox.setVisible(expanded);
        contentBox.setManaged(expanded);
        arrowLabel.setText(expanded ? ARROW_EXPANDED : ARROW_COLLAPSED);
        HBox.setHgrow(this, expanded ? Priority.ALWAYS : Priority.NEVER);
    }
}