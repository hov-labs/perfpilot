package com.sic.proto.data.model;

/**
 * Supported circuit board fabrication types (MVP scope).
 */
public enum BoardType {
    /** Single-sided phenolic (brown) perfboard; connections on the bottom side. */
    BROWN_PERFBOARD,
    /** Double-sided FR-4 (green) perfboard; bottom-side wiring in MVP. */
    GREEN_PERFBOARD,
    /** Single-sided custom etched copper PCB with traces and jumpers. */
    ETCHED_SINGLE
}
