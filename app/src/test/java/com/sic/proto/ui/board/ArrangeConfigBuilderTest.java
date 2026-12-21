package com.sic.proto.ui.board;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.sic.proto.domain.ai.LayoutPlan;
import com.sic.proto.domain.ai.LocalAestheticAnalyzer;
import com.sic.proto.domain.ai.TestCircuits;
import com.sic.proto.domain.placement.AestheticRule;
import com.sic.proto.domain.placement.PlacementConfig;
import com.sic.proto.domain.placement.PlacementPreset;

import org.junit.Test;

import java.util.Collections;

/** "Arrange options" model and its merge with the AI plan into a {@link PlacementConfig}. */
public class ArrangeConfigBuilderTest {

    private static final double EPS = 1e-9;

    private static LayoutPlan plan() {
        return LocalAestheticAnalyzer.analyze(TestCircuits.ledChaser(true), "ru");
    }

    private static LayoutPlan emptyPlan() {
        return new LayoutPlan(LayoutPlan.Source.OFFLINE_FALLBACK, "X", "Y",
                Collections.<AestheticRule>emptyList(), PlacementPreset.BALANCED, "NO_API_KEY");
    }

    @Test
    public void presetsGiveTheirWeights() {
        for (PlacementPreset p : PlacementPreset.values()) {
            ArrangeOptions o = ArrangeOptions.ofPreset(p, false);
            PlacementConfig expected = p.toConfig();
            PlacementConfig c = ArrangeConfigBuilder.buildConfig(o, null);
            assertEquals(p.name(), expected.weightCrossings, c.weightCrossings, EPS);
            assertEquals(p.name(), expected.weightWireLength, c.weightWireLength, EPS);
            assertEquals(p.name(), expected.weightClearance, c.weightClearance, EPS);
            assertEquals(p.name(), expected.weightConnectorEdge, c.weightConnectorEdge, EPS);
            assertEquals(p.name(), expected.weightAesthetics, c.weightAesthetics, EPS);
            assertTrue(c.aestheticRules.isEmpty());
            // Every preset value sits exactly on a slider step.
            assertEquals(o, new ArrangeOptions(p, p.crossings, p.wireLength, p.clearance,
                    p.connectorEdge, p.aesthetics, o.useAiAdvisor));
        }
        // Balanced = ADR-004 defaults (apart from the unused neatness weight).
        PlacementConfig balanced = ArrangeConfigBuilder.buildConfig(ArrangeOptions.defaults(),
                null);
        PlacementConfig defaults = PlacementConfig.defaults();
        assertEquals(defaults.toBuilder().weightAesthetics(balanced.weightAesthetics).build(),
                balanced);
    }

    @Test
    public void neatPresetTurnsTheAdvisorOnOthersKeepTheChoice() {
        ArrangeOptions d = ArrangeOptions.defaults();
        assertEquals(PlacementPreset.BALANCED, d.preset);
        assertFalse(d.useAiAdvisor);
        assertTrue(d.withPreset(PlacementPreset.NEAT_AESTHETIC).useAiAdvisor);
        assertTrue(ArrangeOptions.ofPreset(PlacementPreset.NEAT_AESTHETIC, false).useAiAdvisor);
        assertFalse(d.withPreset(PlacementPreset.COMPACT).useAiAdvisor);
        assertTrue(d.withUseAiAdvisor(true).withPreset(PlacementPreset.MIN_JUMPERS)
                .useAiAdvisor);
        // Switching the AI off after the neat preset is allowed.
        assertFalse(d.withPreset(PlacementPreset.NEAT_AESTHETIC).withUseAiAdvisor(false)
                .useAiAdvisor);
    }

    @Test
    public void movingASliderMeansCustomWeightsSnappedToTheSliders() {
        ArrangeOptions o = ArrangeOptions.defaults().withPreset(PlacementPreset.COMPACT)
                .withWeights(33.4, 1.26, 99, -3, Double.NaN);
        assertNull(o.preset);
        assertTrue(o.isCustom());
        assertEquals(33.0, o.weightCrossings, EPS);
        assertEquals(1.5, o.weightWireLength, EPS);
        assertEquals(25.0, o.weightClearance, EPS);
        assertEquals(0.0, o.weightConnectorEdge, EPS);
        assertEquals(0.0, o.weightAesthetics, EPS);
        assertEquals(4.0, ArrangeOptions.WIRE_LENGTH.snap(4.24), EPS);
        assertEquals("not finite -> min", 0.0,
                ArrangeOptions.CONNECTOR_EDGE.snap(Double.POSITIVE_INFINITY), EPS);
        assertTrue(ArrangeOptions.CROSSINGS.isIntegral());
        assertFalse(ArrangeOptions.AESTHETICS.isIntegral());

        PlacementConfig c = ArrangeConfigBuilder.buildConfig(o, null);
        assertEquals(33.0, c.weightCrossings, EPS);
        assertEquals(1.5, c.weightWireLength, EPS);
    }

