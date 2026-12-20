package com.sic.proto.ui.preview3d;

import androidx.annotation.NonNull;

/**
 * Minimal 4×4 matrix math in OpenGL convention (column-major {@code float[16]}), pure Java so the
 * camera can be unit-tested on the JVM. Matches {@code android.opengl.Matrix} semantics.
 */
public final class Mat4 {

    private Mat4() {
    }

    public static void setIdentity(@NonNull float[] m) {
        for (int i = 0; i < 16; i++) {
            m[i] = (i % 5 == 0) ? 1f : 0f;
        }
    }

    /** Right-handed perspective projection; {@code fovyDeg} is the vertical field of view. */
    public static void perspective(@NonNull float[] m, float fovyDeg, float aspect, float near,
            float far) {
        float f = 1f / (float) Math.tan(Math.toRadians(fovyDeg) / 2.0);
        float rangeReciprocal = 1f / (near - far);
        m[0] = f / aspect;
        m[1] = 0f;
        m[2] = 0f;
        m[3] = 0f;
        m[4] = 0f;
        m[5] = f;
        m[6] = 0f;
        m[7] = 0f;
        m[8] = 0f;
        m[9] = 0f;
        m[10] = (far + near) * rangeReciprocal;
        m[11] = -1f;
        m[12] = 0f;
        m[13] = 0f;
        m[14] = 2f * far * near * rangeReciprocal;
        m[15] = 0f;
    }

    /** View matrix looking from {@code eye} at {@code center} with approximate {@code up}. */
    public static void lookAt(@NonNull float[] m, float eyeX, float eyeY, float eyeZ,
            float centerX, float centerY, float centerZ, float upX, float upY, float upZ) {
        float fx = centerX - eyeX;
        float fy = centerY - eyeY;
        float fz = centerZ - eyeZ;
        float rlf = 1f / length(fx, fy, fz);
        fx *= rlf;
        fy *= rlf;
        fz *= rlf;

        // s = f × up
        float sx = fy * upZ - fz * upY;
        float sy = fz * upX - fx * upZ;
        float sz = fx * upY - fy * upX;
        float rls = 1f / length(sx, sy, sz);
        sx *= rls;
        sy *= rls;
        sz *= rls;

        // u = s × f
        float ux = sy * fz - sz * fy;
        float uy = sz * fx - sx * fz;
        float uz = sx * fy - sy * fx;

        m[0] = sx;
        m[1] = ux;
        m[2] = -fx;
        m[3] = 0f;
        m[4] = sy;
        m[5] = uy;
        m[6] = -fy;
        m[7] = 0f;
        m[8] = sz;
        m[9] = uz;
        m[10] = -fz;
        m[11] = 0f;
        m[12] = -(sx * eyeX + sy * eyeY + sz * eyeZ);
        m[13] = -(ux * eyeX + uy * eyeY + uz * eyeZ);
        m[14] = fx * eyeX + fy * eyeY + fz * eyeZ;
        m[15] = 1f;
    }

    /** {@code out = a × b}; {@code out} must not alias {@code a} or {@code b}. */
    public static void multiply(@NonNull float[] out, @NonNull float[] a, @NonNull float[] b) {
        for (int col = 0; col < 4; col++) {
            for (int row = 0; row < 4; row++) {
                float sum = 0f;
                for (int k = 0; k < 4; k++) {
                    sum += a[k * 4 + row] * b[col * 4 + k];
                }
                out[col * 4 + row] = sum;
            }
        }
    }

    /** Transforms the point {@code (x, y, z, 1)}; writes {@code (x', y', z', w')} into {@code out}. */
    public static void transformPoint(@NonNull float[] out, @NonNull float[] m, float x, float y,
            float z) {
        for (int row = 0; row < 4; row++) {
            out[row] = m[row] * x + m[4 + row] * y + m[8 + row] * z + m[12 + row];
        }
    }

    static float length(float x, float y, float z) {
        return (float) Math.sqrt(x * x + y * y + z * z);
    }
}
