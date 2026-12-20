package com.sic.proto.data.dao;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import androidx.room.Update;

import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.TemplatePinEntity;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.TemplateWithPins;

import java.util.List;

/**
 * Room DAO for managing built-in and custom component templates and their pin definitions.
 */
@Dao
public interface ComponentTemplateDao {

    /**
     * Inserts a template, ignoring conflicts on unique {@code code} for idempotent seeding.
     *
     * @return new row ID, or {@code -1} if a template with the same {@code code} already exists
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertTemplate(ComponentTemplateEntity template);

    @Update
    int updateTemplate(ComponentTemplateEntity template);

    @Delete
    int deleteTemplate(ComponentTemplateEntity template);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    long insertPin(TemplatePinEntity pin);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    List<Long> insertPins(List<TemplatePinEntity> pins);

    @Query("DELETE FROM template_pins WHERE template_id = :templateId")
    int deletePinsByTemplateId(long templateId);

    @Query("SELECT * FROM component_templates WHERE id = :templateId LIMIT 1")
    ComponentTemplateEntity getTemplateById(long templateId);

    @Query("SELECT * FROM component_templates WHERE code = :code LIMIT 1")
    ComponentTemplateEntity getTemplateByCode(String code);

    @Query("SELECT * FROM component_templates ORDER BY category ASC, name ASC")
    List<ComponentTemplateEntity> getAllTemplates();

    @Query("SELECT * FROM component_templates WHERE category = :category ORDER BY name ASC")
    List<ComponentTemplateEntity> getTemplatesByCategory(ComponentCategory category);

    @Query("SELECT COUNT(*) FROM component_templates")
    int countTemplates();

    @Transaction
    @Query("SELECT * FROM component_templates WHERE id = :templateId LIMIT 1")
    TemplateWithPins getTemplateWithPinsById(long templateId);

    @Transaction
    @Query("SELECT * FROM component_templates WHERE code = :code LIMIT 1")
    TemplateWithPins getTemplateWithPinsByCode(String code);

    @Transaction
    @Query("SELECT * FROM component_templates ORDER BY category ASC, name ASC")
    List<TemplateWithPins> getAllTemplatesWithPins();

    @Transaction
    @Query("SELECT * FROM component_templates WHERE category = :category ORDER BY name ASC")
    List<TemplateWithPins> getTemplatesWithPinsByCategory(ComponentCategory category);
}
