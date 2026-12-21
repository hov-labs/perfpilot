package com.sic.proto.ui.board;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.domain.ai.LayoutPlan;
import com.sic.proto.domain.placement.AestheticRule;
import com.sic.proto.domain.placement.PlacementConfig;

import java.util.Collections;
import java.util.List;

/**
 * Turns the "Arrange options" and the advisor's {@link LayoutPlan} into the Simulated Annealing
 * {@link PlacementConfig} (ADR-004 + ADR-010). Pure Java.
 */
public final class ArrangeConfigBuilder {

    /**
     * Smallest neatness weight once the AI advisor gave rules: with 0 the rules would have no
     * effect at all, which is never what "Smart AI layout" means.
     */
    public static final double MIN_AI_AESTHETICS = 1.5;

    private ArrangeConfigBuilder() {
    }

    /**
     * {@code true} when the run should pin the plan's anchors first and anneal around them
     * (TASK-012): AI on, "Pin AI anchors" on and the plan has anchors.
     */
    public static boolean shouldPinAnchors(@NonNull ArrangeOptions options,
            @Nullable LayoutPlan plan) {
        return options.useAiAdvisor && options.pinAiAnchors && plan != null
                && !plan.anchors.isEmpty();
    }

    /**
     * Weights from {@code options}; the plan's rules only when the AI advisor is on. No fixed
     * seed: every press may offer a different good layout.
     */
    @NonNull
    public static PlacementConfig buildConfig(@NonNull ArrangeOptions options,
            @Nullable LayoutPlan plan) {
        List<AestheticRule> rules = options.useAiAdvisor && plan != null
                ? plan.rules : Collections.<AestheticRule>emptyList();
        double aesthetics = options.weightAesthetics;
        if (!rules.isEmpty()) {
            aesthetics = Math.max(aesthetics, MIN_AI_AESTHETICS);
        }
        return PlacementConfig.builder()
                .weightWireLength(options.weightWireLength)
                .weightCrossings(options.weightCrossings)
                .weightClearance(options.weightClearance)
                .weightConnectorEdge(options.weightConnectorEdge)
                .weightAesthetics(aesthetics)
                .aestheticRules(rules)
                .build();
    }
}
