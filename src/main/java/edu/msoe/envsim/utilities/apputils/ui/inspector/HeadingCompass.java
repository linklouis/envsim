package edu.msoe.envsim.utilities.apputils.ui.inspector;

import edu.msoe.envsim.entities.Agent;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import org.jetbrains.annotations.NotNull;

/**
 * A small dial showing which way an agent is facing, and which way its random wander is pulling it.
 * Up on the dial is up on the screen, so it reads the same way as the world.
 * <ul>
 *     <li>The solid arrow is the agent's heading.</li>
 *     <li>The dashed arrow is the wander's pull. Pointing the same way as the heading means no pull, and a quarter
 *         turn to either side means the wander is pulling as hard as it can. It fades the less the agent's brain is
 *         listening to the wander.</li>
 *     <li>The two short colored ticks on the ring are as far to either side as the wander can pull.</li>
 *     <li>The dot on the ring is the turn the agent is asking for right now, on the same scale as the wander.</li>
 * </ul>
 */
public class HeadingCompass extends Canvas {
    private static final double DEFAULT_SIZE = 96;
    private static final double EDGE_MARGIN = 4;
    private static final double TICK_LENGTH = 5;
    private static final int TICK_COUNT = 4;
    private static final double ARROW_LINE_WIDTH = 2;
    private static final double ARROWHEAD_LENGTH = 8;
    private static final double ARROWHEAD_HALF_ANGLE = Math.toRadians(25);
    private static final double WANDER_ARROW_LENGTH_SHARE = 0.75;
    private static final double CENTER_DOT_RADIUS = 2.5;
    /** A full wander pull is drawn this far to the side of the heading. */
    private static final double FULL_WANDER_PULL_ANGLE = Math.PI / 2;
    /** Even a wander the brain ignores completely stays faintly visible, so it is clear where it would pull. */
    private static final double MIN_WANDER_OPACITY = 0.2;

    private static final double WANDER_LIMIT_TICK_LENGTH = TICK_LENGTH + 3;
    private static final double WANDER_LIMIT_OPACITY = 0.5;
    private static final double REQUESTED_TURN_DOT_RADIUS = 3.5;

    private static final Color RING_COLOR = Color.web("#444444");
    private static final Color TICK_COLOR = Color.web("#666666");
    private static final Color CENTER_DOT_COLOR = Color.web("#cccccc");
    public static final Color HEADING_COLOR = Color.web("#88c0d0");
    public static final Color WANDER_COLOR = Color.web("#ebcb8b");
    public static final Color REQUESTED_TURN_COLOR = Color.web("#a3be8c");

    /**
     * Needed so the compass can be created from FXML.
     */
    public HeadingCompass() {
        this(DEFAULT_SIZE, DEFAULT_SIZE);
    }

    public HeadingCompass(double width, double height) {
        super(width, height);
    }

    /**
     * @param headingAngle Which way the agent faces, in radians, from {@link Agent#getHeadingAngle()}
     * @param wanderPull   Which way and how hard the wander is pulling, from -1 to 1, from {@link Agent#getWanderPull()}
     * @param wanderWeight How much the agent's brain is following the wander, from 0 (not at all) to 1 (completely)
     * @param requestedTurn The turn the agent is asking for, from -1 to 1, from {@link Agent#getRequestedTurnFraction()}
     */
    public void draw(double headingAngle, double wanderPull, double wanderWeight, double requestedTurn) {
        GraphicsContext gc = getGraphicsContext2D();
        double width = getWidth();
        double height = getHeight();
        gc.clearRect(0, 0, width, height);

        double centerX = width / 2.0;
        double centerY = height / 2.0;
        double radius = Math.min(width, height) / 2.0 - EDGE_MARGIN;
        if (radius <= 0) return;

        drawDial(gc, centerX, centerY, radius);
        drawWanderLimitTicks(gc, centerX, centerY, radius, headingAngle);

        double wanderAngle = headingAngle + Math.clamp(wanderPull, -1.0, 1.0) * FULL_WANDER_PULL_ANGLE;
        double wanderOpacity = MIN_WANDER_OPACITY + (1 - MIN_WANDER_OPACITY) * Math.clamp(wanderWeight, 0.0, 1.0);
        gc.setLineDashes(4, 3);
        drawArrow(gc, centerX, centerY, wanderAngle, radius * WANDER_ARROW_LENGTH_SHARE,
                WANDER_COLOR.deriveColor(0, 1, 1, wanderOpacity));
        drawArrow(gc, centerX, centerY, headingAngle, radius - 2, HEADING_COLOR);

        double requestedTurnAngle = headingAngle + Math.clamp(requestedTurn, -1.0, 1.0) * FULL_WANDER_PULL_ANGLE;
        gc.setFill(REQUESTED_TURN_COLOR);
        gc.fillOval(centerX + radius * Math.cos(requestedTurnAngle) - REQUESTED_TURN_DOT_RADIUS,
                centerY + radius * Math.sin(requestedTurnAngle) - REQUESTED_TURN_DOT_RADIUS,
                REQUESTED_TURN_DOT_RADIUS * 2, REQUESTED_TURN_DOT_RADIUS * 2);

        gc.setFill(CENTER_DOT_COLOR);
        gc.fillOval(centerX - CENTER_DOT_RADIUS, centerY - CENTER_DOT_RADIUS, CENTER_DOT_RADIUS * 2, CENTER_DOT_RADIUS * 2);
    }

