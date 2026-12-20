package com.sic.proto.ui.board;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.NetType;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class RatsnestBuilderTest {

    private static RatsnestBuilder.NetPoints net(long id, IntPoint... points) {
        return new RatsnestBuilder.NetPoints(id, NetType.SIGNAL, Arrays.asList(points));
    }

    @Test
    public void emptyAndSinglePinNetsHaveNoEdges() {
        assertTrue(RatsnestBuilder.build(Collections.emptyList()).edges.isEmpty());
        RatsnestBuilder.Result r = RatsnestBuilder.build(Arrays.asList(
                net(1), net(2, new IntPoint(0, 0))));
        assertTrue(r.edges.isEmpty());
        assertEquals(0, r.totalLengthUnits, 0);
    }

    @Test
    public void twoPinsMakeOneEdge() {
        RatsnestBuilder.Result r = RatsnestBuilder.build(Collections.singletonList(
                net(7, new IntPoint(0, 0), new IntPoint(300, 400))));
        assertEquals(1, r.edges.size());
        assertEquals(7, r.edges.get(0).netId);
        assertEquals(500, r.totalLengthUnits, 1e-9);
        assertEquals(5.0, r.totalLengthMm(), 1e-9);
    }

    @Test
    public void threePinsUseMinimumSpanningTreeNotAChain() {
        // A(0,0) — B(1000,0) — C(1000,100): MST = AB + BC = 1100, never AC (≈1005) + AB.
        IntPoint a = new IntPoint(0, 0);
        IntPoint b = new IntPoint(1000, 0);
        IntPoint c = new IntPoint(1000, 100);
        RatsnestBuilder.Result r = RatsnestBuilder.build(Collections.singletonList(net(1, a, c, b)));
        assertEquals(2, r.edges.size());
        assertEquals(1100, r.totalLengthUnits, 1e-9);
    }

    @Test
    public void manyPinsGiveNMinusOneEdgesConnectingAll() {
        List<IntPoint> pts = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            pts.add(new IntPoint(i * 254, (i % 2) * 254));
        }
        RatsnestBuilder.Result r = RatsnestBuilder.build(Collections.singletonList(
                new RatsnestBuilder.NetPoints(3, NetType.GND, pts)));
        assertEquals(5, r.edges.size());
        Set<IntPoint> touched = new HashSet<>();
        for (RatsnestBuilder.Edge e : r.edges) {
            touched.add(e.a);
            touched.add(e.b);
            assertEquals(NetType.GND, e.type);
        }
        assertEquals(6, touched.size());
    }

    @Test
    public void totalSumsAllNets() {
        RatsnestBuilder.Result r = RatsnestBuilder.build(Arrays.asList(
                net(1, new IntPoint(0, 0), new IntPoint(254, 0)),
                net(2, new IntPoint(0, 0), new IntPoint(0, 508))));
        assertEquals(2, r.edges.size());
        assertEquals(762, r.totalLengthUnits, 1e-9);
    }
}
