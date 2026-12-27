package com.sic.proto.domain.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.RouteSegmentEntity;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.PinRole;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.RouteLayer;
import com.sic.proto.domain.sync.ProjectSnapshotCodec.FormatException;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

public class ProjectSnapshotCodecTest {

    private static final String NAME = "Датчик света «Ёж»\n№1 \"тест\" \\ 🔦";

    /** Every field has its own value, so a mixed-up or lost field is noticed. */
    private static ProjectWithDetails project() {
        ProjectWithDetails d = new ProjectWithDetails();
        d.project = new ProjectEntity(NAME, BoardType.ETCHED_SINGLE, 7000, 9001, 127,
                1797876835195L, 1798048930253L);
        d.project.id = 42;
        d.project.cloudId = "cloud-secret";
        d.project.ownerUid = "uid-secret";

        d.nets = new ArrayList<>(Arrays.asList(
                net(502, "Земля", NetType.GND, 0.1), net(501, "VCC", NetType.POWER, 350.25)));

        ComponentWithPins r = new ComponentWithPins();
        r.component = new ComponentInstanceEntity(42, 777L, "R1", "10 кОм", 1016, 250, 260,
                254, -508, 270, true, true, 250.5, 0.25, 12.125, 3, true);
        r.component.id = 11;
        r.template = new ComponentTemplateEntity();
        r.template.id = 777;
        r.template.code = "RES_AXIAL_400MIL";
        r.pins = Arrays.asList(pin(1, "А", 0, 0, PinRole.PASSIVE, 501L),
                pin(2, "B", 1016, -5, PinRole.CATHODE, 502L));

        ComponentWithPins x = new ComponentWithPins();
        x.component = new ComponentInstanceEntity(42, null, "X1", "", 500, 501, 503,
                0, 0, 0, false, false, 0, 0, 1e-7, 0, false);
        x.component.id = 10;
        x.pins = Collections.singletonList(pin(1, "1", 1, 2, PinRole.PASSIVE, null));
        d.components = new ArrayList<>(Arrays.asList(r, x));

        d.routeSegments = new ArrayList<>(Arrays.asList(
                route(2, 502, RouteLayer.JUMPER, 5, 6, 7, 8, 60, false),
                route(1, 501, RouteLayer.BOTTOM, 1, 2, 3, 4, 100, true)));
        return d;
    }

    private static NetWithPins net(long id, String name, NetType type, double ma) {
        NetWithPins n = new NetWithPins();
        n.net = new NetEntity(42, name, type, ma);
        n.net.id = id;
        return n;
    }

    private static PinInstanceEntity pin(
            int number, String name, int dx, int dy, PinRole role, Long netId) {
        PinInstanceEntity p = new PinInstanceEntity(11, number, name, dx, dy, role, netId);
        p.id = 900 + number;
        return p;
    }

    private static RouteSegmentEntity route(long id, long netId, RouteLayer layer,
            int x1, int y1, int x2, int y2, int width, boolean done) {
        RouteSegmentEntity s =
                new RouteSegmentEntity(42, netId, layer, x1, y1, x2, y2, width, done);
        s.id = id;
        return s;
    }

