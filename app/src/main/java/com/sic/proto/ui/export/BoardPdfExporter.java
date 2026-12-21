package com.sic.proto.ui.export;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.R;
import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.RouteSegmentEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.IntRect;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.PinRole;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.RouteLayer;
import com.sic.proto.domain.engineering.CurrentCalculator;
import com.sic.proto.domain.export.BomBuilder;
import com.sic.proto.domain.export.ContinuityCheckBuilder;
import com.sic.proto.domain.export.PdfScale;
import com.sic.proto.domain.export.SolderMapGrid;
import com.sic.proto.domain.routing.RoutingResult;
import com.sic.proto.domain.routing.WireLengthEstimate;
import com.sic.proto.ui.BoardFormat;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Generates printable A4 PDF documents using Android's built-in {@link PdfDocument}:
 * <ul>
 *   <li>{@link Mode#ETCHED_1_TO_1}: exact 1:1 mirrored bottom-view copper artwork (ADR-005)
 *       with real trace widths, pads with white drill centers, and a 50 mm calibration ruler;</li>
 *   <li>{@link Mode#SOLDER_MAP}: mirrored bottom-view perfboard solder map with {@code A..Z / 1..N}
 *       hole grid, dashed part outlines, readable unmirrored designators, bottom wires & jumpers,
 *       followed by BOM, cut wire lengths + AWG, and the pre-power multimeter checklist.</li>
 * </ul>
 */
public final class BoardPdfExporter {

    public enum Mode {
        ETCHED_1_TO_1,
        SOLDER_MAP
    }

    /** Metadata returned after writing the PDF. */
    public static final class ExportStats {
        public final int pageCount;
        public final boolean exceededA4;
        public final boolean rotated90;

        public ExportStats(int pageCount, boolean exceededA4, boolean rotated90) {
            this.pageCount = pageCount;
            this.exceededA4 = exceededA4;
            this.rotated90 = rotated90;
        }
    }

    private static final float MARGIN = PdfScale.DEFAULT_MARGIN_PT;
    private static final float HEADER_BOTTOM_Y = 92f;
    private static final float RULER_AREA_HEIGHT = 76f;

    private BoardPdfExporter() {
    }

    /**
     * Renders and writes the requested PDF mode to {@code outputStream}.
     */
    @NonNull
    public static ExportStats export(
            @NonNull Context context,
            @NonNull ProjectWithDetails details,
            @Nullable RoutingResult routing,
            @NonNull List<BomBuilder.BomEntry> bom,
            @NonNull List<ContinuityCheckBuilder.CheckPair> checks,
            @NonNull Mode mode,
            @NonNull OutputStream outputStream) throws IOException {
        if (details.project == null) {
            throw new IllegalArgumentException("Project must not be null");
        }
        ProjectEntity project = details.project;
        List<RouteSegmentEntity> segments = (routing != null && !routing.segments.isEmpty())
                ? routing.toRouteSegmentEntities(project.id)
                : details.getRouteSegments();

        PdfDocument doc = new PdfDocument();
        try {
            if (mode == Mode.ETCHED_1_TO_1) {
                ExportStats stats = writeEtchedOneToOnePage(context, doc, details, segments);
                doc.writeTo(outputStream);
                return stats;
            } else {
                ExportStats stats = writeSolderMapDocument(
                        context, doc, details, segments, routing, bom, checks);
                doc.writeTo(outputStream);
                return stats;
            }
        } finally {
            doc.close();
        }
    }

    // -------------------------------------------------------------------------
    // Mode 1: Exact 1:1 Etched Single-Sided PCB Artwork (Mirrored Bottom View)
    // -------------------------------------------------------------------------

    @NonNull
    private static ExportStats writeEtchedOneToOnePage(
            @NonNull Context context,
            @NonNull PdfDocument doc,
            @NonNull ProjectWithDetails details,
            @NonNull List<RouteSegmentEntity> segments) {
        ProjectEntity project = details.project;
        float availW = PdfScale.A4_WIDTH_PT - 2f * MARGIN;
        float availH = PdfScale.A4_HEIGHT_PT - HEADER_BOTTOM_Y - RULER_AREA_HEIGHT;
        PdfScale.FitPlan fit = PdfScale.planA4BoardFit(
                project.boardWidthUnits, project.boardHeightUnits, availW, availH);

        PdfDocument.PageInfo pageInfo = new PdfDocument.PageInfo.Builder(
                PdfScale.A4_WIDTH_PT, PdfScale.A4_HEIGHT_PT, 1).create();
        PdfDocument.Page page = doc.startPage(pageInfo);
        Canvas canvas = page.getCanvas();
        canvas.drawColor(Color.WHITE);

        // Header
        Paint titlePaint = textPaint(14f, Color.BLACK, true);
        Paint subPaint = textPaint(9.5f, 0xFF333333, false);
        Paint warnPaint = textPaint(9.5f, 0xFFC62828, true);

        canvas.drawText(project.name + " — " + context.getString(R.string.pdf_etched_title),
                MARGIN, MARGIN + 12f, titlePaint);
        String meta = BoardFormat.sizeMm(context, project.boardWidthUnits, project.boardHeightUnits)
                + " · " + context.getString(R.string.pdf_mirrored_note)
                + (fit.rotated90 ? " · " + context.getString(R.string.pdf_rotated_90) : "");
        canvas.drawText(meta, MARGIN, MARGIN + 28f, subPaint);
        if (!fit.fitsOneToOne) {
            canvas.drawText(context.getString(R.string.pdf_exceeds_a4_warning),
                    MARGIN, MARGIN + 43f, warnPaint);
        }

        // Draw 1:1 board artwork centered in printable area
        float originX = MARGIN + Math.max(0f, (availW - fit.widthPt) / 2f);
        float originY = HEADER_BOTTOM_Y + Math.max(0f, (availH - fit.heightPt) / 2f);

        canvas.save();
        canvas.clipRect(MARGIN, HEADER_BOTTOM_Y,
                PdfScale.A4_WIDTH_PT - MARGIN, PdfScale.A4_HEIGHT_PT - RULER_AREA_HEIGHT);
        canvas.translate(originX, originY);
        if (fit.rotated90) {
            canvas.translate(fit.widthPt, 0f);
            canvas.rotate(90f);
        }

        float boardWPt = PdfScale.unitsToPt(project.boardWidthUnits);
        float boardHPt = PdfScale.unitsToPt(project.boardHeightUnits);

        // Board outline (cut line)
        Paint outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        outlinePaint.setStyle(Paint.Style.STROKE);
        outlinePaint.setColor(Color.BLACK);
        outlinePaint.setStrokeWidth(0.75f);
        canvas.drawRect(0f, 0f, boardWPt, boardHPt, outlinePaint);

        // Copper BOTTOM traces at real width (mirrored horizontally per ADR-005)
        Paint tracePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        tracePaint.setStyle(Paint.Style.STROKE);
        tracePaint.setColor(Color.BLACK);
        tracePaint.setStrokeCap(Paint.Cap.ROUND);
        tracePaint.setStrokeJoin(Paint.Join.ROUND);

        float minTracePt = PdfScale.mmToPt(0.40);
        for (RouteSegmentEntity seg : segments) {
            if (seg.layer != RouteLayer.BOTTOM) {
                continue;
            }
            float wPt = Math.max(minTracePt, PdfScale.unitsToPt(seg.widthUnits));
            tracePaint.setStrokeWidth(wPt);
            float x1 = PdfScale.unitsToPt(project.boardWidthUnits - seg.x1Units);
            float y1 = PdfScale.unitsToPt(seg.y1Units);
            float x2 = PdfScale.unitsToPt(project.boardWidthUnits - seg.x2Units);
            float y2 = PdfScale.unitsToPt(seg.y2Units);
            canvas.drawLine(x1, y1, x2, y2, tracePaint);
        }

        // Pads (solid black) with white drill centers (0.8 mm hole inside 2.0 mm pad)
        Paint padBlack = new Paint(Paint.ANTI_ALIAS_FLAG);
        padBlack.setStyle(Paint.Style.FILL);
        padBlack.setColor(Color.BLACK);
        Paint holeWhite = new Paint(Paint.ANTI_ALIAS_FLAG);
        holeWhite.setStyle(Paint.Style.FILL);
        holeWhite.setColor(Color.WHITE);

        float padR = PdfScale.mmToPt(1.0);  // 2.0 mm pad diameter
        float holeR = PdfScale.mmToPt(0.4); // 0.8 mm drill pilot hole
        RectF padRect = new RectF();

        for (ComponentWithPins cwp : details.getComponents()) {
            if (cwp == null || cwp.component == null || !cwp.component.isPlaced) {
                continue;
            }
            ComponentInstanceEntity comp = cwp.component;
            int rot = normalizeRot(comp.rotationDeg);
            for (PinInstanceEntity pin : cwp.getPins()) {
                IntPoint abs = BoardGeometry.toBoardPinPosition(
                        comp.xUnits, comp.yUnits, pin.dxUnits, pin.dyUnits, rot);
                float cx = PdfScale.unitsToPt(project.boardWidthUnits - abs.xUnits);
                float cy = PdfScale.unitsToPt(abs.yUnits);
                boolean isMarker = pin.pinNumber == 1
                        || pin.role == PinRole.ANODE
                        || pin.role == PinRole.POWER_POS;
                if (isMarker) {
                    padRect.set(cx - padR, cy - padR, cx + padR, cy + padR);
                    canvas.drawRect(padRect, padBlack);
                } else {
                    canvas.drawCircle(cx, cy, padR, padBlack);
                }
                canvas.drawCircle(cx, cy, holeR, holeWhite);
            }
        }

        canvas.restore();

        // 50 mm Calibration Ruler at bottom
        drawCalibrationRuler(context, canvas, MARGIN, PdfScale.A4_HEIGHT_PT - 52f);

        doc.finishPage(page);
        return new ExportStats(1, !fit.fitsOneToOne, fit.rotated90);
    }

    private static void drawCalibrationRuler(
            @NonNull Context context, @NonNull Canvas canvas, float x0, float y0) {
        float rulerLenPt = PdfScale.mmToPt(PdfScale.CALIBRATION_RULER_MM);
        Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setColor(Color.BLACK);
        linePaint.setStrokeWidth(1.0f);

        Paint tickLabel = textPaint(7.5f, Color.BLACK, false);
        tickLabel.setTextAlign(Paint.Align.CENTER);

        canvas.drawLine(x0, y0, x0 + rulerLenPt, y0, linePaint);
        for (int mm = 0; mm <= 50; mm += 5) {
            float tx = x0 + PdfScale.mmToPt(mm);
            float tickH = (mm % 10 == 0) ? 9f : 5f;
            canvas.drawLine(tx, y0 - tickH, tx, y0, linePaint);
            if (mm % 10 == 0) {
                canvas.drawText(mm == 50 ? "50 mm" : String.valueOf(mm), tx, y0 + 10f, tickLabel);
            }
        }

        Paint captionPaint = textPaint(9f, Color.BLACK, true);
        canvas.drawText(context.getString(R.string.pdf_calibration_ruler),
                x0, y0 + 23f, captionPaint);
    }

    // -------------------------------------------------------------------------
    // Mode 2: Perfboard Solder Map + BOM + Cut Wires + Continuity Checklist
    // -------------------------------------------------------------------------

    @NonNull
    private static ExportStats writeSolderMapDocument(
            @NonNull Context context,
            @NonNull PdfDocument doc,
            @NonNull ProjectWithDetails details,
            @NonNull List<RouteSegmentEntity> segments,
            @Nullable RoutingResult routing,
            @NonNull List<BomBuilder.BomEntry> bom,
            @NonNull List<ContinuityCheckBuilder.CheckPair> checks) {
        ProjectEntity project = details.project;
        Map<Long, NetType> netTypes = new HashMap<>();
        for (NetWithPins nwp : details.getNets()) {
            if (nwp != null && nwp.net != null) {
                netTypes.put(nwp.net.id, nwp.net.netType);
            }
        }

        // Page 1: Mirrored bottom-view solder map with A/B/C and 1/2/3 hole grid
        float gridLabelMargin = 20f;
        float legendHeight = 46f;
        float availW = PdfScale.A4_WIDTH_PT - 2f * MARGIN - 2f * gridLabelMargin;
        float availH = PdfScale.A4_HEIGHT_PT - HEADER_BOTTOM_Y - legendHeight - 2f * gridLabelMargin;

        PdfScale.FitPlan fit = PdfScale.planA4BoardFit(
                project.boardWidthUnits, project.boardHeightUnits, availW, availH);

        float scaleFactor = 1.0f;
        float boardWPtRaw = PdfScale.unitsToPt(project.boardWidthUnits);
        float boardHPtRaw = PdfScale.unitsToPt(project.boardHeightUnits);
        float effectiveW = fit.rotated90 ? boardHPtRaw : boardWPtRaw;
        float effectiveH = fit.rotated90 ? boardWPtRaw : boardHPtRaw;
        if (!fit.fitsOneToOne) {
            scaleFactor = Math.min(availW / effectiveW, availH / effectiveH);
        }

        float drawnW = effectiveW * scaleFactor;
        float drawnH = effectiveH * scaleFactor;

        PdfDocument.PageInfo p1Info = new PdfDocument.PageInfo.Builder(
                PdfScale.A4_WIDTH_PT, PdfScale.A4_HEIGHT_PT, 1).create();
        PdfDocument.Page p1 = doc.startPage(p1Info);
        Canvas c1 = p1.getCanvas();
        c1.drawColor(Color.WHITE);

        Paint titlePaint = textPaint(14f, Color.BLACK, true);
        Paint subPaint = textPaint(9.5f, 0xFF333333, false);

        c1.drawText(project.name + " — " + context.getString(R.string.pdf_solder_map_title),
                MARGIN, MARGIN + 12f, titlePaint);
        String scaleNote = fit.fitsOneToOne
                ? "1:1"
                : String.format(Locale.US, "%.0f%%", scaleFactor * 100f);
        String meta = context.getString(BoardFormat.boardTypeLabel(project.boardType)) + " · "
                + BoardFormat.sizeMm(context, project.boardWidthUnits, project.boardHeightUnits)
                + " · " + context.getString(R.string.pdf_mirrored_note)
                + " · " + context.getString(R.string.pdf_scale_label, scaleNote);
        c1.drawText(meta, MARGIN, MARGIN + 28f, subPaint);

        float originX = MARGIN + gridLabelMargin + (availW - drawnW) / 2f;
        float originY = HEADER_BOTTOM_Y + gridLabelMargin + (availH - drawnH) / 2f;

        c1.save();
        c1.translate(originX, originY);
        // Auto-rotation on A4 goes through the same pure transform the grid tests check.
        Matrix pageMatrix = new Matrix();
        pageMatrix.setValues(SolderMapGrid.pageMatrixValues(fit.rotated90, drawnW));
        c1.concat(pageMatrix);

        float boardW = boardWPtRaw * scaleFactor;
        float boardH = boardHPtRaw * scaleFactor;
        float unitScale = PdfScale.unitsToPt(1) * scaleFactor;

        // Board background & border
        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setStyle(Paint.Style.FILL);
        bgPaint.setColor(0xFFFAF6EE);
        c1.drawRect(0f, 0f, boardW, boardH, bgPaint);

        Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setColor(0xFF263238);
        borderPaint.setStrokeWidth(1.2f);
        c1.drawRect(0f, 0f, boardW, boardH, borderPaint);

        // Hole grid of the mirrored bottom view (ADR-005 / ADR-008): interior holes only, each
        // drawn at x_bottom = W − c·step and labelled with its physical column/row, so letters run
        // right to left and every pin lands in the centre of its hole with Screen 8's label.
        SolderMapGrid grid = SolderMapGrid.of(
                project.boardWidthUnits, project.boardHeightUnits, project.gridStepUnits);
        int first = SolderMapGrid.firstIndex();
        int colLabelStride = Math.max(1, (int) Math.ceil(grid.lastColumn / 32.0));
        int rowLabelStride = Math.max(1, (int) Math.ceil(grid.lastRow / 42.0));

        Paint holeDot = new Paint(Paint.ANTI_ALIAS_FLAG);
        holeDot.setStyle(Paint.Style.FILL);
        holeDot.setColor(0xFFBDBDBD);
        float dotR = Math.max(0.7f, Math.min(1.6f, grid.stepUnits * unitScale * 0.14f));

        Paint axisPaint = textPaint(6.5f, 0xFF555555, false);
        axisPaint.setTextAlign(Paint.Align.CENTER);

        for (int r = first; r <= grid.lastRow; r++) {
            float py = grid.y(r) * unitScale;
            for (int col = first; col <= grid.lastColumn; col++) {
                c1.drawCircle(grid.bottomX(col) * unitScale, py, dotR, holeDot);
            }
            if ((r - first) % rowLabelStride == 0) {
                drawUnrotatedText(c1, SolderMapGrid.rowLabel(r), -10f, py + 2.5f,
                        fit.rotated90, axisPaint);
            }
        }
        for (int col = first; col <= grid.lastColumn; col += colLabelStride) {
            drawUnrotatedText(c1, SolderMapGrid.columnLabel(col), grid.bottomX(col) * unitScale,
                    -5f, fit.rotated90, axisPaint);
        }

        // Dashed component outlines (mirrored positions)
        Paint dashedBody = new Paint(Paint.ANTI_ALIAS_FLAG);
        dashedBody.setStyle(Paint.Style.STROKE);
        dashedBody.setColor(0xFF607D8B);
        dashedBody.setStrokeWidth(0.9f);
        dashedBody.setPathEffect(new DashPathEffect(new float[]{4f, 3f}, 0f));

        RectF bodyRect = new RectF();
        for (ComponentWithPins cwp : details.getComponents()) {
            if (cwp == null || cwp.component == null || !cwp.component.isPlaced) {
                continue;
            }
            IntRect b = computeBounds(cwp);
            float x1 = SolderMapGrid.mirrorX(project.boardWidthUnits, b.rightUnits) * unitScale;
            float x2 = SolderMapGrid.mirrorX(project.boardWidthUnits, b.leftUnits) * unitScale;
            bodyRect.set(x1, b.topUnits * unitScale, x2, b.bottomUnits * unitScale);
            c1.drawRoundRect(bodyRect, 2f, 2f, dashedBody);
        }

        // BOTTOM traces (solid) & JUMPER wires (high-contrast dashed)
        Paint bottomTrace = new Paint(Paint.ANTI_ALIAS_FLAG);
        bottomTrace.setStyle(Paint.Style.STROKE);
        bottomTrace.setStrokeCap(Paint.Cap.ROUND);
        bottomTrace.setStrokeJoin(Paint.Join.ROUND);

        Paint jumperTrace = new Paint(Paint.ANTI_ALIAS_FLAG);
        jumperTrace.setStyle(Paint.Style.STROKE);
        jumperTrace.setColor(0xFFE65100);
        jumperTrace.setStrokeWidth(Math.max(1.8f, 60f * unitScale));
        jumperTrace.setStrokeCap(Paint.Cap.ROUND);
        jumperTrace.setPathEffect(new DashPathEffect(new float[]{5f, 3f}, 0f));

        for (RouteSegmentEntity seg : segments) {
            float x1 = SolderMapGrid.mirrorX(project.boardWidthUnits, seg.x1Units) * unitScale;
            float y1 = seg.y1Units * unitScale;
            float x2 = SolderMapGrid.mirrorX(project.boardWidthUnits, seg.x2Units) * unitScale;
            float y2 = seg.y2Units * unitScale;
            if (seg.layer == RouteLayer.JUMPER) {
                c1.drawLine(x1, y1, x2, y2, jumperTrace);
            } else {
                NetType nt = netTypes.get(seg.netId);
                bottomTrace.setColor(traceColorForPdf(nt != null ? nt : NetType.SIGNAL));
                bottomTrace.setStrokeWidth(Math.max(1.6f, Math.max(40, seg.widthUnits) * unitScale));
                c1.drawLine(x1, y1, x2, y2, bottomTrace);
            }
        }

        // Pads & unmirrored readable designator labels
        Paint padFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        padFill.setStyle(Paint.Style.FILL);
        padFill.setColor(0xFFCFD8DC);
        Paint padStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        padStroke.setStyle(Paint.Style.STROKE);
        padStroke.setColor(0xFF263238);
        padStroke.setStrokeWidth(0.75f);
        Paint holeFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        holeFill.setStyle(Paint.Style.FILL);
        holeFill.setColor(0xFF263238);

        Paint chipBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        chipBg.setStyle(Paint.Style.FILL);
        chipBg.setColor(0xE6FFFFFF);
        Paint desPaint = textPaint(7.5f, 0xFF111111, true);
        desPaint.setTextAlign(Paint.Align.CENTER);

        float padR = Math.max(2.0f, 85f * unitScale);
        float holeR = padR * 0.42f;
        RectF padRect = new RectF();

        for (ComponentWithPins cwp : details.getComponents()) {
            if (cwp == null || cwp.component == null || !cwp.component.isPlaced) {
                continue;
            }
            ComponentInstanceEntity comp = cwp.component;
            int rot = normalizeRot(comp.rotationDeg);
            for (PinInstanceEntity pin : cwp.getPins()) {
                IntPoint abs = BoardGeometry.toBoardPinPosition(
                        comp.xUnits, comp.yUnits, pin.dxUnits, pin.dyUnits, rot);
                float cx = SolderMapGrid.mirrorX(project.boardWidthUnits, abs.xUnits) * unitScale;
                float cy = abs.yUnits * unitScale;
                boolean marker = pin.pinNumber == 1
                        || pin.role == PinRole.ANODE
                        || pin.role == PinRole.POWER_POS;
                if (marker) {
                    padRect.set(cx - padR, cy - padR, cx + padR, cy + padR);
                    c1.drawRect(padRect, padFill);
                    c1.drawRect(padRect, padStroke);
                } else {
                    c1.drawCircle(cx, cy, padR, padFill);
                    c1.drawCircle(cx, cy, padR, padStroke);
                }
                c1.drawCircle(cx, cy, holeR, holeFill);
            }

            // Readable unmirrored label at mirrored center
            IntRect b = computeBounds(cwp);
            float cx = (project.boardWidthUnits - (b.leftUnits + b.rightUnits) / 2f) * unitScale;
            float cy = ((b.topUnits + b.bottomUnits) / 2f) * unitScale;
            float tw = desPaint.measureText(comp.designator) / 2f + 2.5f;
            c1.save();
            c1.translate(cx, cy);
            if (fit.rotated90) {
                c1.rotate(-90f);
            }
            c1.drawRoundRect(-tw, -6f, tw, 4f, 2f, 2f, chipBg);
            c1.drawText(comp.designator, 0f, 2f, desPaint);
            c1.restore();
        }

        c1.restore();

        // Legend at bottom of page 1
        drawSolderLegend(context, c1, MARGIN, PdfScale.A4_HEIGHT_PT - 30f);
        doc.finishPage(p1);

        // Page 2+: BOM, Wire Cut List & Pre-Power Multimeter Checklist
        PageWriter writer = new PageWriter(doc, 2);
        writer.heading(project.name + " — " + context.getString(R.string.pdf_bom_and_checks_title));

        // 1. BOM
        writer.section(context.getString(R.string.export_section_bom));
        if (bom.isEmpty()) {
            writer.line(context.getString(R.string.export_empty_bom));
        } else {
            for (BomBuilder.BomEntry entry : bom) {
                String val = entry.valueLabel.isEmpty() ? "" : " (" + entry.valueLabel + ")";
                writer.line(String.format(Locale.getDefault(), "%dx  %s — %s%s",
                        entry.quantity, entry.designatorsText(), entry.templateName, val));
            }
        }

        // 2. Wire Cut List + AWG
        writer.spacer();
        writer.section(context.getString(R.string.export_section_wires));
        Map<Long, CurrentCalculator.NetCurrentSpec> currentByNet = new HashMap<>();
        for (CurrentCalculator.NetCurrentSpec ncs : CurrentCalculator.calculateForProject(details)) {
            currentByNet.put(ncs.netId, ncs);
        }
        if (routing == null || routing.wireEstimates.isEmpty()) {
            writer.line(context.getString(R.string.export_no_routes_yet));
        } else {
            writer.line(context.getString(
                    R.string.export_wires_totals,
                    String.format(Locale.getDefault(), "%.1f", routing.totalRouteLengthMm),
                    String.format(Locale.getDefault(), "%.1f", routing.totalCutLengthMm),
                    routing.totalJumpers));
            for (WireLengthEstimate est : routing.wireEstimates) {
                CurrentCalculator.NetCurrentSpec ncs = currentByNet.get(est.netId);
                String gauge = ncs != null
                        ? String.format(Locale.getDefault(), "AWG %d / %.2f mm",
                                ncs.spec.recommendedAwg, ncs.spec.recommendedTraceWidthMm)
                        : "AWG 28 / 0.40 mm";
                writer.line(context.getString(
                        R.string.export_wire_row,
                        est.netName,
                        String.format(Locale.getDefault(), "%.1f", est.routeLengthMm),
                        String.format(Locale.getDefault(), "%.1f", est.totalCutLengthMm),
                        est.jumperCount,
                        gauge));
            }
        }

        // 3. Multimeter Checklist
        writer.spacer();
        writer.section(context.getString(R.string.export_section_continuity));
        if (checks.isEmpty()) {
            writer.line(context.getString(R.string.export_empty_continuity));
        } else {
            for (ContinuityCheckBuilder.CheckPair pair : checks) {
                String modeTag = pair.type == ContinuityCheckBuilder.CheckType.SHORT_CIRCUIT
                        ? context.getString(R.string.continuity_short_tag)
                        : context.getString(R.string.continuity_open_tag);
                writer.line("[ ] " + modeTag + "  " + pair.netLabel + ":  "
                        + pair.pointA + "  —  " + pair.pointB);
            }
        }

        int totalPages = writer.finish();
        return new ExportStats(totalPages, !fit.fitsOneToOne, fit.rotated90);
    }

    private static void drawSolderLegend(
            @NonNull Context context, @NonNull Canvas canvas, float x, float y) {
        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2.2f);
        line.setColor(0xFF1565C0);
        canvas.drawLine(x, y - 3f, x + 20f, y - 3f, line);

        Paint text = textPaint(8.5f, 0xFF263238, false);
        String bottomLbl = context.getString(R.string.pdf_legend_bottom);
        canvas.drawText(bottomLbl, x + 25f, y, text);

        float x2 = x + 36f + text.measureText(bottomLbl);
        line.setColor(0xFFE65100);
        line.setPathEffect(new DashPathEffect(new float[]{4f, 3f}, 0f));
        canvas.drawLine(x2, y - 3f, x2 + 20f, y - 3f, line);
        canvas.drawText(context.getString(R.string.pdf_legend_jumper), x2 + 25f, y, text);
    }

    private static void drawUnrotatedText(
            @NonNull Canvas canvas, String text, float x, float y,
            boolean rotated90, @NonNull Paint paint) {
        if (!rotated90) {
            canvas.drawText(text, x, y, paint);
            return;
        }
        canvas.save();
        canvas.translate(x, y);
        canvas.rotate(-90f);
        canvas.drawText(text, 0f, 0f, paint);
        canvas.restore();
    }

    private static int traceColorForPdf(@NonNull NetType type) {
        switch (type) {
            case POWER:
                return 0xFFC62828;
            case GND:
                return 0xFF1565C0;
            case HIGH_CURRENT:
                return 0xFFEF6C00;
            case SENSITIVE:
                return 0xFF6A1B9A;
            case SIGNAL:
            default:
                return 0xFF2E7D32;
        }
    }

    @NonNull
    private static IntRect computeBounds(@NonNull ComponentWithPins cwp) {
        ComponentInstanceEntity comp = cwp.component;
        List<IntPoint> local = new ArrayList<>();
        for (PinInstanceEntity p : cwp.getPins()) {
            local.add(new IntPoint(p.dxUnits, p.dyUnits));
        }
        return BoardGeometry.getComponentBounds(
                comp.xUnits, comp.yUnits,
                Math.max(0, comp.widthUnits), Math.max(0, comp.heightUnits),
                normalizeRot(comp.rotationDeg), local);
    }

    private static int normalizeRot(int deg) {
        return BoardGeometry.isValidRotationDeg(deg)
                ? BoardGeometry.normalizeRotationDeg(deg)
                : 0;
    }

    @NonNull
    private static Paint textPaint(float sizePt, int color, boolean bold) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(sizePt);
        p.setColor(color);
        p.setFakeBoldText(bold);
        return p;
    }

    /** Multi-page A4 text layout helper with automatic page breaks. */
    private static final class PageWriter {
        private static final float BOTTOM_LIMIT = PdfScale.A4_HEIGHT_PT - MARGIN;
        private static final float MAX_LINE_WIDTH = PdfScale.A4_WIDTH_PT - 2f * MARGIN;

        private final PdfDocument doc;
        private final Paint headingPaint = textPaint(13f, Color.BLACK, true);
        private final Paint sectionPaint = textPaint(10.5f, 0xFF1B5E20, true);
        private final Paint bodyPaint = textPaint(9f, 0xFF222222, false);

        private int pageNumber;
        private PdfDocument.Page currentPage;
        private Canvas canvas;
        private float y;

        PageWriter(@NonNull PdfDocument doc, int startPageNumber) {
            this.doc = doc;
            this.pageNumber = startPageNumber;
            startNewPage();
        }

        private void startNewPage() {
            PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(
                    PdfScale.A4_WIDTH_PT, PdfScale.A4_HEIGHT_PT, pageNumber).create();
            currentPage = doc.startPage(info);
            canvas = currentPage.getCanvas();
            canvas.drawColor(Color.WHITE);
            y = MARGIN + 12f;
        }

        private void ensureSpace(float needed) {
            if (y + needed > BOTTOM_LIMIT) {
                doc.finishPage(currentPage);
                pageNumber++;
                startNewPage();
            }
        }

        void heading(@NonNull String text) {
            ensureSpace(22f);
            canvas.drawText(text, MARGIN, y, headingPaint);
            y += 22f;
        }

        void section(@NonNull String text) {
            ensureSpace(18f);
            canvas.drawText(text, MARGIN, y, sectionPaint);
            y += 15f;
        }

        void spacer() {
            y += 10f;
        }

        void line(@NonNull String text) {
            // Simple word-wrap if a line exceeds A4 printable width.
            int start = 0;
            while (start < text.length()) {
                int count = bodyPaint.breakText(
                        text, start, text.length(), true, MAX_LINE_WIDTH, null);
                if (count <= 0) {
                    break;
                }
                int end = start + count;
                if (end < text.length()) {
                    int space = text.lastIndexOf(' ', end);
                    if (space > start) {
                        end = space;
                    }
                }
                ensureSpace(13f);
                canvas.drawText(text.substring(start, end).trim(), MARGIN, y, bodyPaint);
                y += 13f;
                start = end;
                while (start < text.length() && text.charAt(start) == ' ') {
                    start++;
                }
            }
        }

        int finish() {
            doc.finishPage(currentPage);
            return pageNumber;
        }
    }
}
