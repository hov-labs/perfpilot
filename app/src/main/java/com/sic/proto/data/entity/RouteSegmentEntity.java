package com.sic.proto.data.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.sic.proto.data.model.RouteLayer;

/**
 * Room entity representing a routed copper trace, bottom wire, or jumper segment for a net.
 *
 * <p>Endpoint coordinates and trace width are stored in integer {@code 0.01 mm} units (ADR-002).
 */
@Entity(
        tableName = "route_segments",
        foreignKeys = {
                @ForeignKey(
                        entity = ProjectEntity.class,
                        parentColumns = "id",
                        childColumns = "project_id",
                        onDelete = ForeignKey.CASCADE
                ),
                @ForeignKey(
                        entity = NetEntity.class,
                        parentColumns = "id",
                        childColumns = "net_id",
                        onDelete = ForeignKey.CASCADE
                )
        },
        indices = {
                @Index(value = {"project_id"}),
                @Index(value = {"net_id"})
        }
)
public class RouteSegmentEntity {
    @PrimaryKey(autoGenerate = true)
    public long id;

    @ColumnInfo(name = "project_id")
    public long projectId;

    @ColumnInfo(name = "net_id")
    public long netId;

    @NonNull
    @ColumnInfo(name = "layer")
    public RouteLayer layer = RouteLayer.BOTTOM;

    @ColumnInfo(name = "x1_units")
    public int x1Units;

    @ColumnInfo(name = "y1_units")
    public int y1Units;

    @ColumnInfo(name = "x2_units")
    public int x2Units;

    @ColumnInfo(name = "y2_units")
    public int y2Units;

    @ColumnInfo(name = "width_units")
    public int widthUnits;

    @ColumnInfo(name = "is_completed")
    public boolean isCompleted;

    public RouteSegmentEntity() {
    }

    @Ignore
    public RouteSegmentEntity(
            long projectId,
            long netId,
            @NonNull RouteLayer layer,
            int x1Units,
            int y1Units,
            int x2Units,
            int y2Units,
            int widthUnits,
            boolean isCompleted) {
        this.projectId = projectId;
        this.netId = netId;
        this.layer = layer;
        this.x1Units = x1Units;
        this.y1Units = y1Units;
        this.x2Units = x2Units;
        this.y2Units = y2Units;
        this.widthUnits = widthUnits;
        this.isCompleted = isCompleted;
    }
}
