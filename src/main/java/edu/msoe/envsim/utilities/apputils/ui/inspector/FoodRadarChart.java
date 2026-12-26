package edu.msoe.envsim.utilities.apputils.ui.inspector;

import edu.msoe.envsim.entities.Food;
import javafx.geometry.Orientation;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * A radar chart of an agent's food preferences, with one axis for each type of food. Each axis is drawn in the color
 * of the food type it stands for, so it is clear which preference is which.
 * <p>
 * The chart stretches to fill the width its container gives it, then picks its own height so the chart and every
 * label fit. Labels are measured, so longer food names make the chart shrink instead of getting cut off.
 * </p>
 * <p>
 * The line out to a food the agent likes so little that eating it poisons the agent is drawn in red.
 * </p>
 */
public class FoodRadarChart extends Canvas {
    private static final double MIN_NORMALIZED_VALUE = 0.1;
    private static final Color OUTLINE_COLOR = Color.web("#88c0d0");
    private static final Color GRID_COLOR = Color.web("#444444");
    private static final Color POISONOUS_AXIS_COLOR = Color.web("#bf616a");
    private static final double POISONOUS_AXIS_WIDTH = 2.0;

    /** The width asked for when nothing else decides it. The chart grows past this if its container is wider. */
    private static final double PREFERRED_WIDTH = 240;
    private static final double MIN_WIDTH = 140;
    /** Keeps the chart from taking over the inspector when the inspector is very wide. */
    private static final double MAX_CHART_RADIUS = 90;
    private static final double MIN_CHART_RADIUS = 20;
    /** The space between the end of an axis and the start of its label. */
    private static final double LABEL_GAP = 6;
    /** The space kept free around the edge of the canvas. */
    private static final double EDGE_MARGIN = 3;
    private static final double VERTEX_DOT_RADIUS = 3.5;
    private static final Font LABEL_FONT = Font.font(11);
    /** Longer names than this are cut short with dots, since a long label would leave the chart itself no room. */
    private static final double LONGEST_LABEL_WIDTH = 72;

    /** Labels this close to straight up or down are centered on their axis, and the rest are pushed out to the side. */
    private static final double CENTERED_LABEL_COSINE_LIMIT = 0.3;

    /*
     * One axis for each of the game's food types. The food types can be different in each game, so these are worked
     * out again whenever they change (see {@link #matchAxesToFoodTypes}).
     */
    /** The food types the axes were last made for */
    private @NotNull List<Food.FoodType> axesFoodTypes = List.of();
    private int axisCount;
    /** Evenly spaced, starting straight up and going clockwise. */
    private double[] axisAngles;
    /** The foods' names, cut short where they are too long */
    private String[] labelTexts;
    private double[] labelWidths;
    private final double labelHeight;
    /** The last preferences drawn, so the chart can draw itself again when it is resized. */
    private double @Nullable [] lastPreferences = null;

    /**
     * Needed so the chart can be created from FXML.
     */
    public FoodRadarChart() {
        this(PREFERRED_WIDTH, 0);
    }

    public FoodRadarChart(double width, double height) {
        super(width, height);

        Text measuringText = new Text("Food");
        measuringText.setFont(LABEL_FONT);
        labelHeight = measuringText.getLayoutBounds().getHeight();
        // Until it is first drawn, the chart is laid out for the built-in foods
        matchAxesToFoodTypes(Food.BUILT_IN_FOOD_TYPES);
    }

    /**
     * Makes an axis for each of {@code foodTypes}, and measures their labels, if the food types have changed since
     * the axes were last made.
     *
     * @return Whether the axes changed
     */
    private boolean matchAxesToFoodTypes(@NotNull List<Food.FoodType> foodTypes) {
        if (foodTypes == axesFoodTypes) return false;

        axesFoodTypes = foodTypes;
        axisCount = foodTypes.size();
        axisAngles = new double[axisCount];
        labelTexts = new String[axisCount];
        labelWidths = new double[axisCount];
        Text measuringText = new Text();
        measuringText.setFont(LABEL_FONT);
        for (int axis = 0; axis < axisCount; axis++) {
            axisAngles[axis] = -Math.PI / 2.0 + 2.0 * Math.PI * axis / axisCount;
            labelTexts[axis] = shortenToFit(foodTypes.get(axis).getDisplayName(), measuringText);
            labelWidths[axis] = measureWidth(labelTexts[axis], measuringText);
        }
        return true;
    }

    /**
     * @return {@code name}, or if that is wider than {@link #LONGEST_LABEL_WIDTH}, as much of the start of it as fits and then dots
     */
    private static @NotNull String shortenToFit(@NotNull String name, @NotNull Text measuringText) {
        String shortenedName = name;
        int charactersKept = name.length();
        while (charactersKept > 1 && measureWidth(shortenedName, measuringText) > LONGEST_LABEL_WIDTH) {
            charactersKept--;
            shortenedName = name.substring(0, charactersKept).strip() + "…";
        }
        return shortenedName;
    }

