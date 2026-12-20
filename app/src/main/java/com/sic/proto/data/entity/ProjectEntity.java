package com.sic.proto.data.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.BoardType;

/**
 * Room entity representing a saved circuit board layout project and its board configuration.
 *
 * <p>All linear board dimensions are stored in integer {@code 0.01 mm} units (ADR-002).
 */
@Entity(tableName = "projects")
public class ProjectEntity {
    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    @ColumnInfo(name = "name")
    public String name = "";

    @NonNull
    @ColumnInfo(name = "board_type")
    public BoardType boardType = BoardType.BROWN_PERFBOARD;

    @ColumnInfo(name = "board_width_units")
    public int boardWidthUnits = 7000;

    @ColumnInfo(name = "board_height_units")
    public int boardHeightUnits = 9000;

    @ColumnInfo(name = "grid_step_units")
    public int gridStepUnits = BoardGeometry.DEFAULT_GRID_STEP_UNITS;

    @ColumnInfo(name = "created_at")
    public long createdAt;

    @ColumnInfo(name = "updated_at")
    public long updatedAt;

    public ProjectEntity() {
    }

    @Ignore
    public ProjectEntity(
            @NonNull String name,
            @NonNull BoardType boardType,
            int boardWidthUnits,
            int boardHeightUnits,
            int gridStepUnits,
            long createdAt,
            long updatedAt) {
        BoardGeometry.validateBoardDimensions(boardWidthUnits, boardHeightUnits, gridStepUnits);
        this.name = name;
        this.boardType = boardType;
        this.boardWidthUnits = boardWidthUnits;
        this.boardHeightUnits = boardHeightUnits;
        this.gridStepUnits = gridStepUnits;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }
}
