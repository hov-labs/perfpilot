package com.sic.proto.data.model;

import androidx.annotation.NonNull;
import androidx.room.Embedded;
import androidx.room.Relation;

import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;

import java.util.Collections;
import java.util.List;

/**
 * Room relation aggregating a {@link NetEntity} with all component pins connected to it.
 */
public class NetWithPins {
    @Embedded
    public NetEntity net;

    @Relation(
            parentColumn = "id",
            entityColumn = "net_id"
    )
    public List<PinInstanceEntity> pins;

    /**
     * Returns all pins assigned to this net, never {@code null}.
     */
    @NonNull
    public List<PinInstanceEntity> getPins() {
        return pins != null ? pins : Collections.emptyList();
    }
}
