package edu.msoe.envsim.utilities.apputils.ui.common;

import javafx.scene.control.Button;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * Buttons joined into one bar, one for each choice, where the button for the chosen one is filled in, like the
 * Settings page's choices. The ends of the bar are rounded, and the buttons between them are square so they join up.
 */
public final class SegmentedBar extends HBox {
    private final List<Button> buttons = new ArrayList<>();
    private int choice;
    private @NotNull IntConsumer onChosen;

    /**
     * @param names         The name of each choice, from left to right
     * @param initialChoice Which choice is picked to start with, counting from 0
     * @param onChosen      Told which choice the player picks, each time they pick a different one
     */
    public SegmentedBar(@NotNull List<String> names, int initialChoice, @NotNull IntConsumer onChosen) {
        this.onChosen = onChosen;
        setMaxWidth(Region.USE_PREF_SIZE);
        for (int choiceIndex = 0; choiceIndex < names.size(); choiceIndex++) {
            Button button = new Button(names.get(choiceIndex));
            button.getStyleClass().setAll("button", "segment");
            if (choiceIndex == 0) button.getStyleClass().add("segment-first");
            if (choiceIndex == names.size() - 1) button.getStyleClass().add("segment-last");
            button.setFocusTraversable(false);
            int thisChoice = choiceIndex;
            button.setOnAction(_ -> {
                if (thisChoice == choice) return;
                showChoice(thisChoice);
                this.onChosen.accept(thisChoice);
            });
            buttons.add(button);
            getChildren().add(button);
        }
        showChoice(initialChoice);
    }

    /**
     * @param onChosen Told which choice the player picks from now on, each time they pick a different one
     */
    public void setOnChosen(@NotNull IntConsumer onChosen) {
        this.onChosen = onChosen;
    }

    public int getChoice() {
        return choice;
    }

    /**
     * Shows {@code choice} as the one picked, without telling the listener, since the player didn't pick it.
     * A choice that isn't one of the bar's, like -1, shows none picked.
     */
    public void showChoice(int choice) {
        this.choice = choice;
        for (int choiceIndex = 0; choiceIndex < buttons.size(); choiceIndex++) {
            buttons.get(choiceIndex).getStyleClass().remove("segment-selected");
            if (choiceIndex == choice) buttons.get(choiceIndex).getStyleClass().add("segment-selected");
        }
    }
}
