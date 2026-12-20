package com.sic.proto.ui.board;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

public class BoardViewportTest {

    private static final float EPS = 1e-3f;
    private BoardViewport vp;

    @Before
    public void setUp() {
        vp = new BoardViewport();
        vp.setBoard(7000, 9000); // 70 × 90 mm
        vp.fit(700, 900, 0);    // exactly 0.1 px per unit, no offset
    }

    @Test
    public void fitCentersBoardAndKeepsAspect() {
        assertEquals(0.1f, vp.getScale(), EPS);
        assertEquals(0f, vp.toScreenX(0), EPS);
        assertEquals(700f, vp.toScreenX(7000), EPS);

        BoardViewport wide = new BoardViewport();
        wide.setBoard(7000, 9000);
        wide.fit(1000, 900, 0);
        assertEquals(0.1f, wide.getScale(), EPS);
        assertEquals(150f, wide.toScreenX(0), EPS); // (1000 - 700) / 2
    }

    @Test
    public void topViewRoundTrip() {
        assertEquals(254f, vp.toScreenX(2540), EPS);
        assertEquals(50.8f, vp.toScreenY(508), EPS);
        assertEquals(2540f, vp.toBoardX(vp.toScreenX(2540)), 0.01f);
        assertEquals(508f, vp.toBoardY(vp.toScreenY(508)), 0.01f);
    }

    @Test
    public void bottomViewMirrorsXOnlyAdr005() {
        vp.setBottomView(true);
        // x_display = boardWidth - x_top, y unchanged
        assertEquals(7000f - 1000f, vp.displayX(1000), EPS);
        assertEquals(600f, vp.toScreenX(1000), EPS);
        assertEquals(700f, vp.toScreenX(0), EPS);
        assertEquals(0f, vp.toScreenX(7000), EPS);
        assertEquals(50.8f, vp.toScreenY(508), EPS);
        // inverse undoes the mirror
        assertEquals(1000f, vp.toBoardX(600), 0.01f);
        assertEquals(1234f, vp.toBoardX(vp.toScreenX(1234)), 0.01f);
    }

    @Test
    public void zoomKeepsFocusPointAndIsClamped() {
        float boardX = vp.toBoardX(350);
        float boardY = vp.toBoardY(450);
        vp.zoomBy(2f, 350, 450);
        assertEquals(0.2f, vp.getScale(), EPS);
        assertEquals(boardX, vp.toBoardX(350), 0.01f);
        assertEquals(boardY, vp.toBoardY(450), 0.01f);

        vp.zoomBy(1000f, 0, 0);
        assertEquals(BoardViewport.MAX_SCALE, vp.getScale(), EPS);
        vp.zoomBy(0.0001f, 0, 0);
        assertEquals(0.1f * BoardViewport.MIN_ZOOM_OF_FIT, vp.getScale(), EPS);
    }

    @Test
    public void panMovesScreenPositionInBothViews() {
        vp.panBy(10, -5);
        assertEquals(10f, vp.toScreenX(0), EPS);
        assertEquals(-5f, vp.toScreenY(0), EPS);
        vp.setBottomView(true);
        assertEquals(10f, vp.toScreenX(7000), EPS);
    }

    @Test
    public void snapToGridRoundsToNearestNode() {
        assertEquals(254, BoardViewport.snapToGrid(300f, 254));
        assertEquals(508, BoardViewport.snapToGrid(400f, 254));
        assertEquals(0, BoardViewport.snapToGrid(126f, 254));
        assertEquals(127, BoardViewport.snapToGrid(100f, 127));
        assertTrue(BoardViewport.snapToGrid(-100f, 254) <= 0);
    }
}