    private static double measureWidth(@NotNull String text, @NotNull Text measuringText) {
        measuringText.setText(text);
        return measuringText.getLayoutBounds().getWidth();
    }

    /**
     * Redraws the chart. Each preference is expected to be between 0 and 1.
     *
     * @param preferences One preference for each food type, in the order of the food types
     * @param foodTypes   The food types of the agent's game, which the axes are drawn for
     */
    public void draw(double @NotNull [] preferences, @NotNull List<Food.FoodType> foodTypes) {
        // Other food types can have longer names, which changes the height the chart needs
        if (matchAxesToFoodTypes(foodTypes) && getParent() != null) getParent().requestLayout();
        if (preferences.length != axisCount) {
            throw new IllegalArgumentException("Expected " + axisCount + " food preferences, got " + preferences.length + ".");
        }
        lastPreferences = preferences.clone();

        GraphicsContext gc = getGraphicsContext2D();
        double width = getWidth();
        double height = getHeight();
        gc.clearRect(0, 0, width, height);
        if (width <= 0 || height <= 0) return;

        double chartRadius = calculateChartRadius(width, height);
        double centerX = width / 2.0;
        double centerY = height / 2.0;

        drawGrid(gc, centerX, centerY, chartRadius, preferences);

        double[] vertexX = new double[axisCount];
        double[] vertexY = new double[axisCount];
        for (int axis = 0; axis < axisCount; axis++) {
            double normalized = Math.clamp(preferences[axis], MIN_NORMALIZED_VALUE, 1.0);
            vertexX[axis] = centerX + chartRadius * normalized * Math.cos(axisAngles[axis]);
            vertexY[axis] = centerY + chartRadius * normalized * Math.sin(axisAngles[axis]);
        }

        gc.setFill(Color.web("#88c0d0", 0.35));
        gc.fillPolygon(vertexX, vertexY, axisCount);
        gc.setStroke(OUTLINE_COLOR);
        gc.setLineWidth(2.0);
        gc.strokePolygon(vertexX, vertexY, axisCount);

        gc.setFont(LABEL_FONT);
        gc.setTextBaseline(VPos.CENTER);
        for (int axis = 0; axis < axisCount; axis++) {
            Color foodColor = axesFoodTypes.get(axis).getColor();
            double dotDiameter = VERTEX_DOT_RADIUS * 2;

            gc.setFill(foodColor);
            gc.fillOval(vertexX[axis] - VERTEX_DOT_RADIUS, vertexY[axis] - VERTEX_DOT_RADIUS, dotDiameter, dotDiameter);
            gc.setStroke(Color.web("#cccccc"));
            gc.setLineWidth(0.75);
            gc.strokeOval(vertexX[axis] - VERTEX_DOT_RADIUS, vertexY[axis] - VERTEX_DOT_RADIUS, dotDiameter, dotDiameter);

            drawAxisLabel(gc, axis, centerX, centerY, chartRadius, brighten(foodColor));
        }
    }

    /**
     * Draws the rings and the axes. The axis of a food that poisons the agent is red.
     */
    private void drawGrid(@NotNull GraphicsContext gc, double centerX, double centerY, double chartRadius,
                          double @NotNull [] preferences) {
        gc.setStroke(GRID_COLOR);
        gc.setLineWidth(1.0);
        for (double scale : new double[]{0.25, 0.5, 0.75, 1.0}) {
            double ringRadius = chartRadius * scale;
            for (int axis = 0; axis < axisCount; axis++) {
                int nextAxis = (axis + 1) % axisCount;
                gc.strokeLine(
                        centerX + ringRadius * Math.cos(axisAngles[axis]),
                        centerY + ringRadius * Math.sin(axisAngles[axis]),
                        centerX + ringRadius * Math.cos(axisAngles[nextAxis]),
                        centerY + ringRadius * Math.sin(axisAngles[nextAxis]));
            }
        }

        for (int axis = 0; axis < axisCount; axis++) {
            boolean foodIsPoisonous = Food.FoodPreference.isPoisonous(preferences[axis]);
            gc.setStroke(foodIsPoisonous ? POISONOUS_AXIS_COLOR : GRID_COLOR);
            gc.setLineWidth(foodIsPoisonous ? POISONOUS_AXIS_WIDTH : 1.0);
            gc.strokeLine(centerX, centerY,
                    centerX + chartRadius * Math.cos(axisAngles[axis]),
                    centerY + chartRadius * Math.sin(axisAngles[axis]));
        }
    }

