package com.sic.proto.data.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.sic.proto.data.model.NetType;

/**
 * Room entity representing an electrical net connecting two or more component pins in a project.
 */
@Entity(
        tableName = "nets",
        foreignKeys = @ForeignKey(
                entity = ProjectEntity.class,
                parentColumns = "id",
                childColumns = "project_id",
                onDelete = ForeignKey.CASCADE
        ),
        indices = {
                @Index(value = {"project_id"}),
                @Index(value = {"project_id", "name"}, unique = true)
        }
)
public class NetEntity {
    @PrimaryKey(autoGenerate = true)
    public long id;

    @ColumnInfo(name = "project_id")
    public long projectId;

    @NonNull
    @ColumnInfo(name = "name")
    public String name = "";

    @NonNull
    @ColumnInfo(name = "net_type")
    public NetType netType = NetType.SIGNAL;

    @ColumnInfo(name = "expected_current_ma")
    public double expectedCurrentMa;

    public NetEntity() {
    }

    @Ignore
    public NetEntity(
            long projectId,
            @NonNull String name,
            @NonNull NetType netType,
            double expectedCurrentMa) {
        this.projectId = projectId;
        this.name = name;
        this.netType = netType;
        this.expectedCurrentMa = expectedCurrentMa;
    }
}
