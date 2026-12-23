package com.sic.proto.domain.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.SchematicImport;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The recognized schematic while the user checks it (TASK-013): parts and nets can be switched
 * off, a part can get another designator, value or template. Nets point to parts by index, so
 * renaming a part keeps its connections; pins that a new, smaller template does not have and pins
 * of switched-off parts drop out of the nets. {@link #toImport()} is what gets saved. Pure Java,
 * used from one thread.
 */
public final class SchematicImportDraft {

    /** Editable part. */
    public static final class Part {
        public boolean included = true;
        @NonNull
        private String designator;
        @NonNull
        private String value;
        @NonNull
        private ImportTemplates.Info template;
        private boolean templateGuessed;
        private final ImportedSchematic.Part source;

        Part(@NonNull ImportedSchematic.Part source) {
            this.source = source;
            this.designator = source.designator;
            this.value = source.value;
            this.template = templateOf(source.templateCode);
            this.templateGuessed = source.templateGuessed;
        }

        @NonNull
        public String designator() {
            return designator;
        }

        @NonNull
        public String value() {
            return value;
        }

        @NonNull
        public ImportTemplates.Info template() {
            return template;
        }

        /** The package was chosen by the app, not by the model, and the user has not set it yet. */
        public boolean templateGuessed() {
            return templateGuessed;
        }
    }

    /** Net with an on/off switch. */
    public static final class Net {
        public boolean included = true;
        @NonNull
        public final String name;
        @NonNull
        public final NetType type;
        private final List<ImportedSchematic.Pin> pins;

        Net(@NonNull ImportedSchematic.Net source) {
            this.name = source.name;
            this.type = source.type;
            this.pins = source.pins;
        }
    }

    @NonNull
    public final String circuitName;
    @NonNull
    public final List<ImportNote> notes;
    @NonNull
    public final List<Part> parts;
    @NonNull
    public final List<Net> nets;

    public SchematicImportDraft(@NonNull ImportedSchematic schematic) {
        this.circuitName = schematic.circuitName;
        this.notes = schematic.notes;
        List<Part> p = new ArrayList<>();
        for (ImportedSchematic.Part part : schematic.parts) {
            p.add(new Part(part));
        }
        List<Net> n = new ArrayList<>();
        for (ImportedSchematic.Net net : schematic.nets) {
            n.add(new Net(net));
        }
        this.parts = Collections.unmodifiableList(p);
        this.nets = Collections.unmodifiableList(n);
    }

    /** Whether another part of the draft already has this designator (case ignored). */
    public boolean isDesignatorTaken(@NonNull String designator, @Nullable Part except) {
        for (Part p : parts) {
            if (p != except && p.designator.equalsIgnoreCase(designator.trim())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Applies the user's corrections to one part.
     *
     * @throws IllegalArgumentException on an empty or repeated designator or unknown template
     */
    public void editPart(@NonNull Part part, @NonNull String designator, @NonNull String value,
            @NonNull String templateCode) {
        String d = designator.trim();
        if (d.isEmpty() || isDesignatorTaken(d, part)) {
            throw new IllegalArgumentException("Bad designator: " + d);
        }
        part.template = templateOf(templateCode);
        part.templateGuessed = false;
        part.designator = d;
        part.value = value.trim();
    }

    /** Pins of the net that would be saved now, as {@code "U1:8"}. */
    @NonNull
    public List<String> pinLabels(@NonNull Net net) {
        List<String> out = new ArrayList<>();
        for (ImportedSchematic.Pin pin : activePins(net)) {
            out.add(parts.get(pin.partIndex).designator + ":" + pin.pinNumber);
        }
        return out;
    }

    /** The net is switched on and still has at least one pin. */
    public boolean willImport(@NonNull Net net) {
        return net.included && !activePins(net).isEmpty();
    }

    public int includedPartCount() {
        int n = 0;
        for (Part p : parts) {
            n += p.included ? 1 : 0;
        }
        return n;
    }

    public int includedNetCount() {
        int n = 0;
        for (Net net : nets) {
            n += willImport(net) ? 1 : 0;
        }
        return n;
    }

    /** Snapshot of everything that is switched on. */
    @NonNull
    public SchematicImport toImport() {
        int[] newIndex = new int[parts.size()];
        List<SchematicImport.Part> outParts = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            Part p = parts.get(i);
            if (p.included) {
                newIndex[i] = outParts.size();
                outParts.add(new SchematicImport.Part(p.designator, p.template.code, p.value,
                        p.source.ratedVoltageV, p.source.ratedPowerW,
                        p.source.expectedCurrentMa));
            }
        }
        List<SchematicImport.Net> outNets = new ArrayList<>();
        for (Net net : nets) {
            if (willImport(net)) {
                List<SchematicImport.Pin> pins = new ArrayList<>();
                for (ImportedSchematic.Pin pin : activePins(net)) {
                    pins.add(new SchematicImport.Pin(newIndex[pin.partIndex], pin.pinNumber));
                }
                outNets.add(new SchematicImport.Net(net.name, net.type, pins));
            }
        }
        return new SchematicImport(outParts, outNets);
    }

    @NonNull
    private List<ImportedSchematic.Pin> activePins(@NonNull Net net) {
        List<ImportedSchematic.Pin> out = new ArrayList<>();
        for (ImportedSchematic.Pin pin : net.pins) {
            Part p = parts.get(pin.partIndex);
            if (p.included && pin.pinNumber <= p.template.pinCount()) {
                out.add(pin);
            }
        }
        return out;
    }

    @NonNull
    private static ImportTemplates.Info templateOf(@NonNull String code) {
        ImportTemplates.Info t = ImportTemplates.find(code);
        if (t == null) {
            throw new IllegalArgumentException("Unknown template: " + code);
        }
        return t;
    }
}