    @Test
    public void wholeProjectSurvivesTheRoundTrip() throws Exception {
        ProjectSnapshot s = ProjectSnapshotCodec.decode(ProjectSnapshotCodec.encode(project()));

        assertEquals(NAME, s.project.name);
        assertEquals(BoardType.ETCHED_SINGLE, s.project.boardType);
        assertEquals(7000, s.project.boardWidthUnits);
        assertEquals(9001, s.project.boardHeightUnits);
        assertEquals(127, s.project.gridStepUnits);
        assertEquals(1797876835195L, s.project.createdAt);
        assertEquals(1798048930253L, s.project.updatedAt);

        assertEquals(2, s.nets.size());
        assertEquals("the order of creation is kept", "VCC", s.nets.get(0).name);
        assertEquals(NetType.POWER, s.nets.get(0).netType);
        assertEquals(350.25, s.nets.get(0).expectedCurrentMa, 0);
        assertEquals("Земля", s.nets.get(1).name);
        assertEquals(NetType.GND, s.nets.get(1).netType);
        assertEquals(0.1, s.nets.get(1).expectedCurrentMa, 0);

        assertEquals(2, s.parts.size());
        ProjectSnapshot.Part x = s.parts.get(0);
        assertEquals("X1", x.component.designator);
        assertNull(x.templateCode);
        assertEquals(1e-7, x.component.expectedCurrentMa, 0);
        assertFalse(x.component.isLocked);
        assertFalse(x.component.isPlaced);
        assertFalse(x.component.isAssembled);
        assertNull(x.pins.get(0).netName);

        ProjectSnapshot.Part r = s.parts.get(1);
        assertEquals("RES_AXIAL_400MIL", r.templateCode);
        ComponentInstanceEntity c = r.component;
        assertEquals("R1", c.designator);
        assertEquals("10 кОм", c.valueLabel);
        assertEquals(1016, c.widthUnits);
        assertEquals(250, c.heightUnits);
        assertEquals(260, c.bodyHeightUnits);
        assertEquals(254, c.xUnits);
        assertEquals(-508, c.yUnits);
        assertEquals(270, c.rotationDeg);
        assertTrue(c.isLocked);
        assertTrue(c.isPlaced);
        assertTrue(c.isAssembled);
        assertEquals(250.5, c.ratedVoltageV, 0);
        assertEquals(0.25, c.ratedPowerW, 0);
        assertEquals(12.125, c.expectedCurrentMa, 0);
        assertEquals(3, c.assemblyOrder);
        assertEquals("VCC", r.pins.get(0).netName);
        assertEquals("А", r.pins.get(0).pin.pinName);
        PinInstanceEntity second = r.pins.get(1).pin;
        assertEquals("Земля", r.pins.get(1).netName);
        assertEquals(2, second.pinNumber);
        assertEquals("B", second.pinName);
        assertEquals(1016, second.dxUnits);
        assertEquals(-5, second.dyUnits);
        assertEquals(PinRole.CATHODE, second.role);

        assertEquals(2, s.routes.size());
        RouteSegmentEntity trace = s.routes.get(0).segment;
        assertEquals("VCC", s.routes.get(0).netName);
        assertEquals(RouteLayer.BOTTOM, trace.layer);
        assertEquals(Arrays.asList(1, 2, 3, 4, 100), Arrays.asList(
                trace.x1Units, trace.y1Units, trace.x2Units, trace.y2Units, trace.widthUnits));
        assertTrue(trace.isCompleted);
        assertEquals("Земля", s.routes.get(1).netName);
        assertEquals(RouteLayer.JUMPER, s.routes.get(1).segment.layer);
        assertFalse(s.routes.get(1).segment.isCompleted);
    }

    @Test
    public void localIdsStayOnThePhone() throws Exception {
        String json = ProjectSnapshotCodec.encode(project());
        for (String local : new String[] {"777", "secret", "901", "502", "\"id\""}) {
            assertFalse(local + " in " + json, json.contains(local));
        }
        ProjectSnapshot s = ProjectSnapshotCodec.decode(json);
        assertEquals(0, s.project.id);
        assertNull(s.parts.get(1).component.templateId);
        assertNull(s.parts.get(1).pins.get(0).pin.netId);
        assertEquals(0, s.routes.get(0).segment.netId);
    }

    @Test
    public void emptyProject() throws Exception {
        ProjectWithDetails d = new ProjectWithDetails();
        d.project = new ProjectEntity("5", BoardType.BROWN_PERFBOARD, 7000, 9000, 254, 1, 2);
        ProjectSnapshot s = ProjectSnapshotCodec.decode(ProjectSnapshotCodec.encode(d));
        assertEquals("5", s.project.name);
        assertTrue(s.parts.isEmpty() && s.nets.isEmpty() && s.routes.isEmpty());
    }

    @Test
    public void damagedDataIsRejectedAsAWhole() throws Exception {
        String good = ProjectSnapshotCodec.encode(project());
        String[] bad = {
                "", "null", "[]", "{}", good.substring(0, good.length() - 1),
                good.replace("ETCHED_SINGLE", "PAPER"),
                good.replace("\"width\":7000", "\"width\":7000.5"),
                good.replace("\"width\":7000", "\"width\":70000000000"),
                good.replace("\"width\":7000", "\"width\":10"),
                good.replace("\"rotation\":270", "\"rotation\":45"),
                good.replace("\"locked\":true", "\"locked\":1"),
                good.replace("\"net\":\"VCC\"", "\"net\":\"VDD\""),
                good.replace("\"net\":\"VCC\"", "\"net\":7"),
                good.replace("\"number\":2", "\"number\":1"),
                good.replace("\"name\":\"VCC\"", "\"name\":\"Земля\""),
        };
        for (String json : bad) {
            assertFalse("the sample must differ", json.equals(good));
            assertThrows(json, FormatException.class, () -> ProjectSnapshotCodec.decode(json));
        }
    }

    @Test
    public void unknownFieldsAreIgnored() throws Exception {
        String json = ProjectSnapshotCodec.encode(project()).replaceFirst("\\{", "{\"new\":[1],");
        assertEquals(NAME, ProjectSnapshotCodec.decode(json).project.name);
    }
}
