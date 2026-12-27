package com.sic.proto.data.dao;

import androidx.annotation.Nullable;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import androidx.room.Update;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.model.ComponentWithPins;

import java.util.List;

/**
 * Room DAO for managing placed/unplaced component instances and their instantiated pins.
 */
@Dao
public interface ComponentInstanceDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    long insertComponent(ComponentInstanceEntity component);

    @Update
    int updateComponent(ComponentInstanceEntity component);

    @Delete
    int deleteComponent(ComponentInstanceEntity component);

    @Query("DELETE FROM component_instances WHERE id = :componentId")
    int deleteComponentById(long componentId);

    @Query("DELETE FROM component_instances WHERE project_id = :projectId")
    int deleteComponentsByProjectId(long projectId);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    long insertPin(PinInstanceEntity pin);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    List<Long> insertPins(List<PinInstanceEntity> pins);

    @Update
    int updatePin(PinInstanceEntity pin);

    @Query("UPDATE pin_instances SET net_id = :netId WHERE id = :pinId")
    int assignPinToNet(long pinId, @Nullable Long netId);

    @Query("SELECT * FROM component_instances WHERE id = :componentId LIMIT 1")
    ComponentInstanceEntity getComponentById(long componentId);

    @Query("SELECT * FROM component_instances WHERE project_id = :projectId ORDER BY assembly_order ASC, id ASC")
    List<ComponentInstanceEntity> getComponentsByProjectId(long projectId);

    @Query("SELECT * FROM pin_instances WHERE component_instance_id = :componentId ORDER BY pin_number ASC")
    List<PinInstanceEntity> getPinsByComponentId(long componentId);

    @Query("SELECT p.* FROM pin_instances p "
            + "INNER JOIN component_instances c ON c.id = p.component_instance_id "
            + "WHERE c.project_id = :projectId AND p.net_id IS NULL "
            + "ORDER BY c.id ASC, p.pin_number ASC")
    List<PinInstanceEntity> getUnconnectedPinsByProjectId(long projectId);

    @Transaction
    @Query("SELECT * FROM component_instances WHERE id = :componentId LIMIT 1")
    ComponentWithPins getComponentWithPinsById(long componentId);

    @Transaction
    @Query("SELECT * FROM component_instances WHERE project_id = :projectId ORDER BY assembly_order ASC, id ASC")
    List<ComponentWithPins> getComponentsWithPinsByProjectId(long projectId);
}
