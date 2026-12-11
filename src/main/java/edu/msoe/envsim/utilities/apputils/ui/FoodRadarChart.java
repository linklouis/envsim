package edu.msoe.envsim.utilities.apputils.ui;

import edu.msoe.envsim.entities.Food;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import org.jetbrains.annotations.NotNull;

/**
 * A radar chart of an agent's food preferences, with one axis for each type of food. Each axis is drawn in the color
 * of the food type it stands for, so it is clear which preference is which.
 */
public class FoodRadarChart extends Canvas {
    private static final double CHART_RADIUS = 40.0;
    private static final double MIN_NORMALIZED_VALUE = 0.1;
    private static final Color OUTLINE_COLOR = Color.web("#88c0d0");
    private static final Color GRID_COLOR = Color.web("#444444");

    private static final int AXIS_COUNT = Food.getFoodTypeCount();
    /** Evenly spaced, starting straight up and going clockwise. */
    private static final double[] AXIS_ANGLES = calculateAxisAngles();
    /** Labels this close to straight up or down are centered on their axis, and the rest are pushed out to the side. */
    private static final double CENTERED_LABEL_COSINE_LIMIT = 0.3;
    private static final double LABEL_ABOVE_SINE_LIMIT = -0.3;

    private static double @NotNull [] calculateAxisAngles() {
        double[] axisAngles = new double[AXIS_COUNT];
        for (int axis = 0; axis < AXIS_COUNT; axis++) {
            axisAngles[axis] = -Math.PI / 2.0 + 2.0 * Math.PI * axis / AXIS_COUNT;
        }
        return axisAngles;
    }

    /**
     * Needed so the chart can be created from FXML.
     */
    public FoodRadarChart() {
        this(200, 150);
    }

    public FoodRadarChart(double width, double height) {
        super(width, height);
    }

    /**
     * Redraws the chart. Each preference is expected to be between 0 and 1.
     *
     * @param preferences One preference for each food type, in the order of the food types
     */
    public void draw(double @NotNull [] preferences) {
        if (preferences.length != AXIS_COUNT) {
            throw new IllegalArgumentException("Expected " + AXIS_COUNT + " food preferences, got " + preferences.length + ".");
        }

        GraphicsContext gc = getGraphicsContext2D();
        double width = getWidth();
        double height = getHeight();
        gc.clearRect(0, 0, width, height);

        double centerX = width / 2.0;
        double centerY = height / 2.0 + 4;

        drawGrid(gc, centerX, centerY);

        double[] vertexX = new double[AXIS_COUNT];
        double[] vertexY = new double[AXIS_COUNT];
        for (int axis = 0; axis < AXIS_COUNT; axis++) {
            double normalized = Math.clamp(preferences[axis], MIN_NORMALIZED_VALUE, 1.0);
            vertexX[axis] = centerX + CHART_RADIUS * normalized * Math.cos(AXIS_ANGLES[axis]);
            vertexY[axis] = centerY + CHART_RADIUS * normalized * Math.sin(AXIS_ANGLES[axis]);
        }

        gc.setFill(Color.web("#88c0d0", 0.35));
        gc.fillPolygon(vertexX, vertexY, AXIS_COUNT);
        gc.setStroke(OUTLINE_COLOR);
        gc.setLineWidth(2.0);
        gc.strokePolygon(vertexX, vertexY, AXIS_COUNT);

        gc.setFont(Font.font(9));
        for (int axis = 0; axis < AXIS_COUNT; axis++) {
            Color foodColor = Food.getTypeColor(axis);

            gc.setFill(foodColor);
            gc.fillOval(vertexX[axis] - 3, vertexY[axis] - 3, 6, 6);
            gc.setStroke(Color.web("#cccccc"));
            gc.setLineWidth(0.75);
            gc.strokeOval(vertexX[axis] - 3, vertexY[axis] - 3, 6, 6);

            drawAxisLabel(gc, axis, centerX, centerY, brighten(foodColor));
        }
    }

    private void drawGrid(@NotNull GraphicsContext gc, double centerX, double centerY) {
        gc.setStroke(GRID_COLOR);
        gc.setLineWidth(1.0);
        for (double scale : new double[]{0.25, 0.5, 0.75, 1.0}) {
            double ringRadius = CHART_RADIUS * scale;
            for (int axis = 0; axis < AXIS_COUNT; axis++) {
                int nextAxis = (axis + 1) % AXIS_COUNT;
                gc.strokeLine(
                        centerX + ringRadius * Math.cos(AXIS_ANGLES[axis]),
                        centerY + ringRadius * Math.sin(AXIS_ANGLES[axis]),
                        centerX + ringRadius * Math.cos(AXIS_ANGLES[nextAxis]),
                        centerY + ringRadius * Math.sin(AXIS_ANGLES[nextAxis]));
            }
        }

        for (int axis = 0; axis < AXIS_COUNT; axis++) {
            gc.strokeLine(centerX, centerY,
                    centerX + CHART_RADIUS * Math.cos(AXIS_ANGLES[axis]),
                    centerY + CHART_RADIUS * Math.sin(AXIS_ANGLES[axis]));
        }
    }

    private void drawAxisLabel(@NotNull GraphicsContext gc, int axis, double centerX, double centerY, @NotNull Color labelColor) {
        double labelX = centerX + (CHART_RADIUS + 15) * Math.cos(AXIS_ANGLES[axis]);
        double labelY = centerY + (CHART_RADIUS + 12) * Math.sin(AXIS_ANGLES[axis]);

        String axisName = Food.getTypeName(axis);
        Text measuringText = new Text(axisName);
        measuringText.setFont(gc.getFont());
        double textWidth = measuringText.getLayoutBounds().getWidth();

        // Labels at the top or bottom are centered, on the right they start at the axis, and on the left they end at it
        double cosine = Math.cos(AXIS_ANGLES[axis]);
        double textX;
        if (Math.abs(cosine) < CENTERED_LABEL_COSINE_LIMIT) {
            textX = labelX - textWidth / 2.0;
        } else if (cosine > 0) {
            textX = labelX - 2;
        } else {
            textX = labelX - textWidth + 2;
        }
        double textY = (Math.sin(AXIS_ANGLES[axis]) < LABEL_ABOVE_SINE_LIMIT) ? labelY - 2 : labelY + 3;

        gc.setFill(labelColor);
        gc.fillText(axisName, textX, textY);
    }

    /**
     * The food colors are dark (they have to stand out against terrain), so text in them is hard to read on the
     * panel background. This lightens a color for use as text.
     */
    public static @NotNull Color brighten(@NotNull Color color) {
        return color.interpolate(Color.WHITE, 0.5);
    }
}