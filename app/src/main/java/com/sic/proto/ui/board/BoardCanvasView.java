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
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;
import com.sic.proto.R;
import com.sic.proto.data.entity.RouteSegmentEntity;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.IntRect;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.RouteLayer;
import com.sic.proto.domain.export.SolderMapGrid;

import java.util.List;

/**
 * Interactive 2D board view: board and grid, parts, air wires, selection, drag with grid snapping,
 * pan and pinch-zoom, top or mirrored bottom view (ADR-005).
 *
 * <p>All {@link Paint} and {@link RectF} objects are fields; {@link #onDraw} allocates nothing.
 * Labels are drawn in normal orientation at mirrored positions, so they stay readable.
 */
public class BoardCanvasView extends View {

    /** Callbacks to the editor screen. */
    public interface Listener {
        void onSelectionChanged(@Nullable BoardPart part);

        /** A drag finished at a new position (already snapped and inside the board). */
        void onPartMoved(@NonNull BoardPart part);

        /** Overlaps or air-wire length changed during a drag. */
        void onMetricsChanged();
    }

    // Board palette per BoardType (fixed colours imitate the real material).
    static final int BROWN_BOARD = 0xFFB07A45;
    static final int BROWN_PAD = 0xFFD9964A;
    static final int BROWN_HOLE = 0xFF3B2A1A;
    static final int GREEN_BOARD = 0xFF2E7D4F;
    static final int GREEN_PAD = 0xFFD8DCCB;
    static final int GREEN_HOLE = 0xFF1B2A21;
    static final int ETCHED_BOARD = 0xFFEDE3C8;
    static final int ETCHED_DOT = 0xFFC9BA92;
    static final int COPPER = 0xFFC8813A;
    static final int SOLDER = 0xFFF1F1F1;
    static final int OUTLINE = 0xFF263238;

    static final int PAD_DIAMETER_UNITS = SolderMapGrid.PAD_DIAMETER_UNITS;
    static final int HOLE_DIAMETER_UNITS = 90;

    private final BoardViewport viewport = new BoardViewport();
    private final float density;

    private final Paint boardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boardEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridHolePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyDashedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint overlapFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint overlapStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selectionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint padPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint padOutlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint padHolePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lockStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wireHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wirePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint routeBottomPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint routeJumperHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint routeJumperPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF lockRect = new RectF();
    private final Paint.FontMetrics fontMetrics = new Paint.FontMetrics();

    private float[] gridPoints = new float[0];

    private final ScaleGestureDetector scaleDetector;
    private final float touchSlop;

    @Nullable
    private BoardModel model;
    @Nullable
    private Listener listener;
    private long selectedId = -1L;
    private boolean needsFit = true;
    @NonNull
    private String hintNoParts = "";
    @NonNull
    private String hintNothingPlaced = "";

    // Touch state
    private static final int MODE_NONE = 0;
    private static final int MODE_PAN = 1;
    private static final int MODE_DRAG = 2;
    private static final int MODE_SCALE = 3;
    private int mode = MODE_NONE;
    private float downX;
    private float downY;
    private float lastX;
    private float lastY;
    private boolean moved;
    @Nullable
    private BoardPart dragPart;
    private int dragOrigX;
    private int dragOrigY;
    private float grabDx;
    private float grabDy;

    public BoardCanvasView(Context context) {
        this(context, null);
    }

