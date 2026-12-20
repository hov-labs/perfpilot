package com.sic.proto.domain.export;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.PinRole;
import com.sic.proto.data.model.ProjectWithDetails;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Unit tests for {@link ContinuityCheckBuilder}: POWER–GND short checks (preferring same
 * connector) and minimal per-net 0 Ohm continuity probe pairs.
 */
public class ContinuityCheckBuilderTest {

    @Test
    public void build_generatesShortChecksOnConnectorAndMstContinuityPairs() {
        ComponentTemplateEntity connTmpl = new ComponentTemplateEntity(
                "CONN_PLS_2", "PLS-2", ComponentCategory.CONNECTOR,
                508, 254, 1100, false, false, 250.0, 0.0);
        ComponentTemplateEntity resTmpl = new ComponentTemplateEntity(
                "RES_AXIAL_400MIL", "Resistor", ComponentCategory.RESISTOR,
                1016, 254, 250, false, false, 250.0, 0.25);

        ComponentWithPins j1 = makePart(1L, "J1", connTmpl, 508, 508, true,
                pin(101L, 1L, 1, "1", 0, 0, PinRole.SIGNAL, 10L),
                pin(102L, 1L, 2, "2", 254, 0, PinRole.SIGNAL, 20L));
        ComponentWithPins r1 = makePart(2L, "R1", resTmpl, 1016, 1016, true,
                pin(201L, 2L, 1, "1", 0, 0, PinRole.PASSIVE, 10L),
                pin(202L, 2L, 2, "2", 1016, 0, PinRole.PASSIVE, 30L));
        ComponentWithPins r2 = makePart(3L, "R2", resTmpl, 2540, 1016, true,
                pin(301L, 3L, 1, "1", 0, 0, PinRole.PASSIVE, 30L),
                pin(302L, 3L, 2, "2", 1016, 0, PinRole.PASSIVE, 20L));

        NetEntity vcc = net(10L, "VCC", NetType.POWER);
        NetEntity gnd = net(20L, "GND", NetType.GND);
        NetEntity mid = net(30L, "MID", NetType.SIGNAL);
        NetEntity single = net(40L, "ALONE", NetType.SIGNAL);

        ProjectWithDetails project = new ProjectWithDetails();
        project.project = new ProjectEntity("Check", BoardType.BROWN_PERFBOARD, 7000, 9000, 254, 1L, 1L);
        project.components = Arrays.asList(j1, r1, r2);
        project.nets = Arrays.asList(wrap(vcc), wrap(gnd), wrap(mid), wrap(single));
        project.routeSegments = Collections.emptyList();

        List<ContinuityCheckBuilder.CheckPair> pairs = ContinuityCheckBuilder.build(project);

        // 1 short-circuit pair (VCC — GND on connector J1:1 — J1:2)
        // + 3 continuity pairs (1 for VCC, 1 for GND, 1 for MID; 0 for single-pin net ALONE)
        assertEquals(4, pairs.size());

        ContinuityCheckBuilder.CheckPair shortCheck = pairs.get(0);
        assertEquals(ContinuityCheckBuilder.CheckType.SHORT_CIRCUIT, shortCheck.type);
        assertEquals("VCC — GND", shortCheck.netLabel);
        assertEquals("J1:1", shortCheck.pointA);
        assertEquals("J1:2", shortCheck.pointB);

        int continuityCount = 0;
        for (int i = 1; i < pairs.size(); i++) {
            assertEquals(ContinuityCheckBuilder.CheckType.CONTINUITY, pairs.get(i).type);
            continuityCount++;
        }
        assertEquals(3, continuityCount);
    }

    @Test
    public void build_nullProject_returnsEmptyList() {
        assertTrue(ContinuityCheckBuilder.build(null).isEmpty());
    }

    private static ComponentWithPins makePart(
            long id, String des, ComponentTemplateEntity tmpl,
            int x, int y, boolean placed, PinInstanceEntity... pins) {
        ComponentWithPins cwp = new ComponentWithPins();
        ComponentInstanceEntity comp = new ComponentInstanceEntity(
                1L, 1L, des, "", tmpl.widthUnits, tmpl.heightUnits, tmpl.bodyHeightUnits,
                x, y, 0, false, placed, 0, 0, 0, 0, false);
        comp.id = id;
        cwp.component = comp;
        cwp.template = tmpl;
        cwp.pins = new ArrayList<>(Arrays.asList(pins));
        return cwp;
    }

    private static PinInstanceEntity pin(
            long id, long compId, int num, String name, int dx, int dy, PinRole role, Long netId) {
        PinInstanceEntity p = new PinInstanceEntity(compId, num, name, dx, dy, role, netId);
        p.id = id;
        return p;
    }

    private static NetEntity net(long id, String name, NetType type) {
        NetEntity n = new NetEntity(1L, name, type, 0.0);
        n.id = id;
        return n;
    }

    private static NetWithPins wrap(NetEntity net) {
        NetWithPins nwp = new NetWithPins();
        nwp.net = net;
        nwp.pins = Collections.emptyList();
        return nwp;
    }
}
