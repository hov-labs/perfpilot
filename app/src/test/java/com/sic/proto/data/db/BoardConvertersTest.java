package com.sic.proto.data.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.PinRole;
import com.sic.proto.data.model.RouteLayer;

import org.junit.Test;

/**
 * Unit tests verifying round-trip enum conversions and null safety in {@link BoardConverters}.
 */
public class BoardConvertersTest {

    @Test
    public void enumConverters_roundTripAllValues() {
        for (BoardType value : BoardType.values()) {
            assertEquals(value, BoardConverters.toBoardType(BoardConverters.fromBoardType(value)));
        }
        for (ComponentCategory value : ComponentCategory.values()) {
            assertEquals(value,
                    BoardConverters.toComponentCategory(BoardConverters.fromComponentCategory(value)));
        }
        for (PinRole value : PinRole.values()) {
            assertEquals(value, BoardConverters.toPinRole(BoardConverters.fromPinRole(value)));
        }
        for (NetType value : NetType.values()) {
            assertEquals(value, BoardConverters.toNetType(BoardConverters.fromNetType(value)));
        }
        for (RouteLayer value : RouteLayer.values()) {
            assertEquals(value, BoardConverters.toRouteLayer(BoardConverters.fromRouteLayer(value)));
        }
    }

    @Test
    public void enumConverters_handleNullSafely() {
        assertNull(BoardConverters.fromBoardType(null));
        assertNull(BoardConverters.toBoardType(null));
        assertNull(BoardConverters.fromComponentCategory(null));
        assertNull(BoardConverters.toComponentCategory(null));
        assertNull(BoardConverters.fromPinRole(null));
        assertNull(BoardConverters.toPinRole(null));
        assertNull(BoardConverters.fromNetType(null));
        assertNull(BoardConverters.toNetType(null));
        assertNull(BoardConverters.fromRouteLayer(null));
        assertNull(BoardConverters.toRouteLayer(null));
    }
}
