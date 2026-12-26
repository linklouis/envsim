package edu.msoe.envsim.utilities.apputils.ui.common;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Every popup the game shows, so they all look like the rest of the UI and all wrap their text the same way.
 * <p>
 * The text wraps onto as many lines as it needs, and a message that is very long scrolls instead of running off the popup.
 * Every popup waits for the player to answer it, like an {@link javafx.scene.control.Alert} does.
 * </p>
 */
public final class Popups {
    private static final String STYLESHEET_PATH = "/edu/msoe/envsim/style.css";
    private static final double CONTENT_WIDTH = 420;
    /** Longer messages than this are put in a scrolling box, so a huge error can't make a popup taller than the screen. */
    private static final int LONGEST_MESSAGE_WITHOUT_SCROLLING = 400;
    private static final double SCROLLING_MESSAGE_HEIGHT = 200;
    private static final double LIST_ROW_HEIGHT = 28;
    private static final int MOST_LIST_ROWS_SHOWN = 8;

    private Popups() {
    }

    /**
     * Tells the player that something went wrong, and waits for them to dismiss it.
     *
     * @param header  What failed, such as "Could not save the game."
     * @param message Why, or {@code null} if nothing more is known
     */
    public static void showError(@NotNull String title, @NotNull String header, @Nullable String message) {
        String shownMessage = (message != null && !message.isBlank()) ? message : "An unexpected error occurred.";
        Dialog<ButtonType> dialog = createDialog(title, header, createMessageNode(shownMessage), ButtonType.OK);
        dialog.showAndWait();
    }

    /**
     * Tells the player something, and waits for them to dismiss it.
     */
    public static void showMessage(@NotNull String title, @NotNull String header, @NotNull String message) {
        createDialog(title, header, createMessageNode(message), ButtonType.OK).showAndWait();
    }

    /**
     * Asks the player to confirm something, and waits for their answer.
     *
     * @return Whether they pressed OK
     */
    public static boolean confirm(@NotNull String title, @NotNull String header, @NotNull String message) {
        Dialog<ButtonType> dialog = createDialog(title, header, createMessageNode(message), ButtonType.OK, ButtonType.CANCEL);
        Optional<ButtonType> answer = dialog.showAndWait();
        return answer.isPresent() && answer.get() == ButtonType.OK;
    }

    /**
     * What the player answered {@link #askToSave} with
     */
    public enum SaveAnswer {
        SAVE,
        DONT_SAVE,
        CANCEL
    }

    /**
     * Asks the player whether to save something before it is lost, and waits for their answer.
     */
    public static @NotNull SaveAnswer askToSave(@NotNull String title, @NotNull String header, @NotNull String message) {
        ButtonType saveButton = new ButtonType("Save", ButtonBar.ButtonData.YES);
        ButtonType dontSaveButton = new ButtonType("Don't Save", ButtonBar.ButtonData.NO);
        Optional<ButtonType> answer = createDialog(title, header, createMessageNode(message),
                saveButton, dontSaveButton, ButtonType.CANCEL).showAndWait();
        if (answer.isEmpty()) return SaveAnswer.CANCEL;
        if (answer.get() == saveButton) return SaveAnswer.SAVE;
        return (answer.get() == dontSaveButton) ? SaveAnswer.DONT_SAVE : SaveAnswer.CANCEL;
    }

    /**
     * Asks the player to type a line of text.
     *
     * @param prompt      What the text is, shown above the text box
     * @param initialText What the text box starts with
     * @return What they typed, or empty if they cancelled
     */
    public static @NotNull Optional<String> askForText(@NotNull String title, @NotNull String header,
                                                       @NotNull String prompt, @NotNull String initialText) {
        Label promptLabel = createLabel(prompt, "caption-label");
        TextField textField = new TextField(initialText);
        textField.getStyleClass().add("popup-text-field");
        VBox body = new VBox(8, promptLabel, textField);

        Dialog<ButtonType> dialog = createDialog(title, header, body, ButtonType.OK, ButtonType.CANCEL);
        Platform.runLater(textField::requestFocus);
        Optional<ButtonType> answer = dialog.showAndWait();
        return (answer.isPresent() && answer.get() == ButtonType.OK) ? Optional.of(textField.getText()) : Optional.empty();
    }

    /**
     * Asks the player to pick one of some choices.
     *
     * @param prompt  What is being chosen, shown above the list
     * @param choices What they can pick from. The first starts out picked.
     * @return What they picked, or empty if they cancelled
     */
    public static @NotNull Optional<String> chooseOne(@NotNull String title, @NotNull String header,
                                                      @NotNull String prompt, @NotNull List<String> choices) {
        return chooseOne(title, header, prompt, choices, null);
    }

