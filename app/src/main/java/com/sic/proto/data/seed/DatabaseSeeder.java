package com.sic.proto.data.seed;

import androidx.annotation.NonNull;

import com.sic.proto.data.dao.ComponentTemplateDao;
import com.sic.proto.data.db.AppDatabase;
import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.TemplatePinEntity;

import java.util.ArrayList;
import java.util.List;

/**
 * Idempotent database seeder that populates built-in electronic component templates by unique code.
 */
public final class DatabaseSeeder {

    private DatabaseSeeder() {
        // Utility class.
    }

    /**
     * Atomically seeds all missing built-in templates inside a Room transaction.
     *
     * @param database target Room database
     * @return number of newly inserted templates ({@code 0} if already seeded)
     */
    public static int seedBuiltInTemplates(@NonNull AppDatabase database) {
        return database.runInTransaction(() -> seedBuiltInTemplates(database.componentTemplateDao()));
    }

    /**
     * Idempotently seeds all missing built-in templates using the provided DAO.
     *
     * <p>Templates are matched by their unique {@code code}. Repeated invocations do not create
     * duplicate templates or pins.
     *
     * @param templateDao DAO for {@link ComponentTemplateEntity} and {@link TemplatePinEntity}
     * @return number of newly inserted templates
     */
    public static int seedBuiltInTemplates(@NonNull ComponentTemplateDao templateDao) {
        int insertedCount = 0;
        List<BuiltInTemplates.TemplateSpec> specs = BuiltInTemplates.createAll();

        for (BuiltInTemplates.TemplateSpec spec : specs) {
            ComponentTemplateEntity existing = templateDao.getTemplateByCode(spec.template.code);
            if (existing != null) {
                continue;
            }
            long templateId = templateDao.insertTemplate(spec.template);
            if (templateId <= 0L) {
                // Conflict ignored (concurrent insert with same unique code).
                continue;
            }
            List<TemplatePinEntity> pinsToInsert = new ArrayList<>(spec.pins.size());
            for (TemplatePinEntity pin : spec.pins) {
                pinsToInsert.add(new TemplatePinEntity(
                        templateId,
                        pin.pinNumber,
                        pin.pinName,
                        pin.dxUnits,
                        pin.dyUnits,
                        pin.role));
            }
            templateDao.insertPins(pinsToInsert);
            insertedCount++;
        }
        return insertedCount;
    }
}
