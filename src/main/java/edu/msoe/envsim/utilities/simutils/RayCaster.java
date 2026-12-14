package edu.msoe.envsim.utilities.simutils;

import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.entities.Entity;
import edu.msoe.envsim.utilities.other.MutableVector;
import edu.msoe.envsim.utilities.other.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

public class RayCaster {
    public record RayData(double distance, @Nullable Entity entity, TerrainType terrain) {
    }

    public record RaySnapshot(Vector direction, double distance, @Nullable Entity entity, TerrainType terrain) {}
    private final RaySnapshot[] raySnapshots;

    private final int numRays;
    private final Vector worldSize;
    private final double @NotNull [] relativeDirections;
    private final double @NotNull [] relativeCosines;
    private final double @NotNull [] relativeSines;
    private final double maxDistance;
    private final double maxDistanceSq;
    private final @NotNull TerrainResolver terrainTypeResolver;
    private final @NotNull Function<Agent, Boolean> speciesResolver;
    private @NotNull Vector origin;
    private final @NotNull MutableVector @NotNull [] directions;
    private final double @NotNull [] closestIntersections;
    private final @Nullable Entity @NotNull [] closestEntities;

    private final SpatialGrid.Visitor stationaryVisitor;
    private final SpatialGrid.Visitor mobileVisitor;

    @FunctionalInterface
    public interface TerrainResolver {
        TerrainType terrainAt(double worldX, double worldY);
    }

    public RayCaster(@NotNull Vector origin, double fieldOfView, int numRays, double maxDistance, double direction,
                     @NotNull TerrainResolver terrainTypeResolver,
                     @NotNull Function<Agent, Boolean> speciesResolver, Vector worldSize) {
        if (maxDistance < 0) throw new IllegalArgumentException("maxDistance is negative");

        this.raySnapshots = new RaySnapshot[numRays];

        this.numRays = numRays;
        this.worldSize  = worldSize;
        this.relativeDirections = getDirections(fieldOfView, numRays);
        this.relativeCosines = new double[numRays];
        this.relativeSines = new double[numRays];
        for (int rayIndex = 0; rayIndex < numRays; rayIndex++) {
            relativeCosines[rayIndex] = Math.cos(relativeDirections[rayIndex]);
            relativeSines[rayIndex] = Math.sin(relativeDirections[rayIndex]);
        }
        this.maxDistance = maxDistance;
        this.maxDistanceSq = maxDistance * maxDistance;
        this.terrainTypeResolver = terrainTypeResolver;
        this.speciesResolver = speciesResolver;
        this.closestIntersections = new double[numRays];
        this.closestEntities = new Entity[numRays];
        this.directions = new MutableVector[numRays];

        for  (int i = 0; i < numRays; i++) {
            closestIntersections[i] = maxDistance;
            closestEntities[i] = null;
            directions[i] = MutableVector.fromAngle(direction + relativeDirections[i]);
        }
        this.origin = origin;

        stationaryVisitor = this::visitStationary;
        mobileVisitor = this::visitMobile;
    }

    public static double @NotNull [] getDirections(double fieldOfView, int numRays) {
        if (numRays <= 0) return new double[0];
        if (numRays % 2 == 0) throw new  IllegalArgumentException("numRays must be odd");
        double[] relativeDirections = new double[numRays];

        double change = fieldOfView / (numRays - 1);
        double start = -fieldOfView / 2;
        for (int i = 0; i < numRays; i++) {
            relativeDirections[i] = start + change * i;
        }

        return relativeDirections;
    }

    public void visitStationary(@NotNull Entity entity, double entityX, double entityY, double centerDistanceSq) {
        double radius = entity.getRadius();
        if (radius <= 0) return;

        double maxReach = maxDistance + radius;
        if (centerDistanceSq > maxReach * maxReach) return;

        double radiusSq = radius * radius;

        for (int i = 0; i < numRays; i++) {
            double dist = getCircleCollisionDistance(origin, directions[i], entityX, entityY, radiusSq);
            if (dist > 0 && dist <= closestIntersections[i]) {
                closestIntersections[i] = dist;
                closestEntities[i] = entity;
            }
        }
    }

