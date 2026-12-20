package com.sic.proto.data.dao;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import androidx.room.Update;

import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.model.ProjectWithDetails;

import java.util.List;

/**
 * Room DAO for CRUD operations and full aggregate queries on {@link ProjectEntity}.
 */
@Dao
public interface ProjectDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    long insert(ProjectEntity project);

    @Update
    int update(ProjectEntity project);

    @Delete
    int delete(ProjectEntity project);

    @Query("DELETE FROM projects WHERE id = :projectId")
    int deleteById(long projectId);

    @Query("SELECT * FROM projects ORDER BY updated_at DESC, id DESC")
    List<ProjectEntity> getAllProjects();

    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    ProjectEntity getProjectById(long projectId);

    @Transaction
    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    ProjectWithDetails getProjectWithDetails(long projectId);

    @Query("UPDATE projects SET updated_at = :updatedAt WHERE id = :projectId")
    int touchUpdatedAt(long projectId, long updatedAt);
}