    private void drawAxisLabel(@NotNull GraphicsContext gc, int axis, double centerX, double centerY,
                               double chartRadius, @NotNull Color labelColor) {
        double cosine = Math.cos(axisAngles[axis]);
        double sine = Math.sin(axisAngles[axis]);
        double labelX = centerX + (chartRadius + LABEL_GAP) * cosine;
        double labelY = centerY + (chartRadius + LABEL_GAP) * sine;

        // Labels at the top or bottom are centered and sit just past the end of their axis,
        // on the right they start at the axis, and on the left they end at it
        if (isLabelCentered(axis)) {
            gc.setTextAlign(TextAlignment.CENTER);
            labelY += Math.signum(sine) * labelHeight / 2.0;
        } else {
            gc.setTextAlign(cosine > 0 ? TextAlignment.LEFT : TextAlignment.RIGHT);
        }

        gc.setFill(labelColor);
        gc.fillText(labelTexts[axis], labelX, labelY);
    }

    private boolean isLabelCentered(int axis) {
        return Math.abs(Math.cos(axisAngles[axis])) < CENTERED_LABEL_COSINE_LIMIT;
    }

    /**
     * @return The biggest chart radius that still leaves room for every label inside the given space
     */
    private double calculateChartRadius(double availableWidth, double availableHeight) {
        double halfWidth = availableWidth / 2.0 - EDGE_MARGIN;
        double halfHeight = availableHeight / 2.0 - EDGE_MARGIN;

        double chartRadius = MAX_CHART_RADIUS;
        for (int axis = 0; axis < axisCount; axis++) {
            boolean labelIsCentered = isLabelCentered(axis);
            double labelWidthPastItsAnchor = labelIsCentered ? labelWidths[axis] / 2.0 : labelWidths[axis];
            double labelHeightPastItsAnchor = labelIsCentered ? labelHeight : labelHeight / 2.0;

            chartRadius = Math.min(chartRadius, calculateLargestRadiusThatFits(
                    halfWidth - labelWidthPastItsAnchor, Math.abs(Math.cos(axisAngles[axis]))));
            chartRadius = Math.min(chartRadius, calculateLargestRadiusThatFits(
                    halfHeight - labelHeightPastItsAnchor, Math.abs(Math.sin(axisAngles[axis]))));
        }
        return Math.max(chartRadius, MIN_CHART_RADIUS);
    }

    /**
     * @param spaceForLabelAnchor How far from the center the label's anchor can be in this direction
     * @param axisReach           How much of the axis points in this direction, from 0 (none) to 1 (all of it)
     */
    private static double calculateLargestRadiusThatFits(double spaceForLabelAnchor, double axisReach) {
        if (axisReach < 1e-6) return Double.POSITIVE_INFINITY;   // This axis doesn't point this way at all
        return spaceForLabelAnchor / axisReach - LABEL_GAP;
    }

    /**
     * @return How tall the canvas has to be to fit a chart of this radius and all of its labels
     */
    private double calculateHeightNeeded(double chartRadius) {
        double halfHeightNeeded = chartRadius + VERTEX_DOT_RADIUS;
        for (int axis = 0; axis < axisCount; axis++) {
            double labelHeightPastItsAnchor = isLabelCentered(axis) ? labelHeight : labelHeight / 2.0;
            double labelReach = Math.abs(Math.sin(axisAngles[axis])) * (chartRadius + LABEL_GAP) + labelHeightPastItsAnchor;
            halfHeightNeeded = Math.max(halfHeightNeeded, labelReach);
        }
        return Math.ceil(2 * (halfHeightNeeded + EDGE_MARGIN));
    }

    /*
     * Layout. A canvas normally keeps whatever size it was made with, so these let the inspector stretch it.
     */

    @Override
    public boolean isResizable() {
        return true;
    }

    /**
     * The height depends on the width, so the layout has to decide the width first.
     */
    @Override
    public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override
    public double minWidth(double height) {
        return MIN_WIDTH;
    }

    @Override
    public double prefWidth(double height) {
        return PREFERRED_WIDTH;
    }

    @Override
    public double maxWidth(double height) {
        return Double.MAX_VALUE;
    }

    @Override
    public double minHeight(double width) {
        return prefHeight(width);
    }

    @Override
    public double prefHeight(double width) {
        double widthToFit = (width > 0) ? width : PREFERRED_WIDTH;   // The layout passes -1 when it hasn't picked a width yet
        return calculateHeightNeeded(calculateChartRadius(widthToFit, Double.POSITIVE_INFINITY));
    }

    @Override
    public double maxHeight(double width) {
        return prefHeight(width);
    }

    @Override
    public void resize(double width, double height) {
        setWidth(width);
        setHeight(height);
        if (lastPreferences != null) draw(lastPreferences, axesFoodTypes);
    }

    /**
     * The food colors are dark (they have to stand out against terrain), so text in them is hard to read on the
     * panel background. This lightens a color for use as text.
     */
    public static @NotNull Color brighten(@NotNull Color color) {
        return color.interpolate(Color.WHITE, 0.5);
    }
}