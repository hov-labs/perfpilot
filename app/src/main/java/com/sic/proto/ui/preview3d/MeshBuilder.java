package com.sic.proto.ui.preview3d;

import androidx.annotation.NonNull;

import java.util.Arrays;

/**
 * Growable triangle list with interleaved {@code position(3) · normal(3) · color(3) · specular(1)}
 * floats (drawn with {@code GL_TRIANGLES}). Primitive helpers: boxes, oriented boxes, horizontal
 * quads, cylinders along any axis, domes, rotated copies of {@link ObjModel}s. Pure Java; also
 * tracks the bounds of everything added.
 */
final class MeshBuilder {

    static final int FLOATS_PER_VERTEX = 10;
    /** Specular strength of plain (painted / plastic / fiber) surfaces. */
    static final float DEFAULT_SPECULAR = 0.12f;
    /** Specular strength of metal: leads, copper, tin, solder. */
    static final float METAL_SPECULAR = 0.9f;

    private float[] data = new float[FLOATS_PER_VERTEX * 4096];
    private int size;
    private float r = 1f;
    private float g = 1f;
    private float b = 1f;
    private float spec = DEFAULT_SPECULAR;

    float minX = Float.POSITIVE_INFINITY;
    float minY = Float.POSITIVE_INFINITY;
    float minZ = Float.POSITIVE_INFINITY;
    float maxX = Float.NEGATIVE_INFINITY;
    float maxY = Float.NEGATIVE_INFINITY;
    float maxZ = Float.NEGATIVE_INFINITY;
    /** Largest distance of any vertex from the origin. */
    float maxRadius;

    /** Plain (non-metal) color. */
    void color(float red, float green, float blue) {
        color(red, green, blue, DEFAULT_SPECULAR);
    }

    void color(float red, float green, float blue, float specular) {
        r = red;
        g = green;
        b = blue;
        spec = specular;
    }

    void color(@NonNull float[] rgb) {
        color(rgb[0], rgb[1], rgb[2]);
    }

    /** Metal color with a strong highlight. */
    void metal(@NonNull float[] rgb) {
        color(rgb[0], rgb[1], rgb[2], METAL_SPECULAR);
    }

    /** Grows the buffer once for {@code extraVertices} more vertices (avoids repeated doubling). */
    void ensureCapacity(int extraVertices) {
        long need = size + (long) extraVertices * FLOATS_PER_VERTEX;
        if (need > data.length && need < Integer.MAX_VALUE) {
            data = Arrays.copyOf(data, (int) need);
        }
    }

    int vertexCount() {
        return size / FLOATS_PER_VERTEX;
    }

    @NonNull
    float[] toArray() {
        return Arrays.copyOf(data, size);
    }

    void vertex(float x, float y, float z, float nx, float ny, float nz) {
        if (size + FLOATS_PER_VERTEX > data.length) {
            data = Arrays.copyOf(data, data.length * 2);
        }
        data[size++] = x;
        data[size++] = y;
        data[size++] = z;
        data[size++] = nx;
        data[size++] = ny;
        data[size++] = nz;
        data[size++] = r;
        data[size++] = g;
        data[size++] = b;
        data[size++] = spec;
        if (x < minX) {
            minX = x;
        }
        if (y < minY) {
            minY = y;
        }
        if (z < minZ) {
            minZ = z;
        }
        if (x > maxX) {
            maxX = x;
        }
        if (y > maxY) {
            maxY = y;
        }
        if (z > maxZ) {
            maxZ = z;
        }
        float rad = (float) Math.sqrt(x * x + y * y + z * z);
        if (rad > maxRadius) {
            maxRadius = rad;
        }
    }

    /** Flat quad a-b-c-d (any winding; no face culling) with a shared normal. */
    void quad(float ax, float ay, float az, float bx, float by, float bz,
            float cx, float cy, float cz, float dx, float dy, float dz,
            float nx, float ny, float nz) {
        vertex(ax, ay, az, nx, ny, nz);
        vertex(bx, by, bz, nx, ny, nz);
        vertex(cx, cy, cz, nx, ny, nz);
        vertex(ax, ay, az, nx, ny, nz);
        vertex(cx, cy, cz, nx, ny, nz);
        vertex(dx, dy, dz, nx, ny, nz);
    }

