package com.sic.proto.ui.preview3d;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.sic.proto.data.entity.TemplatePinEntity;
import com.sic.proto.data.seed.BuiltInTemplates;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.Map;

/**
 * Unit tests for {@link ObjModelLoader} / {@link ObjModelCache}: every real Blender model in
 * {@code app/src/main/assets/models/} parses and its leads sit on the template's pins, plus the
 * parser's face formats, materials and error handling.
 */
public class ObjModelLoaderTest {

    /** The asset folder, from the module dir (Gradle) or the project root (IDE). */
    static File modelsDir() {
        String[] candidates = {"src/main/assets/models", "app/src/main/assets/models"};
        for (String c : candidates) {
            File f = new File(c);
            if (f.isDirectory()) {
                return f;
            }
        }
        throw new AssertionError("assets/models not found from " + new File(".").getAbsolutePath());
    }

    @Test
    public void allSixteenBuiltInModelsParseAndMatchTheirPins() {
        File dir = modelsDir();
        ObjModelCache cache = ObjModelCache.forDirectory(dir);
        List<BuiltInTemplates.TemplateSpec> specs = BuiltInTemplates.createAll();
        assertEquals(16, specs.size());
        for (BuiltInTemplates.TemplateSpec spec : specs) {
            String code = spec.template.code;
            assertTrue(code + ".obj", new File(dir, code + ".obj").isFile());
            assertTrue(code + ".mtl", new File(dir, code + ".mtl").isFile());
            ObjModel m = cache.get(code);
            assertNotNull("model " + code, m);
            assertTrue(code + " triangles: " + m.triangleCount(), m.triangleCount() > 100);
            assertTrue(code + " materials", m.materialCount >= 2);
            for (int i = 0; i < m.vertexCount; i++) {
                float[] v = m.vertex(i);
                for (float f : v) {
                    assertFalse(code + " NaN/Infinity", Float.isNaN(f) || Float.isInfinite(f));
                }
                float len = (float) Math.sqrt(v[3] * v[3] + v[4] * v[4] + v[5] * v[5]);
                assertEquals(code + " unit normal", 1f, len, 1e-3f);
                for (int k = 6; k < 10; k++) {
                    assertTrue(code + " color/specular in [0,1]", v[k] >= 0f && v[k] <= 1f);
                }
                // Every face got a real material from the .mtl, not the grey default.
                boolean isDefault = v[6] == ObjModelLoader.DEFAULT_MATERIAL.r
                        && v[7] == ObjModelLoader.DEFAULT_MATERIAL.g
                        && v[8] == ObjModelLoader.DEFAULT_MATERIAL.b
                        && v[9] == ObjModelLoader.DEFAULT_MATERIAL.specular;
                assertFalse(code + " uses a material from its .mtl", isDefault);
            }
            // ADR-009: leads end at Y = -2.0 mm, the body stands on the board (Y >= -2).
            assertEquals(code + " lead tips", -2.0f, m.minY, 1e-4f);
            assertTrue(code + " body above the board", m.maxY > 2.5f);

            // Leads sit exactly on the template pins (pin 1 at the origin).
            float[] offsets = new float[spec.pins.size() * 2];
            for (int i = 0; i < spec.pins.size(); i++) {
                TemplatePinEntity p = spec.pins.get(i);
                offsets[2 * i] = p.dxUnits / 100f;
                offsets[2 * i + 1] = p.dyUnits / 100f;
            }
            assertEquals(code + " lead count", spec.pins.size(), m.leadCount());
            assertTrue(code + " leads on pins", m.matchesPins(offsets, 0.02f));
        }
        assertEquals(16, cache.size());
    }

    @Test
    public void cacheParsesOnceAndRemembersMissingModels() {
        ObjModelCache cache = ObjModelCache.forDirectory(modelsDir());
        ObjModel a = cache.get("IC_DIP_8");
        assertNotNull(a);
        assertSame(a, cache.get("ic_dip_8"));
        assertSame(a, cache.find(" IC_DIP_8 "));
        assertNull(cache.get("CUSTOM_PART_42"));
        assertNull(cache.get("../IC_DIP_8"));
        assertNull(cache.get("IC_DIP_8.obj"));
        assertNull(cache.get(""));
        assertNull(cache.get(null));
        assertEquals(1, cache.size());
    }

