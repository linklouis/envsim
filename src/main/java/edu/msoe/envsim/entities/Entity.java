package edu.msoe.envsim.entities;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.utilities.other.Vector;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import org.jetbrains.annotations.NotNull;

public abstract class Entity {
    private Vector position;
    private Color color;
    private double radius;
    private volatile boolean registered;

    public Entity(@NotNull Vector position, double radius, Color color, @NotNull Environment env) {
        this.radius = radius;
        this.color = color;
        this.position = position;
        env.addEntity(this);
    }

    public abstract void parallelStep();

    public abstract TerrainType getTerrainType();

    public void step() {
    }

    public abstract void paint(GraphicsContext gc, boolean isDebugMode);

    public boolean isColliding(@NotNull Entity other) {
        double r = radius + other.getRadius();
        return getPosition().distanceSquared(other.getPosition()) <= r * r;
    }

    /** Called by the Environment when this entity is flushed into the active simulation. */
    public void onRegistered() {
        registered = true;
    }

    public boolean isRegistered() {
        return registered;
    }

    public double distance(@NotNull Entity other) {
        return other.getPosition().distance(getPosition());
    }

    public Vector directionTo(@NotNull Entity other) {
        return other.getPosition().subtract(getPosition());
    }

    public Vector getPosition() {
        return position;
    }

    protected void setPosition(Vector position) {
        this.position = position;
    }

    public double x() {
        return position.x();
    }
    public double y() {
        return position.y();
    }
    protected Color getColor() {
        return color;
    }
    protected void setColor(Color color) {
        this.color = color;
    }
    public double getRadius() {
        return radius;
    }
    protected void setRadius(double radius) {
        this.radius = radius;
    }
    protected double getDiameter() {
        return radius * 2;
    }
}