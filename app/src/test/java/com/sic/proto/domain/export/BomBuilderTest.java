package com.sic.proto.domain.export;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.ProjectWithDetails;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Unit tests for {@link BomBuilder}: grouping by template + value, natural designator sorting,
 * category ordering, and empty project handling.
 */
public class BomBuilderTest {

    @Test
    public void build_groupsByTemplateAndValueAndSortsNaturally() {
        ComponentTemplateEntity resTmpl = new ComponentTemplateEntity(
                "RES_AXIAL_400MIL", "Resistor 0.25W", ComponentCategory.RESISTOR,
                1016, 254, 250, false, false, 250.0, 0.25);
        ComponentTemplateEntity icTmpl = new ComponentTemplateEntity(
                "IC_DIP_8", "IC DIP-8", ComponentCategory.IC,
                762, 1016, 500, true, false, 16.0, 0.5);

        ComponentWithPins r10 = part(1L, "R10", "10k", resTmpl);
        ComponentWithPins r2 = part(2L, "R2", " 10K ", resTmpl);
        ComponentWithPins r1 = part(3L, "R1", "10k", resTmpl);
        ComponentWithPins r3 = part(4L, "R3", "330R", resTmpl);
        ComponentWithPins u1 = part(5L, "U1", "NE555", icTmpl);

        ProjectWithDetails project = new ProjectWithDetails();
        project.project = new ProjectEntity("Test", BoardType.BROWN_PERFBOARD, 7000, 9000, 254, 1L, 1L);
        project.components = Arrays.asList(u1, r10, r3, r2, r1);
        project.nets = Collections.emptyList();
        project.routeSegments = Collections.emptyList();

        List<BomBuilder.BomEntry> bom = BomBuilder.build(project);
        assertEquals(3, bom.size());

        // RESISTOR comes before IC; within RESISTOR "10k" precedes "330R"
        BomBuilder.BomEntry e0 = bom.get(0);
        assertEquals(ComponentCategory.RESISTOR, e0.category);
        assertEquals(3, e0.quantity);
        assertEquals("R1, R2, R10", e0.designatorsText());
        assertEquals("10k", e0.valueLabel);

        BomBuilder.BomEntry e1 = bom.get(1);
        assertEquals(1, e1.quantity);
        assertEquals("R3", e1.designatorsText());
        assertEquals("330R", e1.valueLabel);

        BomBuilder.BomEntry e2 = bom.get(2);
        assertEquals(ComponentCategory.IC, e2.category);
        assertEquals(1, e2.quantity);
        assertEquals("U1", e2.designatorsText());
        assertEquals("NE555", e2.valueLabel);
    }

    @Test
    public void build_emptyOrNull_returnsEmptyList() {
        assertTrue(BomBuilder.build((ProjectWithDetails) null).isEmpty());
        assertTrue(BomBuilder.build(Collections.emptyList()).isEmpty());
    }

    private static ComponentWithPins part(
            long id, String designator, String value, ComponentTemplateEntity tmpl) {
        ComponentWithPins cwp = new ComponentWithPins();
        ComponentInstanceEntity comp = new ComponentInstanceEntity(
                1L, 1L, designator, value, tmpl.widthUnits, tmpl.heightUnits, tmpl.bodyHeightUnits,
                0, 0, 0, false, false, 0, 0, 0, 0, false);
        comp.id = id;
        cwp.component = comp;
        cwp.template = tmpl;
        cwp.pins = Collections.emptyList();
        return cwp;
    }
}
