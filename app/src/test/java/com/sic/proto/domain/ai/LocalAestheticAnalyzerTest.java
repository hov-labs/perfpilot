package com.sic.proto.domain.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.seed.BuiltInTemplates;
import com.sic.proto.domain.placement.AestheticRule;
import com.sic.proto.domain.placement.AnchorSpec;
import com.sic.proto.domain.placement.PlacementPreset;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Offline analyzer: LED bars, LED resistors, decoupling caps, ICs, connectors, RU/EN text. */
public class LocalAestheticAnalyzerTest {

    private static List<AestheticRule> ofType(LayoutPlan plan, AestheticRule.RuleType type) {
        List<AestheticRule> out = new ArrayList<>();
        for (AestheticRule r : plan.rules) {
            if (r.type == type) {
                out.add(r);
            }
        }
        return out;
    }

    @Test
    public void irLedsDoNotFormAnIndicatorBar() {
        LayoutPlan plan = LocalAestheticAnalyzer.analyze(
                new TestCircuits.Builder("IR", BoardType.BROWN_PERFBOARD, 7000, 9000)
                        .part("LED1", "", BuiltInTemplates.CODE_LED_IR_TX_5MM)
                        .part("LED2", "", BuiltInTemplates.CODE_LED_IR_TX_5MM)
                        .part("LED3", "red", BuiltInTemplates.CODE_LED_5MM_100MIL)
                        .part("D1", "", BuiltInTemplates.CODE_PHOTODIODE_IR_RX_5MM)
                        .build(), "en");
        assertTrue(ofType(plan, AestheticRule.RuleType.ALIGN_ROW).isEmpty());
        assertTrue(plan.anchors.isEmpty());
    }

    @Test
    public void recognizesTheLedChaser() {
        LayoutPlan plan = LocalAestheticAnalyzer.analyze(TestCircuits.ledChaser(true), "ru");
        assertEquals(LayoutPlan.Source.OFFLINE_FALLBACK, plan.source);
        assertNull(plan.fallbackReason);
        assertEquals(PlacementPreset.NEAT_AESTHETIC, plan.recommendedPreset);

        // LEDs in one row at the top, sorted naturally although added shuffled.
        List<AestheticRule> rows = ofType(plan, AestheticRule.RuleType.ALIGN_ROW);
        assertEquals(1, rows.size());
        assertEquals(Arrays.asList("LED1", "LED2", "LED3", "LED4", "LED5", "LED6"),
                rows.get(0).designators);
        assertEquals(AestheticRule.BoardEdge.TOP, rows.get(0).edge);

        // Resistors parallel, each next to its own LED.
        List<AestheticRule> groups = ofType(plan, AestheticRule.RuleType.PARALLEL_GROUP);
        assertEquals(1, groups.size());
        assertEquals(Arrays.asList("R1", "R2", "R3", "R4", "R5", "R6"), groups.get(0).designators);
        List<AestheticRule> near = ofType(plan, AestheticRule.RuleType.KEEP_NEAR);
        for (int i = 1; i <= 6; i++) {
            boolean found = false;
            for (AestheticRule r : near) {
                found |= ("LED" + i).equals(r.anchorDesignator)
                        && r.designators.equals(Arrays.asList("R" + i))
                        && r.maxDistanceMm == 15.0;
            }
            assertTrue("R" + i + " near LED" + i, found);
        }

        // Decoupling cap next to the IC, IC in the middle, connector at an edge (tall board).
        boolean capNearIc = false;
        for (AestheticRule r : near) {
            capNearIc |= "U1".equals(r.anchorDesignator) && r.designators.contains("C1");
        }
        assertTrue(capNearIc);
        assertEquals(Arrays.asList("U1"),
                ofType(plan, AestheticRule.RuleType.CENTER_ZONE).get(0).designators);
        AestheticRule edge = ofType(plan, AestheticRule.RuleType.EDGE_PREFERENCE).get(0);
        assertEquals(Arrays.asList("J1"), edge.designators);
        assertEquals(AestheticRule.BoardEdge.BOTTOM, edge.edge);

        assertTrue(plan.circuitName, plan.circuitName.contains("Бегущие огни"));
        assertTrue(plan.explanation.contains("LED1") && plan.explanation.contains("светодиод"));
        assertFalse(plan.toConfig().aestheticRules.isEmpty());
    }

