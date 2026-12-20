package com.sic.proto.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Embedded;
import androidx.room.Relation;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.PinInstanceEntity;

import java.util.Collections;
import java.util.List;

/**
 * Room relation aggregating a {@link ComponentInstanceEntity}, its {@link PinInstanceEntity} list,
 * and its optional source {@link ComponentTemplateEntity}.
 */
public class ComponentWithPins {
    @Embedded
    public ComponentInstanceEntity component;

    @Relation(
            parentColumn = "id",
            entityColumn = "component_instance_id"
    )
    public List<PinInstanceEntity> pins;

    @Nullable
    @Relation(
            parentColumn = "template_id",
            entityColumn = "id"
    )
    public ComponentTemplateEntity template;

    /**
     * Returns the component pin instances, never {@code null}.
     */
    @NonNull
    public List<PinInstanceEntity> getPins() {
        return pins != null ? pins : Collections.emptyList();
    }
}