    private static void drawDial(@NotNull GraphicsContext gc, double centerX, double centerY, double radius) {
        gc.setStroke(RING_COLOR);
        gc.setLineWidth(1.5);
        gc.strokeOval(centerX - radius, centerY - radius, radius * 2, radius * 2);

        gc.setStroke(TICK_COLOR);
        gc.setLineWidth(1);
        for (int tickIndex = 0; tickIndex < TICK_COUNT; tickIndex++) {
            double tickAngle = 2 * Math.PI * tickIndex / TICK_COUNT;
            gc.strokeLine(centerX + (radius - TICK_LENGTH) * Math.cos(tickAngle),
                    centerY + (radius - TICK_LENGTH) * Math.sin(tickAngle),
                    centerX + radius * Math.cos(tickAngle),
                    centerY + radius * Math.sin(tickAngle));
        }
    }

    /**
     * Marks the furthest the wander can pull to either side of the heading, so a dashed arrow at the edge of its range is easy to see.
     */
    private static void drawWanderLimitTicks(@NotNull GraphicsContext gc, double centerX, double centerY, double radius,
                                             double headingAngle) {
        gc.setStroke(WANDER_COLOR.deriveColor(0, 1, 1, WANDER_LIMIT_OPACITY));
        gc.setLineWidth(2);
        for (int side = -1; side <= 1; side += 2) {
            double limitAngle = headingAngle + side * FULL_WANDER_PULL_ANGLE;
            gc.strokeLine(centerX + (radius - WANDER_LIMIT_TICK_LENGTH) * Math.cos(limitAngle),
                    centerY + (radius - WANDER_LIMIT_TICK_LENGTH) * Math.sin(limitAngle),
                    centerX + radius * Math.cos(limitAngle),
                    centerY + radius * Math.sin(limitAngle));
        }
    }

    /**
     * Draws a line from the center with a filled head on the end. The line uses whatever dashes are set,
     * and the dashes are cleared afterwards, so the head and anything drawn after it are solid.
     */
    private static void drawArrow(@NotNull GraphicsContext gc, double centerX, double centerY, double angle,
                                  double length, @NotNull Color color) {
        double tipX = centerX + length * Math.cos(angle);
        double tipY = centerY + length * Math.sin(angle);

        gc.setStroke(color);
        gc.setLineWidth(ARROW_LINE_WIDTH);
        gc.strokeLine(centerX, centerY, tipX, tipY);
        gc.setLineDashes();

        double[] headX = {
                tipX,
                tipX - ARROWHEAD_LENGTH * Math.cos(angle - ARROWHEAD_HALF_ANGLE),
                tipX - ARROWHEAD_LENGTH * Math.cos(angle + ARROWHEAD_HALF_ANGLE)
        };
        double[] headY = {
                tipY,
                tipY - ARROWHEAD_LENGTH * Math.sin(angle - ARROWHEAD_HALF_ANGLE),
                tipY - ARROWHEAD_LENGTH * Math.sin(angle + ARROWHEAD_HALF_ANGLE)
        };
        gc.setFill(color);
        gc.fillPolygon(headX, headY, 3);
    }
}