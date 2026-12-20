package com.sic.proto.data.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.sic.proto.data.model.PinRole;

/**
 * Room entity defining a single pin belonging to a {@link ComponentTemplateEntity}.
 *
 * <p>Relative pin offsets {@code (dxUnits, dyUnits)} are stored in {@code 0.01 mm} units (ADR-002).
 */
@Entity(
        tableName = "template_pins",
        foreignKeys = @ForeignKey(
                entity = ComponentTemplateEntity.class,
                parentColumns = "id",
                childColumns = "template_id",
                onDelete = ForeignKey.CASCADE
        ),
        indices = {
                @Index(value = {"template_id"}),
                @Index(value = {"template_id", "pin_number"}, unique = true)
        }
)
public class TemplatePinEntity {
    @PrimaryKey(autoGenerate = true)
    public long id;

    @ColumnInfo(name = "template_id")
    public long templateId;

    @ColumnInfo(name = "pin_number")
    public int pinNumber;

    @NonNull
    @ColumnInfo(name = "pin_name")
    public String pinName = "";

    @ColumnInfo(name = "dx_units")
    public int dxUnits;

    @ColumnInfo(name = "dy_units")
    public int dyUnits;

    @NonNull
    @ColumnInfo(name = "role")
    public PinRole role = PinRole.PASSIVE;

    public TemplatePinEntity() {
    }

    @Ignore
    public TemplatePinEntity(
            long templateId,
            int pinNumber,
            @NonNull String pinName,
            int dxUnits,
            int dyUnits,
            @NonNull PinRole role) {
        this.templateId = templateId;
        this.pinNumber = pinNumber;
        this.pinName = pinName;
        this.dxUnits = dxUnits;
        this.dyUnits = dyUnits;
        this.role = role;
    }
}
