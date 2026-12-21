package com.sic.proto.ui.preview3d;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.HashMap;
import java.util.Map;

/**
 * Minimal Wavefront {@code .obj + .mtl} parser for component models (ADR-009). Pure Java over
 * {@link Reader}, so JVM tests read the real asset files directly.
 *
 * <p>OBJ: {@code mtllib}, {@code usemtl}, {@code v}, {@code vn}, and faces {@code f} written as
 * {@code v}, {@code v/vt}, {@code v//vn} or {@code v/vt/vn} (1-based or negative indices);
 * polygons are fan-triangulated, missing normals get the face normal. MTL: {@code newmtl},
 * {@code Kd} (color), {@code Ks}, {@code Ns} and {@code illum} (specular strength; {@code illum ≥ 3}
 * marks metal). Everything else ({@code vt}, {@code o}, {@code s}, ...) is ignored.
 */
public final class ObjModelLoader {

    /** Opens a material library named by {@code mtllib}; {@code null} if it does not exist. */
    public interface MaterialSource {
        @Nullable
        Reader open(@NonNull String fileName) throws IOException;
    }

    /** One {@code .mtl} material reduced to what the renderer uses. */
    public static final class Material {
        public final float r;
        public final float g;
        public final float b;
        /** Specular strength 0..1 (metal ≈ 0.9, glossy plastic ≈ 0.3, rubber ≈ 0). */
        public final float specular;

        public Material(float r, float g, float b, float specular) {
            this.r = r;
            this.g = g;
            this.b = b;
            this.specular = specular;
        }
    }

    static final Material DEFAULT_MATERIAL = new Material(0.6f, 0.6f, 0.62f, 0.15f);
    static final float METAL_SPECULAR = 0.9f;
    private static final float MAX_PLASTIC_SPECULAR = 0.6f;

    private ObjModelLoader() {
    }

    /** Parses a material library. Later definitions of the same name win. */
    @NonNull
    public static Map<String, Material> parseMtl(@NonNull Reader reader) throws IOException {
        Map<String, Material> out = new HashMap<>();
        BufferedReader in = buffered(reader);
        String name = null;
        float[] kd = null;
        float ks = 0.5f;
        float ns = 250f;
        int illum = 2;
        int lineNo = 0;
        String line;
        while ((line = in.readLine()) != null) {
            lineNo++;
            String[] t = tokens(line);
            if (t.length == 0) {
                continue;
            }
            switch (t[0]) {
                case "newmtl":
                    if (name != null) {
                        out.put(name, material(kd, ks, ns, illum));
                    }
                    name = rest(line, "newmtl");
                    kd = null;
                    ks = 0.5f;
                    ns = 250f;
                    illum = 2;
                    break;
                case "Kd":
                    kd = new float[] {num(t, 1, lineNo), num(t, 2, lineNo), num(t, 3, lineNo)};
                    break;
                case "Ks":
                    ks = (num(t, 1, lineNo) + num(t, 2, lineNo) + num(t, 3, lineNo)) / 3f;
                    break;
                case "Ns":
                    ns = num(t, 1, lineNo);
                    break;
                case "illum":
                    illum = Math.round(num(t, 1, lineNo));
                    break;
                default:
                    break;
            }
        }
        if (name != null) {
            out.put(name, material(kd, ks, ns, illum));
        }
        return out;
    }

    /** Parses an {@code .obj}; {@code materials} resolves its {@code mtllib} files. */
    @NonNull
    public static ObjModel parse(@NonNull String name, @NonNull Reader objReader,
            @Nullable MaterialSource materials) throws IOException {
        BufferedReader in = buffered(objReader);
        FloatList positions = new FloatList();
        FloatList normals = new FloatList();
        MeshBuilder mesh = new MeshBuilder();
        Map<String, Material> library = new HashMap<>();
        Map<String, Boolean> used = new HashMap<>();
        Material current = DEFAULT_MATERIAL;
        int[] faceV = new int[8];
        int[] faceN = new int[8];
        int lineNo = 0;
        String line;
        while ((line = in.readLine()) != null) {
            lineNo++;
            String[] t = tokens(line);
            if (t.length == 0) {
                continue;
            }
            switch (t[0]) {
                case "v":
                    positions.add(num(t, 1, lineNo), num(t, 2, lineNo), num(t, 3, lineNo));
                    break;
                case "vn":
                    normals.add(num(t, 1, lineNo), num(t, 2, lineNo), num(t, 3, lineNo));
                    break;
                case "mtllib":
                    String lib = rest(line, "mtllib");
                    if (materials != null && !lib.isEmpty()) {
                        Reader r = materials.open(lib);
                        if (r != null) {
                            try {
                                library.putAll(parseMtl(r));
                            } finally {
                                r.close();
                            }
                        }
                    }
                    break;
                case "usemtl":
                    String mat = rest(line, "usemtl");
                    Material m = library.get(mat);
                    current = m != null ? m : DEFAULT_MATERIAL;
                    used.put(mat, Boolean.TRUE);
                    break;
                case "f":
                    int n = t.length - 1;
                    if (n < 3) {
                        throw new IOException(name + ": face with < 3 vertices at line " + lineNo);
                    }
                    if (n > faceV.length) {
                        faceV = new int[n];
                        faceN = new int[n];
                    }
                    for (int i = 0; i < n; i++) {
                        parseCorner(t[i + 1], positions.size() / 3, normals.size() / 3,
                                faceV, faceN, i, lineNo, name);
                    }
                    mesh.color(current.r, current.g, current.b, current.specular);
                    for (int i = 1; i + 1 < n; i++) {
                        triangle(mesh, positions, normals, faceV, faceN, 0, i, i + 1);
                    }
                    break;
                default:
                    break;
            }
        }
        return new ObjModel(name, mesh.toArray(), mesh.vertexCount(), used.size());
    }

