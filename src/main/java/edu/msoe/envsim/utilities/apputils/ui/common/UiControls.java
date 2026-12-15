package edu.msoe.envsim.utilities.apputils.ui.common;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The small pieces the app's pages and panels are built from: buttons in their few sizes, titles, captions, hints,
 * cards and the Settings page's rows. They live in one place so they look the same everywhere. See also
 * {@link SegmentedBar}.
 * <p>
 * None of the buttons take the focus when clicked, so the keyboard shortcuts keep working afterwards.
 * </p>
 */
public final class UiControls {
    private static final String CARD_STYLE = "-fx-background-color: rgba(40, 40, 40, 0.6); -fx-background-radius: 6; "
            + "-fx-border-color: #444; -fx-border-radius: 6; -fx-padding: 12;";

    private UiControls() {
    }


    /*
     * Buttons:
     */

    /**
     * @return A button at the default size
     */
    public static @NotNull Button createButton(@NotNull String text, @NotNull Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("sim-button");
        button.setFocusTraversable(false);
        button.setOnAction(_ -> action.run());
        return button;
    }

    /**
     * @return A button for the bottom of a dialog or the top of a page, like Close or Save
     */
    public static @NotNull Button createMediumButton(@NotNull String text, @NotNull Runnable action) {
        Button button = createButton(text, action);
        button.setStyle("-fx-font-size: 13px; -fx-padding: 8 20;");
        return button;
    }

    /**
     * @return A medium button, filled in to stand out as the main thing to press
     */
    public static @NotNull Button createPrimaryButton(@NotNull String text, @NotNull Runnable action) {
        Button button = createMediumButton(text, action);
        markAsPrimary(button);
        return button;
    }

    /**
     * @return A button for inside a card or a row of choices
     */
    public static @NotNull Button createSmallButton(@NotNull String text, @NotNull Runnable action) {
        Button button = createButton(text, action);
        button.setStyle("-fx-font-size: 12px; -fx-padding: 6 12;");
        return button;
    }

    /**
     * @return A small button, filled in to stand out as the main thing to press
     */
    public static @NotNull Button createSmallPrimaryButton(@NotNull String text, @NotNull Runnable action) {
        Button button = createSmallButton(text, action);
        markAsPrimary(button);
        return button;
    }

    /**
     * @return A small button, colored as one that deletes or kills something
     */
    public static @NotNull Button createSmallDangerButton(@NotNull String text, @NotNull Runnable action) {
        Button button = createSmallButton(text, action);
        markAsDanger(button);
        return button;
    }

    /**
     * @return A button just big enough for a symbol, like + or ✕
     */
    public static @NotNull Button createTinyButton(@NotNull String text, @NotNull Runnable action) {
        Button button = createButton(text, action);
        button.setStyle("-fx-font-size: 12px; -fx-padding: 2 8;");
        button.setMinWidth(Region.USE_PREF_SIZE);
        return button;
    }

    /**
     * @return A button for the Settings page and the pages laid out like it
     */
    public static @NotNull Button createSettingsButton(@NotNull String text, @NotNull Runnable action) {
        Button button = createButton(text, action);
        button.getStyleClass().add("settings-button");
        return button;
    }

    /**
     * Fills {@code button} in, to stand out as the main thing to press
     */
    public static void markAsPrimary(@NotNull Button button) {
        button.getStyleClass().remove("sim-button");
        button.getStyleClass().add("selected-button");
    }

    /**
     * Colors {@code button} as one that deletes or kills something
     */
    public static void markAsDanger(@NotNull Button button) {
        button.getStyleClass().remove("sim-button");
        button.getStyleClass().add("danger-button");
    }

    /**
     * Shows {@code button} filled in while what it turns on is on, like a toggle
     */
    public static void setSelectedStyle(@NotNull Button button, boolean selected) {
        button.getStyleClass().removeAll("sim-button", "selected-button");
        button.getStyleClass().add(selected ? "selected-button" : "sim-button");
    }

    /**
     * Lets buttons in a row share the row's width evenly.
     */
    public static void stretch(@NotNull Button @NotNull ... buttons) {
        for (Button button : buttons) {
            button.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(button, Priority.ALWAYS);
        }
    }

    /**
     * @return A row with {@code leftButton} at the left and {@code rightButtons} at the right, like the bottom of a dialog
     */
    public static @NotNull HBox createButtonRow(@NotNull Button leftButton, @NotNull Button... rightButtons) {
        HBox spacer = new HBox();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox row = new HBox(12, leftButton, spacer);
        row.getChildren().addAll(rightButtons);
        row.setAlignment(Pos.CENTER);
        return row;
    }


