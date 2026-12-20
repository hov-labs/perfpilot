package com.sic.proto.data.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.sic.proto.data.model.ComponentCategory;

/**
 * Room entity describing a reusable built-in or user-defined component footprint template.
 *
 * <p>Dimensions are stored in integer {@code 0.01 mm} units (ADR-002).
 */
@Entity(
        tableName = "component_templates",
        indices = {
                @Index(value = {"code"}, unique = true),
                @Index(value = {"category"})
        }
)
public class ComponentTemplateEntity {
    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    @ColumnInfo(name = "code")
    public String code = "";

    @NonNull
    @ColumnInfo(name = "name")
    public String name = "";

    @NonNull
    @ColumnInfo(name = "category")
    public ComponentCategory category = ComponentCategory.OTHER;

    @ColumnInfo(name = "width_units")
    public int widthUnits;

    @ColumnInfo(name = "height_units")
    public int heightUnits;

    @ColumnInfo(name = "body_height_units")
    public int bodyHeightUnits;

    @ColumnInfo(name = "is_polarized")
    public boolean isPolarized;

    @ColumnInfo(name = "is_custom")
    public boolean isCustom;

    @ColumnInfo(name = "default_voltage_max_v")
    public double defaultVoltageMaxV;

    @ColumnInfo(name = "default_power_max_w")
    public double defaultPowerMaxW;

    public ComponentTemplateEntity() {
    }

    @Ignore
    public ComponentTemplateEntity(
            @NonNull String code,
            @NonNull String name,
            @NonNull ComponentCategory category,
            int widthUnits,
            int heightUnits,
            int bodyHeightUnits,
            boolean isPolarized,
            boolean isCustom,
            double defaultVoltageMaxV,
            double defaultPowerMaxW) {
        this.code = code;
        this.name = name;
        this.category = category;
        this.widthUnits = widthUnits;
        this.heightUnits = heightUnits;
        this.bodyHeightUnits = bodyHeightUnits;
        this.isPolarized = isPolarized;
        this.isCustom = isCustom;
        this.defaultVoltageMaxV = defaultVoltageMaxV;
        this.defaultPowerMaxW = defaultPowerMaxW;
    }
}