    @Test
    public void parsesAllFaceFormatsAndTriangulatesPolygons() throws IOException {
        String obj = "# test\n"
                + "mtllib test.mtl\n"
                + "v 0 0 0\nv 1 0 0\nv 1 0 1\nv 0 0 1\nv 0 1 0\n"
                + "vt 0 0\n"
                + "vn 0 1 0\nvn 0 0 2\n"
                + "usemtl Shiny_Metal\n"
                + "f 1 2 3 4\n"                       // quad without normals → 2 triangles
                + "usemtl Matte\n"
                + "f 1/1/1 2/1/1 3/1/1\n"             // v/vt/vn
                + "f 1//2 2//2 5//2\n"                // v//vn (normal gets normalized)
                + "usemtl Unknown\n"
                + "f -5/1 -4/1 -1/1\n";               // negative indices, v/vt
        String mtl = "newmtl Shiny_Metal\nKd 0.8 0.7 0.2\nKs 0.5 0.5 0.5\nNs 600\nillum 3\n"
                + "newmtl Matte\nKd 1.5 -0.2 0.3\nKs 0.5 0.5 0.5\nNs 100\nillum 2\n";
        ObjModel m = ObjModelLoader.parse("test", new StringReader(obj),
                name -> name.equals("test.mtl") ? new StringReader(mtl) : null);
        assertEquals(5, m.triangleCount());
        assertEquals(3, m.materialCount);

        // Quad: face normal computed from the winding (0,0,0)-(1,0,0)-(1,0,1) → −Y.
        float[] v0 = m.vertex(0);
        assertEquals(-1f, v0[4], 1e-6f);
        assertEquals(0.8f, v0[6], 1e-6f);
        assertEquals(ObjModelLoader.METAL_SPECULAR, v0[9], 1e-6f);

        // Matte: color clamped to [0,1], specular from Ks · Ns.
        float[] v6 = m.vertex(6);
        assertEquals(1f, v6[6], 1e-6f);
        assertEquals(0f, v6[7], 1e-6f);
        assertEquals(0.05f, v6[9], 1e-6f);
        assertEquals(1f, v6[4], 1e-6f);

        // v//vn with a non-unit normal.
        float[] v9 = m.vertex(9);
        assertEquals(1f, v9[5], 1e-6f);

        // Unknown material falls back to the default grey.
        float[] v12 = m.vertex(12);
        assertEquals(ObjModelLoader.DEFAULT_MATERIAL.r, v12[6], 1e-6f);
        assertEquals(0f, v12[1], 1e-6f); // -5 → vertex 1 (0, 0, 0)
        assertEquals(1f, m.vertex(14)[1], 1e-6f); // -1 → vertex 5 (0, 1, 0)
    }

    @Test
    public void mtlParserReadsColorsAndMetal() throws IOException {
        Map<String, ObjModelLoader.Material> lib = ObjModelLoader.parseMtl(new StringReader(
                "newmtl Mat Gold\nKd 0.9 0.72 0.2\nillum 3\n\nnewmtl Rubber\nKd 0.06 0.06 0.07\n"
                        + "Ks 0.5 0.5 0.5\nNs 62.5\nillum 2\nnewmtl NoColor\n"));
        assertEquals(3, lib.size());
        assertEquals(0.72f, lib.get("Mat Gold").g, 1e-6f);
        assertEquals(ObjModelLoader.METAL_SPECULAR, lib.get("Mat Gold").specular, 1e-6f);
        assertEquals(0.03125f, lib.get("Rubber").specular, 1e-6f);
        assertEquals(ObjModelLoader.DEFAULT_MATERIAL.r, lib.get("NoColor").r, 1e-6f);
    }

    @Test
    public void rejectsBrokenFiles() {
        String[] broken = {
                "v 0 0 0\nv 1 0 0\nf 1 2 3\n",       // index out of range
                "v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2\n", // face with 2 vertices
                "v 0 zero 0\n",                         // bad number
                "v 0 0 0\nv 1 0 0\nv 0 1 0\nf 0 1 2\n", // OBJ indices start at 1
                "v NaN 0 0\n",
        };
        for (String obj : broken) {
            try {
                ObjModelLoader.parse("bad", new StringReader(obj), null);
                fail("expected IOException for: " + obj);
            } catch (IOException expected) {
                // ok
            }
        }
    }
}
