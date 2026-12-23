package com.sic.proto.domain.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.model.NetType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A schematic recognized from a photo or PDF, after {@link SchematicImportParser} cleaned it:
 * unique designators, existing templates, only pins that exist, each pin in at most one net.
 * Still only a proposal — the user checks it before anything is saved. Immutable, pure Java.
 */
public final class ImportedSchematic {

    /** One recognized part. Ratings are {@code null} when the schematic does not state them. */
    public static final class Part {
        @NonNull
        public final String designator;
        @NonNull
        public final String templateCode;
        @NonNull
        public final String value;
        @Nullable
        public final Double ratedVoltageV;
        @Nullable
        public final Double ratedPowerW;
        @Nullable
        public final Double expectedCurrentMa;
        /** The model's template code was unknown and replaced by the closest one. */
        public final boolean templateGuessed;

        public Part(@NonNull String designator, @NonNull String templateCode,
                @NonNull String value, @Nullable Double ratedVoltageV,
                @Nullable Double ratedPowerW, @Nullable Double expectedCurrentMa,
                boolean templateGuessed) {
            this.designator = designator;
            this.templateCode = templateCode;
            this.value = value;
            this.ratedVoltageV = ratedVoltageV;
            this.ratedPowerW = ratedPowerW;
            this.expectedCurrentMa = expectedCurrentMa;
            this.templateGuessed = templateGuessed;
        }
    }

    /** A pin: index into {@link ImportedSchematic#parts} and the pin number (from 1). */
    public static final class Pin {
        public final int partIndex;
        public final int pinNumber;

        public Pin(int partIndex, int pinNumber) {
            this.partIndex = partIndex;
            this.pinNumber = pinNumber;
        }
    }

    /** One recognized net. */
    public static final class Net {
        @NonNull
        public final String name;
        @NonNull
        public final NetType type;
        @NonNull
        public final List<Pin> pins;

        public Net(@NonNull String name, @NonNull NetType type, @NonNull List<Pin> pins) {
            this.name = name;
            this.type = type;
            this.pins = Collections.unmodifiableList(new ArrayList<>(pins));
        }
    }

    /** Short name of the circuit, {@code ""} if the model gave none. */
    @NonNull
    public final String circuitName;
    @NonNull
    public final List<Part> parts;
    @NonNull
    public final List<Net> nets;
    @NonNull
    public final List<ImportNote> notes;

    public ImportedSchematic(@NonNull String circuitName, @NonNull List<Part> parts,
            @NonNull List<Net> nets, @NonNull List<ImportNote> notes) {
        this.circuitName = circuitName;
        this.parts = Collections.unmodifiableList(new ArrayList<>(parts));
        this.nets = Collections.unmodifiableList(new ArrayList<>(nets));
        this.notes = Collections.unmodifiableList(new ArrayList<>(notes));
    }
}
