package com.sic.proto.ui.board;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.R;
import com.sic.proto.data.entity.RouteSegmentEntity;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.RouteLayer;
import com.sic.proto.domain.assembly.AssemblyStep;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only board view of Screen 8: the current step (part, jumper or bottom net) is bright, with
 * rings and grid labels on its holes; finished steps are muted with a green tick; future steps are
 * thin translucent dashes. Top or mirrored bottom view (ADR-005) through {@link BoardViewport};
 * pan with one finger, pinch to zoom. All paints and per-item states are prepared outside
 * {@link #onDraw}.
 */
public class AssemblyBoardView extends View {

    private static final byte FUTURE = 0;
    private static final byte DONE = 1;
    private static final byte CURRENT = 2;

    private static final int HIGHLIGHT = 0xFFFFC400;
    private static final int DONE_GREEN = 0xFF43A047;

    private final BoardViewport viewport = new BoardViewport();
    private final float density;

    private final Paint boardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridHolePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint futureBodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint doneFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint doneStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint currentFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint currentStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint padPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint segFuturePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint segDonePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint segHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint segCurrentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint holeLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF chip = new RectF();
    private final Paint.FontMetrics fm = new Paint.FontMetrics();
    private float[] gridPoints = new float[0];

    private final ScaleGestureDetector scaleDetector;
    private float lastX;
    private float lastY;
    private boolean needsFit = true;

    @Nullable
    private BoardModel model;
    /** State per {@code model.parts} index. */
    private byte[] partState = new byte[0];
    /** State per {@code model.routeSegments} index. */
    private byte[] segState = new byte[0];
    private int[] holeX = new int[0];
    private int[] holeY = new int[0];
    private String[] holeLabels = new String[0];
    /** Index into the hole arrays of the pin to orient, or {@code -1}. */
    private int markerHole = -1;

    public AssemblyBoardView(Context context) {
        this(context, null);
    }

    public AssemblyBoardView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(@NonNull ScaleGestureDetector d) {
                        viewport.zoomBy(d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                        invalidate();
                        return true;
                    }
                });
        initPaints();
        setContentDescription(context.getString(R.string.assembly_board_description));
    }

    private void initPaints() {
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setColor(BoardCanvasView.OUTLINE);
        edgePaint.setStrokeWidth(dp(1.5f));
        gridPadPaint.setStyle(Paint.Style.STROKE);
        gridPadPaint.setStrokeCap(Paint.Cap.ROUND);
        gridHolePaint.setStyle(Paint.Style.STROKE);
        gridHolePaint.setStrokeCap(Paint.Cap.ROUND);

        futureBodyPaint.setStyle(Paint.Style.STROKE);
        futureBodyPaint.setColor(0x99FFFFFF);
        futureBodyPaint.setStrokeWidth(dp(1.2f));
        futureBodyPaint.setPathEffect(new DashPathEffect(new float[] {dp(4), dp(4)}, 0));

        doneFillPaint.setStyle(Paint.Style.FILL);
        doneFillPaint.setColor(0x99B0BEC5);
        doneStrokePaint.setStyle(Paint.Style.STROKE);
        doneStrokePaint.setColor(0xCC546E7A);
        doneStrokePaint.setStrokeWidth(dp(1.2f));

        currentFillPaint.setStyle(Paint.Style.FILL);
        currentFillPaint.setColor(HIGHLIGHT);
        currentFillPaint.setAlpha(110);
        currentStrokePaint.setStyle(Paint.Style.STROKE);
        currentStrokePaint.setColor(HIGHLIGHT);
        currentStrokePaint.setStrokeWidth(dp(3f));

        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setColor(DONE_GREEN);
        tickPaint.setStrokeWidth(dp(2.5f));
        tickPaint.setStrokeCap(Paint.Cap.ROUND);

        padPaint.setStyle(Paint.Style.FILL);

        segFuturePaint.setStyle(Paint.Style.STROKE);
        segFuturePaint.setColor(0x80FFFFFF);
        segFuturePaint.setStrokeWidth(dp(1.5f));
        segFuturePaint.setStrokeCap(Paint.Cap.ROUND);
        segFuturePaint.setPathEffect(new DashPathEffect(new float[] {dp(5), dp(4)}, 0));
        segDonePaint.setStyle(Paint.Style.STROKE);
        segDonePaint.setColor(DONE_GREEN);
        segDonePaint.setAlpha(170);
        segDonePaint.setStrokeWidth(dp(2.5f));
        segDonePaint.setStrokeCap(Paint.Cap.ROUND);
        segHaloPaint.setStyle(Paint.Style.STROKE);
        segHaloPaint.setColor(0xCC000000);
        segHaloPaint.setStrokeWidth(dp(6.5f));
        segHaloPaint.setStrokeCap(Paint.Cap.ROUND);
        segCurrentPaint.setStyle(Paint.Style.STROKE);
        segCurrentPaint.setColor(HIGHLIGHT);
        segCurrentPaint.setStrokeWidth(dp(4f));
        segCurrentPaint.setStrokeCap(Paint.Cap.ROUND);

        ringHaloPaint.setStyle(Paint.Style.STROKE);
        ringHaloPaint.setColor(0xDD000000);
        ringHaloPaint.setStrokeWidth(dp(5f));
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setColor(HIGHLIGHT);
        ringPaint.setStrokeWidth(dp(2.5f));

        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setFakeBoldText(true);
        chipPaint.setStyle(Paint.Style.FILL);
        chipPaint.setColor(0xE6000000);
        holeLabelPaint.setColor(HIGHLIGHT);
        holeLabelPaint.setFakeBoldText(true);
        holeLabelPaint.setTextSize(dp(12));
    }

    // ------------------------------------------------------------------ public API

    /**
     * Shows a plan: states of every part / route segment and the holes of {@code current} are
     * computed here once, not in {@code onDraw}.
     */
    public void setPlan(@NonNull BoardModel newModel, @NonNull List<AssemblyStep> steps,
            int current) {
        if (model == null || model.boardWidthUnits != newModel.boardWidthUnits
                || model.boardHeightUnits != newModel.boardHeightUnits) {
            needsFit = true;
        }
        model = newModel;
        viewport.setBoard(newModel.boardWidthUnits, newModel.boardHeightUnits);
        applyPalette(newModel.boardType);
        int cols = newModel.boardWidthUnits / newModel.gridStepUnits + 2;
        int rows = newModel.boardHeightUnits / newModel.gridStepUnits + 2;
        if (gridPoints.length < cols * rows * 2) {
            gridPoints = new float[cols * rows * 2];
        }

        Map<Long, Byte> partStates = new HashMap<>();
        Map<Long, Byte> segStates = new HashMap<>();
        AssemblyStep cur = current >= 0 && current < steps.size() ? steps.get(current) : null;
        boolean finalStep = cur != null && cur.kind == AssemblyStep.Kind.FINAL_CHECK;
        for (int i = 0; i < steps.size(); i++) {
            AssemblyStep s = steps.get(i);
            byte state = i == current && !finalStep ? CURRENT
                    : (s.completed || finalStep) ? DONE : FUTURE;
            if (s.kind == AssemblyStep.Kind.COMPONENT) {
                partStates.put(s.componentId, state);
            }
            for (Long id : s.segmentIds) {
                segStates.put(id, state);
            }
        }
        List<BoardPart> parts = newModel.parts;
        partState = new byte[parts.size()];
        for (int i = 0; i < parts.size(); i++) {
            Byte st = partStates.get(parts.get(i).id);
            partState[i] = st != null ? st : (finalStep ? DONE : FUTURE);
        }
        List<RouteSegmentEntity> segs = newModel.routeSegments;
        segState = new byte[segs.size()];
        for (int i = 0; i < segs.size(); i++) {
            Byte st = segStates.get(segs.get(i).id);
            segState[i] = st != null ? st : (finalStep ? DONE : FUTURE);
        }

        int n = cur != null && !finalStep ? cur.holes.size() : 0;
        holeX = new int[n];
        holeY = new int[n];
        holeLabels = new String[n];
        markerHole = -1;
        for (int i = 0; i < n; i++) {
            AssemblyStep.Hole h = cur.holes.get(i);
            holeX[i] = h.xUnits;
            holeY[i] = h.yUnits;
            holeLabels[i] = h.label;
            if (cur.markerHole == h) {
                markerHole = i;
            }
        }
        fitIfReady();
        invalidate();
    }

    public void setBottomView(boolean bottom) {
        viewport.setBottomView(bottom);
        invalidate();
    }

    public boolean isBottomView() {
        return viewport.isBottomView();
    }

    /** Fits the whole board again. */
    public void resetView() {
        needsFit = true;
        fitIfReady();
        invalidate();
    }

    private void fitIfReady() {
        if (needsFit && model != null && getWidth() > 0 && getHeight() > 0) {
            viewport.fit(getWidth(), getHeight(), dp(12));
            needsFit = false;
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        needsFit = true;
        fitIfReady();
    }

    private void applyPalette(@NonNull BoardType type) {
        switch (type) {
            case GREEN_PERFBOARD:
                boardPaint.setColor(BoardCanvasView.GREEN_BOARD);
                gridPadPaint.setColor(BoardCanvasView.GREEN_PAD);
                gridHolePaint.setColor(BoardCanvasView.GREEN_HOLE);
                break;
            case ETCHED_SINGLE:
                boardPaint.setColor(BoardCanvasView.ETCHED_BOARD);
                gridPadPaint.setColor(BoardCanvasView.ETCHED_DOT);
                gridHolePaint.setColor(BoardCanvasView.ETCHED_DOT);
                break;
            case BROWN_PERFBOARD:
            default:
                boardPaint.setColor(BoardCanvasView.BROWN_BOARD);
                gridPadPaint.setColor(BoardCanvasView.BROWN_PAD);
                gridHolePaint.setColor(BoardCanvasView.BROWN_HOLE);
                break;
        }
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        BoardModel m = model;
        if (m == null) {
            return;
        }
        fitIfReady();
        boolean bottom = viewport.isBottomView();

        screenRect(0, 0, m.boardWidthUnits, m.boardHeightUnits);
        canvas.drawRect(rect, boardPaint);
        drawGrid(canvas, m);
        canvas.drawRect(rect, edgePaint);

        // Bodies (current one last).
        List<BoardPart> parts = m.parts;
        int currentPart = -1;
        for (int i = 0; i < parts.size(); i++) {
            BoardPart p = parts.get(i);
            if (!p.placed) {
                continue;
            }
            if (partState[i] == CURRENT) {
                currentPart = i;
                continue;
            }
            drawBody(canvas, p, partState[i], bottom);
        }

        // Routes: the side being looked at is drawn above the bodies.
        drawSegments(canvas, m, false);
        if (currentPart >= 0) {
            drawBody(canvas, parts.get(currentPart), CURRENT, bottom);
        }

        // Pads.
        float padR = Math.max(dp(2f), viewport.toPx(BoardCanvasView.PAD_DIAMETER_UNITS) / 2f);
        padPaint.setColor(bottom ? BoardCanvasView.SOLDER : BoardCanvasView.COPPER);
        for (int i = 0; i < parts.size(); i++) {
            BoardPart p = parts.get(i);
            if (!p.placed) {
                continue;
            }
            for (int k = 0; k < p.pinX.length; k++) {
                canvas.drawCircle(viewport.toScreenX(p.pinX[k]), viewport.toScreenY(p.pinY[k]),
                        padR, padPaint);
            }
        }
        drawSegments(canvas, m, true);

        // Labels and ticks.
        for (int i = 0; i < parts.size(); i++) {
            BoardPart p = parts.get(i);
            if (p.placed) {
                drawLabel(canvas, p, partState[i]);
            }
        }
        drawHoleRings(canvas, padR);
    }

    private void drawGrid(@NonNull Canvas canvas, @NonNull BoardModel m) {
        int step = m.gridStepUnits;
        float stepPx = viewport.toPx(step);
        if (stepPx < 2.5f) {
            return;
        }
        int stride = Math.max(1, (int) Math.ceil(6f / stepPx));
        int edge = BoardCanvasView.PAD_DIAMETER_UNITS / 2;
        int count = 0;
        for (int y = step; y <= m.boardHeightUnits - edge; y += step * stride) {
            float sy = viewport.toScreenY(y);
            for (int x = step; x <= m.boardWidthUnits - edge; x += step * stride) {
                if (count + 2 > gridPoints.length) {
                    break;
                }
                gridPoints[count++] = viewport.toScreenX(x);
                gridPoints[count++] = sy;
            }
        }
        if (count == 0) {
            return;
        }
        if (m.boardType == BoardType.ETCHED_SINGLE) {
            gridPadPaint.setStrokeWidth(Math.max(1.5f, Math.min(dp(2), stepPx * 0.2f)));
            canvas.drawPoints(gridPoints, 0, count, gridPadPaint);
            return;
        }
        gridPadPaint.setStrokeWidth(Math.max(2f,
                viewport.toPx(BoardCanvasView.PAD_DIAMETER_UNITS)));
        canvas.drawPoints(gridPoints, 0, count, gridPadPaint);
        float hole = viewport.toPx(BoardCanvasView.HOLE_DIAMETER_UNITS);
        if (hole >= 1.5f) {
            gridHolePaint.setStrokeWidth(hole);
            canvas.drawPoints(gridPoints, 0, count, gridHolePaint);
        }
    }

    private void drawBody(@NonNull Canvas canvas, @NonNull BoardPart p, byte state,
            boolean bottom) {
        screenRect(p.bounds.leftUnits, p.bounds.topUnits, p.bounds.rightUnits,
                p.bounds.bottomUnits);
        float r = dp(3);
        if (state == CURRENT) {
            rect.inset(-dp(2), -dp(2));
            canvas.drawRoundRect(rect, r, r, currentFillPaint);
            canvas.drawRoundRect(rect, r, r, currentStrokePaint);
        } else if (state == DONE) {
            if (!bottom) {
                canvas.drawRoundRect(rect, r, r, doneFillPaint);
            }
            canvas.drawRoundRect(rect, r, r, doneStrokePaint);
        } else {
            canvas.drawRoundRect(rect, r, r, futureBodyPaint);
        }
    }

    /**
     * Route segments. The pass with {@code front == true} draws the layer of the visible side
     * (jumpers on the top view, bottom wires on the bottom view); the other layer goes behind.
     */
    private void drawSegments(@NonNull Canvas canvas, @NonNull BoardModel m, boolean front) {
        RouteLayer frontLayer = viewport.isBottomView() ? RouteLayer.BOTTOM : RouteLayer.JUMPER;
        List<RouteSegmentEntity> segs = m.routeSegments;
        for (int i = 0; i < segs.size(); i++) {
            RouteSegmentEntity s = segs.get(i);
            boolean isFront = s.layer == frontLayer;
            if (isFront != front) {
                continue;
            }
            float x1 = viewport.toScreenX(s.x1Units);
            float y1 = viewport.toScreenY(s.y1Units);
            float x2 = viewport.toScreenX(s.x2Units);
            float y2 = viewport.toScreenY(s.y2Units);
            byte state = segState[i];
            if (state == CURRENT) {
                canvas.drawLine(x1, y1, x2, y2, segHaloPaint);
                canvas.drawLine(x1, y1, x2, y2, segCurrentPaint);
            } else if (state == DONE) {
                canvas.drawLine(x1, y1, x2, y2, segDonePaint);
            } else {
                canvas.drawLine(x1, y1, x2, y2, segFuturePaint);
            }
        }
    }

    private void drawLabel(@NonNull Canvas canvas, @NonNull BoardPart p, byte state) {
        screenRect(p.bounds.leftUnits, p.bounds.topUnits, p.bounds.rightUnits,
                p.bounds.bottomUnits);
        float minSide = Math.min(rect.width(), rect.height());
        if (state == DONE) {
            float s = Math.max(dp(6), Math.min(dp(9), minSide * 0.35f));
            float cx = rect.right - s * 0.2f;
            float cy = rect.top + s * 0.2f;
            canvas.drawLine(cx - s, cy, cx - s * 0.55f, cy + s * 0.5f, tickPaint);
            canvas.drawLine(cx - s * 0.55f, cy + s * 0.5f, cx + s * 0.25f, cy - s * 0.55f,
                    tickPaint);
        }
        if (state != CURRENT && minSide < dp(12)) {
            return;
        }
        float size = state == CURRENT ? dp(13) : Math.max(dp(9), Math.min(dp(12), minSide * 0.35f));
        labelPaint.setTextSize(size);
        labelPaint.getFontMetrics(fm);
        float cx = rect.centerX();
        float baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f;
        float half = labelPaint.measureText(p.designator) / 2f + dp(4);
        chip.set(cx - half, baseline + fm.ascent - dp(2), cx + half, baseline + fm.descent + dp(2));
        chipPaint.setAlpha(state == FUTURE ? 120 : 220);
        canvas.drawRoundRect(chip, dp(4), dp(4), chipPaint);
        labelPaint.setColor(state == CURRENT ? HIGHLIGHT : Color.WHITE);
        labelPaint.setAlpha(state == FUTURE ? 170 : 255);
        canvas.drawText(p.designator, cx, baseline, labelPaint);
    }

    /** Bright rings on the current step's holes, square on the pin to orient, with labels. */
    private void drawHoleRings(@NonNull Canvas canvas, float padR) {
        float ringR = Math.max(dp(8), padR + dp(4));
        holeLabelPaint.getFontMetrics(fm);
        for (int i = 0; i < holeX.length; i++) {
            float cx = viewport.toScreenX(holeX[i]);
            float cy = viewport.toScreenY(holeY[i]);
            if (i == markerHole) {
                rect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR);
                canvas.drawRect(rect, ringHaloPaint);
                canvas.drawRect(rect, ringPaint);
            } else {
                canvas.drawCircle(cx, cy, ringR, ringHaloPaint);
                canvas.drawCircle(cx, cy, ringR, ringPaint);
            }
            String label = holeLabels[i];
            float w = holeLabelPaint.measureText(label);
            float left = cx + ringR * 0.7f;
            float baseline = cy - ringR * 0.7f;
            if (left + w + dp(6) > getWidth()) {
                left = cx - ringR * 0.7f - w - dp(6);
            }
            if (baseline + fm.ascent - dp(2) < 0) {
                baseline = cy + ringR * 0.7f - fm.ascent;
            }
            chip.set(left, baseline + fm.ascent - dp(2), left + w + dp(6),
                    baseline + fm.descent + dp(2));
            chipPaint.setAlpha(230);
            canvas.drawRoundRect(chip, dp(4), dp(4), chipPaint);
            canvas.drawText(label, left + dp(3), baseline, holeLabelPaint);
        }
    }

    /** Board rectangle (top-view units) to a screen rectangle in {@link #rect}. */
    private void screenRect(int l, int t, int r, int b) {
        float x1 = viewport.toScreenX(l);
        float x2 = viewport.toScreenX(r);
        rect.set(Math.min(x1, x2), viewport.toScreenY(t), Math.max(x1, x2), viewport.toScreenY(b));
    }

    // ------------------------------------------------------------------ touch

    @Override
    public boolean onTouchEvent(@NonNull MotionEvent event) {
        if (model == null) {
            return false;
        }
        scaleDetector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = event.getX();
                lastY = event.getY();
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP:
                int keep = event.getActionMasked() == MotionEvent.ACTION_POINTER_UP
                        && event.getActionIndex() == 0 ? 1 : 0;
                if (keep < event.getPointerCount()) {
                    lastX = event.getX(keep);
                    lastY = event.getY(keep);
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!scaleDetector.isInProgress() && event.getPointerCount() == 1) {
                    viewport.panBy(event.getX() - lastX, event.getY() - lastY);
                    invalidate();
                }
                lastX = event.getX();
                lastY = event.getY();
                return true;
            case MotionEvent.ACTION_UP:
                performClick();
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private float dp(float v) {
        return v * density;
    }
}
