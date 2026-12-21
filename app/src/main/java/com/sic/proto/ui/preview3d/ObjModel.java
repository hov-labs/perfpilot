package com.sic.proto.ui.preview3d;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Immutable triangle mesh of one component model parsed from {@code .obj + .mtl} (ADR-009).
 * Vertices use the scene layout {@code position(3) · normal(3) · color(3) · specular(1)}; units are
 * millimeters, pin 1 sits at the origin on the board surface ({@code Y = 0}), {@code X} and
 * {@code Z} follow the board's {@code x} and {@code y}. Pure Java.
 */
public final class ObjModel {

    public static final int FLOATS_PER_VERTEX = MeshBuilder.FLOATS_PER_VERTEX;
    /** Vertices within this height of the lowest point belong to lead tips. */
    private static final float TIP_BAND_MM = 0.05f;
    /** Lead tips closer than this are one lead. */
    private static final float TIP_CLUSTER_MM = 0.8f;

    @NonNull
    public final String name;
    @NonNull
    final float[] data;
    public final int vertexCount;
    public final int materialCount;
    public final float minX;
    public final float minY;
    public final float minZ;
    public final float maxX;
    public final float maxY;
    public final float maxZ;
    /** Centers of the lead tips at the lowest height, as {@code x0, z0, x1, z1, ...}. */
    @NonNull
    private final float[] leadTips;

    ObjModel(@NonNull String name, @NonNull float[] data, int vertexCount, int materialCount) {
        this.name = name;
        this.data = data;
        this.vertexCount = vertexCount;
        this.materialCount = materialCount;
        float nx = Float.POSITIVE_INFINITY;
        float ny = Float.POSITIVE_INFINITY;
        float nz = Float.POSITIVE_INFINITY;
        float xx = Float.NEGATIVE_INFINITY;
        float xy = Float.NEGATIVE_INFINITY;
        float xz = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < vertexCount; i++) {
            int o = i * FLOATS_PER_VERTEX;
            nx = Math.min(nx, data[o]);
            ny = Math.min(ny, data[o + 1]);
            nz = Math.min(nz, data[o + 2]);
            xx = Math.max(xx, data[o]);
            xy = Math.max(xy, data[o + 1]);
            xz = Math.max(xz, data[o + 2]);
        }
        boolean empty = vertexCount == 0;
        minX = empty ? 0f : nx;
        minY = empty ? 0f : ny;
        minZ = empty ? 0f : nz;
        maxX = empty ? 0f : xx;
        maxY = empty ? 0f : xy;
        maxZ = empty ? 0f : xz;
        leadTips = findLeadTips();
    }

    public int triangleCount() {
        return vertexCount / 3;
    }

    /** Copy of vertex {@code i}'s floats ({@link #FLOATS_PER_VERTEX} of them). */
    @NonNull
    public float[] vertex(int i) {
        float[] out = new float[FLOATS_PER_VERTEX];
        System.arraycopy(data, i * FLOATS_PER_VERTEX, out, 0, FLOATS_PER_VERTEX);
        return out;
    }

    /** Number of separate lead tips at the bottom of the model. */
    public int leadCount() {
        return leadTips.length / 2;
    }

    /** {@code x} (mm) of lead tip {@code i}. */
    public float leadX(int i) {
        return leadTips[2 * i];
    }

    /** {@code z} (mm) of lead tip {@code i}. */
    public float leadZ(int i) {
        return leadTips[2 * i + 1];
    }

    /**
     * {@code true} if the model's leads sit exactly on the given unrotated pin offsets (mm,
     * {@code x0, z0, x1, z1, ...}): same count and every pin has a lead tip within
     * {@code toleranceMm}. Protects custom parts that reuse a built-in code with other pins.
     */
    public boolean matchesPins(@NonNull float[] pinOffsetsMm, float toleranceMm) {
        int pins = pinOffsetsMm.length / 2;
        if (pins == 0 || pins != leadCount()) {
            return false;
        }
        for (int p = 0; p < pins; p++) {
            boolean found = false;
            for (int t = 0; t < leadCount() && !found; t++) {
                float dx = leadX(t) - pinOffsetsMm[2 * p];
                float dz = leadZ(t) - pinOffsetsMm[2 * p + 1];
                found = dx * dx + dz * dz <= toleranceMm * toleranceMm;
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    /** Lead tips: clusters of the lowest vertices, each reported as its bounding-box center. */
    @NonNull
    private float[] findLeadTips() {
        List<float[]> clusters = new ArrayList<>(); // {minX, minZ, maxX, maxZ, firstX, firstZ}
        for (int i = 0; i < vertexCount; i++) {
            int o = i * FLOATS_PER_VERTEX;
            if (data[o + 1] > minY + TIP_BAND_MM) {
                continue;
            }
            float x = data[o];
            float z = data[o + 2];
            float[] hit = null;
            for (float[] c : clusters) {
                float dx = c[4] - x;
                float dz = c[5] - z;
                if (dx * dx + dz * dz <= TIP_CLUSTER_MM * TIP_CLUSTER_MM) {
                    hit = c;
                    break;
                }
            }
            if (hit == null) {
                clusters.add(new float[] {x, z, x, z, x, z});
            } else {
                hit[0] = Math.min(hit[0], x);
                hit[1] = Math.min(hit[1], z);
                hit[2] = Math.max(hit[2], x);
                hit[3] = Math.max(hit[3], z);
            }
        }
        float[] out = new float[clusters.size() * 2];
        for (int i = 0; i < clusters.size(); i++) {
            float[] c = clusters.get(i);
            out[2 * i] = (c[0] + c[2]) / 2f;
            out[2 * i + 1] = (c[1] + c[3]) / 2f;
        }
        return out;
    }
}
