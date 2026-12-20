package com.sic.proto.data.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.sic.proto.data.model.PinRole;

/**
 * Room entity representing an instantiated component pin that can be linked to a {@link NetEntity}.
 *
 * <p>Relative offsets {@code (dxUnits, dyUnits)} are copied from the template in {@code 0.01 mm} units.
 */
@Entity(
        tableName = "pin_instances",
        foreignKeys = {
                @ForeignKey(
                        entity = ComponentInstanceEntity.class,
                        parentColumns = "id",
                        childColumns = "component_instance_id",
                        onDelete = ForeignKey.CASCADE
                ),
                @ForeignKey(
                        entity = NetEntity.class,
                        parentColumns = "id",
                        childColumns = "net_id",
                        onDelete = ForeignKey.SET_NULL
                )
        },
        indices = {
                @Index(value = {"component_instance_id"}),
                @Index(value = {"net_id"}),
                @Index(value = {"component_instance_id", "pin_number"}, unique = true)
        }
)
public class PinInstanceEntity {
    @PrimaryKey(autoGenerate = true)
    public long id;

    @ColumnInfo(name = "component_instance_id")
    public long componentInstanceId;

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

    @Nullable
    @ColumnInfo(name = "net_id")
    public Long netId;

    public PinInstanceEntity() {
    }

    @Ignore
    public PinInstanceEntity(
            long componentInstanceId,
            int pinNumber,
            @NonNull String pinName,
            int dxUnits,
            int dyUnits,
            @NonNull PinRole role,
            @Nullable Long netId) {
        this.componentInstanceId = componentInstanceId;
        this.pinNumber = pinNumber;
        this.pinName = pinName;
        this.dxUnits = dxUnits;
        this.dyUnits = dyUnits;
        this.role = role;
        this.netId = netId;
    }
}
