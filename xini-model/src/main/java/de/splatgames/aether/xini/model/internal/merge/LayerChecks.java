/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.xini.model.internal.merge;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.diagnostic.XiniModifierCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniTypeCodes;
import de.splatgames.aether.xini.model.internal.entry.TypeReports;
import de.splatgames.aether.xini.model.internal.modifier.LoadProtection;
import de.splatgames.aether.xini.model.internal.modifier.ModifierReports;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Performs diagnostics that exist only after declarations from multiple file layers are united.
 *
 * <p>The checks consume bounded declaration chains, carry no value text into modifier diagnostics, and return the
 * number of reports emitted so callers can share a finite forwarding cap.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LayerChecks {

    /**
     * Prevents construction of the static helper.
     */
    private LayerChecks() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports a volatile/read-only conflict formed only by combining file ranks.
     *
     * @param diagnostics active collector
     * @param path checked key path
     * @param protection load-wide protection
     * @param occurrences non-empty declarations in rank order
     * @param remaining remaining report allowance
     * @return zero or one emitted reports
     * @throws NullPointerException if an argument or occurrence is {@code null}
     * @throws IllegalArgumentException if {@code remaining} is negative
     */
    static int exclusiveUnion(@NotNull final Diagnostics diagnostics, @NotNull final XiniPath path,
                              @NotNull final LoadProtection protection,
                              @NotNull final List<Declaration> occurrences, final int remaining) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(protection, "protection");
        Objects.requireNonNull(occurrences, "occurrences");
        if (remaining < 0) {
            throw new IllegalArgumentException("remaining must not be negative");
        }
        if (remaining == 0 || occurrences.isEmpty()) {
            return 0;
        }
        ModifierSet effective = ModifierSet.empty();
        for (final Declaration occurrence : occurrences) {
            effective = effective.union(Objects.requireNonNull(occurrence, "occurrences element").effectiveModifiers());
        }
        final ModifierSet united = protection.at(path);
        if (!united.contains(XiniModifier.READ_ONLY) || !united.contains(XiniModifier.VOLATILE)
                || !effective.contains(XiniModifier.READ_ONLY) || !effective.contains(XiniModifier.VOLATILE)
                || protection.singleFileHolds(path, XiniModifier.READ_ONLY, XiniModifier.VOLATILE)) {
            return 0;
        }
        final Declaration primary = Objects.requireNonNull(occurrences.getLast(), "occurrences element");
        if (!diagnostics.isEnabled(XiniModifierCodes.VOLATILE_READ_ONLY, primary.keySpan())) {
            return 0;
        }
        final Span readOnlySite = Objects.requireNonNull(united.site(XiniModifier.READ_ONLY), "read-only site");
        final Span volatileSite = Objects.requireNonNull(united.site(XiniModifier.VOLATILE), "volatile site");
        ModifierReports.exclusiveAcrossFiles(diagnostics, primary.keySpan(), readOnlySite, volatileSite);
        return 1;
    }

    /**
     * Reports inferred-kind transitions between consecutive file winners.
     *
     * @param diagnostics active collector
     * @param occurrences declarations in ascending rank and source order
     * @param documents containing document parallel to each occurrence
     * @param remaining remaining report allowance
     * @return number of emitted reports
     * @throws NullPointerException if an argument or element is {@code null}
     * @throws IllegalArgumentException if list sizes differ or {@code remaining} is negative
     */
    static int kindChanges(@NotNull final Diagnostics diagnostics, @NotNull final List<Declaration> occurrences,
                           @NotNull final List<XiniDocument> documents, final int remaining) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(occurrences, "occurrences");
        Objects.requireNonNull(documents, "documents");
        if (occurrences.size() != documents.size()) {
            throw new IllegalArgumentException("occurrences and documents must have equal size");
        }
        if (remaining < 0) {
            throw new IllegalArgumentException("remaining must not be negative");
        }
        Declaration previous = null;
        String previousFile = "";
        XiniValueKind previousKind = null;
        int reports = 0;
        int start = 0;
        while (start < occurrences.size()) {
            final Declaration first = Objects.requireNonNull(occurrences.get(start), "occurrences element");
            final XiniDocument document = Objects.requireNonNull(documents.get(start), "documents element");
            int end = start + 1;
            while (end < occurrences.size() && occurrences.get(end).resource().equals(first.resource())) {
                end++;
            }
            final boolean firstWins = document.level() == XiniLevel.INI
                    && document.options().profile() == XiniProfile.WINDOWS;
            final Declaration winner = firstWins ? firstValue(occurrences.subList(start, end))
                    : occurrences.get(end - 1);
            final XiniValue value = winner.value();
            final XiniValueKind kind = kind(document, value);
            if (kind != null) {
                if (previous != null && previousKind != kind && reports < remaining
                        && diagnostics.isEnabled(XiniTypeCodes.OVERRIDE_CHANGES_KIND, winner.keySpan())) {
                    TypeReports.overrideChangesKind(diagnostics, previous,
                            previousKind.name().toLowerCase(Locale.ROOT), winner,
                            kind.name().toLowerCase(Locale.ROOT), previousFile);
                    reports++;
                }
                previous = winner;
                previousFile = document.unit().name();
                previousKind = kind;
            }
            start = end;
        }
        return reports;
    }

    /**
     * Returns the first occurrence with a value.
     *
     * @param occurrences non-empty declarations of one key in one file, in source order
     * @return first declaration with a value, or the first one when none has a value
     */
    @NotNull
    private static Declaration firstValue(@NotNull final List<Declaration> occurrences) {
        for (final Declaration occurrence : occurrences) {
            if (occurrence.value() != null) {
                return occurrence;
            }
        }
        return occurrences.getFirst();
    }

    /**
     * Returns the comparable kind of one file winner.
     *
     * @param document containing document
     * @param value optional winner value
     * @return comparable kind, or {@code null} for absent and computed values
     */
    @Nullable
    private static XiniValueKind kind(@NotNull final XiniDocument document, @Nullable final XiniValue value) {
        if (value == null || value instanceof XiniValue.Script) {
            return null;
        }
        return (document.level() == XiniLevel.INI ? LiteralClassifier.accessValue(value) : value).kind();
    }
}
