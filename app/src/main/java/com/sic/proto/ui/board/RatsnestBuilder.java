package com.sic.proto.ui.board;

import androidx.annotation.NonNull;

import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.NetType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Builds "air wires" (ratsnest): for every net, a minimum spanning tree over its placed pins by
 * Euclidean distance (Prim, O(n²) per net), plus the total estimated connection length.
 * Pure Java.
 */
public final class RatsnestBuilder {

    /** Placed pin positions of one net. */
    public static final class NetPoints {
        public final long netId;
        @NonNull
        public final NetType type;
        @NonNull
        public final List<IntPoint> points;

        public NetPoints(long netId, @NonNull NetType type, @NonNull List<IntPoint> points) {
            this.netId = netId;
            this.type = type;
            this.points = points;
        }
    }

    /** One air wire between two pins of the same net. */
    public static final class Edge {
        public final long netId;
        @NonNull
        public final NetType type;
        @NonNull
        public final IntPoint a;
        @NonNull
        public final IntPoint b;

        Edge(long netId, @NonNull NetType type, @NonNull IntPoint a, @NonNull IntPoint b) {
            this.netId = netId;
            this.type = type;
            this.a = a;
            this.b = b;
        }

        public double lengthUnits() {
            return distance(a, b);
        }
    }

    /** All edges and their total length. */
    public static final class Result {
        @NonNull
        public final List<Edge> edges;
        public final double totalLengthUnits;

        Result(@NonNull List<Edge> edges, double totalLengthUnits) {
            this.edges = Collections.unmodifiableList(edges);
            this.totalLengthUnits = totalLengthUnits;
        }

        public double totalLengthMm() {
            return totalLengthUnits / 100.0;
        }
    }

    private RatsnestBuilder() {
    }

    @NonNull
    public static Result build(@NonNull List<NetPoints> nets) {
        List<Edge> edges = new ArrayList<>();
        double total = 0;
        for (NetPoints net : nets) {
            List<IntPoint> pts = net.points;
            int n = pts.size();
            if (n < 2) {
                continue;
            }
            boolean[] inTree = new boolean[n];
            double[] best = new double[n];
            int[] parent = new int[n];
            for (int i = 0; i < n; i++) {
                best[i] = Double.POSITIVE_INFINITY;
                parent[i] = -1;
            }
            best[0] = 0;
            for (int iter = 0; iter < n; iter++) {
                int u = -1;
                for (int i = 0; i < n; i++) {
                    if (!inTree[i] && (u < 0 || best[i] < best[u])) {
                        u = i;
                    }
                }
                inTree[u] = true;
                if (parent[u] >= 0) {
                    Edge e = new Edge(net.netId, net.type, pts.get(parent[u]), pts.get(u));
                    edges.add(e);
                    total += best[u];
                }
                for (int v = 0; v < n; v++) {
                    if (!inTree[v]) {
                        double d = distance(pts.get(u), pts.get(v));
                        if (d < best[v]) {
                            best[v] = d;
                            parent[v] = u;
                        }
                    }
                }
            }
        }
        return new Result(edges, total);
    }

    static double distance(@NonNull IntPoint a, @NonNull IntPoint b) {
        double dx = a.xUnits - b.xUnits;
        double dy = a.yUnits - b.yUnits;
        return Math.sqrt(dx * dx + dy * dy);
    }
}
