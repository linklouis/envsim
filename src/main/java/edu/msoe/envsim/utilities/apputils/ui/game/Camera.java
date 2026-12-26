package edu.msoe.envsim.utilities.apputils.ui.game;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.utilities.other.Vector;
import javafx.scene.canvas.GraphicsContext;
import org.jetbrains.annotations.NotNull;

/**
 * Where the view of a world is looking, and how far it is zoomed in. A point in the world is shown at
 * {@code world * scale + translate} on the screen. Only used on the JavaFX thread.
 */
public final class Camera {
    /**
     * How far out the camera can zoom, as a share of the zoom that fits the whole world in the window.
     * 0.5 lets the world shrink to half the window, and no further, whatever size it is.
     */
    private static final double MIN_ZOOM_AS_SHARE_OF_WORLD_FIT = 0.5;
    private static final double MAX_ZOOM = 8.0;
    /** Going to an agent zooms in at least this far, so the agent is actually visible when you arrive. */
    private static final double GO_TO_AGENT_MIN_SCALE = 0.1;
    /** How much one notch of the scroll wheel zooms in or out */
    private static final double SCROLL_ZOOM_FACTOR = 1.05;

    /** The world this camera looks at, which is also the canvas it is drawn on */
    private final Environment environment;
    private double scale;
    private double translateX = 0.0;
    private double translateY = 0.0;
    private double lastMouseX;
    private double lastMouseY;
    private boolean followingSelected = false;

    /**
     * @param zoom How many pixels on the screen one unit of the world takes up to start with
     */
    public Camera(@NotNull Environment environment, double zoom) {
        this.environment = environment;
        this.scale = zoom;
    }

    /**
     * Sets {@code gc} up so that what is drawn in world coordinates lands where this camera shows it.
     */
    public void applyTo(@NotNull GraphicsContext gc) {
        gc.setTransform(scale, 0, 0, scale, translateX, translateY);
    }

    /**
     * @return How many pixels on the screen one unit of the world takes up right now
     */
    public double getScale() {
        return scale;
    }

    public double getTranslateX() {
        return translateX;
    }

    public double getTranslateY() {
        return translateY;
    }

    /**
     * Puts the camera back where it was, for a loaded save. If the window was another size then, the view is zoomed to match,
     * so everything that was in view still is, with the same place in the middle.
     *
     * @param savedViewWidth  How wide the view was when the camera was saved, or {@code NaN} for a save that is too old to
     *                        know, which shows the whole world instead
     * @param savedViewHeight How high the view was
     */
    public void restore(double savedScale, double savedTranslateX, double savedTranslateY, double savedViewWidth, double savedViewHeight) {
        boolean viewIsKnown = savedScale > 0 && savedViewWidth > 0 && savedViewHeight > 0;
        if (!viewIsKnown) {
            fitWorldInView();
            return;
        }

        double centerWorldX = (savedViewWidth / 2.0 - savedTranslateX) / savedScale;
        double centerWorldY = (savedViewHeight / 2.0 - savedTranslateY) / savedScale;
        double viewGrowth = Math.min(environment.getWidth() / savedViewWidth, environment.getHeight() / savedViewHeight);
        scale = Math.clamp(savedScale * viewGrowth, calculateMinimumZoom(), MAX_ZOOM);
        translateX = environment.getWidth() / 2.0 - centerWorldX * scale;
        translateY = environment.getHeight() / 2.0 - centerWorldY * scale;
    }

    /**
     * @return Where in the world a point on the screen (in the canvas's own coordinates) is
     */
    public @NotNull Vector screenToWorld(double screenX, double screenY) {
        return new Vector((screenX - translateX) / scale, (screenY - translateY) / scale);
    }

    /**
     * @return The point in the world that is at the center of the window right now
     */
    public @NotNull Vector getViewCenterWorldPosition() {
        return new Vector((environment.getWidth() / 2.0 - translateX) / scale, (environment.getHeight() / 2.0 - translateY) / scale);
    }

    /**
     * Remembers where the mouse was pressed, so dragging from there moves the camera with it.
     */
    public void startDrag(double screenX, double screenY) {
        lastMouseX = screenX;
        lastMouseY = screenY;
    }

    /**
     * Moves the camera with the mouse since it was last pressed or dragged.
     */
    public void dragTo(double screenX, double screenY) {
        // Normal panning. Moving the camera by hand stops it following an agent
        followingSelected = false;
        translateX += screenX - lastMouseX;
        translateY += screenY - lastMouseY;
        lastMouseX = screenX;
        lastMouseY = screenY;
    }

    /**
     * Zooms in or out by one notch of the scroll wheel, keeping the point under the mouse where it is.
     */
    public void zoomAt(double screenX, double screenY, boolean zoomIn) {
        double rawZoomFactor = zoomIn ? SCROLL_ZOOM_FACTOR : 1 / SCROLL_ZOOM_FACTOR;
        double newScale = Math.clamp(scale * rawZoomFactor, calculateMinimumZoom(), MAX_ZOOM);
        double actualZoomFactor = newScale / scale;

        translateX = screenX - (screenX - translateX) * actualZoomFactor;
        translateY = screenY - (screenY - translateY) * actualZoomFactor;
        scale = newScale;
    }

    /**
     * Zooms and moves the camera so the whole world fits in the view, in the middle of it.
     */
    public void fitWorldInView() {
        Vector worldSize = environment.getSize();
        scale = Math.min(environment.getWidth() / worldSize.x(), environment.getHeight() / worldSize.y());
        translateX = (environment.getWidth() - worldSize.x() * scale) / 2;
        translateY = (environment.getHeight() - worldSize.y() * scale) / 2;
        followingSelected = false;
    }

    /**
     * Moves the camera so that {@code agent} is in the middle of the window, zooming in if the view is too far out to see it.
     * The camera then keeps following the agent until {@link #stopFollowing()} is called or the camera is moved by hand.
     */
    public void goTo(@NotNull Agent agent) {
        scale = Math.clamp(Math.max(scale, GO_TO_AGENT_MIN_SCALE), calculateMinimumZoom(), MAX_ZOOM);
        centerOn(agent);
        followingSelected = true;
    }

    /**
     * Moves the camera so that {@code agent} is in the middle of the window, without changing the zoom.
     */
    public void centerOn(@NotNull Agent agent) {
        translateX = environment.getWidth() / 2.0 - agent.x() * scale;
        translateY = environment.getHeight() / 2.0 - agent.y() * scale;
    }

    public boolean isFollowingSelected() {
        return followingSelected;
    }

    public void stopFollowing() {
        followingSelected = false;
    }

    /**
     * @return The furthest out the camera can zoom. It depends on the world's size, so any world can be seen whole,
     * but not shrunk to a speck in the middle of the window.
     */
    private double calculateMinimumZoom() {
        Vector worldSize = environment.getSize();
        double zoomThatFitsWorld = Math.min(environment.getWidth() / worldSize.x(), environment.getHeight() / worldSize.y());
        return Math.min(zoomThatFitsWorld * MIN_ZOOM_AS_SHARE_OF_WORLD_FIT, MAX_ZOOM);
    }
}
