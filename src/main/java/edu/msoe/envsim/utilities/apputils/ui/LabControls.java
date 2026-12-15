package edu.msoe.envsim.utilities.apputils.ui;

import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.apputils.FoodLibrary;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The small controls the Lab's test world and training pages are built from, so the two look and act the same.
 */
final class LabControls {
    static final double SETUP_COLUMN_WIDTH = 320;

    interface ChoiceListener {
        void onChosen(int choice);
    }

    private LabControls() {
    }

    /**
     * @return Buttons joined into one bar, where the chosen one is filled in, like the Settings page's
     */
    static @NotNull HBox createSegmentedBar(@NotNull List<String> names, int initialChoice, @NotNull ChoiceListener onChosen) {
        HBox bar = new HBox();
        List<Button> buttons = new ArrayList<>();
        for (int choice = 0; choice < names.size(); choice++) {
            Button button = new Button(names.get(choice));
            button.getStyleClass().setAll("button", "segment");
            if (choice == 0) button.getStyleClass().add("segment-first");
            if (choice == names.size() - 1) button.getStyleClass().add("segment-last");
            if (choice == initialChoice) button.getStyleClass().add("segment-selected");
            button.setFocusTraversable(false);
            int thisChoice = choice;
            button.setOnAction(_ -> {
                buttons.forEach(otherButton -> otherButton.getStyleClass().remove("segment-selected"));
                button.getStyleClass().add("segment-selected");
                onChosen.onChosen(thisChoice);
            });
            buttons.add(button);
            bar.getChildren().add(button);
        }
        return bar;
    }

    static @NotNull Label createSectionTitle(@NotNull String title) {
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("telemetry-category-label");
        VBox.setMargin(titleLabel, new Insets(6, 0, 0, 0));
        return titleLabel;
    }

    static @NotNull Button createSmallButton(@NotNull String text, @NotNull Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("sim-button");
        button.setFocusTraversable(false);
        button.setStyle("-fx-font-size: 12px; -fx-padding: 6 12;");
        button.setOnAction(_ -> action.run());
        return button;
    }

    static @NotNull Button createTinyButton(@NotNull String text, @NotNull Runnable action) {
        Button button = createSmallButton(text, action);
        button.setStyle("-fx-font-size: 12px; -fx-padding: 2 8;");
        return button;
    }

    /**
     * @return The food library's foods, which the Lab's worlds are played with, like a new game. The built-in foods if it can't be read.
     */
    static @NotNull List<Food.FoodType> loadLibraryFoodTypes() {
        try {
            return FoodLibrary.load();
        } catch (IOException exception) {
            return Food.BUILT_IN_FOOD_TYPES;
        }
    }
}
