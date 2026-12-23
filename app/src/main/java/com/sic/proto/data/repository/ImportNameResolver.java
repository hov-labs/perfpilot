package com.sic.proto.data.repository;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Free names for parts and nets imported into a project that already has some (TASK-013). Names
 * are compared without case, like everywhere in {@link ProtoRepository}. Free names stay as they
 * are; a taken designator gets the next number of its series ({@code R1 -> R5}), a taken net name
 * gets a suffix ({@code VCC -> VCC_2}). Nets are renamed, never merged: joining two circuits is
 * the user's decision. Pure Java.
 */
public final class ImportNameResolver {

    private static final int MAX_DIGITS = 6;

    private ImportNameResolver() {
    }

    /** Unique designators for {@code wanted}, in the same order. */
    @NonNull
    public static List<String> designators(
            @NonNull List<String> wanted, @NonNull Collection<String> existing) {
        return resolve(wanted, existing, true);
    }

    /** Unique net names for {@code wanted}, in the same order. */
    @NonNull
    public static List<String> netNames(
            @NonNull List<String> wanted, @NonNull Collection<String> existing) {
        return resolve(wanted, existing, false);
    }

    @NonNull
    private static List<String> resolve(@NonNull List<String> wanted,
            @NonNull Collection<String> existing, boolean designators) {
        Set<String> taken = new HashSet<>();
        for (String name : existing) {
            taken.add(key(name));
        }
        // First everything that can keep its name, so a renamed part never takes a name that a
        // later part of the same import wants.
        List<String> out = new ArrayList<>(wanted.size());
        for (String name : wanted) {
            String trimmed = name.trim();
            out.add(taken.add(key(trimmed)) ? trimmed : null);
        }
        for (int i = 0; i < out.size(); i++) {
            if (out.get(i) == null) {
                String trimmed = wanted.get(i).trim();
                String free = designators ? nextDesignator(trimmed, taken)
                        : nextNetName(trimmed, taken);
                taken.add(key(free));
                out.set(i, free);
            }
        }
        return out;
    }

    /** Highest number of the same series + 1, as {@code DesignatorGenerator} numbers parts. */
    @NonNull
    private static String nextDesignator(@NonNull String name, @NonNull Set<String> taken) {
        String prefix = name.substring(0, digitsStart(name));
        String prefixKey = key(prefix);
        int max = 0;
        for (String t : taken) {
            int at = digitsStart(t);
            if (at < t.length() && t.length() - at <= MAX_DIGITS
                    && t.substring(0, at).equals(prefixKey)) {
                max = Math.max(max, Integer.parseInt(t.substring(at)));
            }
        }
        int n = max + 1;
        while (taken.contains(key(prefix + n))) {
            n++;
        }
        return prefix + n;
    }

    @NonNull
    private static String nextNetName(@NonNull String name, @NonNull Set<String> taken) {
        int n = 2;
        while (taken.contains(key(name + "_" + n))) {
            n++;
        }
        return name + "_" + n;
    }

    /** Index where the trailing ASCII digits begin ({@code length()} if there are none). */
    private static int digitsStart(@NonNull String name) {
        int at = name.length();
        while (at > 0 && name.charAt(at - 1) >= '0' && name.charAt(at - 1) <= '9') {
            at--;
        }
        return at;
    }

    @NonNull
    private static String key(@NonNull String name) {
        return name.trim().toUpperCase(Locale.ROOT);
    }
}