    /**
     * Appends {@code model} turned about {@code Y} by {@code rotationDeg} (0/90/180/270, same
     * sense as {@code BoardGeometry.rotateOffset}) and moved so its origin lands on
     * {@code (ox, oy, oz)}. Colors and specular come from the model's materials.
     */
    void appendModel(@NonNull ObjModel model, int rotationDeg, float ox, float oy, float oz) {
        ensureCapacity(model.vertexCount);
        float[] src = model.data;
        float savedR = r;
        float savedG = g;
        float savedB = b;
        float savedSpec = spec;
        for (int i = 0; i < model.vertexCount; i++) {
            int o = i * FLOATS_PER_VERTEX;
            float px = src[o];
            float pz = src[o + 2];
            float nx = src[o + 3];
            float nz = src[o + 5];
            r = src[o + 6];
            g = src[o + 7];
            b = src[o + 8];
            spec = src[o + 9];
            vertex(ox + rotatedX(px, pz, rotationDeg), oy + src[o + 1],
                    oz + rotatedZ(px, pz, rotationDeg),
                    rotatedX(nx, nz, rotationDeg), src[o + 4], rotatedZ(nx, nz, rotationDeg));
        }
        r = savedR;
        g = savedG;
        b = savedB;
        spec = savedSpec;
    }

    /**
     * {@code x} of the point {@code (x, z)} turned like {@code BoardGeometry.rotateOffset}:
     * 90° → {@code (−z, x)}, 180° → {@code (−x, −z)}, 270° → {@code (z, −x)}.
     */
    static float rotatedX(float x, float z, int rotationDeg) {
        switch (((rotationDeg % 360) + 360) % 360) {
            case 90:
                return -z;
            case 180:
                return -x;
            case 270:
                return z;
            default:
                return x;
        }
    }

    /** {@code z} counterpart of {@link #rotatedX}. */
    static float rotatedZ(float x, float z, int rotationDeg) {
        switch (((rotationDeg % 360) + 360) % 360) {
            case 90:
                return x;
            case 180:
                return -z;
            case 270:
                return -x;
            default:
                return z;
        }
    }

    /** Horizontal rectangle at height {@code y}, facing up or down. */
    void quadY(float y, float x0, float z0, float x1, float z1, boolean up) {
        float ny = up ? 1f : -1f;
        quad(x0, y, z0, x1, y, z0, x1, y, z1, x0, y, z1, 0f, ny, 0f);
    }

    /** Axis-aligned box. */
    void box(float x0, float y0, float z0, float x1, float y1, float z1) {
        orientedBox((x0 + x1) / 2f, (z0 + z1) / 2f, 1f, 0f,
                Math.abs(x1 - x0) / 2f, Math.abs(z1 - z0) / 2f, y0, y1);
    }

    /**
     * Box standing on the XZ plane, rotated so its length axis is {@code (dirX, dirZ)} (need not
     * be normalized): half-length along it, half-width across it, from {@code y0} to {@code y1}.
     */
    void orientedBox(float cx, float cz, float dirX, float dirZ, float halfLen, float halfWidth,
            float y0, float y1) {
        float len = (float) Math.sqrt(dirX * dirX + dirZ * dirZ);
        float ux = len > 1e-6f ? dirX / len : 1f;
        float uz = len > 1e-6f ? dirZ / len : 0f;
        // Perpendicular in the XZ plane.
        float vx = -uz;
        float vz = ux;
        float ax = ux * halfLen;
        float az = uz * halfLen;
        float bx = vx * halfWidth;
        float bz = vz * halfWidth;
        // Corners (bottom ring p0..p3, counter-clockwise seen from above).
        float p0x = cx - ax - bx;
        float p0z = cz - az - bz;
        float p1x = cx + ax - bx;
        float p1z = cz + az - bz;
        float p2x = cx + ax + bx;
        float p2z = cz + az + bz;
        float p3x = cx - ax + bx;
        float p3z = cz - az + bz;
        // Top and bottom.
        quad(p0x, y1, p0z, p1x, y1, p1z, p2x, y1, p2z, p3x, y1, p3z, 0f, 1f, 0f);
        quad(p0x, y0, p0z, p1x, y0, p1z, p2x, y0, p2z, p3x, y0, p3z, 0f, -1f, 0f);
        // Sides: -v, +u, +v, -u.
        quad(p0x, y0, p0z, p1x, y0, p1z, p1x, y1, p1z, p0x, y1, p0z, -vx, 0f, -vz);
        quad(p1x, y0, p1z, p2x, y0, p2z, p2x, y1, p2z, p1x, y1, p1z, ux, 0f, uz);
        quad(p2x, y0, p2z, p3x, y0, p3z, p3x, y1, p3z, p2x, y1, p2z, vx, 0f, vz);
        quad(p3x, y0, p3z, p0x, y0, p0z, p0x, y1, p0z, p3x, y1, p3z, -ux, 0f, -uz);
    }

    /** Vertical cylinder (prism with {@code segments} faces) with caps. */
    void cylinderY(float cx, float cz, float radius, float y0, float y1, int segments) {
        cylinder(cx, y0, cz, cx, y1, cz, radius, segments, true, true);
    }