    public void visitMobile(@NotNull Entity entity, double entityX, double entityY, double centerDistanceSq) {
        double radius = entity.getRadius();
        if (radius <= 0) return;

        double maxReach = maxDistance + radius;
        if (centerDistanceSq > maxReach * maxReach) return;

        double radiusSq = radius * radius;

        for (int i = 0; i < numRays; i++) {
            double dist = getCircleCollisionDistance(origin, directions[i], entityX, entityY, radiusSq);
            if (dist > 0 && dist <= closestIntersections[i]) {
                // TODO: Not seeing members of your species could prevent more complex social behavior, but I'm not expecting that for now anyway. Might have to find a way around it at some point.
                if (speciesResolver.apply((Agent) entity))
                    return; // Species resolution is slow. Only do it on Agents we know we care about.
                closestIntersections[i] = dist;
                closestEntities[i] = entity;
            }
        }
    }

    public RayData[] getRayData(boolean captureSnapshots) {
        RayData[] data = new RayData[numRays];
        for (int i = 0; i < numRays; i++) {
            Entity closestEntity = closestEntities[i];
            TerrainType terrainType = closestEntity == null
                    ? terrainTypeResolver.terrainAt(origin.x() + directions[i].x() * maxDistance,
                    origin.y() + directions[i].y() * maxDistance)
                    : closestEntity.getTerrainType();
            data[i] = new RayData(closestIntersections[i], closestEntity, terrainType);

            if (captureSnapshots) {
                // Capture a thread-safe snapshot for the rendering thread
                raySnapshots[i] = new RaySnapshot(directions[i].getImmutable(), closestIntersections[i], closestEntity, terrainType);
            }
        }
        return data;
    }

    public void reset(Vector position, Vector facing) {
        origin = position;
        boolean isFarFromEveryWall = origin.x() > maxDistance && origin.y() > maxDistance
                && worldSize.x() - origin.x() > maxDistance && worldSize.y() - origin.y() > maxDistance;

        for (int i = 0; i < numRays; i++) {
            closestEntities[i] = null;
            // Rotating the facing vector by each ray's fixed offset avoids a sin, a cos and an atan2 per ray per tick
            directions[i].set(
                    facing.x() * relativeCosines[i] - facing.y() * relativeSines[i],
                    facing.x() * relativeSines[i] + facing.y() * relativeCosines[i]);

            // A ray can't reach a wall that is farther away than the agent can see, so only agents near a wall need the division
            closestIntersections[i] = isFarFromEveryWall
                    ? maxDistance
                    : Math.min(getOutDist(directions[i].x(), directions[i].y()), maxDistance);
        }
    }

    /**
     * Source: Google Gemini, based on code from me
     * @param dx
     * @param dy
     * @return
     */
    private double getOutDist(double dx, double dy) {
        // Default to infinity if the ray is parallel to the walls
        double xOutDist = Double.POSITIVE_INFINITY;
        double yOutDist = Double.POSITIVE_INFINITY;

        // An agent pushed against a wall sits right on the edge of the world, so the wall it faces is 0 away, not missing.
        // Never less than 0 either, in case an agent is ever a little outside the world.
        if (dx != 0) {
            xOutDist = Math.max(0, (dx > 0 ? worldSize.x() - origin.x() : -origin.x()) / dx);
        }

        if (dy != 0) {
            yOutDist = Math.max(0, (dy > 0 ? worldSize.y() - origin.y() : -origin.y()) / dy);
        }

        // Whichever wall the ray reaches first
        return Math.min(xOutDist, yOutDist);
    }

    /**
     * TODO: ALSO CONSIDER THE WORLD BOUNDS
     * @param origin
     * @param direction MUST BE A UNIT VECTOR
     * @param centerX
     * @param centerY
     * @param radiusSq
     * @return
     */
    private double getCircleCollisionDistance(@NotNull Vector origin, @NotNull MutableVector direction, double centerX, double centerY, double radiusSq) {
        /* TODO: We can use the distance to the closest point as the distance to the Entity.
         *  This would mean it's more based on the center of the entity rather than the outside edge.
         *  This could mean we don't see larger agents as soon as we should, but it avoids the sqrt.
         */
        double distToClosestPt = direction.x() * (centerX - origin.x()) + direction.y() * (centerY - origin.y());

        double distX = centerX - (origin.x() + direction.x() * distToClosestPt);
        double distY = centerY - (origin.y() + direction.y() * distToClosestPt);
        double distSq = distX * distX + distY * distY;

        if (distSq > radiusSq) return -1;
        return distToClosestPt - Math.sqrt(radiusSq - distSq);
    }

    public SpatialGrid.Visitor getStationaryVisitor() {
        return stationaryVisitor;
    }

    public SpatialGrid.Visitor getMobileVisitor() {
        return mobileVisitor;
    }

    public RaySnapshot[] getRaySnapshots() {
        return raySnapshots;
    }
}
