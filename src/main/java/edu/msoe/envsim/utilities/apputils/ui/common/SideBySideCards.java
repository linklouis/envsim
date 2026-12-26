package edu.msoe.envsim.utilities.apputils.ui.common;

import javafx.geometry.Orientation;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import org.jetbrains.annotations.NotNull;

/**
 * Two cards next to each other, each with half of the width. When there isn't enough room for both to show everything
 * in them, such as in a small window, the second one goes under the first, and each gets the whole width.
 */
public class SideBySideCards extends Pane {
    private final double gap;
    private Region firstCard;
    private Region secondCard;

    /**
     * @param gap The space between the cards. They are added with {@link #setCards}.
     */
    public SideBySideCards(double gap) {
        this.gap = gap;
    }

    public final void setCards(@NotNull Region firstCard, @NotNull Region secondCard) {
        this.firstCard = firstCard;
        this.secondCard = secondCard;
        getChildren().setAll(firstCard, secondCard);
    }

    private boolean fitSideBySide(double width) {
        double widestMinimum = Math.max(firstCard.minWidth(-1), secondCard.minWidth(-1));
        return width >= 2 * widestMinimum + gap;
    }

    @Override
    public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override
    protected double computeMinWidth(double height) {
        return Math.max(firstCard.minWidth(-1), secondCard.minWidth(-1));
    }

    @Override
    protected double computePrefWidth(double height) {
        return 2 * Math.max(firstCard.prefWidth(-1), secondCard.prefWidth(-1)) + gap;
    }

    @Override
    protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override
    protected double computePrefHeight(double width) {
        double usedWidth = (width >= 0) ? width : prefWidth(-1);
        if (fitSideBySide(usedWidth)) {
            double cardWidth = (usedWidth - gap) / 2;
            return Math.max(firstCard.prefHeight(cardWidth), secondCard.prefHeight(cardWidth));
        }
        return firstCard.prefHeight(usedWidth) + gap + secondCard.prefHeight(usedWidth);
    }

    @Override
    protected void layoutChildren() {
        double width = getWidth();
        if (fitSideBySide(width)) {
            double cardWidth = (width - gap) / 2;
            firstCard.resizeRelocate(0, 0, cardWidth, getHeight());
            secondCard.resizeRelocate(cardWidth + gap, 0, cardWidth, getHeight());
        } else {
            double firstCardHeight = firstCard.prefHeight(width);
            firstCard.resizeRelocate(0, 0, width, firstCardHeight);
            secondCard.resizeRelocate(0, firstCardHeight + gap, width, secondCard.prefHeight(width));
        }
    }
}