    /**
     * Like {@link #chooseOne(String, String, String, List)}, except that {@code initiallyChosen} starts out picked, if it is one of the choices.
     */
    public static @NotNull Optional<String> chooseOne(@NotNull String title, @NotNull String header, @NotNull String prompt,
                                                      @NotNull List<String> choices, @Nullable String initiallyChosen) {
        Label promptLabel = createLabel(prompt, "caption-label");
        ListView<String> choiceList = new ListView<>();
        choiceList.getItems().addAll(choices);
        choiceList.getStyleClass().add("popup-list");
        choiceList.setPrefHeight(Math.min(choices.size(), MOST_LIST_ROWS_SHOWN) * LIST_ROW_HEIGHT + 4);
        choiceList.setFixedCellSize(LIST_ROW_HEIGHT);
        // Otherwise the dialog can squeeze it, cutting the last row off
        choiceList.setMinHeight(Region.USE_PREF_SIZE);
        if (initiallyChosen != null && choices.contains(initiallyChosen)) {
            choiceList.getSelectionModel().select(initiallyChosen);
            choiceList.scrollTo(initiallyChosen);
        } else {
            choiceList.getSelectionModel().selectFirst();
        }
        VBox body = new VBox(8, promptLabel, choiceList);

        Dialog<ButtonType> dialog = createDialog(title, header, body, ButtonType.OK, ButtonType.CANCEL);
        Optional<ButtonType> answer = dialog.showAndWait();
        String picked = choiceList.getSelectionModel().getSelectedItem();
        return (answer.isPresent() && answer.get() == ButtonType.OK && picked != null) ? Optional.of(picked) : Optional.empty();
    }

    /**
     * What the player answered {@link #chooseSeveral} with.
     *
     * @param answer        The button they pressed, or {@code null} if they closed the popup
     * @param chosenIndices Where the choices they ticked are in the list of choices, in order
     */
    public record SeveralChosen(@Nullable ButtonType answer, @NotNull List<Integer> chosenIndices) {
    }

    /**
     * Asks the player to tick any number of choices, all ticked to start with, and to press one of {@code buttonTypes}.
     *
     * @param message What the choices are for, shown above them
     */
    public static @NotNull SeveralChosen chooseSeveral(@NotNull String title, @NotNull String header, @NotNull String message,
                                                       @NotNull List<String> choices, @NotNull ButtonType... buttonTypes) {
        List<CheckBox> checkBoxes = new ArrayList<>();
        VBox choiceBox = new VBox(6);
        for (String choice : choices) {
            CheckBox checkBox = new CheckBox(choice);
            checkBox.getStyleClass().add("value-label");
            checkBox.setSelected(true);
            checkBoxes.add(checkBox);
            choiceBox.getChildren().add(checkBox);
        }
        VBox body = new VBox(10, createMessageNode(message), choiceBox);

        Dialog<ButtonType> dialog = createDialog(title, header, body, buttonTypes);
        Optional<ButtonType> answer = dialog.showAndWait();
        List<Integer> chosenIndices = new ArrayList<>();
        for (int choiceIndex = 0; choiceIndex < checkBoxes.size(); choiceIndex++) {
            if (checkBoxes.get(choiceIndex).isSelected()) chosenIndices.add(choiceIndex);
        }
        return new SeveralChosen(answer.orElse(null), chosenIndices);
    }

    public static @NotNull Dialog<ButtonType> createDialog(@NotNull String title, @NotNull String header, @NotNull Node body,
                                                            @NotNull ButtonType... buttonTypes) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.setResizable(true);

        Label headerLabel = createLabel(header, "title-label");
        VBox content = new VBox(12, headerLabel, body);
        content.setPadding(new Insets(20, 20, 8, 20));
        content.setPrefWidth(CONTENT_WIDTH);

        DialogPane dialogPane = dialog.getDialogPane();
        dialogPane.getStylesheets().add(Popups.class.getResource(STYLESHEET_PATH).toExternalForm());
        dialogPane.getStyleClass().add("popup");
        dialogPane.setContent(content);
        // Without this, the pane can end up shorter than its wrapped text and cut the last lines off
        dialogPane.setMinHeight(Region.USE_PREF_SIZE);
        dialogPane.getButtonTypes().addAll(buttonTypes);

        for (ButtonType buttonType : buttonTypes) {
            Node button = dialogPane.lookupButton(buttonType);
            button.getStyleClass().add("sim-button");
            button.setStyle("-fx-padding: 6 18;");
        }
        return dialog;
    }

    public static @NotNull Node createMessageNode(@NotNull String message) {
        Label messageLabel = createLabel(message, "value-label");
        if (message.length() <= LONGEST_MESSAGE_WITHOUT_SCROLLING) return messageLabel;

        ScrollPane scrollPane = new ScrollPane(messageLabel);
        scrollPane.setFitToWidth(true);
        scrollPane.getStyleClass().add("transparent-scroll-pane");
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setPrefViewportHeight(SCROLLING_MESSAGE_HEIGHT);
        return scrollPane;
    }

    private static @NotNull Label createLabel(@NotNull String text, @NotNull String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        label.setWrapText(true);
        label.setMaxWidth(CONTENT_WIDTH);
        // A wrapped label otherwise reports the height of a single line, which is what cut the text off before
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }
}
