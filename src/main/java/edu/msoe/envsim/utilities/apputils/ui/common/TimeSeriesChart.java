package edu.msoe.envsim.utilities.apputils.ui.common;

import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * A line chart of one or more values over time, drawn to fit the space it is given.
 * <p>
 * Every series is drawn against the left axis, except those marked as being on the secondary axis, which is on the
 * right and whose lines are dashed. That is meant for laying a second quantity over the first (such as the population
 * over the births and deaths) without the two needing the same scale. The two axes share their grid lines.
 * </p>
 * <p>
 * The axes start at zero, except that the Log button in the corner gives the left axis a logarithmic scale.
 * That keeps small values readable next to huge ones, such as the crowded first moments of a run.
 * Zeros sit on the bottom edge of a logarithmic axis. The right axis is always linear.
 * </p>
 * <p>
 * If every series on an axis has the same unit, the axis labels show it, and an axis with a single series
 * is labeled in that series' color so it is clear which line it belongs to.
 * Hovering over the chart shows the exact values of the sample nearest the mouse.
 * </p>
 * <p>
 * A series can also be given a range (see {@link #setRanges}): the smallest and largest values behind an average.
 * Once any series has one, the Range button in the corner shows or hides them, as faint lines with a faint band between.
 * </p>
 */
public class TimeSeriesChart extends Region {
    /**
     * @param name            Shown in the legend and the hover readout
     * @param color           The color of the line
     * @param onSecondaryAxis Whether the series uses the right axis (and is drawn dashed) instead of the left one
     * @param unitSuffix      Added after the series' values in the hover readout, such as "%"
     */
    public record SeriesStyle(@NotNull String name, @NotNull Color color, boolean onSecondaryAxis,
                              @NotNull String unitSuffix) {
        public SeriesStyle(@NotNull String name, @NotNull Color color, boolean onSecondaryAxis) {
            this(name, color, onSecondaryAxis, "");
        }

        private @NotNull SeriesStyle withUnitSuffix(@NotNull String newUnitSuffix) {
            return new SeriesStyle(name, color, onSecondaryAxis, newUnitSuffix);
        }
    }

    private record PlotArea(double left, double top, double right, double bottom) {
        double width() {
            return right - left;
        }

        double height() {
            return bottom - top;
        }
    }

    /**
     * @param minimum     The value at the bottom of the axis. 0 for a linear axis.
     * @param maximum     The value at the top of the axis
     * @param divisions   How many gaps the grid lines make
     * @param logarithmic Whether each gap is ten times the one below it, instead of the same distance in value
     */
    private record Axis(double minimum, double maximum, int divisions, boolean logarithmic) {
        double valueAtDivision(int divisionIndex) {
            if (logarithmic) {
                return minimum * Math.pow(10, divisionIndex);
            }
            return minimum + (maximum - minimum) * divisionIndex / divisions;
        }

        /**
         * @return How far up the axis {@code value} is, from 0 at the bottom to 1 at the top. A value off the axis
         * is put on the nearest edge, and so is zero on a logarithmic axis, which has no position for it.
         */
        double fractionOf(double value) {
            double fraction = logarithmic
                    ? ((value > 0) ? Math.log10(value / minimum) / divisions : 0)
                    : (value - minimum) / (maximum - minimum);
            return Math.clamp(fraction, 0.0, 1.0);
        }
    }

    private static final double MIN_HEIGHT = 150;
    private static final double PREFERRED_WIDTH = 300;
    private static final double PREFERRED_HEIGHT = 190;
    private static final double MIN_PLOT_SIZE = 40;

    private static final double MARGIN_LEFT = 46;
    /** Leaves room above the plot for the legend and the Log button, so the button never covers the top axis labels. */
    private static final double MARGIN_TOP = 32;
    private static final double MARGIN_BOTTOM = 22;
    private static final double MARGIN_RIGHT = 14;
    private static final double MARGIN_RIGHT_WITH_SECONDARY_AXIS = 46;

    private static final int MAX_GRID_DIVISIONS = 5;
    private static final int X_LABEL_COUNT = 5;
    /**
     * The grid lines land on multiples of these (times a power of ten), so the axis labels are round numbers.
     */
    private static final double[] NICE_STEP_FACTORS = {1, 2, 2.5, 5, 10};
    /** The top of a percentage axis, unless its values really do go past it. */
    private static final double FULL_PERCENT = 100;

    private static final double LINE_WIDTH = 1.75;
    private static final double DASH_LENGTH = 5;
    private static final double DASH_GAP = 4;
    private static final double LEGEND_CENTER_Y = 10;
    private static final double LEGEND_SWATCH_LENGTH = 14;
    private static final double LEGEND_SPACING = 16;
    private static final double LOGARITHMIC_BUTTON_MARGIN = 3;
    private static final double BUTTON_GAP = 4;
    private static final double RANGE_BAND_OPACITY = 0.12;
    private static final double RANGE_EDGE_OPACITY = 0.5;

    private static final double TOOLTIP_PADDING = 7;
    private static final double TOOLTIP_LINE_HEIGHT = 14;
    private static final double TOOLTIP_SWATCH_SIZE = 6;
    private static final double TOOLTIP_OFFSET_FROM_CURSOR = 10;

    private static final Font CHART_FONT = Font.font(10);
    private static final Color PLOT_BACKGROUND_COLOR = Color.web("#000000", 0.2);
    private static final Color GRID_COLOR = Color.web("#444444");
    private static final Color LABEL_COLOR = Color.web("#aaaaaa");
    private static final Color HOVER_LINE_COLOR = Color.web("#ffffff", 0.4);
    private static final Color TOOLTIP_BACKGROUND_COLOR = Color.web("#141414", 0.92);
    private static final Color TOOLTIP_BORDER_COLOR = Color.web("#555555");
    private static final Color TOOLTIP_HEADER_COLOR = Color.web("#88c0d0");
    private static final Color TOOLTIP_TEXT_COLOR = Color.web("#eceff4");

    private final Canvas canvas = new Canvas();
    private final Button logarithmicButton = new Button("Log");
    private final Button rangeButton = new Button("Range");
    private final List<SeriesStyle> seriesStyles;
    private final boolean hasSecondaryAxis;

    private double[] ticks = new double[0];
    /**
     * One array per series, in the same order as {@link #seriesStyles}, each as long as {@link #ticks}.
     */
    private double[][] seriesValues;
    /** The smallest and largest value behind each series, by series, or {@code null} for a series without a range. Each as long as {@link #ticks}. */
    private final double[] @Nullable [] rangeMinimums;
    private final double[] @Nullable [] rangeMaximums;
    private boolean showRanges = false;
    /** Told when the player presses the Range button, so the choice can be remembered. */
    private @Nullable Consumer<Boolean> onRangesToggled = null;
    private double hoverMouseX = Double.NaN;
    private boolean logarithmicPrimaryAxis;
    /** Told when the player presses the Log button, so the choice can be remembered. */
    private @Nullable Consumer<Boolean> onLogarithmicToggled = null;
    /** What each sample is called in the hover readout, before its number along the bottom */
    private String sampleName = "Tick";

    /**
     * Makes a chart whose left axis starts out linear.
     *
     * @param seriesStyles How each series looks. {@link #setData} takes its values in this order.
     */
    public TimeSeriesChart(@NotNull List<SeriesStyle> seriesStyles) {
        this(seriesStyles, false);
    }

    /**
     * @param seriesStyles        How each series looks. {@link #setData} takes its values in this order.
     * @param logarithmicByDefault Whether the left axis starts out logarithmic. The player can switch it either way.
     */
    public TimeSeriesChart(@NotNull List<SeriesStyle> seriesStyles, boolean logarithmicByDefault) {
        this.logarithmicPrimaryAxis = logarithmicByDefault;
        this.seriesStyles = new ArrayList<>(seriesStyles);
        this.hasSecondaryAxis = seriesStyles.stream().anyMatch(SeriesStyle::onSecondaryAxis);
        this.seriesValues = new double[seriesStyles.size()][0];
        this.rangeMinimums = new double[seriesStyles.size()][];
        this.rangeMaximums = new double[seriesStyles.size()][];

        // Stated outright so the size the chart asks for doesn't depend on the canvas, which is sized to match the chart
        setMinHeight(MIN_HEIGHT);
        setPrefWidth(PREFERRED_WIDTH);
        setPrefHeight(PREFERRED_HEIGHT);

        // The canvas always fills the chart, and the chart gets the mouse so the canvas doesn't have to
        canvas.setMouseTransparent(true);
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());
        canvas.widthProperty().addListener(_ -> redraw());
        canvas.heightProperty().addListener(_ -> redraw());
        getChildren().add(canvas);

        // A small button in the corner of the legend strip switches the left axis between linear and logarithmic
        logarithmicButton.setFocusTraversable(false);
        logarithmicButton.setStyle("-fx-font-size: 10px; -fx-padding: 1 7;");
        logarithmicButton.setOnAction(_ -> {
            setLogarithmic(!logarithmicPrimaryAxis);
            if (onLogarithmicToggled != null) onLogarithmicToggled.accept(logarithmicPrimaryAxis);
        });
        logarithmicButton.layoutXProperty().bind(
                widthProperty().subtract(logarithmicButton.widthProperty()).subtract(LOGARITHMIC_BUTTON_MARGIN));
        logarithmicButton.setLayoutY(LOGARITHMIC_BUTTON_MARGIN);
        Tooltip.install(logarithmicButton, new Tooltip("Use a logarithmic scale for the left axis, so small values stay "
                + "readable next to huge ones. Each grid line is ten times the one below it."));
        updateLogarithmicButton();
        getChildren().add(logarithmicButton);

        // Beside the Log button, and only there once a series has a range to show
        rangeButton.setFocusTraversable(false);
        rangeButton.setStyle("-fx-font-size: 10px; -fx-padding: 1 7;");
        rangeButton.setOnAction(_ -> {
            setShowRanges(!showRanges);
            if (onRangesToggled != null) onRangesToggled.accept(showRanges);
        });
        rangeButton.layoutXProperty().bind(logarithmicButton.layoutXProperty().subtract(rangeButton.widthProperty()).subtract(BUTTON_GAP));
        rangeButton.setLayoutY(LOGARITHMIC_BUTTON_MARGIN);
        Tooltip.install(rangeButton, new Tooltip("Show the smallest and largest value among the agents, around the average."));
        rangeButton.setVisible(false);
        rangeButton.setManaged(false);
        updateRangeButton();
        getChildren().add(rangeButton);

        setOnMouseMoved(event -> {
            hoverMouseX = event.getX();
            redraw();
        });
        setOnMouseExited(_ -> {
            hoverMouseX = Double.NaN;
            redraw();
        });
    }

    /**
     * Changes what is added after a series' values. Call it before {@link #setData} with values in the new unit.
     *
     * @param seriesIndex The series, in the order they were given to the constructor
     */
    public void setUnitSuffix(int seriesIndex, @NotNull String unitSuffix) {
        seriesStyles.set(seriesIndex, seriesStyles.get(seriesIndex).withUnitSuffix(unitSuffix));
    }

    /**
     * Replaces what the chart shows and redraws it.
     *
     * @param ticks        When each sample was taken, oldest first. Plotted along the bottom.
     * @param seriesValues The value of each series at each of those ticks, in the order the series were given to the
     *                     constructor. {@code NaN} means there is no value at that tick, and the line skips it.
     */
    public void setData(double @NotNull [] ticks, double[]... seriesValues) {
        if (seriesValues.length != seriesStyles.size()) {
            throw new IllegalArgumentException("Expected values for " + seriesStyles.size() + " series but got " + seriesValues.length + ".");
        }
        for (double[] values : seriesValues) {
            if (values.length != ticks.length) {
                throw new IllegalArgumentException("Every series needs one value for each of the " + ticks.length + " ticks.");
            }
        }

        this.ticks = ticks;
        this.seriesValues = seriesValues;
        // Ranges from the previous data no longer line up with these ticks, so the caller gives them again with setRanges
        Arrays.fill(rangeMinimums, null);
        Arrays.fill(rangeMaximums, null);
        redraw();
    }

    /**
     * Gives a series the smallest and largest value behind it, which the Range button then shows or hides.
     * Call it after {@link #setData} so the chart is redrawn with both.
     *
     * @param seriesIndex The series, in the order they were given to the constructor
     * @param minimums    The smallest value at each tick. {@code NaN} means unknown, and the range skips it.
     * @param maximums    The largest value at each tick
     */
    public void setRanges(int seriesIndex, double @NotNull [] minimums, double @NotNull [] maximums) {
        if (minimums.length != ticks.length || maximums.length != ticks.length) {
            throw new IllegalArgumentException("Every range needs one value for each of the " + ticks.length + " ticks.");
        }
        rangeMinimums[seriesIndex] = minimums;
        rangeMaximums[seriesIndex] = maximums;
        rangeButton.setVisible(true);
        rangeButton.setManaged(true);
        redraw();
    }

    public boolean isShowingRanges() {
        return showRanges;
    }

    /**
     * Shows or hides the ranges, as if the Range button had been pressed, except that the {@link #setOnRangesToggled}
     * listener isn't told, since the player didn't press it.
     */
    public void setShowRanges(boolean showRanges) {
        this.showRanges = showRanges;
        updateRangeButton();
        redraw();
    }

    /**
     * @param onRangesToggled Called with the new setting whenever the player presses the Range button
     */
    public void setOnRangesToggled(@Nullable Consumer<Boolean> onRangesToggled) {
        this.onRangesToggled = onRangesToggled;
    }

    private void updateRangeButton() {
        UiControls.setSelectedStyle(rangeButton, showRanges);
    }

    private void updateLogarithmicButton() {
        UiControls.setSelectedStyle(logarithmicButton, logarithmicPrimaryAxis);
    }

    public boolean isLogarithmic() {
        return logarithmicPrimaryAxis;
    }

    /**
     * Switches the left axis between linear and logarithmic, as if the Log button had been pressed,
     * except that the {@link #setOnLogarithmicToggled} listener isn't told, since the player didn't press it.
     */
    public void setLogarithmic(boolean logarithmic) {
        logarithmicPrimaryAxis = logarithmic;
        updateLogarithmicButton();
        redraw();
    }

    /**
     * @param onLogarithmicToggled Called with the new setting whenever the player presses the Log button
     */
    public void setOnLogarithmicToggled(@Nullable Consumer<Boolean> onLogarithmicToggled) {
        this.onLogarithmicToggled = onLogarithmicToggled;
    }

    /**
     * @param sampleName What each sample is called in the hover readout, such as "Generation" for a chart over
     *                   generations instead of ticks. "Tick" unless this is called.
     */
    public void setSampleName(@NotNull String sampleName) {
        this.sampleName = sampleName;
        redraw();
    }


    /*
     * Drawing:
     */

    private void redraw() {
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        if (width <= 0 || height <= 0) return;

        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.clearRect(0, 0, width, height);
        gc.setFont(CHART_FONT);
        gc.setTextBaseline(VPos.CENTER);

        PlotArea plotArea = new PlotArea(MARGIN_LEFT, MARGIN_TOP,
                width - (hasSecondaryAxis ? MARGIN_RIGHT_WITH_SECONDARY_AXIS : MARGIN_RIGHT), height - MARGIN_BOTTOM);
        drawLegend(gc);
        if (plotArea.width() < MIN_PLOT_SIZE || plotArea.height() < MIN_PLOT_SIZE) return;

        gc.setFill(PLOT_BACKGROUND_COLOR);
        gc.fillRect(plotArea.left(), plotArea.top(), plotArea.width(), plotArea.height());

        if (ticks.length == 0) {
            gc.setFill(LABEL_COLOR);
            gc.setTextAlign(TextAlignment.CENTER);
            gc.fillText("Waiting for data...", (plotArea.left() + plotArea.right()) / 2, (plotArea.top() + plotArea.bottom()) / 2);
            return;
        }

        double firstTick = ticks[0];
        double lastTick = ticks[ticks.length - 1];
        Axis primaryAxis = capPercentageAxis(logarithmicPrimaryAxis
                ? createLogarithmicAxis(minimumPositiveValueOnAxis(false), maximumValueOnAxis(false))
                : createAxis(maximumValueOnAxis(false), MAX_GRID_DIVISIONS), false);
        Axis secondaryAxis = hasSecondaryAxis
                ? capPercentageAxis(createAxisWithDivisions(maximumValueOnAxis(true), primaryAxis.divisions()), true)
                : null;

        drawGridAndLabels(gc, plotArea, primaryAxis, secondaryAxis, firstTick, lastTick);
        for (int seriesIndex = 0; seriesIndex < seriesStyles.size(); seriesIndex++) {
            SeriesStyle style = seriesStyles.get(seriesIndex);
            Axis axis = style.onSecondaryAxis() ? secondaryAxis : primaryAxis;
            if (showRanges && rangeMinimums[seriesIndex] != null) {
                drawRange(gc, style, rangeMinimums[seriesIndex], rangeMaximums[seriesIndex], plotArea, axis, firstTick, lastTick);
            }
        }
        for (int seriesIndex = 0; seriesIndex < seriesStyles.size(); seriesIndex++) {
            SeriesStyle style = seriesStyles.get(seriesIndex);
            Axis axis = style.onSecondaryAxis() ? secondaryAxis : primaryAxis;
            drawSeries(gc, style, seriesValues[seriesIndex], plotArea, axis, firstTick, lastTick);
        }
        drawHoverReadout(gc, plotArea, primaryAxis, secondaryAxis, firstTick, lastTick);
    }

    private void drawLegend(@NotNull GraphicsContext gc) {
        gc.setTextAlign(TextAlignment.LEFT);
        double legendX = MARGIN_LEFT;
        for (SeriesStyle style : seriesStyles) {
            gc.setStroke(style.color());
            gc.setLineWidth(LINE_WIDTH);
            if (style.onSecondaryAxis()) {
                gc.setLineDashes(3, 2);
            }
            gc.strokeLine(legendX, LEGEND_CENTER_Y, legendX + LEGEND_SWATCH_LENGTH, LEGEND_CENTER_Y);
            gc.setLineDashes();

            gc.setFill(LABEL_COLOR);
            gc.fillText(style.name(), legendX + LEGEND_SWATCH_LENGTH + 5, LEGEND_CENTER_Y);
            legendX += LEGEND_SWATCH_LENGTH + 5 + measureTextWidth(style.name()) + LEGEND_SPACING;
        }
    }

    private void drawGridAndLabels(@NotNull GraphicsContext gc, @NotNull PlotArea plotArea, @NotNull Axis primaryAxis,
                                   @Nullable Axis secondaryAxis, double firstTick, double lastTick) {
        gc.setStroke(GRID_COLOR);
        gc.setLineWidth(1);
        for (int divisionIndex = 0; divisionIndex <= primaryAxis.divisions(); divisionIndex++) {
            double y = plotArea.bottom() - plotArea.height() * divisionIndex / primaryAxis.divisions();
            gc.strokeLine(plotArea.left(), y, plotArea.right(), y);
        }
        drawAxisLabels(gc, plotArea, primaryAxis, false);
        if (secondaryAxis != null) {
            drawAxisLabels(gc, plotArea, secondaryAxis, true);
        }

        gc.setFill(LABEL_COLOR);

        for (int labelIndex = 0; labelIndex < X_LABEL_COUNT; labelIndex++) {
            double fraction = (double) labelIndex / (X_LABEL_COUNT - 1);
            // The outer labels are aligned inwards so they don't run off the chart
            if (labelIndex == 0) {
                gc.setTextAlign(TextAlignment.LEFT);
            } else if (labelIndex == X_LABEL_COUNT - 1) {
                gc.setTextAlign(TextAlignment.RIGHT);
            } else {
                gc.setTextAlign(TextAlignment.CENTER);
            }
            // Samples are counted in whole numbers (ticks or generations), so each label is rounded to one, and put where that number is
            long labelValue = Math.round(firstTick + fraction * (lastTick - firstTick));
            double labelFraction = (lastTick > firstTick) ? (labelValue - firstTick) / (lastTick - firstTick) : fraction;
            gc.fillText(formatAxisValue(labelValue), plotArea.left() + labelFraction * plotArea.width(), plotArea.bottom() + 11);
        }
    }

    private void drawAxisLabels(@NotNull GraphicsContext gc, @NotNull PlotArea plotArea, @NotNull Axis axis, boolean secondaryAxis) {
        String unitSuffix = commonUnitSuffix(secondaryAxis);
        double labelX = secondaryAxis ? plotArea.right() + 6 : plotArea.left() - 6;
        gc.setFill(axisLabelColor(secondaryAxis));
        gc.setTextAlign(secondaryAxis ? TextAlignment.LEFT : TextAlignment.RIGHT);
        for (int divisionIndex = 0; divisionIndex <= axis.divisions(); divisionIndex++) {
            double y = plotArea.bottom() - plotArea.height() * divisionIndex / axis.divisions();
            gc.fillText(formatAxisValue(axis.valueAtDivision(divisionIndex)) + unitSuffix, labelX, y);
        }
    }

    private void drawSeries(@NotNull GraphicsContext gc, @NotNull SeriesStyle style, double @NotNull [] values,
                            @NotNull PlotArea plotArea, @NotNull Axis axis, double firstTick, double lastTick) {
        gc.setStroke(style.color());
        gc.setLineWidth(LINE_WIDTH);
        if (style.onSecondaryAxis()) {
            gc.setLineDashes(DASH_LENGTH, DASH_GAP);
        }

        int drawnPointCount = 0;
        double lastX = 0;
        double lastY = 0;
        gc.beginPath();
        for (int sampleIndex = 0; sampleIndex < values.length; sampleIndex++) {
            if (Double.isNaN(values[sampleIndex])) continue;

            double x = horizontalPosition(ticks[sampleIndex], plotArea, firstTick, lastTick);
            double y = verticalPosition(values[sampleIndex], plotArea, axis);
            if (drawnPointCount == 0) {
                gc.moveTo(x, y);
            } else {
                gc.lineTo(x, y);
            }
            drawnPointCount++;
            lastX = x;
            lastY = y;
        }
        gc.stroke();
        gc.setLineDashes();

        // A line needs two points, so a lone first sample would otherwise be invisible
        if (drawnPointCount == 1) {
            gc.setFill(style.color());
            gc.fillOval(lastX - 3, lastY - 3, 6, 6);
        }
    }

    /**
     * Draws the smallest and largest value behind a series as two thin lines with a faint band between them,
     * in the series' color. Behind the series' own line, so the average stays the clearest thing on the chart.
     */
    private void drawRange(@NotNull GraphicsContext gc, @NotNull SeriesStyle style, double @NotNull [] minimums,
                           double @NotNull [] maximums, @NotNull PlotArea plotArea, @NotNull Axis axis,
                           double firstTick, double lastTick) {
        Color bandColor = style.color().deriveColor(0, 1, 1, RANGE_BAND_OPACITY);
        Color edgeColor = style.color().deriveColor(0, 1, 1, RANGE_EDGE_OPACITY);

        // Samples without a range break it into separate stretches, like gaps in a line
        int stretchStart = -1;
        for (int sampleIndex = 0; sampleIndex <= ticks.length; sampleIndex++) {
            boolean rangeKnown = sampleIndex < ticks.length
                    && !Double.isNaN(minimums[sampleIndex]) && !Double.isNaN(maximums[sampleIndex]);
            if (rangeKnown && stretchStart < 0) {
                stretchStart = sampleIndex;
            } else if (!rangeKnown && stretchStart >= 0) {
                drawRangeStretch(gc, bandColor, edgeColor, minimums, maximums, stretchStart, sampleIndex - 1,
                        plotArea, axis, firstTick, lastTick);
                stretchStart = -1;
            }
        }
    }

    private void drawRangeStretch(@NotNull GraphicsContext gc, @NotNull Color bandColor, @NotNull Color edgeColor,
                                  double @NotNull [] minimums, double @NotNull [] maximums, int firstSampleIndex,
                                  int lastSampleIndex, @NotNull PlotArea plotArea, @NotNull Axis axis,
                                  double firstTick, double lastTick) {
        gc.setStroke(edgeColor);
        gc.setLineWidth(1);

        // A stretch of one sample has no width to draw a band across, so it is just a line from the smallest to the largest
        if (firstSampleIndex == lastSampleIndex) {
            double x = horizontalPosition(ticks[firstSampleIndex], plotArea, firstTick, lastTick);
            gc.strokeLine(x, verticalPosition(minimums[firstSampleIndex], plotArea, axis),
                    x, verticalPosition(maximums[firstSampleIndex], plotArea, axis));
            return;
        }

        int sampleCount = lastSampleIndex - firstSampleIndex + 1;
        double[] bandX = new double[sampleCount * 2];
        double[] bandY = new double[sampleCount * 2];
        for (int offset = 0; offset < sampleCount; offset++) {
            int sampleIndex = firstSampleIndex + offset;
            double x = horizontalPosition(ticks[sampleIndex], plotArea, firstTick, lastTick);
            // Along the largest values going forward, then back along the smallest, to close the band
            bandX[offset] = x;
            bandY[offset] = verticalPosition(maximums[sampleIndex], plotArea, axis);
            bandX[bandX.length - 1 - offset] = x;
            bandY[bandY.length - 1 - offset] = verticalPosition(minimums[sampleIndex], plotArea, axis);
        }
        gc.setFill(bandColor);
        gc.fillPolygon(bandX, bandY, bandX.length);

        gc.beginPath();
        gc.moveTo(bandX[0], bandY[0]);
        for (int offset = 1; offset < sampleCount; offset++) {
            gc.lineTo(bandX[offset], bandY[offset]);
        }
        gc.stroke();
        gc.beginPath();
        gc.moveTo(bandX[bandX.length - 1], bandY[bandY.length - 1]);
        for (int offset = 1; offset < sampleCount; offset++) {
            gc.lineTo(bandX[bandX.length - 1 - offset], bandY[bandY.length - 1 - offset]);
        }
        gc.stroke();
    }

    private void drawHoverReadout(@NotNull GraphicsContext gc, @NotNull PlotArea plotArea, @NotNull Axis primaryAxis,
                                  @Nullable Axis secondaryAxis, double firstTick, double lastTick) {
        if (Double.isNaN(hoverMouseX) || hoverMouseX < plotArea.left() || hoverMouseX > plotArea.right()) return;

        int sampleIndex = findNearestSampleIndex(hoverMouseX, plotArea, firstTick, lastTick);
        double sampleX = horizontalPosition(ticks[sampleIndex], plotArea, firstTick, lastTick);

        gc.setStroke(HOVER_LINE_COLOR);
        gc.setLineWidth(1);
        gc.strokeLine(sampleX, plotArea.top(), sampleX, plotArea.bottom());

        String headerText = sampleName + " " + String.format(Locale.US, "%,d", Math.round(ticks[sampleIndex]));
        String[] lineTexts = new String[seriesStyles.size()];
        double widestTextWidth = measureTextWidth(headerText);
        for (int seriesIndex = 0; seriesIndex < seriesStyles.size(); seriesIndex++) {
            SeriesStyle style = seriesStyles.get(seriesIndex);
            double value = seriesValues[seriesIndex][sampleIndex];

            String valueText = Double.isNaN(value) ? "—" : formatTooltipValue(value, style.unitSuffix());
            lineTexts[seriesIndex] = style.name() + ": " + valueText + describeRangeAt(seriesIndex, sampleIndex, style.unitSuffix());
            widestTextWidth = Math.max(widestTextWidth, TOOLTIP_SWATCH_SIZE + 6 + measureTextWidth(lineTexts[seriesIndex]));

            if (!Double.isNaN(value)) {
                Axis axis = style.onSecondaryAxis() ? secondaryAxis : primaryAxis;
                gc.setFill(style.color());
                gc.fillOval(sampleX - 3.5, verticalPosition(value, plotArea, axis) - 3.5, 7, 7);
            }
        }

        double boxWidth = widestTextWidth + TOOLTIP_PADDING * 2;
        double boxHeight = TOOLTIP_LINE_HEIGHT * (1 + seriesStyles.size()) + TOOLTIP_PADDING * 2;
        double boxX = sampleX + TOOLTIP_OFFSET_FROM_CURSOR;
        if (boxX + boxWidth > plotArea.right()) {
            boxX = sampleX - TOOLTIP_OFFSET_FROM_CURSOR - boxWidth;
        }
        boxX = Math.max(boxX, plotArea.left());
        double boxY = plotArea.top() + 4;

        gc.setFill(TOOLTIP_BACKGROUND_COLOR);
        gc.fillRect(boxX, boxY, boxWidth, boxHeight);
        gc.setStroke(TOOLTIP_BORDER_COLOR);
        gc.strokeRect(boxX, boxY, boxWidth, boxHeight);

        gc.setTextAlign(TextAlignment.LEFT);
        double lineCenterY = boxY + TOOLTIP_PADDING + TOOLTIP_LINE_HEIGHT / 2;
        gc.setFill(TOOLTIP_HEADER_COLOR);
        gc.fillText(headerText, boxX + TOOLTIP_PADDING, lineCenterY);
        for (int seriesIndex = 0; seriesIndex < seriesStyles.size(); seriesIndex++) {
            lineCenterY += TOOLTIP_LINE_HEIGHT;
            gc.setFill(seriesStyles.get(seriesIndex).color());
            gc.fillRect(boxX + TOOLTIP_PADDING, lineCenterY - TOOLTIP_SWATCH_SIZE / 2, TOOLTIP_SWATCH_SIZE, TOOLTIP_SWATCH_SIZE);
            gc.setFill(TOOLTIP_TEXT_COLOR);
            gc.fillText(lineTexts[seriesIndex], boxX + TOOLTIP_PADDING + TOOLTIP_SWATCH_SIZE + 6, lineCenterY);
        }
    }


    /*
     * Positions and axes:
     */

    private double horizontalPosition(double tick, @NotNull PlotArea plotArea, double firstTick, double lastTick) {
        if (lastTick <= firstTick) {
            return plotArea.left() + plotArea.width() / 2;
        }
        return plotArea.left() + (tick - firstTick) / (lastTick - firstTick) * plotArea.width();
    }

    private double verticalPosition(double value, @NotNull PlotArea plotArea, @NotNull Axis axis) {
        return plotArea.bottom() - axis.fractionOf(value) * plotArea.height();
    }

    private int findNearestSampleIndex(double mouseX, @NotNull PlotArea plotArea, double firstTick, double lastTick) {
        int nearestSampleIndex = 0;
        double nearestDistance = Double.MAX_VALUE;
        for (int sampleIndex = 0; sampleIndex < ticks.length; sampleIndex++) {
            double distance = Math.abs(horizontalPosition(ticks[sampleIndex], plotArea, firstTick, lastTick) - mouseX);
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearestSampleIndex = sampleIndex;
            }
        }
        return nearestSampleIndex;
    }

    /**
     * @return The text that follows a series' value in the hover readout when ranges are showing, such as "  (8.2 – 14)",
     * or an empty string if the series has no range or it isn't known at this sample
     */
    private @NotNull String describeRangeAt(int seriesIndex, int sampleIndex, @NotNull String unitSuffix) {
        if (!showRanges || rangeMinimums[seriesIndex] == null) return "";

        double minimum = rangeMinimums[seriesIndex][sampleIndex];
        double maximum = rangeMaximums[seriesIndex][sampleIndex];
        if (Double.isNaN(minimum) || Double.isNaN(maximum)) return "";
        return "  (" + formatTooltipValue(minimum, unitSuffix) + " – " + formatTooltipValue(maximum, unitSuffix) + ")";
    }

    private double maximumValueOnAxis(boolean secondaryAxis) {
        double maximum = 0;
        for (int seriesIndex = 0; seriesIndex < seriesStyles.size(); seriesIndex++) {
            if (seriesStyles.get(seriesIndex).onSecondaryAxis() != secondaryAxis) continue;
            for (double value : seriesValues[seriesIndex]) {
                if (value > maximum) {
                    maximum = value;
                }
            }
            if (showRanges && rangeMaximums[seriesIndex] != null) {
                for (double value : rangeMaximums[seriesIndex]) {
                    if (value > maximum) {
                        maximum = value;
                    }
                }
            }
        }
        return maximum;
    }

    /**
     * @return The smallest value above zero on the axis, or infinity if there isn't one
     */
    private double minimumPositiveValueOnAxis(boolean secondaryAxis) {
        double minimum = Double.POSITIVE_INFINITY;
        for (int seriesIndex = 0; seriesIndex < seriesStyles.size(); seriesIndex++) {
            if (seriesStyles.get(seriesIndex).onSecondaryAxis() != secondaryAxis) continue;
            for (double value : seriesValues[seriesIndex]) {
                if (value > 0 && value < minimum) {
                    minimum = value;
                }
            }
            if (showRanges && rangeMinimums[seriesIndex] != null) {
                for (double value : rangeMinimums[seriesIndex]) {
                    if (value > 0 && value < minimum) {
                        minimum = value;
                    }
                }
            }
        }
        return minimum;
    }

    /**
     * @return The unit all the series on the axis share, such as "%", or an empty string if they don't share one
     */
    private @NotNull String commonUnitSuffix(boolean secondaryAxis) {
        String commonSuffix = null;
        for (SeriesStyle style : seriesStyles) {
            if (style.onSecondaryAxis() != secondaryAxis) continue;
            if (commonSuffix == null) {
                commonSuffix = style.unitSuffix();
            } else if (!commonSuffix.equals(style.unitSuffix())) {
                return "";
            }
        }
        return (commonSuffix != null) ? commonSuffix : "";
    }

    /**
     * @return The color of the one series on the axis, so it is clear what the axis measures, or the usual
     * label color if several series share it
     */
    private @NotNull Color axisLabelColor(boolean secondaryAxis) {
        Color onlySeriesColor = null;
        for (SeriesStyle style : seriesStyles) {
            if (style.onSecondaryAxis() != secondaryAxis) continue;
            if (onlySeriesColor != null) {
                return LABEL_COLOR;
            }
            onlySeriesColor = style.color();
        }
        return (onlySeriesColor != null) ? onlySeriesColor : LABEL_COLOR;
    }

    /**
     * Makes an axis that reaches {@code maximumValue}, with round-numbered grid lines and as few of them as fit well.
     */
    private static @NotNull Axis createAxis(double maximumValue, int maxDivisions) {
        double safeMaximumValue = (maximumValue > 0) ? maximumValue : 1;
        double step = smallestNiceStepCovering(safeMaximumValue, maxDivisions);
        int divisions = Math.max(1, (int) Math.ceil(safeMaximumValue / step - 1e-9));
        return new Axis(0, step * divisions, divisions, false);
    }

    /**
     * Makes an axis with a grid line at every power of ten, from the one at or below {@code minimumPositiveValue}
     * up to the one at or above {@code maximumValue}. No more than {@link #MAX_GRID_DIVISIONS} powers of ten are shown,
     * so the very smallest values can fall below the bottom of the axis, and are drawn on its edge.
     */
    private static @NotNull Axis createLogarithmicAxis(double minimumPositiveValue, double maximumValue) {
        double safeMaximumValue = (maximumValue > 0) ? maximumValue : 1;
        double ceilingExponent = Math.ceil(Math.log10(safeMaximumValue));
        double floorExponent = Double.isInfinite(minimumPositiveValue)
                ? ceilingExponent - 1
                : Math.floor(Math.log10(minimumPositiveValue));
        floorExponent = Math.max(floorExponent, ceilingExponent - MAX_GRID_DIVISIONS);
        floorExponent = Math.min(floorExponent, ceilingExponent - 1);
        return new Axis(Math.pow(10, floorExponent), Math.pow(10, ceilingExponent), (int) (ceilingExponent - floorExponent), true);
    }

    /**
     * Makes an axis that reaches {@code maximumValue} using exactly {@code divisions} gaps, so its grid lines
     * line up with another axis' grid lines.
     */
    private static @NotNull Axis createAxisWithDivisions(double maximumValue, int divisions) {
        double safeMaximumValue = (maximumValue > 0) ? maximumValue : 1;
        double step = smallestNiceStepCovering(safeMaximumValue, divisions);
        return new Axis(0, step * divisions, divisions, false);
    }

    /**
     * Rounding the top of an axis up to a round number can take a percentage axis past 100%, even though none of
     * its values get there. This puts the top back at 100% when that happens. It keeps the number of divisions,
     * so the grid lines still line up with the other axis.
     */
    private @NotNull Axis capPercentageAxis(@NotNull Axis axis, boolean secondaryAxis) {
        boolean isPercentageAxis = commonUnitSuffix(secondaryAxis).equals("%");
        if (!isPercentageAxis || axis.maximum() <= FULL_PERCENT) return axis;
        // The tiny allowance keeps rounding errors in values like 100.0000001% from counting as really being over
        if (maximumValueOnAxis(secondaryAxis) > FULL_PERCENT * (1 + 1e-9)) return axis;

        if (axis.logarithmic()) {
            return createLogarithmicAxis(minimumPositiveValueOnAxis(secondaryAxis), FULL_PERCENT);
        }
        return new Axis(0, FULL_PERCENT, axis.divisions(), false);
    }

    /**
     * @return The smallest round number (1, 2, 2.5 or 5 times a power of ten) that {@code divisions} steps of
     * would reach {@code maximumValue}
     */
    private static double smallestNiceStepCovering(double maximumValue, int divisions) {
        double minimumStep = maximumValue / divisions;
        double magnitude = Math.pow(10, Math.floor(Math.log10(minimumStep)));
        for (double factor : NICE_STEP_FACTORS) {
            // The tiny allowance keeps a maximum that is an exact multiple from jumping to the next step up
            if (factor * magnitude >= minimumStep * (1 - 1e-9)) {
                return factor * magnitude;
            }
        }
        return 10 * magnitude;
    }


    /*
     * Text:
     */

    private static double measureTextWidth(@NotNull String text) {
        Text measuringText = new Text(text);
        measuringText.setFont(CHART_FONT);
        return measuringText.getLayoutBounds().getWidth();
    }

    /**
     * Short enough to fit beside the chart: 1,500,000 becomes 1.5M, and 12,000 becomes 12k.
     */
    private static @NotNull String formatAxisValue(double value) {
        double magnitude = Math.abs(value);
        if (magnitude >= 1_000_000) {
            return trimTrailingZeros(String.format(Locale.US, "%.1f", value / 1_000_000)) + "M";
        }
        if (magnitude >= 1_000) {
            return trimTrailingZeros(String.format(Locale.US, "%.1f", value / 1_000)) + "k";
        }
        if (magnitude > 0 && magnitude < 0.01) {
            return String.format(Locale.US, "%.0e", value);
        }
        // Lengths in meters are often this small, and steps like 0.025 would be rounded to uneven ones
        if (magnitude < 1) {
            return trimTrailingZeros(String.format(Locale.US, "%.3f", value));
        }
        return trimTrailingZeros(String.format(Locale.US, "%.2f", value));
    }

    /**
     * Full detail for the hover readout, with fewer decimals the bigger the number is.
     */
    private static @NotNull String formatTooltipValue(double value, @NotNull String unitSuffix) {
        double magnitude = Math.abs(value);
        String format = (magnitude >= 100) ? "%,.0f" : (magnitude >= 10) ? "%,.1f" : "%,.2f";
        return String.format(Locale.US, format, value) + unitSuffix;
    }

    private static @NotNull String trimTrailingZeros(@NotNull String number) {
        if (!number.contains(".")) return number;
        return number.replaceAll("0+$", "").replaceAll("\\.$", "");
    }
}