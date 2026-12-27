package com.sic.proto.ui.preview3d;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.RouteSegmentEntity;
import com.sic.proto.data.entity.TemplatePinEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.PinRole;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.RouteLayer;
import com.sic.proto.data.seed.BuiltInTemplates;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class Board3DSceneBuilderTest {

    private static final int STEP = 254;
    private static final int BOARD_W = 7000;
    private static final int BOARD_H = 9000;
    private static final float HALF_T = Board3DSceneBuilder.BOARD_THICKNESS_MM / 2f;

    private long nextId = 1;

    private ProjectWithDetails project(BoardType type) {
        ProjectWithDetails d = new ProjectWithDetails();
        d.project = new ProjectEntity();
        d.project.id = 1;
        d.project.boardType = type;
        d.project.boardWidthUnits = BOARD_W;
        d.project.boardHeightUnits = BOARD_H;
        d.project.gridStepUnits = type == BoardType.ETCHED_SINGLE ? 127 : STEP;
        d.components = new ArrayList<>();
        d.nets = new ArrayList<>();
        d.routeSegments = new ArrayList<>();
        return d;
    }

    /** Adds a component; {@code pins} = dx0, dy0, dx1, dy1, ... */
    private ComponentWithPins add(ProjectWithDetails d, String code, ComponentCategory category,
            int w, int h, int bodyH, boolean polarized, int x, int y, int rot, boolean placed,
            int... pins) {
        ComponentWithPins cwp = new ComponentWithPins();
        cwp.template = new ComponentTemplateEntity(code, code, category, w, h, bodyH, polarized,
                false, 0, 0);
        cwp.component = new ComponentInstanceEntity();
        cwp.component.id = nextId++;
        cwp.component.projectId = 1;
        cwp.component.designator = code;
        cwp.component.widthUnits = w;
        cwp.component.heightUnits = h;
        cwp.component.bodyHeightUnits = bodyH;
        cwp.component.xUnits = x;
        cwp.component.yUnits = y;
        cwp.component.rotationDeg = rot;
        cwp.component.isPlaced = placed;
        cwp.pins = new ArrayList<>();
        for (int i = 0; i < pins.length / 2; i++) {
            PinInstanceEntity p = new PinInstanceEntity(cwp.component.id, i + 1,
                    String.valueOf(i + 1), pins[2 * i], pins[2 * i + 1], PinRole.PASSIVE, null);
            p.id = nextId++;
            cwp.pins.add(p);
        }
        d.components.add(cwp);
        return cwp;
    }

    private static void connect(ProjectWithDetails d, long netId, NetType type,
            PinInstanceEntity... pins) {
        NetWithPins n = new NetWithPins();
        n.net = new NetEntity(1, "N" + netId, type, 0);
        n.net.id = netId;
        n.pins = new ArrayList<>();
        for (PinInstanceEntity p : pins) {
            p.netId = netId;
            n.pins.add(p);
        }
        d.nets.add(n);
    }

    /** NE555 (DIP-8) + resistor + LED + 2-pin header, wired into VCC / GND nets. */
    private ProjectWithDetails ne555Board(BoardType type) {
        ProjectWithDetails d = project(type);
        ComponentWithPins u1 = add(d, "IC_DIP_8", ComponentCategory.IC, 3 * STEP, 4 * STEP, 500,
                true, 4 * STEP, 4 * STEP, 0, true,
                0, 0, 0, STEP, 0, 2 * STEP, 0, 3 * STEP,
                3 * STEP, 3 * STEP, 3 * STEP, 2 * STEP, 3 * STEP, STEP, 3 * STEP, 0);
        ComponentWithPins r1 = add(d, "RES_AXIAL_400MIL", ComponentCategory.RESISTOR, 4 * STEP,
                STEP, 250, false, 12 * STEP, 5 * STEP, 90, true, 0, 0, 4 * STEP, 0);
        ComponentWithPins led = add(d, "LED_5MM_100MIL", ComponentCategory.LED, 2 * STEP,
                2 * STEP, 860, true, 18 * STEP, 18 * STEP, 0, true, 0, 0, STEP, 0);
        ComponentWithPins j1 = add(d, "CONN_PLS_2", ComponentCategory.CONNECTOR, 2 * STEP, STEP,
                1100, false, 3 * STEP, 30 * STEP, 0, true, 0, 0, STEP, 0);
        connect(d, 100, NetType.POWER, u1.pins.get(7), r1.pins.get(0), j1.pins.get(0));
        connect(d, 101, NetType.GND, u1.pins.get(0), led.pins.get(1), j1.pins.get(1));
        return d;
    }

    private static void assertSane(Board3DScene s, float boardWmm, float boardHmm) {
        assertEquals(s.vertexCount * Board3DScene.FLOATS_PER_VERTEX, s.vertices.length);
        assertEquals(0, s.vertexCount % 3);
        float hw = boardWmm / 2f + 1e-3f;
        float hh = boardHmm / 2f + 1e-3f;
        for (int i = 0; i < s.vertexCount; i++) {
            int o = i * Board3DScene.FLOATS_PER_VERTEX;
            for (int k = 0; k < Board3DScene.FLOATS_PER_VERTEX; k++) {
                float v = s.vertices[o + k];
                assertFalse("NaN/Infinity at vertex " + i, Float.isNaN(v) || Float.isInfinite(v));
            }
            float x = s.vertices[o];
            float y = s.vertices[o + 1];
            float z = s.vertices[o + 2];
            assertTrue("x inside board: " + x, Math.abs(x) <= hw);
            assertTrue("z inside board: " + z, Math.abs(z) <= hh);
            assertTrue("y in a sane range: " + y, y >= -HALF_T - 1f && y <= HALF_T + 41f);
            float nx = s.vertices[o + 3];
            float ny = s.vertices[o + 4];
            float nz = s.vertices[o + 5];
            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            assertEquals("unit normal", 1f, len, 1e-3f);
            for (int k = 6; k < 9; k++) {
                float c = s.vertices[o + k];
                assertTrue("color in [0,1]", c >= 0f && c <= 1f);
            }
        }
    }

    @Test
    public void emptyBoardIsASlabWithHoleMarkers() {
        Board3DScene s = Board3DSceneBuilder.build(project(BoardType.BROWN_PERFBOARD));
        assertEquals(0, s.placedCount);
        assertFalse(s.drawsRoutes);
        assertTrue(s.vertexCount > 36);
        assertEquals(70f, s.boardWidthMm, 1e-4f);
        assertEquals(90f, s.boardHeightMm, 1e-4f);
        assertSane(s, 70f, 90f);
        // The slab spans the whole board and is 1.6 mm thick around Y = 0.
        assertEquals(-35f, s.minX, 1e-3f);
        assertEquals(35f, s.maxX, 1e-3f);
        assertEquals(-45f, s.minZ, 1e-3f);
        assertEquals(45f, s.maxZ, 1e-3f);
        assertTrue(s.maxY < HALF_T + 0.1f);
        assertTrue(s.minY > -HALF_T - 0.1f);
        float halfDiagonal = (float) Math.hypot(35, 45);
        assertTrue(s.radiusMm >= halfDiagonal - 1e-3f);
    }

    @Test
    public void ne555BoardHasPartsAboveAndAirWiresBelow() {
        Board3DScene empty = Board3DSceneBuilder.build(project(BoardType.GREEN_PERFBOARD));
        Board3DScene s = Board3DSceneBuilder.build(ne555Board(BoardType.GREEN_PERFBOARD));
        assertEquals(4, s.placedCount);
        assertFalse(s.drawsRoutes);
        assertTrue(s.vertexCount > empty.vertexCount + 500);
        assertSane(s, 70f, 90f);
        assertTrue("parts stand on the top side", s.maxY > HALF_T + 5f);
        assertTrue("air wires / solder under the board", s.minY < -HALF_T - 0.04f);
    }

    @Test
    public void unplacedPartsAreNotShown() {
        ProjectWithDetails d = ne555Board(BoardType.BROWN_PERFBOARD);
        Board3DScene all = Board3DSceneBuilder.build(d);
        for (ComponentWithPins c : d.components) {
            c.component.isPlaced = false;
        }
        Board3DScene none = Board3DSceneBuilder.build(d);
        assertEquals(0, none.placedCount);
        assertEquals(Board3DSceneBuilder.build(project(BoardType.BROWN_PERFBOARD)).vertexCount,
                none.vertexCount);
        assertTrue(all.vertexCount > none.vertexCount);
    }

    @Test
    public void routesReplaceAirWires() {
        ProjectWithDetails d = ne555Board(BoardType.ETCHED_SINGLE);
        Board3DScene withAirWires = Board3DSceneBuilder.build(d);
        d.routeSegments.add(new RouteSegmentEntity(1, 100, RouteLayer.BOTTOM, 4 * STEP,
                4 * STEP, 12 * STEP, 4 * STEP, 80, true));
        d.routeSegments.add(new RouteSegmentEntity(1, 101, RouteLayer.JUMPER, 4 * STEP,
                10 * STEP, 18 * STEP, 18 * STEP, 60, false));
        d.routeSegments.add(new RouteSegmentEntity(1, 101, RouteLayer.TOP, 3 * STEP, 30 * STEP,
                3 * STEP, 25 * STEP, 60, false));
        // Zero-length segments are ignored.
        d.routeSegments.add(new RouteSegmentEntity(1, 101, RouteLayer.BOTTOM, 254, 254, 254,
                254, 60, false));
        Board3DScene withRoutes = Board3DSceneBuilder.build(d);
        assertTrue(withRoutes.drawsRoutes);
        assertFalse(withAirWires.drawsRoutes);
        assertSane(withRoutes, 70f, 90f);
        assertTrue(withRoutes.vertexCount != withAirWires.vertexCount);
    }

    @Test
    public void everyCategoryAndRotationStaysInsideTheBoard() {
        for (BoardType type : BoardType.values()) {
            ProjectWithDetails d = project(type);
            int[] rotations = {0, 90, 180, 270};
            int row = 0;
            for (int rot : rotations) {
                int y = (4 + row * 8) * STEP;
                add(d, "REGULATOR_TO220", ComponentCategory.TRANSISTOR, 4 * STEP, 2 * STEP, 1500,
                        true, 4 * STEP, y, rot, true, 0, 0, STEP, 0, 2 * STEP, 0);
                add(d, "TRANSISTOR_TO92", ComponentCategory.TRANSISTOR, 2 * STEP, 2 * STEP, 500,
                        true, 9 * STEP, y, rot, true, 0, 0, STEP, 0, 2 * STEP, 0);
                add(d, "CAP_ELEC_200MIL", ComponentCategory.CAPACITOR, 3 * STEP, 3 * STEP, 1250,
                        true, 13 * STEP, y, rot, true, 0, 0, 2 * STEP, 0);
                add(d, "CAP_CERAMIC_200MIL", ComponentCategory.CAPACITOR, 2 * STEP, STEP, 500,
                        false, 17 * STEP, y, rot, true, 0, 0, 2 * STEP, 0);
                add(d, "DIODE_DO41_400MIL", ComponentCategory.DIODE, 4 * STEP, STEP, 300, true,
                        21 * STEP, y + 3 * STEP, rot, true, 0, 0, 4 * STEP, 0);
                add(d, "CONN_TERMINAL_2P_508", ComponentCategory.CONNECTOR, 4 * STEP, 3 * STEP,
                        1000, false, 5 * STEP, y + 4 * STEP, rot, true, 0, 0, 2 * STEP, 0);
                add(d, "CUSTOM", ComponentCategory.OTHER, 2 * STEP, 2 * STEP, 0, false,
                        12 * STEP, y + 5 * STEP, rot, true, 0, 0, STEP, STEP);
                row++;
            }
            Board3DScene s = Board3DSceneBuilder.build(d);
            assertEquals(28, s.placedCount);
            assertSane(s, 70f, 90f);
        }
    }

    @Test
    public void defaultBodyHeightIsUsedWhenMissing() {
        assertEquals(4f, Board3DSceneBuilder.bodyHeightMm(0, ComponentCategory.IC), 1e-6f);
        assertEquals(3f, Board3DSceneBuilder.bodyHeightMm(-5, ComponentCategory.OTHER), 1e-6f);
        assertEquals(12.5f, Board3DSceneBuilder.bodyHeightMm(1250, ComponentCategory.CAPACITOR),
                1e-6f);
        assertEquals(40f, Board3DSceneBuilder.bodyHeightMm(99999, ComponentCategory.OTHER),
                1e-6f);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsMissingProject() {
        Board3DSceneBuilder.build(new ProjectWithDetails());
    }

    // ------------------------------------------------------------ TASK-010: models & holes

    private static final ObjModelCache MODELS =
            ObjModelCache.forDirectory(ObjModelLoaderTest.modelsDir());

    /** Adds a placed built-in part with its real template pins. */
    private ComponentWithPins addBuiltIn(ProjectWithDetails d, String code, int x, int y,
            int rot) {
        for (BuiltInTemplates.TemplateSpec spec : BuiltInTemplates.createAll()) {
            if (!spec.template.code.equals(code)) {
                continue;
            }
            int[] pins = new int[spec.pins.size() * 2];
            for (int i = 0; i < spec.pins.size(); i++) {
                TemplatePinEntity p = spec.pins.get(i);
                pins[2 * i] = p.dxUnits;
                pins[2 * i + 1] = p.dyUnits;
            }
            ComponentTemplateEntity t = spec.template;
            return add(d, code, t.category, t.widthUnits, t.heightUnits, t.bodyHeightUnits,
                    t.isPolarized, x, y, rot, true, pins);
        }
        throw new AssertionError("no built-in " + code);
    }

    private ProjectWithDetails project(BoardType type, int w, int h) {
        ProjectWithDetails d = project(type);
        d.project.boardWidthUnits = w;
        d.project.boardHeightUnits = h;
        return d;
    }

    @Test
    public void modelRotationHasTheSameSenseAsBoardGeometry() {
        int[][] offsets = {{3, 7}, {-2, 5}, {0, 0}, {762, -254}};
        for (int rot : new int[] {0, 90, 180, 270}) {
            for (int[] o : offsets) {
                IntPoint r = BoardGeometry.rotateOffset(o[0], o[1], rot);
                assertEquals(r.xUnits, MeshBuilder.rotatedX(o[0], o[1], rot), 0f);
                assertEquals(r.yUnits, MeshBuilder.rotatedZ(o[0], o[1], rot), 0f);
            }
        }
    }

    @Test
    public void modelLeadsLandOnBoardPinsAtEveryRotation() {
        float tipY = HALF_T - 2.0f;
        for (String code : new String[] {"IC_DIP_8", "RES_AXIAL_400MIL",
                "POT_TRIMPOT_RM065", "LDR_5MM_100MIL", "DIODE_ZENER_DO41", "LED_IR_TX_5MM",
                "PHOTODIODE_IR_RX_5MM", "SWITCH_TACTILE_6MM", "SWITCH_SLIDE_SPDT",
                "BUZZER_ACTIVE_12MM", "DISPLAY_7SEG_1DIGIT", "RELAY_SRD_5PIN",
                "CONN_TERMINAL_3P_508", "IC_DIP_28", "CRYSTAL_HC49S"}) {
            for (int rot : new int[] {0, 90, 180, 270}) {
                ProjectWithDetails d = project(BoardType.BROWN_PERFBOARD);
                int ax = (rot == 90 ? 20 : 12) * STEP; // Room for a DIP-28 turned to the left.
                int ay = 15 * STEP;
                ComponentWithPins cwp = addBuiltIn(d, code, ax, ay, rot);
                Board3DScene s = Board3DSceneBuilder.build(d, MODELS);
                String what = code + " @" + rot;
                assertEquals(what, 1, s.modelPartCount);

                List<float[]> tips = leadTips(s, tipY);
                assertEquals(what + " lead count", cwp.pins.size(), tips.size());
                for (PinInstanceEntity p : cwp.pins) {
                    IntPoint abs = BoardGeometry.toBoardPinPosition(ax, ay, p.dxUnits,
                            p.dyUnits, rot);
                    float ex = abs.xUnits / 100f - BOARD_W / 200f;
                    float ez = abs.yUnits / 100f - BOARD_H / 200f;
                    boolean found = false;
                    for (float[] t : tips) {
                        found |= Math.abs(t[0] - ex) < 0.02f && Math.abs(t[1] - ez) < 0.02f;
                    }
                    assertTrue(what + " pin " + p.pinNumber + " at (" + ex + ", " + ez + ")",
                            found);
                    // ...and that pin sits in the center of a real through hole.
                    assertTrue(what + " hole under pin " + p.pinNumber,
                            hasWallAt(s, ex, ez, Board3DSceneBuilder.HOLE_DIAMETER_MM / 2f));
                }
            }
        }
    }

    @Test
    public void everyBuiltInPartUsesItsModelAtEveryRotation() {
        for (BuiltInTemplates.TemplateSpec spec : BuiltInTemplates.createAll()) {
            for (int rot : new int[] {0, 90, 180, 270}) {
                ProjectWithDetails d = project(BoardType.GREEN_PERFBOARD);
                addBuiltIn(d, spec.template.code, (rot == 90 ? 20 : 13) * STEP, 17 * STEP, rot);
                Board3DScene s = Board3DSceneBuilder.build(d, MODELS);
                assertEquals(spec.template.code + " @" + rot, 1, s.modelPartCount);
                assertSane(s, 70f, 90f);
            }
        }
    }

    @Test
    public void trimmerWiperStaysOnItsOwnHoleWhenTurned() {
        // Pin 2 of the triangle relative to pin 1, in grid steps: the turn must not mirror it.
        int[][] wiper = {{1, 2}, {-2, 1}, {-1, -2}, {2, -1}};
        for (int i = 0; i < 4; i++) {
            ProjectWithDetails d = project(BoardType.BROWN_PERFBOARD);
            addBuiltIn(d, "POT_TRIMPOT_RM065", 12 * STEP, 15 * STEP, i * 90);
            float ex = (12 + wiper[i][0]) * 2.54f - BOARD_W / 200f;
            float ez = (15 + wiper[i][1]) * 2.54f - BOARD_H / 200f;
            boolean found = false;
            for (float[] t : leadTips(Board3DSceneBuilder.build(d, MODELS), HALF_T - 2.0f)) {
                found |= Math.abs(t[0] - ex) < 0.02f && Math.abs(t[1] - ez) < 0.02f;
            }
            assertTrue("wiper @" + i * 90, found);
        }
    }

    @Test
    public void ne555BoardUsesModelsForEveryBuiltInPart() {
        Board3DScene s = Board3DSceneBuilder.build(ne555Board(BoardType.BROWN_PERFBOARD), MODELS);
        assertEquals(4, s.placedCount);
        assertEquals(4, s.modelPartCount);
        assertSane(s, 70f, 90f);
        assertTrue("models stand on the top side", s.maxY > HALF_T + 5f);
        assertTrue("leads poke through the board", s.minY < -HALF_T - 0.3f);
    }

    @Test
    public void partsWithoutAMatchingModelFallBackToProceduralShapes() {
        ProjectWithDetails d = project(BoardType.BROWN_PERFBOARD);
        add(d, "CUSTOM_SENSOR", ComponentCategory.OTHER, 2 * STEP, STEP, 400, false,
                5 * STEP, 5 * STEP, 0, true, 0, 0, STEP, 0);
        // Built-in code, but a custom pinout that does not match the model's leads.
        add(d, "IC_DIP_8", ComponentCategory.IC, 3 * STEP, 2 * STEP, 500, true,
                15 * STEP, 15 * STEP, 0, true, 0, 0, 0, STEP, 3 * STEP, 0);
        Board3DScene s = Board3DSceneBuilder.build(d, MODELS);
        assertEquals(2, s.placedCount);
        assertEquals(0, s.modelPartCount);
        assertSane(s, 70f, 90f);
        assertTrue(s.maxY > HALF_T + 3f);

        // A provider that throws must not break the scene either.
        Board3DScene safe = Board3DSceneBuilder.build(ne555Board(BoardType.GREEN_PERFBOARD),
                code -> {
                    throw new IllegalStateException("broken asset");
                });
        assertEquals(0, safe.modelPartCount);
        assertEquals(4, safe.placedCount);
    }

    @Test
    public void brownPerfboard70x90HasRealThroughHoles() {
        Board3DScene s = Board3DSceneBuilder.build(project(BoardType.BROWN_PERFBOARD), MODELS);
        assertTrue(s.perforated);
        // 27 × 35 interior holes; 4 corner blocks of 2×2 holes become Ø3 mounting holes.
        assertEquals(27 * 35 - 16 + 4, s.throughHoleCount);
        assertSane(s, 70f, 90f);

        // Hole walls: vertical faces (horizontal normals) inside the board, between its faces.
        int wallTriangles = 0;
        for (int t = 0; t < s.vertexCount / 3; t++) {
            boolean vertical = true;
            float cx = 0f;
            float cy = 0f;
            float cz = 0f;
            for (int k = 0; k < 3; k++) {
                int o = (3 * t + k) * Board3DScene.FLOATS_PER_VERTEX;
                vertical &= Math.abs(s.vertices[o + 4]) < 1e-6f;
                cx += s.vertices[o] / 3f;
                cy += s.vertices[o + 1] / 3f;
                cz += s.vertices[o + 2] / 3f;
            }
            if (vertical && cy > -HALF_T && cy < HALF_T && Math.abs(cx) < 34.9f
                    && Math.abs(cz) < 44.9f) {
                wallTriangles++;
            }
        }
        assertTrue("hole walls: " + wallTriangles, wallTriangles >= (27 * 35 - 16) * 16);

        // A grid hole (column 10, row 10) and a corner mounting hole are open to the light,
        // with walls at their radius whose normals face the hole center.
        float hx = 10 * 2.54f - 35f;
        float hz = 10 * 2.54f - 45f;
        assertTrue(isSeeThrough(s, hx, hz));
        assertTrue(hasWallAt(s, hx, hz, Board3DSceneBuilder.HOLE_DIAMETER_MM / 2f));
        float mx = 1.5f * 2.54f - 35f;
        float mz = 1.5f * 2.54f - 45f;
        assertTrue(isSeeThrough(s, mx, mz));
        assertTrue(hasWallAt(s, mx, mz, Board3DSceneBuilder.MOUNT_HOLE_DIAMETER_MM / 2f));
        // Between holes the board is solid.
        assertFalse(isSeeThrough(s, hx + 1.27f, hz + 1.27f));
        // Brown boards: copper pads only on the solder side.
        assertTrue(hasVertexAtY(s, -HALF_T - Board3DSceneBuilder.PAD_THICKNESS_MM));
    }

    @Test
    public void greenPerfboard50x70HasTinnedPadsOnBothSides() {
        Board3DScene s = Board3DSceneBuilder.build(
                project(BoardType.GREEN_PERFBOARD, 5000, 7000), MODELS);
        assertTrue(s.perforated);
        assertEquals(19 * 27 - 16 + 4, s.throughHoleCount);
        assertSane(s, 50f, 70f);
        assertTrue(hasVertexAtY(s, HALF_T + Board3DSceneBuilder.PAD_THICKNESS_MM));
        assertTrue(hasVertexAtY(s, -HALF_T - Board3DSceneBuilder.PAD_THICKNESS_MM));
        assertTrue(isSeeThrough(s, 2.54f - 25f + 2 * 2.54f, 2.54f - 35f + 2 * 2.54f));
    }

    @Test
    public void mountingHoleIsSkippedWhereAPartSits() {
        ProjectWithDetails d = project(BoardType.BROWN_PERFBOARD);
        add(d, "R", ComponentCategory.RESISTOR, STEP, STEP, 250, false, STEP, STEP, 0, true,
                0, 0, STEP, 0);
        Board3DScene s = Board3DSceneBuilder.build(d, MODELS);
        // The top-left block keeps its 4 grid holes; the other three corners get mounting holes.
        assertEquals(27 * 35 - 12 + 3, s.throughHoleCount);
        assertTrue(hasWallAt(s, 2.54f - 35f, 2.54f - 45f,
                Board3DSceneBuilder.HOLE_DIAMETER_MM / 2f));
        assertFalse(hasWallAt(s, 1.5f * 2.54f - 35f, 1.5f * 2.54f - 45f,
                Board3DSceneBuilder.MOUNT_HOLE_DIAMETER_MM / 2f));
    }

    @Test
    public void hugeBoardFallsBackToASolidSlabWithFlatPads() {
        Board3DScene s = Board3DSceneBuilder.build(
                project(BoardType.GREEN_PERFBOARD, 20000, 20000), MODELS);
        assertFalse(s.perforated);
        assertEquals(0, s.throughHoleCount);
        assertSane(s, 200f, 200f);
        assertFalse("solid slab", isSeeThrough(s, 10 * 2.54f - 100f, 10 * 2.54f - 100f));
        assertTrue("flat pads", hasVertexAtY(s, HALF_T + Board3DSceneBuilder.PAD_THICKNESS_MM));
        assertTrue("stays light: " + s.vertexCount, s.vertexCount < 800_000);
    }

    @Test
    public void etchedBoardIsSmoothWithMountingHolesAndPinPads() {
        ProjectWithDetails empty = project(BoardType.ETCHED_SINGLE);
        Board3DScene e = Board3DSceneBuilder.build(empty, MODELS);
        assertFalse(e.perforated);
        assertEquals(4, e.throughHoleCount);
        assertTrue(isSeeThrough(e, 3.5f - 35f, 3.5f - 45f));
        assertFalse(isSeeThrough(e, 0f, 0f));
        assertSane(e, 70f, 90f);

        ProjectWithDetails d = project(BoardType.ETCHED_SINGLE);
        addBuiltIn(d, "RES_AXIAL_400MIL", 300, 300, 0); // pin 1 inside the top-left corner
        Board3DScene s = Board3DSceneBuilder.build(d, MODELS);
        assertEquals(3, s.throughHoleCount);
        assertEquals(1, s.modelPartCount);
        assertTrue("copper pads under the pins",
                hasVertexAtY(s, -HALF_T - Board3DSceneBuilder.PAD_THICKNESS_MM));
    }

    /** Lead tip centers (x, z) at height {@code y}: bounding-box centers of vertex clusters. */
    private static List<float[]> leadTips(Board3DScene s, float y) {
        List<float[]> boxes = new ArrayList<>(); // minX, minZ, maxX, maxZ, firstX, firstZ
        for (int i = 0; i < s.vertexCount; i++) {
            int o = i * Board3DScene.FLOATS_PER_VERTEX;
            if (Math.abs(s.vertices[o + 1] - y) > 1e-4f) {
                continue;
            }
            float x = s.vertices[o];
            float z = s.vertices[o + 2];
            float[] hit = null;
            for (float[] c : boxes) {
                if (Math.hypot(c[4] - x, c[5] - z) < 0.8) {
                    hit = c;
                    break;
                }
            }
            if (hit == null) {
                boxes.add(new float[] {x, z, x, z, x, z});
            } else {
                hit[0] = Math.min(hit[0], x);
                hit[1] = Math.min(hit[1], z);
                hit[2] = Math.max(hit[2], x);
                hit[3] = Math.max(hit[3], z);
            }
        }
        List<float[]> out = new ArrayList<>();
        for (float[] c : boxes) {
            out.add(new float[] {(c[0] + c[2]) / 2f, (c[1] + c[3]) / 2f});
        }
        return out;
    }

    /** {@code true} if no board face (top or bottom, incl. pads) covers the point. */
    private static boolean isSeeThrough(Board3DScene s, float px, float pz) {
        for (int t = 0; t < s.vertexCount / 3; t++) {
            int o0 = 3 * t * Board3DScene.FLOATS_PER_VERTEX;
            int o1 = o0 + Board3DScene.FLOATS_PER_VERTEX;
            int o2 = o1 + Board3DScene.FLOATS_PER_VERTEX;
            float y = s.vertices[o0 + 1];
            boolean boardFace = Math.abs(Math.abs(s.vertices[o0 + 4]) - 1f) < 1e-6f
                    && Math.abs(Math.abs(y) - HALF_T) <= 0.06f;
            if (!boardFace) {
                continue;
            }
            if (inTriangle(px, pz, s.vertices[o0], s.vertices[o0 + 2], s.vertices[o1],
                    s.vertices[o1 + 2], s.vertices[o2], s.vertices[o2 + 2])) {
                return false;
            }
        }
        return true;
    }

    private static boolean inTriangle(float px, float pz, float ax, float az, float bx, float bz,
            float cx, float cz) {
        float d1 = (px - bx) * (az - bz) - (ax - bx) * (pz - bz);
        float d2 = (px - cx) * (bz - cz) - (bx - cx) * (pz - cz);
        float d3 = (px - ax) * (cz - az) - (cx - ax) * (pz - az);
        boolean neg = d1 < 0 || d2 < 0 || d3 < 0;
        boolean pos = d1 > 0 || d2 > 0 || d3 > 0;
        return !(neg && pos);
    }

    /** A vertical face at {@code radius} around the point whose normal faces the center. */
    private static boolean hasWallAt(Board3DScene s, float hx, float hz, float radius) {
        int hits = 0;
        for (int i = 0; i < s.vertexCount; i++) {
            int o = i * Board3DScene.FLOATS_PER_VERTEX;
            float dx = s.vertices[o] - hx;
            float dz = s.vertices[o + 2] - hz;
            float y = s.vertices[o + 1];
            if (Math.abs(Math.hypot(dx, dz) - radius) < 1e-3 && Math.abs(s.vertices[o + 4]) < 1e-6f
                    && y >= -HALF_T - 0.05f && y <= HALF_T + 0.05f
                    && s.vertices[o + 3] * dx + s.vertices[o + 5] * dz < 0f) {
                hits++;
            }
        }
        return hits >= 8;
    }

    private static boolean hasVertexAtY(Board3DScene s, float y) {
        for (int i = 0; i < s.vertexCount; i++) {
            if (Math.abs(s.vertices[i * Board3DScene.FLOATS_PER_VERTEX + 1] - y) < 1e-5f) {
                return true;
            }
        }
        return false;
    }
}