    @Test
    public void anchorsPinTheLedBarConnectorsAndRegulator() {
        LayoutPlan chaser = LocalAestheticAnalyzer.analyze(TestCircuits.ledChaser(true), "ru");
        assertEquals(Arrays.asList(
                new AnchorSpec(Arrays.asList("LED1", "LED2", "LED3", "LED4", "LED5", "LED6"),
                        AnchorSpec.AnchorZone.TOP_ROW, true),
                new AnchorSpec(Collections.singletonList("J1"),
                        AnchorSpec.AnchorZone.BOTTOM_EDGE)), chaser.anchors);
        // Resistors, capacitors and the IC are never anchors: the annealer places them.
        for (AnchorSpec a : chaser.anchors) {
            for (String d : a.designators) {
                assertFalse(d, d.startsWith("R") || d.startsWith("C") || d.startsWith("U"));
            }
        }

        ProjectWithDetails psu = new TestCircuits.Builder("psu", BoardType.ETCHED_SINGLE,
                7000, 6000)
                .part("J1", "IN", BuiltInTemplates.CODE_CONN_TERMINAL_2P_508)
                .part("J2", "OUT", BuiltInTemplates.CODE_CONN_TERMINAL_2P_508)
                .part("U1", "LM7805", BuiltInTemplates.CODE_REGULATOR_TO220)
                .part("C1", "100nF", BuiltInTemplates.CODE_CAP_CERAMIC_200MIL)
                .net("VIN", NetType.POWER, 500.0, "J1:1", "U1:1")
                .net("GND", NetType.GND, 500.0, "J1:2", "J2:2", "U1:2", "C1:2")
                .net("VOUT", NetType.POWER, 500.0, "U1:3", "J2:1", "C1:1")
                .build();
        LayoutPlan plan = LocalAestheticAnalyzer.analyze(psu, "en");
        assertEquals(Arrays.asList(
                new AnchorSpec(Arrays.asList("J1", "J2"), AnchorSpec.AnchorZone.LEFT_EDGE),
                new AnchorSpec(Collections.singletonList("U1"), AnchorSpec.AnchorZone.TOP_EDGE)),
                plan.anchors);
        assertEquals("Linear voltage regulator", plan.circuitName);
        assertTrue(plan.explanation.contains("Regulator U1"));
    }

    @Test
    public void explainsInEnglishToo() {
        LayoutPlan en = LocalAestheticAnalyzer.analyze(TestCircuits.ledChaser(true), "en-US");
        assertTrue(en.circuitName, en.circuitName.contains("LED chaser"));
        assertFalse("no Cyrillic: " + en.explanation, en.explanation.matches("(?s).*[А-я].*"));
        assertTrue(en.explanation.contains("row"));
        LayoutPlan ru = LocalAestheticAnalyzer.analyze(TestCircuits.ledChaser(true), "ru_RU");
        assertEquals(en.rules, ru.rules);
        assertEquals(en.rules, LocalAestheticAnalyzer.analyze(TestCircuits.ledChaser(true),
                null).rules);
    }

    @Test
    public void recognizesTheNe555Blinker() {
        LayoutPlan plan = LocalAestheticAnalyzer.analyze(TestCircuits.ne555Blinker(), "en");
        assertTrue(plan.circuitName, plan.circuitName.contains("NE555"));
        assertTrue("one LED: no row", ofType(plan, AestheticRule.RuleType.ALIGN_ROW).isEmpty());
        assertEquals(Arrays.asList("R1", "R2", "R3"),
                ofType(plan, AestheticRule.RuleType.PARALLEL_GROUP).get(0).designators);
        // R3 drives LED1 through its own signal net.
        boolean r3 = false;
        boolean caps = false;
        for (AestheticRule r : ofType(plan, AestheticRule.RuleType.KEEP_NEAR)) {
            r3 |= "LED1".equals(r.anchorDesignator) && r.designators.equals(Arrays.asList("R3"));
            caps |= "U1".equals(r.anchorDesignator)
                    && r.designators.containsAll(Arrays.asList("C1", "C2"));
        }
        assertFalse("a single LED is not a row, so no LED pairing", r3);
        assertTrue("timing and decoupling caps stay at U1", caps);
        // The locked terminal is already where it belongs.
        assertTrue(ofType(plan, AestheticRule.RuleType.EDGE_PREFERENCE).isEmpty());
    }

