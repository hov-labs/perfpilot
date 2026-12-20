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
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.PinRole;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.RouteLayer;

import org.junit.Test;

import java.util.ArrayList;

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
}
