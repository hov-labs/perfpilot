package com.sic.proto.ui.preview3d;

import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * OpenGL ES 2.0 renderer of a {@link Board3DScene}: one static VBO, one Gouraud shader with
 * ambient + two directional lights (key from above, soft fill from below so the solder side is
 * readable), depth test, background matching the app theme. {@link #onDrawFrame} allocates
 * nothing: buffers are uploaded in {@link #uploadScene} (queued on the GL thread) and again after
 * a context loss in {@link #onSurfaceCreated}.
 */
public final class Board3DRenderer implements GLSurfaceView.Renderer {

    private static final String TAG = "Board3DRenderer";
    private static final int BYTES_PER_FLOAT = 4;
    private static final int STRIDE_BYTES = Board3DScene.FLOATS_PER_VERTEX * BYTES_PER_FLOAT;

    private static final String VERTEX_SHADER =
            "uniform mat4 uMvp;\n"
                    + "uniform vec3 uLight1;\n"
                    + "uniform vec3 uLight2;\n"
                    + "attribute vec3 aPos;\n"
                    + "attribute vec3 aNormal;\n"
                    + "attribute vec3 aColor;\n"
                    + "varying vec3 vColor;\n"
                    + "void main() {\n"
                    + "  vec3 n = normalize(aNormal);\n"
                    + "  float light = 0.40 + 0.62 * max(dot(n, uLight1), 0.0)\n"
                    + "      + 0.32 * max(dot(n, uLight2), 0.0);\n"
                    + "  vColor = aColor * min(light, 1.15);\n"
                    + "  gl_Position = uMvp * vec4(aPos, 1.0);\n"
                    + "}\n";

    private static final String FRAGMENT_SHADER =
            "precision mediump float;\n"
                    + "varying vec3 vColor;\n"
                    + "void main() {\n"
                    + "  gl_FragColor = vec4(min(vColor, vec3(1.0)), 1.0);\n"
                    + "}\n";

    // Normalized light directions (towards the light).
    private static final float[] LIGHT1 = normalize(0.35f, 1.0f, 0.55f);
    private static final float[] LIGHT2 = normalize(-0.40f, -1.0f, -0.30f);

    @NonNull
    private final OrbitCamera camera;
    private final float clearR;
    private final float clearG;
    private final float clearB;

    private final float[] view = new float[16];
    private final float[] projection = new float[16];
    private final float[] mvp = new float[16];
    private final float[] eye = new float[3];

    /** Scene kept for re-upload after a context loss; touched only on the GL thread. */
    @Nullable
    private Board3DScene scene;
    private int vbo;
    private int vertexCount;
    private int program;
    private int aPos;
    private int aNormal;
    private int aColor;
    private int uMvp;
    private int uLight1;
    private int uLight2;
    private float aspect = 1f;

    /**
     * @param camera     shared camera; every access is synchronized on it
     * @param background clear color as {@code 0xAARRGGBB}
     */
    public Board3DRenderer(@NonNull OrbitCamera camera, int background) {
        this.camera = camera;
        this.clearR = ((background >> 16) & 0xFF) / 255f;
        this.clearG = ((background >> 8) & 0xFF) / 255f;
        this.clearB = (background & 0xFF) / 255f;
    }

    @Override
    public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        GLES20.glClearColor(clearR, clearG, clearB, 1f);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthFunc(GLES20.GL_LEQUAL);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        program = buildProgram();
        if (program != 0) {
            aPos = GLES20.glGetAttribLocation(program, "aPos");
            aNormal = GLES20.glGetAttribLocation(program, "aNormal");
            aColor = GLES20.glGetAttribLocation(program, "aColor");
            uMvp = GLES20.glGetUniformLocation(program, "uMvp");
            uLight1 = GLES20.glGetUniformLocation(program, "uLight1");
            uLight2 = GLES20.glGetUniformLocation(program, "uLight2");
        }
        // A new context has no buffers: re-upload the current scene, if any.
        vbo = 0;
        vertexCount = 0;
        if (scene != null) {
            uploadScene(scene);
        }
    }

    @Override
    public void onSurfaceChanged(GL10 unused, int width, int height) {
        GLES20.glViewport(0, 0, width, height);
        aspect = height > 0 ? width / (float) height : 1f;
        synchronized (camera) {
            camera.setAspect(aspect);
        }
    }

    @Override
    public void onDrawFrame(GL10 unused) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        if (program == 0 || vbo == 0 || vertexCount == 0) {
            return;
        }
        synchronized (camera) {
            camera.computeViewMatrix(view, eye);
            Mat4.perspective(projection, OrbitCamera.FOV_Y_DEG, aspect, camera.nearPlaneMm(),
                    camera.farPlaneMm());
        }
        Mat4.multiply(mvp, projection, view);

        GLES20.glUseProgram(program);
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0);
        GLES20.glUniform3f(uLight1, LIGHT1[0], LIGHT1[1], LIGHT1[2]);
        GLES20.glUniform3f(uLight2, LIGHT2[0], LIGHT2[1], LIGHT2[2]);

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo);
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES,
                Board3DScene.POSITION_OFFSET * BYTES_PER_FLOAT);
        GLES20.glEnableVertexAttribArray(aNormal);
        GLES20.glVertexAttribPointer(aNormal, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES,
                Board3DScene.NORMAL_OFFSET * BYTES_PER_FLOAT);
        GLES20.glEnableVertexAttribArray(aColor);
        GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES,
                Board3DScene.COLOR_OFFSET * BYTES_PER_FLOAT);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount);
        GLES20.glDisableVertexAttribArray(aPos);
        GLES20.glDisableVertexAttribArray(aNormal);
        GLES20.glDisableVertexAttribArray(aColor);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
    }

    /** Uploads {@code newScene} into the VBO. Must run on the GL thread (via queueEvent). */
    void uploadScene(@NonNull Board3DScene newScene) {
        scene = newScene;
        if (program == 0) {
            return; // No context yet: onSurfaceCreated uploads it.
        }
        FloatBuffer buffer = ByteBuffer
                .allocateDirect(newScene.vertices.length * BYTES_PER_FLOAT)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        buffer.put(newScene.vertices).position(0);
        if (vbo == 0) {
            int[] ids = new int[1];
            GLES20.glGenBuffers(1, ids, 0);
            vbo = ids[0];
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, newScene.vertices.length * BYTES_PER_FLOAT,
                buffer, GLES20.GL_STATIC_DRAW);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        vertexCount = newScene.vertexCount;
    }

    private static int buildProgram() {
        int vs = compile(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER);
        int fs = compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER);
        if (vs == 0 || fs == 0) {
            return 0;
        }
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, vs);
        GLES20.glAttachShader(p, fs);
        GLES20.glLinkProgram(p);
        int[] status = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, status, 0);
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        if (status[0] == 0) {
            Log.e(TAG, "Program link failed: " + GLES20.glGetProgramInfoLog(p));
            GLES20.glDeleteProgram(p);
            return 0;
        }
        return p;
    }

    private static int compile(int type, @NonNull String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] status = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) {
            Log.e(TAG, "Shader compile failed: " + GLES20.glGetShaderInfoLog(shader));
            GLES20.glDeleteShader(shader);
            return 0;
        }
        return shader;
    }

    @NonNull
    private static float[] normalize(float x, float y, float z) {
        float len = Mat4.length(x, y, z);
        return new float[] {x / len, y / len, z / len};
    }
}
