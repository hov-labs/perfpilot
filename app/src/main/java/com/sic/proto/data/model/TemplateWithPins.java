package com.sic.proto.data.model;

import androidx.annotation.NonNull;
import androidx.room.Embedded;
import androidx.room.Relation;

import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.TemplatePinEntity;

import java.util.Collections;
import java.util.List;

/**
 * Room relation aggregating a {@link ComponentTemplateEntity} with all its pin definitions.
 */
public class TemplateWithPins {
    @Embedded
    public ComponentTemplateEntity template;

    @Relation(
            parentColumn = "id",
            entityColumn = "template_id"
    )
    public List<TemplatePinEntity> pins;

    /**
     * Returns the template pins, never {@code null}.
     */
    @NonNull
    public List<TemplatePinEntity> getPins() {
        return pins != null ? pins : Collections.emptyList();
    }
}