    public BoardCanvasView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(@NonNull ScaleGestureDetector detector) {
                        viewport.zoomBy(detector.getScaleFactor(),
                                detector.getFocusX(), detector.getFocusY());
                        invalidate();
                        return true;
                    }
                });
        initPaints(context);
        hintNoParts = context.getString(R.string.board_hint_no_parts);
        hintNothingPlaced = context.getString(R.string.board_hint_nothing_placed);
        setContentDescription(context.getString(R.string.board_canvas_description));
    }

    private void initPaints(Context context) {
        int primary = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary,
                Color.rgb(46, 125, 79));
        int error = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorError,
                Color.RED);
        int onSurface = MaterialColors.getColor(context,
                com.google.android.material.R.attr.colorOnSurfaceVariant, Color.DKGRAY);

        boardEdgePaint.setStyle(Paint.Style.STROKE);
        boardEdgePaint.setColor(OUTLINE);
        boardEdgePaint.setStrokeWidth(dp(1.5f));

        gridPadPaint.setStyle(Paint.Style.STROKE);
        gridPadPaint.setStrokeCap(Paint.Cap.ROUND);
        gridHolePaint.setStyle(Paint.Style.STROKE);
        gridHolePaint.setStrokeCap(Paint.Cap.ROUND);

        bodyFillPaint.setStyle(Paint.Style.FILL);
        bodyFillPaint.setColor(0xE6F5F5F0);
        bodyStrokePaint.setStyle(Paint.Style.STROKE);
        bodyStrokePaint.setColor(OUTLINE);
        bodyStrokePaint.setStrokeWidth(dp(1.5f));

        bodyDashedPaint.setStyle(Paint.Style.STROKE);
        bodyDashedPaint.setColor(0xB3FFFFFF);
        bodyDashedPaint.setStrokeWidth(dp(1.5f));
        bodyDashedPaint.setPathEffect(new DashPathEffect(new float[] {dp(5), dp(4)}, 0));

        overlapFillPaint.setStyle(Paint.Style.FILL);
        overlapFillPaint.setColor(error);
        overlapFillPaint.setAlpha(90);
        overlapStrokePaint.setStyle(Paint.Style.STROKE);
        overlapStrokePaint.setColor(error);
        overlapStrokePaint.setStrokeWidth(dp(2));

        selectionPaint.setStyle(Paint.Style.STROKE);
        selectionPaint.setColor(primary);
        selectionPaint.setStrokeWidth(dp(3));

        padPaint.setStyle(Paint.Style.FILL);
        padOutlinePaint.setStyle(Paint.Style.STROKE);
        padOutlinePaint.setColor(OUTLINE);
        padOutlinePaint.setStrokeWidth(dp(1));
        padHolePaint.setStyle(Paint.Style.FILL);
        padHolePaint.setColor(0xFF202020);

        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setFakeBoldText(true);
        valuePaint.setTextAlign(Paint.Align.CENTER);
        labelBgPaint.setStyle(Paint.Style.FILL);
        labelBgPaint.setColor(0xCC000000);

        lockPaint.setStyle(Paint.Style.FILL);
        lockPaint.setColor(0xFFFFB300);
        lockStrokePaint.setStyle(Paint.Style.STROKE);
        lockStrokePaint.setColor(OUTLINE);
        lockStrokePaint.setStrokeWidth(dp(1.5f));

        wireHaloPaint.setStyle(Paint.Style.STROKE);
        wireHaloPaint.setColor(0x66000000);
        wireHaloPaint.setStrokeWidth(dp(3.5f));
        wireHaloPaint.setStrokeCap(Paint.Cap.ROUND);
        wirePaint.setStyle(Paint.Style.STROKE);
        wirePaint.setStrokeWidth(dp(1.75f));
        wirePaint.setStrokeCap(Paint.Cap.ROUND);

        routeBottomPaint.setStyle(Paint.Style.STROKE);
        routeBottomPaint.setStrokeCap(Paint.Cap.ROUND);
        routeBottomPaint.setStrokeJoin(Paint.Join.ROUND);

        routeJumperHaloPaint.setStyle(Paint.Style.STROKE);
        routeJumperHaloPaint.setColor(0x99000000);
        routeJumperHaloPaint.setStrokeWidth(dp(4.5f));
        routeJumperHaloPaint.setStrokeCap(Paint.Cap.ROUND);

        routeJumperPaint.setStyle(Paint.Style.STROKE);
        routeJumperPaint.setColor(0xFFFF6D00);
        routeJumperPaint.setStrokeWidth(dp(2.5f));
        routeJumperPaint.setStrokeCap(Paint.Cap.ROUND);
        routeJumperPaint.setPathEffect(new DashPathEffect(new float[] {dp(7), dp(4)}, 0));

        hintPaint.setTextAlign(Paint.Align.CENTER);
        hintPaint.setColor(onSurface);
        hintPaint.setTextSize(dp(15));
    }

    // ------------------------------------------------------------------ public API

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    /** Shows a model. The camera is kept unless the board size changed. */
    public void setModel(@Nullable BoardModel newModel) {
        BoardModel old = model;
        model = newModel;
        if (newModel != null) {
            if (old == null || old.boardWidthUnits != newModel.boardWidthUnits
                    || old.boardHeightUnits != newModel.boardHeightUnits) {
                needsFit = true;
            }
            viewport.setBoard(newModel.boardWidthUnits, newModel.boardHeightUnits);
            int cols = newModel.boardWidthUnits / newModel.gridStepUnits + 2;
            int rows = newModel.boardHeightUnits / newModel.gridStepUnits + 2;
            int needed = cols * rows * 2;
            if (gridPoints.length < needed) {
                gridPoints = new float[needed];
            }
            applyBoardPalette(newModel.boardType);
            if (newModel.find(selectedId) == null || !newModel.find(selectedId).placed) {
                selectedId = -1L;
            }
            fitIfReady();
        }
        mode = MODE_NONE;
        dragPart = null;
        invalidate();
    }

    public void setBottomView(boolean bottom) {
        viewport.setBottomView(bottom);
        invalidate();
    }

    public void setSelectedId(long id) {
        selectedId = id;
        invalidate();
    }

    public long getSelectedId() {
        return selectedId;
    }

    /** Fit the whole board on screen. */
    public void resetView() {
        needsFit = true;
        fitIfReady();
        invalidate();
    }

    @NonNull
    BoardViewport getViewport() {
        return viewport;
    }

    private void fitIfReady() {
        if (needsFit && model != null && getWidth() > 0 && getHeight() > 0) {
            viewport.fit(getWidth(), getHeight(), dp(16));
            needsFit = false;
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        needsFit = true;
        fitIfReady();
    }

    private void applyBoardPalette(@NonNull BoardType type) {
        switch (type) {
            case GREEN_PERFBOARD:
                boardPaint.setColor(GREEN_BOARD);
                gridPadPaint.setColor(GREEN_PAD);
                gridHolePaint.setColor(GREEN_HOLE);
                break;
            case ETCHED_SINGLE:
                boardPaint.setColor(ETCHED_BOARD);
                gridPadPaint.setColor(ETCHED_DOT);
                gridHolePaint.setColor(ETCHED_DOT);
                break;
            case BROWN_PERFBOARD:
            default:
                boardPaint.setColor(BROWN_BOARD);
                gridPadPaint.setColor(BROWN_PAD);
                gridHolePaint.setColor(BROWN_HOLE);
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

        // Board
        screenRect(0, 0, m.boardWidthUnits, m.boardHeightUnits, rect);
        canvas.drawRect(rect, boardPaint);
        drawGrid(canvas, m);
        canvas.drawRect(rect, boardEdgePaint);

        boolean hasRoutes = m.hasRoutes();
        if (hasRoutes && !bottom) {
            // Top view: subtle bottom traces underneath component bodies.
            drawRouteLayer(canvas, m, RouteLayer.BOTTOM, false);
        } else if (hasRoutes) {
            // Bottom view: subtle top jumpers underneath dashed bodies.
            drawRouteLayer(canvas, m, RouteLayer.JUMPER, true);
        }

        // Parts: selected one last so it stays on top.
        List<BoardPart> parts = m.parts;
        BoardPart selected = null;
        int placed = 0;
        for (int i = 0; i < parts.size(); i++) {
            BoardPart p = parts.get(i);
            if (!p.placed) {
                continue;
            }
            placed++;
            if (p.id == selectedId) {
                selected = p;
                continue;
            }
            drawPartBody(canvas, p, bottom);
        }
        if (selected != null) {
            drawPartBody(canvas, selected, bottom);
        }

        if (hasRoutes) {
            if (bottom) {
                // Bottom view: bright copper/colored bottom traces on top.
                drawRouteLayer(canvas, m, RouteLayer.BOTTOM, true);
            } else {
                // Top view: crisp dashed jumpers on top of components.
                drawRouteLayer(canvas, m, RouteLayer.JUMPER, false);
            }
        } else {
            drawRatsnest(canvas, m);
        }

        for (int i = 0; i < parts.size(); i++) {
            BoardPart p = parts.get(i);
            if (p.placed) {
                drawPads(canvas, p, bottom);
            }
        }
        for (int i = 0; i < parts.size(); i++) {
            BoardPart p = parts.get(i);
            if (p.placed) {
                drawLabelAndLock(canvas, p, bottom);
            }
        }
        if (selected != null) {
            screenRect(selected.bounds, rect);
            rect.inset(-dp(4), -dp(4));
            canvas.drawRoundRect(rect, dp(4), dp(4), selectionPaint);
        }

        if (placed == 0) {
            String hint = m.parts.isEmpty() ? hintNoParts : hintNothingPlaced;
            screenRect(0, 0, m.boardWidthUnits, m.boardHeightUnits, rect);
            hintPaint.setColor(m.boardType == BoardType.ETCHED_SINGLE ? OUTLINE : Color.WHITE);
            canvas.drawText(hint, rect.centerX(), rect.centerY(), hintPaint);
        }
    }

    private void drawGrid(@NonNull Canvas canvas, @NonNull BoardModel m) {
        int step = m.gridStepUnits;
        float stepPx = viewport.toPx(step);
        if (stepPx < 2.5f) {
            return;
        }
        // Thin the grid out when zoomed far away (keeps ≥ 6 px between drawn nodes).
        int stride = Math.max(1, (int) Math.ceil(6f / stepPx));
        boolean etched = m.boardType == BoardType.ETCHED_SINGLE;

        int width = getWidth();
        int height = getHeight();
        // Holes strictly inside the outline: first row/column one step in, and never closer to
        // an edge than a pad radius, so no half pads stick out of the board.
        int edge = PAD_DIAMETER_UNITS / 2;
        int maxX = m.boardWidthUnits - edge;
        int maxY = m.boardHeightUnits - edge;
        int count = 0;
        for (int y = step; y <= maxY; y += step * stride) {
            float sy = viewport.toScreenY(y);
            if (sy < -stepPx || sy > height + stepPx) {
                continue;
            }
            for (int x = step; x <= maxX; x += step * stride) {
                float sx = viewport.toScreenX(x);
                if (sx < -stepPx || sx > width + stepPx || count + 2 > gridPoints.length) {
                    continue;
                }
                gridPoints[count++] = sx;
                gridPoints[count++] = sy;
            }
        }
        if (count == 0) {
            return;
        }
        if (etched) {
            gridPadPaint.setStrokeWidth(Math.max(1.5f, Math.min(dp(2), stepPx * 0.2f)));
            canvas.drawPoints(gridPoints, 0, count, gridPadPaint);
            return;
        }
        float pad = viewport.toPx(PAD_DIAMETER_UNITS);
        float hole = viewport.toPx(HOLE_DIAMETER_UNITS);
        gridPadPaint.setStrokeWidth(Math.max(2f, pad));
        canvas.drawPoints(gridPoints, 0, count, gridPadPaint);
        if (hole >= 1.5f) {
            gridHolePaint.setStrokeWidth(hole);
            canvas.drawPoints(gridPoints, 0, count, gridHolePaint);
        }
    }

    private void drawPartBody(@NonNull Canvas canvas, @NonNull BoardPart p, boolean bottom) {
        screenRect(p.bounds, rect);
        float r = dp(3);
        if (bottom) {
            canvas.drawRoundRect(rect, r, r, bodyDashedPaint);
        } else {
            canvas.drawRoundRect(rect, r, r, bodyFillPaint);
            canvas.drawRoundRect(rect, r, r, bodyStrokePaint);
        }
        if (p.overlapping) {
            canvas.drawRoundRect(rect, r, r, overlapFillPaint);
            canvas.drawRoundRect(rect, r, r, overlapStrokePaint);
        }
    }

    private void drawPads(@NonNull Canvas canvas, @NonNull BoardPart p, boolean bottom) {
        float padR = Math.max(dp(2.5f), viewport.toPx(PAD_DIAMETER_UNITS) / 2f);
        float holeR = viewport.toPx(HOLE_DIAMETER_UNITS) / 2f;
        padPaint.setColor(bottom ? SOLDER : COPPER);
        for (int i = 0; i < p.pinX.length; i++) {
            float cx = viewport.toScreenX(p.pinX[i]);
            float cy = viewport.toScreenY(p.pinY[i]);
            if (i == p.markerPin) {
                rect.set(cx - padR, cy - padR, cx + padR, cy + padR);
                canvas.drawRect(rect, padPaint);
                canvas.drawRect(rect, padOutlinePaint);
            } else {
                canvas.drawCircle(cx, cy, padR, padPaint);
                canvas.drawCircle(cx, cy, padR, padOutlinePaint);
            }
            if (holeR >= 1.5f) {
                canvas.drawCircle(cx, cy, holeR, padHolePaint);
            }
        }
    }

    private void drawLabelAndLock(@NonNull Canvas canvas, @NonNull BoardPart p, boolean bottom) {
        screenRect(p.bounds, rect);
        float minSide = Math.min(rect.width(), rect.height());
        if (minSide >= dp(10)) {
            float size = clamp(minSide * 0.38f, dp(9), dp(16));
            labelPaint.setTextSize(size);
            labelPaint.getFontMetrics(fontMetrics);
            float cx = rect.centerX();
            boolean showValue = !p.valueLabel.isEmpty() && rect.height() >= size * 3f
                    && rect.width() >= size * 3f;
            float baseline = rect.centerY() - (fontMetrics.ascent + fontMetrics.descent) / 2f
                    - (showValue ? size * 0.55f : 0f);
            if (bottom) {
                // Unmirrored label on a dark chip so it reads on any board colour.
                float half = labelPaint.measureText(p.designator) / 2f + dp(4);
                lockRect.set(cx - half, baseline + fontMetrics.ascent - dp(2),
                        cx + half, baseline + fontMetrics.descent + dp(2));
                canvas.drawRoundRect(lockRect, dp(4), dp(4), labelBgPaint);
                labelPaint.setColor(Color.WHITE);
            } else {
                labelPaint.setColor(OUTLINE);
            }
            canvas.drawText(p.designator, cx, baseline, labelPaint);
            if (showValue && !bottom) {
                valuePaint.setTextSize(size * 0.8f);
                valuePaint.setColor(OUTLINE);
                canvas.drawText(p.valueLabel, cx, baseline + size * 1.15f, valuePaint);
            }
        }
        if (p.locked) {
            drawLock(canvas, rect.right - dp(2), rect.top + dp(2));
        }
    }

    /** Small padlock with its top-right corner at (right, top). */
    private void drawLock(@NonNull Canvas canvas, float right, float top) {
        float w = dp(11);
        float h = dp(8);
        float shackle = dp(4.5f);
        float left = right - w;
        float bodyTop = top + shackle;
        lockRect.set(left + w * 0.2f, top, right - w * 0.2f, bodyTop + shackle);
        canvas.drawArc(lockRect, 180, 180, false, lockStrokePaint);
        lockRect.set(left, bodyTop, right, bodyTop + h);
        canvas.drawRoundRect(lockRect, dp(1.5f), dp(1.5f), lockPaint);
        canvas.drawRoundRect(lockRect, dp(1.5f), dp(1.5f), lockStrokePaint);
    }

    private void drawRouteLayer(
            @NonNull Canvas canvas,
            @NonNull BoardModel m,
            @NonNull RouteLayer layer,
            boolean bottomView) {
        List<RouteSegmentEntity> segs = m.routeSegments;
        boolean isJumper = layer == RouteLayer.JUMPER;
        int alpha = isJumper ? (bottomView ? 110 : 245) : (bottomView ? 235 : 115);

        for (int i = 0; i < segs.size(); i++) {
            RouteSegmentEntity seg = segs.get(i);
            if (seg.layer != layer) {
                continue;
            }
            float x1 = viewport.toScreenX(seg.x1Units);
            float y1 = viewport.toScreenY(seg.y1Units);
            float x2 = viewport.toScreenX(seg.x2Units);
            float y2 = viewport.toScreenY(seg.y2Units);

            if (isJumper) {
                routeJumperHaloPaint.setAlpha(bottomView ? 50 : 150);
                canvas.drawLine(x1, y1, x2, y2, routeJumperHaloPaint);
                routeJumperPaint.setAlpha(alpha);
                canvas.drawLine(x1, y1, x2, y2, routeJumperPaint);
            } else {
                float strokePx = Math.max(dp(2.25f), viewport.toPx(Math.max(40, seg.widthUnits)));
                routeBottomPaint.setStrokeWidth(strokePx + dp(1.5f));
                routeBottomPaint.setColor(0xFF1A1A1A);
                routeBottomPaint.setAlpha(bottomView ? 140 : 50);
                canvas.drawLine(x1, y1, x2, y2, routeBottomPaint);

                routeBottomPaint.setStrokeWidth(strokePx);
                routeBottomPaint.setColor(netColor(m.netTypeFor(seg.netId)));
                routeBottomPaint.setAlpha(alpha);
                canvas.drawLine(x1, y1, x2, y2, routeBottomPaint);
            }
        }
    }

    private void drawRatsnest(@NonNull Canvas canvas, @NonNull BoardModel m) {
        List<RatsnestBuilder.Edge> edges = m.getRatsnest().edges;
        for (int i = 0; i < edges.size(); i++) {
            RatsnestBuilder.Edge e = edges.get(i);
            float x1 = viewport.toScreenX(e.a.xUnits);
            float y1 = viewport.toScreenY(e.a.yUnits);
            float x2 = viewport.toScreenX(e.b.xUnits);
            float y2 = viewport.toScreenY(e.b.yUnits);
            canvas.drawLine(x1, y1, x2, y2, wireHaloPaint);
            wirePaint.setColor(netColor(e.type));
            canvas.drawLine(x1, y1, x2, y2, wirePaint);
        }
    }

    /** Air-wire colour per net type. */
    static int netColor(@NonNull NetType type) {
        switch (type) {
            case POWER:
                return 0xFFE53935;
            case GND:
                return 0xFF42A5F5;
            case HIGH_CURRENT:
                return 0xFFFF9800;
            case SENSITIVE:
                return 0xFFBA68C8;
            case SIGNAL:
            default:
                return 0xFF9CCC65;
        }
    }

    private void screenRect(@NonNull IntRect r, @NonNull RectF out) {
        screenRect(r.leftUnits, r.topUnits, r.rightUnits, r.bottomUnits, out);
    }

    /** Board rectangle (top-view units) to a screen rectangle, mirrored on the bottom view. */
    private void screenRect(int l, int t, int r, int b, @NonNull RectF out) {
        float x1 = viewport.toScreenX(l);
        float x2 = viewport.toScreenX(r);
        out.set(Math.min(x1, x2), viewport.toScreenY(t), Math.max(x1, x2), viewport.toScreenY(b));
    }

    // ------------------------------------------------------------------ touch

    @Override
    public boolean onTouchEvent(@NonNull MotionEvent event) {
        BoardModel m = model;
        if (m == null) {
            return false;
        }
        scaleDetector.onTouchEvent(event);
        float x = event.getX();
        float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                getParent().requestDisallowInterceptTouchEvent(true);
                downX = lastX = x;
                downY = lastY = y;
                moved = false;
                BoardPart hit = hitTest(m, x, y);
                if (hit != null) {
                    select(hit);
                    if (!hit.locked) {
                        mode = MODE_DRAG;
                        dragPart = hit;
                        dragOrigX = hit.xUnits;
                        dragOrigY = hit.yUnits;
                        grabDx = viewport.toBoardX(x) - hit.xUnits;
                        grabDy = viewport.toBoardY(y) - hit.yUnits;
                    } else {
                        mode = MODE_PAN;
                    }
                } else {
                    mode = MODE_PAN;
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
                cancelDrag(m);
                mode = MODE_SCALE;
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (mode == MODE_SCALE || scaleDetector.isInProgress()) {
                    return true;
                }
                if (!moved && Math.hypot(x - downX, y - downY) > touchSlop) {
                    moved = true;
                }
                if (moved) {
                    if (mode == MODE_DRAG && dragPart != null) {
                        dragTo(m, dragPart, x, y);
                    } else if (mode == MODE_PAN) {
                        viewport.panBy(x - lastX, y - lastY);
                        invalidate();
                    }
                }
                lastX = x;
                lastY = y;
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (mode == MODE_DRAG && dragPart != null) {
                    BoardPart p = dragPart;
                    if ((p.xUnits != dragOrigX || p.yUnits != dragOrigY) && listener != null) {
                        listener.onPartMoved(p);
                    }
                } else if (mode == MODE_PAN && !moved && hitTest(m, x, y) == null) {
                    select(null);
                }
                if (!moved) {
                    performClick();
                }
                mode = MODE_NONE;
                dragPart = null;
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                cancelDrag(m);
                mode = MODE_NONE;
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private void dragTo(@NonNull BoardModel m, @NonNull BoardPart p, float sx, float sy) {
        int step = m.gridStepUnits;
        int tx = BoardViewport.snapToGrid(viewport.toBoardX(sx) - grabDx, step);
        int ty = BoardViewport.snapToGrid(viewport.toBoardY(sy) - grabDy, step);
        int[] clamped = p.shape.clampToBoard(tx, ty, p.rotationDeg,
                m.boardWidthUnits, m.boardHeightUnits, step);
        if (clamped == null || (clamped[0] == p.xUnits && clamped[1] == p.yUnits)) {
            return;
        }
        p.xUnits = clamped[0];
        p.yUnits = clamped[1];
        p.recompute();
        m.refreshDerived();
        if (listener != null) {
            listener.onMetricsChanged();
        }
        invalidate();
    }

    private void cancelDrag(@NonNull BoardModel m) {
        if (mode == MODE_DRAG && dragPart != null
                && (dragPart.xUnits != dragOrigX || dragPart.yUnits != dragOrigY)) {
            dragPart.xUnits = dragOrigX;
            dragPart.yUnits = dragOrigY;
            dragPart.recompute();
            m.refreshDerived();
            if (listener != null) {
                listener.onMetricsChanged();
            }
            invalidate();
        }
        dragPart = null;
    }

    private void select(@Nullable BoardPart part) {
        long id = part != null ? part.id : -1L;
        if (id != selectedId) {
            selectedId = id;
            invalidate();
        }
        if (listener != null) {
            listener.onSelectionChanged(part);
        }
    }

    @Nullable
    private BoardPart hitTest(@NonNull BoardModel m, float sx, float sy) {
        float bx = viewport.toBoardX(sx);
        float by = viewport.toBoardY(sy);
        float slop = dp(8) / viewport.getScale();
        // Selected part first (drawn on top), then the rest from the top of the list.
        BoardPart selected = m.find(selectedId);
        if (selected != null && selected.placed && contains(selected.bounds, bx, by, slop)) {
            return selected;
        }
        for (int i = m.parts.size() - 1; i >= 0; i--) {
            BoardPart p = m.parts.get(i);
            if (p.placed && contains(p.bounds, bx, by, slop)) {
                return p;
            }
        }
        return null;
    }

    private static boolean contains(@NonNull IntRect r, float x, float y, float slop) {
        return x >= r.leftUnits - slop && x <= r.rightUnits + slop
                && y >= r.topUnits - slop && y <= r.bottomUnits + slop;
    }

    private float dp(float v) {
        return v * density;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
