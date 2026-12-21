package com.sic.proto.ui.preview3d;

import androidx.annotation.NonNull;

/**
 * Immutable 3D mesh of one project: interleaved {@code position · normal · color · specular}
 * floats for
 * {@code GL_TRIANGLES}, in millimeters with the board center at {@code (0, 0, 0)}. Pure Java.
 */
public final class Board3DScene {

    public static final int FLOATS_PER_VERTEX = MeshBuilder.FLOATS_PER_VERTEX;
    public static final int POSITION_OFFSET = 0;
    public static final int NORMAL_OFFSET = 3;
    public static final int COLOR_OFFSET = 6;
    /** Specular strength 0..1 per vertex (metal high, plastic low). */
    public static final int SPECULAR_OFFSET = 9;

    /** Interleaved vertex data, {@link #FLOATS_PER_VERTEX} floats per vertex. */
    @NonNull
    public final float[] vertices;
    public final int vertexCount;
    public final float boardWidthMm;
    public final float boardHeightMm;
    public final float boardThicknessMm;
    /** Number of components shown on the board ({@code isPlaced == true}). */
    public final int placedCount;
    /** {@code true} if routed segments were drawn, {@code false} if air wires were drawn. */
    public final boolean drawsRoutes;
    /** Placed parts drawn from an {@link ObjModel} (the rest are procedural). */
    public final int modelPartCount;
    /** Real through holes cut into the board (grid holes and mounting holes). */
    public final int throughHoleCount;
    /** {@code true} if the perfboard was built with real through holes. */
    public final boolean perforated;
    /** Radius of a sphere around the origin that contains every vertex. */
    public final float radiusMm;
    public final float minX;
    public final float minY;
    public final float minZ;
    public final float maxX;
    public final float maxY;
    public final float maxZ;

    Board3DScene(@NonNull MeshBuilder mesh, float boardWidthMm, float boardHeightMm,
            float boardThicknessMm, int placedCount, boolean drawsRoutes, int modelPartCount,
            int throughHoleCount, boolean perforated) {
        this.vertices = mesh.toArray();
        this.vertexCount = mesh.vertexCount();
        this.boardWidthMm = boardWidthMm;
        this.boardHeightMm = boardHeightMm;
        this.boardThicknessMm = boardThicknessMm;
        this.placedCount = placedCount;
        this.drawsRoutes = drawsRoutes;
        this.modelPartCount = modelPartCount;
        this.throughHoleCount = throughHoleCount;
        this.perforated = perforated;
        this.radiusMm = Math.max(1f, mesh.maxRadius);
        this.minX = mesh.minX;
        this.minY = mesh.minY;
        this.minZ = mesh.minZ;
        this.maxX = mesh.maxX;
        this.maxY = mesh.maxY;
        this.maxZ = mesh.maxZ;
    }
}
