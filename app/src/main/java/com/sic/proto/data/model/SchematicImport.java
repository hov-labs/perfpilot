package com.sic.proto.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Parts and nets the user confirmed on the import review screen, ready to be added to a project
 * in one transaction (TASK-013). Immutable, pure Java.
 */
public final class SchematicImport {

    /** A part to create. {@code null} ratings mean "take the template's default". */
    public static final class Part {
        @NonNull
        public final String designator;
        @NonNull
        public final String templateCode;
        @NonNull
        public final String valueLabel;
        @Nullable
        public final Double ratedVoltageV;
        @Nullable
        public final Double ratedPowerW;
        @Nullable
        public final Double expectedCurrentMa;

        public Part(@NonNull String designator, @NonNull String templateCode,
                @NonNull String valueLabel, @Nullable Double ratedVoltageV,
                @Nullable Double ratedPowerW, @Nullable Double expectedCurrentMa) {
            this.designator = designator;
            this.templateCode = templateCode;
            this.valueLabel = valueLabel;
            this.ratedVoltageV = ratedVoltageV;
            this.ratedPowerW = ratedPowerW;
            this.expectedCurrentMa = expectedCurrentMa;
        }
    }

    /** A pin of a part from {@link SchematicImport#parts}. */
    public static final class Pin {
        public final int partIndex;
        public final int pinNumber;

        public Pin(int partIndex, int pinNumber) {
            this.partIndex = partIndex;
            this.pinNumber = pinNumber;
        }
    }

    /** A net to create with its pins. */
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

    /** What was saved. */
    public static final class Result {
        public final int partCount;
        public final int netCount;
        /** Parts and nets saved under another name because theirs was taken. */
        public final int renamedCount;

        public Result(int partCount, int netCount, int renamedCount) {
            this.partCount = partCount;
            this.netCount = netCount;
            this.renamedCount = renamedCount;
        }
    }

    @NonNull
    public final List<Part> parts;
    @NonNull
    public final List<Net> nets;

    public SchematicImport(@NonNull List<Part> parts, @NonNull List<Net> nets) {
        this.parts = Collections.unmodifiableList(new ArrayList<>(parts));
        this.nets = Collections.unmodifiableList(new ArrayList<>(nets));
    }
}