    /** Cylinder between two points with smooth side normals and optional flat caps. */
    void cylinder(float ax, float ay, float az, float bx, float by, float bz, float radius,
            int segments, boolean capA, boolean capB) {
        float wx = bx - ax;
        float wy = by - ay;
        float wz = bz - az;
        float len = Mat4.length(wx, wy, wz);
        if (len < 1e-5f || radius <= 0f) {
            return;
        }
        wx /= len;
        wy /= len;
        wz /= len;
        // Helper not parallel to w.
        float hx = Math.abs(wy) < 0.9f ? 0f : 1f;
        float hy = Math.abs(wy) < 0.9f ? 1f : 0f;
        // u = normalize(w × h), v = w × u
        float ux = wy * 0f - wz * hy;
        float uy = wz * hx - wx * 0f;
        float uz = wx * hy - wy * hx;
        float ul = Mat4.length(ux, uy, uz);
        ux /= ul;
        uy /= ul;
        uz /= ul;
        float vx = wy * uz - wz * uy;
        float vy = wz * ux - wx * uz;
        float vz = wx * uy - wy * ux;

        int n = Math.max(3, segments);
        for (int i = 0; i < n; i++) {
            double t0 = 2.0 * Math.PI * i / n;
            double t1 = 2.0 * Math.PI * (i + 1) / n;
            float c0 = (float) Math.cos(t0);
            float s0 = (float) Math.sin(t0);
            float c1 = (float) Math.cos(t1);
            float s1 = (float) Math.sin(t1);
            float n0x = c0 * ux + s0 * vx;
            float n0y = c0 * uy + s0 * vy;
            float n0z = c0 * uz + s0 * vz;
            float n1x = c1 * ux + s1 * vx;
            float n1y = c1 * uy + s1 * vy;
            float n1z = c1 * uz + s1 * vz;
            float a0x = ax + radius * n0x;
            float a0y = ay + radius * n0y;
            float a0z = az + radius * n0z;
            float a1x = ax + radius * n1x;
            float a1y = ay + radius * n1y;
            float a1z = az + radius * n1z;
            float b0x = bx + radius * n0x;
            float b0y = by + radius * n0y;
            float b0z = bz + radius * n0z;
            float b1x = bx + radius * n1x;
            float b1y = by + radius * n1y;
            float b1z = bz + radius * n1z;
            vertex(a0x, a0y, a0z, n0x, n0y, n0z);
            vertex(a1x, a1y, a1z, n1x, n1y, n1z);
            vertex(b1x, b1y, b1z, n1x, n1y, n1z);
            vertex(a0x, a0y, a0z, n0x, n0y, n0z);
            vertex(b1x, b1y, b1z, n1x, n1y, n1z);
            vertex(b0x, b0y, b0z, n0x, n0y, n0z);
            if (capA) {
                vertex(ax, ay, az, -wx, -wy, -wz);
                vertex(a1x, a1y, a1z, -wx, -wy, -wz);
                vertex(a0x, a0y, a0z, -wx, -wy, -wz);
            }
            if (capB) {
                vertex(bx, by, bz, wx, wy, wz);
                vertex(b0x, b0y, b0z, wx, wy, wz);
                vertex(b1x, b1y, b1z, wx, wy, wz);
            }
        }
    }

    /** Upper hemisphere of {@code radius} whose equator is at height {@code cy}. */
    void dome(float cx, float cy, float cz, float radius, int rings, int segments) {
        int nr = Math.max(2, rings);
        int ns = Math.max(3, segments);
        for (int ring = 0; ring < nr; ring++) {
            double p0 = (Math.PI / 2.0) * ring / nr;
            double p1 = (Math.PI / 2.0) * (ring + 1) / nr;
            for (int s = 0; s < ns; s++) {
                double t0 = 2.0 * Math.PI * s / ns;
                double t1 = 2.0 * Math.PI * (s + 1) / ns;
                domeVertex(cx, cy, cz, radius, p0, t0);
                domeVertex(cx, cy, cz, radius, p0, t1);
                domeVertex(cx, cy, cz, radius, p1, t1);
                domeVertex(cx, cy, cz, radius, p0, t0);
                domeVertex(cx, cy, cz, radius, p1, t1);
                domeVertex(cx, cy, cz, radius, p1, t0);
            }
        }
    }

    private void domeVertex(float cx, float cy, float cz, float radius, double phi, double theta) {
        float nx = (float) (Math.cos(phi) * Math.cos(theta));
        float ny = (float) Math.sin(phi);
        float nz = (float) (Math.cos(phi) * Math.sin(theta));
        vertex(cx + radius * nx, cy + radius * ny, cz + radius * nz, nx, ny, nz);
    }
}