    private static void parseCorner(@NonNull String token, int vCount, int nCount,
            @NonNull int[] faceV, @NonNull int[] faceN, int i, int lineNo, @NonNull String name)
            throws IOException {
        String[] parts = token.split("/", -1);
        faceV[i] = index(parts[0], vCount, lineNo, name);
        faceN[i] = parts.length >= 3 && !parts[2].isEmpty()
                ? index(parts[2], nCount, lineNo, name) : -1;
    }

    private static int index(@NonNull String s, int count, int lineNo, @NonNull String name)
            throws IOException {
        int raw;
        try {
            raw = Integer.parseInt(s);
        } catch (NumberFormatException e) {
            throw new IOException(name + ": bad index '" + s + "' at line " + lineNo);
        }
        int idx = raw > 0 ? raw - 1 : count + raw;
        if (raw == 0 || idx < 0 || idx >= count) {
            throw new IOException(name + ": index " + raw + " out of range at line " + lineNo);
        }
        return idx;
    }

    private static void triangle(@NonNull MeshBuilder mesh, @NonNull FloatList p,
            @NonNull FloatList n, @NonNull int[] v, @NonNull int[] vn, int a, int b, int c) {
        float ax = p.get(3 * v[a]);
        float ay = p.get(3 * v[a] + 1);
        float az = p.get(3 * v[a] + 2);
        float bx = p.get(3 * v[b]);
        float by = p.get(3 * v[b] + 1);
        float bz = p.get(3 * v[b] + 2);
        float cx = p.get(3 * v[c]);
        float cy = p.get(3 * v[c] + 1);
        float cz = p.get(3 * v[c] + 2);
        // Face normal: (b − a) × (c − a), used when a corner has no (usable) normal.
        float ux = bx - ax;
        float uy = by - ay;
        float uz = bz - az;
        float wx = cx - ax;
        float wy = cy - ay;
        float wz = cz - az;
        float fx = uy * wz - uz * wy;
        float fy = uz * wx - ux * wz;
        float fz = ux * wy - uy * wx;
        float fl = Mat4.length(fx, fy, fz);
        if (fl < 1e-9f) {
            fx = 0f;
            fy = 1f;
            fz = 0f;
        } else {
            fx /= fl;
            fy /= fl;
            fz /= fl;
        }
        corner(mesh, ax, ay, az, n, vn[a], fx, fy, fz);
        corner(mesh, bx, by, bz, n, vn[b], fx, fy, fz);
        corner(mesh, cx, cy, cz, n, vn[c], fx, fy, fz);
    }

    private static void corner(@NonNull MeshBuilder mesh, float x, float y, float z,
            @NonNull FloatList normals, int ni, float fx, float fy, float fz) {
        float nx = fx;
        float ny = fy;
        float nz = fz;
        if (ni >= 0) {
            float ox = normals.get(3 * ni);
            float oy = normals.get(3 * ni + 1);
            float oz = normals.get(3 * ni + 2);
            float len = Mat4.length(ox, oy, oz);
            if (len > 1e-6f) {
                nx = ox / len;
                ny = oy / len;
                nz = oz / len;
            }
        }
        mesh.vertex(x, y, z, nx, ny, nz);
    }

    @NonNull
    private static Material material(@Nullable float[] kd, float ks, float ns, int illum) {
        if (kd == null) {
            kd = new float[] {DEFAULT_MATERIAL.r, DEFAULT_MATERIAL.g, DEFAULT_MATERIAL.b};
        }
        // Plastic: glossiness Ns (0..1000) scaled by Ks; metal (illum 3+) gets a strong highlight.
        float spec = illum >= 3 ? METAL_SPECULAR
                : Math.min(MAX_PLASTIC_SPECULAR, clamp01(ks * Math.max(0f, ns) / 1000f));
        return new Material(clamp01(kd[0]), clamp01(kd[1]), clamp01(kd[2]), spec);
    }

    private static float clamp01(float v) {
        if (Float.isNaN(v)) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, v));
    }

    private static float num(@NonNull String[] t, int i, int lineNo) throws IOException {
        if (i >= t.length) {
            throw new IOException("Missing number at line " + lineNo);
        }
        try {
            float v = Float.parseFloat(t[i]);
            if (Float.isNaN(v) || Float.isInfinite(v)) {
                throw new IOException("Not a finite number '" + t[i] + "' at line " + lineNo);
            }
            return v;
        } catch (NumberFormatException e) {
            throw new IOException("Bad number '" + t[i] + "' at line " + lineNo);
        }
    }

    @NonNull
    private static String[] tokens(@NonNull String line) {
        String s = line.trim();
        if (s.isEmpty() || s.charAt(0) == '#') {
            return new String[0];
        }
        return s.split("\\s+");
    }

    /** Text after the keyword (names may contain spaces). */
    @NonNull
    private static String rest(@NonNull String line, @NonNull String keyword) {
        String s = line.trim();
        return s.length() > keyword.length() ? s.substring(keyword.length()).trim() : "";
    }

    @NonNull
    private static BufferedReader buffered(@NonNull Reader r) {
        return r instanceof BufferedReader ? (BufferedReader) r : new BufferedReader(r);
    }

    /** Growable float array. */
    private static final class FloatList {
        private float[] a = new float[3 * 256];
        private int size;

        void add(float x, float y, float z) {
            if (size + 3 > a.length) {
                float[] b = new float[a.length * 2];
                System.arraycopy(a, 0, b, 0, size);
                a = b;
            }
            a[size++] = x;
            a[size++] = y;
            a[size++] = z;
        }

        float get(int i) {
            return a[i];
        }

        int size() {
            return size;
        }
    }
}