    /*
     * Text:
     */

    /**
     * @return A big title for the top of a page or dialog
     */
    public static @NotNull Label createPageTitle(@NotNull String text) {
        Label label = new Label(text);
        label.getStyleClass().add("title-label");
        label.setStyle("-fx-font-size: 18px;");
        return label;
    }

    /**
     * @return A title over a section of a page, in capitals, like "TERRAIN"
     */
    public static @NotNull Label createSectionTitle(@NotNull String title) {
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("telemetry-category-label");
        VBox.setMargin(titleLabel, new Insets(6, 0, 0, 0));
        return titleLabel;
    }

    /**
     * @return A grey, bold label, for naming the thing beside it
     */
    public static @NotNull Label createCaption(@NotNull String text) {
        Label label = new Label(text);
        label.getStyleClass().add("caption-label");
        return label;
    }

    /**
     * @return Small grey text that explains the controls above it, wrapped to the width it is given
     */
    public static @NotNull Label createHint(@NotNull String text) {
        Label hintLabel = new Label(text);
        hintLabel.getStyleClass().add("caption-label");
        hintLabel.setStyle("-fx-font-size: 10px; -fx-font-weight: normal;");
        hintLabel.setWrapText(true);
        hintLabel.setMaxWidth(Double.MAX_VALUE);
        return hintLabel;
    }


    /*
     * Cards and rows:
     */

    /**
     * @return A box with a dark background and a section title, holding {@code contents}
     */
    public static @NotNull VBox createCard(@NotNull String title, @NotNull Node... contents) {
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("telemetry-category-label");
        VBox card = new VBox(10, titleLabel);
        card.getChildren().addAll(contents);
        card.setStyle(CARD_STYLE);
        card.setAlignment(Pos.TOP_CENTER);
        card.setFillWidth(true);
        return card;
    }

    /**
     * @return A Settings page row: a name and description on the left, and a control on the right
     */
    public static @NotNull HBox createSettingsRow(@NotNull String name, @NotNull String description, @NotNull Node control) {
        return createSettingsRow(name, createSettingsDescription(description), null, control);
    }

    /**
     * @param descriptionLabel The description, as a label the caller can keep changing
     * @param badgeText        A small tag next to the name, such as "Needs restart", or {@code null} for none
     * @return A Settings page row: a name and description on the left, and a control on the right
     */
    public static @NotNull HBox createSettingsRow(@NotNull String name, @NotNull Label descriptionLabel, @Nullable String badgeText,
                                                  @NotNull Node control) {
        Label nameLabel = new Label(name);
        nameLabel.getStyleClass().add("settings-name");
        HBox nameRow = new HBox(8, nameLabel);
        nameRow.setAlignment(Pos.CENTER_LEFT);
        if (badgeText != null) {
            Label badgeLabel = new Label(badgeText);
            badgeLabel.getStyleClass().add("settings-badge");
            nameRow.getChildren().add(badgeLabel);
        }

        // Takes whatever width the control leaves, and wraps the description to fit. Its preferred width isn't set to
        // zero to share the row, since the description would then be measured one word per line and make the row huge.
        VBox textColumn = new VBox(3, nameRow, descriptionLabel);
        HBox.setHgrow(textColumn, Priority.ALWAYS);
        textColumn.setMinWidth(0);

        HBox controlColumn = new HBox(control);
        controlColumn.setAlignment(Pos.CENTER_RIGHT);
        controlColumn.setMinWidth(Region.USE_PREF_SIZE);

        HBox row = new HBox(24, textColumn, controlColumn);
        row.getStyleClass().add("settings-row");
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /**
     * @return The description under the name of a Settings page row
     */
    public static @NotNull Label createSettingsDescription(@NotNull String text) {
        Label descriptionLabel = new Label(text);
        descriptionLabel.getStyleClass().add("settings-description");
        descriptionLabel.setWrapText(true);
        descriptionLabel.setMinHeight(Region.USE_PREF_SIZE);
        return descriptionLabel;
    }

    /**
     * @return A heading over a column of a Settings page table, which shares its row's width with the other headings
     */
    public static @NotNull Label createColumnHeading(@NotNull String text) {
        Label heading = new Label(text);
        heading.getStyleClass().add("settings-column-heading");
        heading.setMaxWidth(Double.MAX_VALUE);
        heading.setPrefWidth(0);
        return heading;
    }
}