    @Test
    public void connectorsGoToAnEdgeAndEmptyProjectsGetNoRules() {
        ProjectWithDetails wide = new TestCircuits.Builder("wide", BoardType.GREEN_PERFBOARD,
                9000, 5000)
                .part("J1", "IN", BuiltInTemplates.CODE_CONN_PLS_2)
                .part("Q1", "BC547", BuiltInTemplates.CODE_TRANSISTOR_TO92)
                .net("IN", NetType.SIGNAL, 1.0, "J1:1", "Q1:2")
                .build();
        LayoutPlan plan = LocalAestheticAnalyzer.analyze(wide, "en");
        // One connector: bottom edge, as a rule and as an anchor (TASK-012).
        assertEquals(AestheticRule.BoardEdge.BOTTOM,
                ofType(plan, AestheticRule.RuleType.EDGE_PREFERENCE).get(0).edge);
        assertEquals(Collections.singletonList(new AnchorSpec(Collections.singletonList("J1"),
                AnchorSpec.AnchorZone.BOTTOM_EDGE)), plan.anchors);
        assertEquals("Transistor switch", plan.circuitName);
        assertEquals(PlacementPreset.BALANCED, plan.recommendedPreset);

        ProjectWithDetails empty = new TestCircuits.Builder("empty", BoardType.BROWN_PERFBOARD,
                7000, 9000).build();
        LayoutPlan none = LocalAestheticAnalyzer.analyze(empty, "ru");
        assertTrue(none.rules.isEmpty());
        assertTrue(none.anchors.isEmpty());
        assertEquals(PlacementPreset.BALANCED, none.recommendedPreset);
        assertFalse(none.explanation.isEmpty());
    }

    @Test
    public void netlistSummaryIsCompactDeterministicJson() throws Exception {
        ProjectWithDetails d = TestCircuits.ledChaser(true);
        d.getComponents().get(0).component.valueLabel = "Счётчик \"4017\"\n";
        String json = NetlistSummaryBuilder.build(d);
        assertEquals(json, NetlistSummaryBuilder.build(d));
        assertFalse("no coordinates", json.contains("xUnits"));

        Object root = MiniJson.parse(json);
        Object board = MiniJson.get(root, "board");
        assertEquals(70.0, MiniJson.number(MiniJson.get(board, "widthMm"), -1), 0.0);
        assertEquals(2.54, MiniJson.number(MiniJson.get(board, "gridMm"), -1), 0.0);
        assertEquals("BROWN_PERFBOARD", MiniJson.get(board, "type"));

        List<?> parts = MiniJson.list(MiniJson.get(root, "parts"));
        assertEquals(15, parts.size());
        List<String> order = new ArrayList<>();
        for (Object p : parts) {
            order.add(MiniJson.string(MiniJson.get(p, "designator")));
        }
        assertEquals(Arrays.asList("C1", "J1", "LED1", "LED2", "LED3", "LED4", "LED5", "LED6",
                "R1", "R2", "R3", "R4", "R5", "R6", "U1"), order);
        Object u1 = parts.get(14);
        assertEquals("Счётчик \"4017\"", MiniJson.get(u1, "value"));
        assertEquals("IC_DIP_8", MiniJson.get(u1, "code"));
        assertEquals("IC", MiniJson.get(u1, "category"));
        assertEquals(7.62, MiniJson.number(MiniJson.get(u1, "widthMm"), -1), 1e-9);
        assertEquals(Boolean.FALSE, MiniJson.get(u1, "isLocked"));

        Object vcc = null;
        for (Object n : MiniJson.list(MiniJson.get(root, "nets"))) {
            if ("VCC".equals(MiniJson.get(n, "name"))) {
                vcc = n;
            }
        }
        assertEquals("POWER", MiniJson.get(vcc, "type"));
        assertEquals(80.0, MiniJson.number(MiniJson.get(vcc, "currentMa"), -1), 0.0);
        assertEquals(Arrays.asList("C1:1", "J1:1", "U1:8"), MiniJson.get(vcc, "pins"));
    }
}
