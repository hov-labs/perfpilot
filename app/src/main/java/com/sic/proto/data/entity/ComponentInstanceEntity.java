package com.sic.proto.data.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.sic.proto.data.model.BoardGeometry;

/**
 * Room entity representing a placed or unplaced component instance inside a project.
 *
 * <p>Stores a snapshot of footprint dimensions alongside a nullable reference to its source
 * {@link ComponentTemplateEntity} so the project remains intact even if a custom template is deleted.
 */
@Entity(
        tableName = "component_instances",
        foreignKeys = {
                @ForeignKey(
                        entity = ProjectEntity.class,
                        parentColumns = "id",
                        childColumns = "project_id",
                        onDelete = ForeignKey.CASCADE
                ),
                @ForeignKey(
                        entity = ComponentTemplateEntity.class,
                        parentColumns = "id",
                        childColumns = "template_id",
                        onDelete = ForeignKey.SET_NULL
                )
        },
        indices = {
                @Index(value = {"project_id"}),
                @Index(value = {"template_id"})
        }
)
public class ComponentInstanceEntity {
    @PrimaryKey(autoGenerate = true)
    public long id;

    @ColumnInfo(name = "project_id")
    public long projectId;

    @Nullable
    @ColumnInfo(name = "template_id")
    public Long templateId;

    @NonNull
    @ColumnInfo(name = "designator")
    public String designator = "";

    @NonNull
    @ColumnInfo(name = "value_label")
    public String valueLabel = "";

    @ColumnInfo(name = "width_units")
    public int widthUnits;

    @ColumnInfo(name = "height_units")
    public int heightUnits;

    @ColumnInfo(name = "body_height_units")
    public int bodyHeightUnits;

    @ColumnInfo(name = "x_units")
    public int xUnits;

    @ColumnInfo(name = "y_units")
    public int yUnits;

    @ColumnInfo(name = "rotation_deg")
    public int rotationDeg;

    @ColumnInfo(name = "is_locked")
    public boolean isLocked;

    @ColumnInfo(name = "is_placed")
    public boolean isPlaced;

    @ColumnInfo(name = "rated_voltage_v")
    public double ratedVoltageV;

    @ColumnInfo(name = "rated_power_w")
    public double ratedPowerW;

    @ColumnInfo(name = "expected_current_ma")
    public double expectedCurrentMa;

    @ColumnInfo(name = "assembly_order")
    public int assemblyOrder;

    @ColumnInfo(name = "is_assembled")
    public boolean isAssembled;

    public ComponentInstanceEntity() {
    }

    @Ignore
    public ComponentInstanceEntity(
            long projectId,
            @Nullable Long templateId,
            @NonNull String designator,
            @NonNull String valueLabel,
            int widthUnits,
            int heightUnits,
            int bodyHeightUnits,
            int xUnits,
            int yUnits,
            int rotationDeg,
            boolean isLocked,
            boolean isPlaced,
            double ratedVoltageV,
            double ratedPowerW,
            double expectedCurrentMa,
            int assemblyOrder,
            boolean isAssembled) {
        this.projectId = projectId;
        this.templateId = templateId;
        this.designator = designator;
        this.valueLabel = valueLabel;
        this.widthUnits = widthUnits;
        this.heightUnits = heightUnits;
        this.bodyHeightUnits = bodyHeightUnits;
        this.xUnits = xUnits;
        this.yUnits = yUnits;
        this.rotationDeg = BoardGeometry.normalizeRotationDeg(rotationDeg);
        this.isLocked = isLocked;
        this.isPlaced = isPlaced;
        this.ratedVoltageV = ratedVoltageV;
        this.ratedPowerW = ratedPowerW;
        this.expectedCurrentMa = expectedCurrentMa;
        this.assemblyOrder = assemblyOrder;
        this.isAssembled = isAssembled;
    }
}
