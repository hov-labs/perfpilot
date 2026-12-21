package com.sic.proto.domain.ai;

import androidx.annotation.NonNull;

import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ProjectWithDetails;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Compact deterministic JSON of a project's netlist for the layout advisor (ADR-010):
 * <pre>
 * {"board":{"widthMm":70,"heightMm":90,"type":"BROWN_PERFBOARD","gridMm":2.54},
 *  "parts":[{"designator":"C1","code":"CAP_ELEC_100MIL","category":"CAPACITOR","value":"100uF",
 *            "widthMm":5.08,"heightMm":5.08,"isLocked":false}, ...],
 *  "nets":[{"name":"GND","type":"GND","currentMa":0,"pins":["C1:2","U1:1"]}, ...]}
 * </pre>
 * Parts and pins are in natural designator order, nets by name. No coordinates. Pure Java.
 */
public final class NetlistSummaryBuilder {

    private NetlistSummaryBuilder() {
    }

    @NonNull
    public static String build(@NonNull ProjectWithDetails details) {
        ProjectEntity project = details.project;
        if (project == null) {
            throw new IllegalArgumentException("ProjectWithDetails.project must not be null");
        }
        CircuitFacts facts = CircuitFacts.of(details);
        StringBuilder sb = new StringBuilder(256 + 96 * facts.parts.size());
        BoardType type = project.boardType != null ? project.boardType : BoardType.BROWN_PERFBOARD;
        int step = project.gridStepUnits > 0
                ? project.gridStepUnits : BoardGeometry.DEFAULT_GRID_STEP_UNITS;
        sb.append("{\"board\":{\"widthMm\":").append(mm(project.boardWidthUnits))
                .append(",\"heightMm\":").append(mm(project.boardHeightUnits))
                .append(",\"type\":");
        MiniJson.quote(type.name(), sb);
        sb.append(",\"gridMm\":").append(mm(step)).append("},\"parts\":[");
        for (int i = 0; i < facts.parts.size(); i++) {
            CircuitFacts.Part p = facts.parts.get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"designator\":");
            MiniJson.quote(p.designator, sb);
            sb.append(",\"code\":");
            MiniJson.quote(p.code, sb);
            sb.append(",\"category\":");
            MiniJson.quote(p.category.name(), sb);
            sb.append(",\"value\":");
            MiniJson.quote(p.value, sb);
            sb.append(",\"widthMm\":").append(mm(p.widthUnits))
                    .append(",\"heightMm\":").append(mm(p.heightUnits))
                    .append(",\"isLocked\":").append(p.locked).append('}');
        }
        sb.append("],\"nets\":[");
        boolean first = true;
        for (Map.Entry<Long, NetEntity> e : facts.nets.entrySet()) {
            NetEntity n = e.getValue();
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append("{\"name\":");
            MiniJson.quote(n.name != null ? n.name : "", sb);
            sb.append(",\"type\":");
            MiniJson.quote(n.netType != null ? n.netType.name() : "SIGNAL", sb);
            sb.append(",\"currentMa\":").append(number(n.expectedCurrentMa))
                    .append(",\"pins\":[");
            List<String> pins = facts.netPins.get(e.getKey());
            for (int i = 0; pins != null && i < pins.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                MiniJson.quote(pins.get(i), sb);
            }
            sb.append("]}");
        }
        sb.append("]}");
        return sb.toString();
    }

    /** Units → mm without trailing zeros ({@code 254 → 2.54}, {@code 7000 → 70}). */
    @NonNull
    static String mm(int units) {
        return number(units / (double) BoardGeometry.UNITS_PER_MM);
    }

    @NonNull
    private static String number(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return "0";
        }
        if (v == Math.rint(v) && Math.abs(v) < 1e15) {
            return String.valueOf((long) v);
        }
        String s = String.format(Locale.ROOT, "%.3f", v);
        s = s.replaceAll("0+$", "");
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }
}
