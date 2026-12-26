package edu.msoe.envsim.utilities.apputils.ui.common;

import javafx.geometry.Orientation;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import org.jetbrains.annotations.NotNull;

/**
 * A row with one group of buttons at its left end and another at its right end. When there isn't enough room for both on
 * one line, such as in a small window, the right group goes on a line of its own instead of the buttons' text being cut off.
 */
public class SplitButtonRow extends Pane {
    private final double gap;
    private final Region leftGroup;
    private final Region rightGroup;

    /**
     * @param gap The least space between the groups, whether they are beside each other or on two lines
     */
    public SplitButtonRow(double gap, @NotNull Region leftGroup, @NotNull Region rightGroup) {
        this.gap = gap;
        this.leftGroup = leftGroup;
        this.rightGroup = rightGroup;
        getChildren().addAll(leftGroup, rightGroup);
    }

    private boolean fitOnOneLine(double width) {
        return width >= leftGroup.prefWidth(-1) + gap + rightGroup.prefWidth(-1);
    }

    @Override
    public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override
    protected double computeMinWidth(double height) {
        return Math.max(leftGroup.minWidth(-1), rightGroup.minWidth(-1));
    }

    @Override
    protected double computePrefWidth(double height) {
        return leftGroup.prefWidth(-1) + gap + rightGroup.prefWidth(-1);
    }

    @Override
    protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override
    protected double computePrefHeight(double width) {
        double leftHeight = leftGroup.prefHeight(-1);
        double rightHeight = rightGroup.prefHeight(-1);
        boolean onOneLine = width < 0 || fitOnOneLine(width);
        return onOneLine ? Math.max(leftHeight, rightHeight) : leftHeight + gap + rightHeight;
    }

    @Override
    protected void layoutChildren() {
        double width = getWidth();
        double leftWidth = Math.min(width, leftGroup.prefWidth(-1));
        double rightWidth = Math.min(width, rightGroup.prefWidth(-1));
        double leftHeight = leftGroup.prefHeight(-1);
        double rightHeight = rightGroup.prefHeight(-1);
        if (fitOnOneLine(width)) {
            leftGroup.resizeRelocate(0, (getHeight() - leftHeight) / 2, leftWidth, leftHeight);
            rightGroup.resizeRelocate(width - rightWidth, (getHeight() - rightHeight) / 2, rightWidth, rightHeight);
        } else {
            leftGroup.resizeRelocate(0, 0, leftWidth, leftHeight);
            rightGroup.resizeRelocate(width - rightWidth, leftHeight + gap, rightWidth, rightHeight);
        }
    }
}
