package com.sic.proto.ui.board;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.domain.placement.ComponentPose;
import com.sic.proto.domain.placement.PlacementConfig;
import com.sic.proto.domain.placement.PlacementCostEvaluator;
import com.sic.proto.domain.placement.PlacementMetrics;
import com.sic.proto.domain.placement.PlacementProblem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Step-7 metrics of the editor's current layout (estimated jumpers = crossings of air wires,
 * wire length in mm), computed with the same {@link PlacementCostEvaluator} the auto-placement
 * engine optimizes, so the editor strip and the "before → after" summary always agree.
 * Only parts that are on the board are taken into account. Pure Java.
 */
public final class BoardMetrics {

    private static final PlacementConfig CONFIG = PlacementConfig.defaults();

    private BoardMetrics() {
    }

    /**
     * Evaluates the placed parts of a layout.
     *
     * @return metrics, {@link PlacementMetrics#ZERO} when nothing is placed, or {@code null} if
     *         the board itself is invalid for the evaluator
     */
    @Nullable
    public static PlacementMetrics evaluate(int boardWidthUnits, int boardHeightUnits,
            int gridStepUnits, @NonNull List<BoardPart> parts) {
        List<PlacementProblem.ComponentSpec> specs = new ArrayList<>();
        List<ComponentPose> poses = new ArrayList<>();
        Map<Long, List<PlacementProblem.PinRef>> pinsByNet = new LinkedHashMap<>();
        for (BoardPart p : parts) {
            if (!p.placed) {
                continue;
            }
            int index = specs.size();
            specs.add(new PlacementProblem.ComponentSpec(p.id, p.designator,
                    ComponentCategory.OTHER, p.shape.widthUnits, p.shape.heightUnits,
                    p.shape.localPins(), p.xUnits, p.yUnits, p.rotationDeg, p.locked, true));
            poses.add(new ComponentPose(p.id, p.xUnits, p.yUnits, p.rotationDeg));
            for (int pin = 0; pin < p.pinNetIds.length; pin++) {
                long net = p.pinNetIds[pin];
                if (net < 0) {
                    continue;
                }
                List<PlacementProblem.PinRef> refs = pinsByNet.get(net);
                if (refs == null) {
                    refs = new ArrayList<>();
                    pinsByNet.put(net, refs);
                }
                refs.add(new PlacementProblem.PinRef(index, pin));
            }
        }
        if (specs.isEmpty()) {
            return PlacementMetrics.ZERO;
        }
        List<PlacementProblem.NetSpec> nets = new ArrayList<>(pinsByNet.size());
        for (Map.Entry<Long, List<PlacementProblem.PinRef>> e : pinsByNet.entrySet()) {
            nets.add(new PlacementProblem.NetSpec(e.getKey(), null, e.getValue()));
        }
        try {
            PlacementProblem problem = new PlacementProblem(boardWidthUnits, boardHeightUnits,
                    gridStepUnits, specs, nets);
            return PlacementCostEvaluator.evaluate(problem, poses, CONFIG);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
