package com.sic.proto.domain.export;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.ProjectWithDetails;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure Java Bill-of-Materials (BOM) aggregator grouping project components by template and value.
 */
public final class BomBuilder {

    private BomBuilder() {
    }

    /** Immutable grouped Bill-of-Materials entry. */
    public static final class BomEntry {
        @NonNull
        public final List<String> designators;
        @NonNull
        public final String templateName;
        @NonNull
        public final String valueLabel;
        public final int quantity;
        @NonNull
        public final ComponentCategory category;

        public BomEntry(
                @NonNull List<String> designators,
                @NonNull String templateName,
                @NonNull String valueLabel,
                int quantity,
                @NonNull ComponentCategory category) {
            this.designators = Collections.unmodifiableList(new ArrayList<>(designators));
            this.templateName = templateName;
            this.valueLabel = valueLabel;
            this.quantity = quantity;
            this.category = category;
        }

        /** Joins designators as a compact comma-separated list (e.g. {@code "R1, R2, R3"}). */
        @NonNull
        public String designatorsText() {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < designators.size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(designators.get(i));
            }
            return sb.toString();
        }
    }

    /**
     * Groups all components in {@code project} by template and normalized {@code valueLabel},
     * sorting entries by category, template name, and value, with naturally sorted designators.
     */
    @NonNull
    public static List<BomEntry> build(@Nullable ProjectWithDetails project) {
        if (project == null) {
            return Collections.emptyList();
        }
        return build(project.getComponents());
    }

    /** Groups a list of {@link ComponentWithPins} into sorted {@link BomEntry} rows. */
    @NonNull
    public static List<BomEntry> build(@Nullable List<ComponentWithPins> components) {
        if (components == null || components.isEmpty()) {
            return Collections.emptyList();
        }

        Map<String, GroupAccumulator> groups = new LinkedHashMap<>();
        for (ComponentWithPins cwp : components) {
            if (cwp == null || cwp.component == null) {
                continue;
            }
            ComponentInstanceEntity comp = cwp.component;
            ComponentTemplateEntity tmpl = cwp.template;
            ComponentCategory category = tmpl != null ? tmpl.category : ComponentCategory.OTHER;
            String templateKey = tmpl != null && !tmpl.code.isEmpty()
                    ? tmpl.code
                    : (tmpl != null ? tmpl.name : "CUSTOM");
            String templateName = tmpl != null && !tmpl.name.isEmpty()
                    ? tmpl.name
                    : category.name();
            String valueTrimmed = comp.valueLabel != null ? comp.valueLabel.trim() : "";

            String groupKey = category.name() + "|"
                    + templateKey.toLowerCase(Locale.ROOT) + "|"
                    + valueTrimmed.toLowerCase(Locale.ROOT);

            GroupAccumulator acc = groups.get(groupKey);
            if (acc == null) {
                acc = new GroupAccumulator(templateName, valueTrimmed, category);
                groups.put(groupKey, acc);
            }
            acc.designators.add(comp.designator.trim());
        }

        List<BomEntry> entries = new ArrayList<>(groups.size());
        for (GroupAccumulator acc : groups.values()) {
            acc.designators.sort(BomBuilder::compareDesignators);
            entries.add(new BomEntry(
                    acc.designators,
                    acc.templateName,
                    acc.valueLabel,
                    acc.designators.size(),
                    acc.category));
        }

        entries.sort((a, b) -> {
            int cmpCat = Integer.compare(a.category.ordinal(), b.category.ordinal());
            if (cmpCat != 0) {
                return cmpCat;
            }
            int cmpTmpl = a.templateName.compareToIgnoreCase(b.templateName);
            if (cmpTmpl != 0) {
                return cmpTmpl;
            }
            return a.valueLabel.compareToIgnoreCase(b.valueLabel);
        });

        return Collections.unmodifiableList(entries);
    }

    /** Natural comparator for designators so {@code R2} precedes {@code R10}. */
    static int compareDesignators(@NonNull String a, @NonNull String b) {
        int i = 0;
        while (i < a.length() && !Character.isDigit(a.charAt(i))) {
            i++;
        }
        int j = 0;
        while (j < b.length() && !Character.isDigit(b.charAt(j))) {
            j++;
        }
        String prefixA = a.substring(0, i);
        String prefixB = b.substring(0, j);
        int cmpPrefix = prefixA.compareToIgnoreCase(prefixB);
        if (cmpPrefix != 0) {
            return cmpPrefix;
        }
        String numA = a.substring(i);
        String numB = b.substring(j);
        if (!numA.isEmpty() && !numB.isEmpty()) {
            try {
                int cmpNum = Integer.compare(Integer.parseInt(numA), Integer.parseInt(numB));
                if (cmpNum != 0) {
                    return cmpNum;
                }
            } catch (NumberFormatException ignored) {
                // Fall back to lexicographical compare.
            }
        }
        return a.compareToIgnoreCase(b);
    }

    private static final class GroupAccumulator {
        final String templateName;
        final String valueLabel;
        final ComponentCategory category;
        final List<String> designators = new ArrayList<>();

        GroupAccumulator(String templateName, String valueLabel, ComponentCategory category) {
            this.templateName = templateName;
            this.valueLabel = valueLabel;
            this.category = category;
        }
    }
}