    @Test
    public void aiRulesAreMergedAndNeatnessIsForcedOn() {
        LayoutPlan plan = plan();
        assertFalse(plan.rules.isEmpty());

        // The user left neatness at 0 but turned the AI on: the rules must still count.
        ArrangeOptions zero = ArrangeOptions.defaults().withWeights(25, 1, 10, 2, 0)
                .withUseAiAdvisor(true);
        PlacementConfig c = ArrangeConfigBuilder.buildConfig(zero, plan);
        assertEquals(plan.rules, c.aestheticRules);
        assertEquals(ArrangeConfigBuilder.MIN_AI_AESTHETICS, c.weightAesthetics, EPS);
        assertEquals(25.0, c.weightCrossings, EPS);

        // A higher user weight is kept.
        ArrangeOptions neat = ArrangeOptions.ofPreset(PlacementPreset.NEAT_AESTHETIC, true);
        assertEquals(3.0, ArrangeConfigBuilder.buildConfig(neat, plan).weightAesthetics, EPS);
    }

    @Test
    public void noRulesWithoutTheAdvisorOrWithAnEmptyPlan() {
        LayoutPlan plan = plan();
        ArrangeOptions off = ArrangeOptions.defaults().withWeights(25, 1, 10, 2, 0);
        PlacementConfig c = ArrangeConfigBuilder.buildConfig(off, plan);
        assertTrue("AI off: plan ignored", c.aestheticRules.isEmpty());
        assertEquals(0.0, c.weightAesthetics, EPS);

        ArrangeOptions on = off.withUseAiAdvisor(true);
        PlacementConfig none = ArrangeConfigBuilder.buildConfig(on, emptyPlan());
        assertTrue(none.aestheticRules.isEmpty());
        assertEquals("no rules: nothing to force", 0.0, none.weightAesthetics, EPS);
        assertTrue(ArrangeConfigBuilder.buildConfig(on, null).aestheticRules.isEmpty());
        assertNull("no fixed seed", c.seed);
    }

    @Test
    public void anchorsArePinnedOnlyWithTheAdvisorAndTheOption() {
        LayoutPlan plan = plan();
        assertFalse(plan.anchors.isEmpty());
        ArrangeOptions d = ArrangeOptions.defaults();
        assertTrue("pinned by default", d.pinAiAnchors);
        assertFalse("AI off", ArrangeConfigBuilder.shouldPinAnchors(d, plan));
        ArrangeOptions ai = d.withUseAiAdvisor(true);
        assertTrue(ArrangeConfigBuilder.shouldPinAnchors(ai, plan));
        assertFalse(ArrangeConfigBuilder.shouldPinAnchors(ai.withPinAiAnchors(false), plan));
        assertFalse(ArrangeConfigBuilder.shouldPinAnchors(ai, null));
        assertFalse(ArrangeConfigBuilder.shouldPinAnchors(ai, emptyPlan()));
        // Presets and custom weights keep the choice.
        ArrangeOptions off = ai.withPinAiAnchors(false);
        assertFalse(off.withPreset(PlacementPreset.NEAT_AESTHETIC).pinAiAnchors);
        assertFalse(off.withWeights(1, 1, 1, 1, 1).pinAiAnchors);
        assertTrue(off.toString().contains("anchors=false"));
        assertFalse(off.equals(ai));
    }

    @Test
    public void optionsAreValueObjects() {
        ArrangeOptions a = ArrangeOptions.ofPreset(PlacementPreset.MIN_JUMPERS, true);
        ArrangeOptions b = ArrangeOptions.defaults().withUseAiAdvisor(true)
                .withPreset(PlacementPreset.MIN_JUMPERS);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertFalse(a.equals(a.withUseAiAdvisor(false)));
        assertTrue(a.toString().contains("MIN_JUMPERS"));
        assertTrue(a.withWeights(1, 1, 1, 1, 1).toString().contains("CUSTOM"));
    }
}
