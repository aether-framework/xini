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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.store.diagnostic.XiniExportCodes;
import de.splatgames.aether.xini.store.internal.Bounded;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Builds every diagnostic of an export.
 *
 * <p>This is the one place that decides what a message may carry: key paths, counts, limits, the kind of a value and
 * the name of a format. No method takes a value, so no value can enter a message; a path is bounded before it is used.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportReports {

    /**
     * Number of paths listed in the diagnostic of computed keys that cannot be evaluated.
     */
    static final int LISTED_PATHS = 16;

    /**
     * The format name in {@code XINI4103} for JSON.
     */
    static final String JSON_FORMAT = "JSON";

    /**
     * The format name in {@code XINI4103} for flattened XINI.
     */
    static final String FLAT_FORMAT = "flattened XINI";

    /**
     * Prevents construction of the stateless namespace.
     */
    private ExportReports() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports a snapshot that cannot be exported.
     *
     * @param reason the fixed reason text, never derived from a value
     * @return the {@code XINI4104} diagnostic
     */
    @NotNull
    static Diagnostic incomplete(@NotNull final String reason) {
        return Diagnostic.builder(XiniExportCodes.SNAPSHOT_INCOMPLETE,
                XiniExportCodes.SNAPSHOT_INCOMPLETE.message(Arg.text("reason", reason))).build();
    }

    /**
     * Reports computed keys whose files do not run scripts.
     *
     * @param paths the paths of all such keys, in output order
     * @return the {@code XINI4100} diagnostic listing up to {@value #LISTED_PATHS} paths
     * @throws NullPointerException if {@code paths} is {@code null}
     */
    @NotNull
    static Diagnostic computedNotEvaluable(@NotNull final List<XiniPath> paths) {
        Objects.requireNonNull(paths, "paths");
        final StringBuilder listed = new StringBuilder();
        final int shown = Math.min(paths.size(), LISTED_PATHS);
        for (int index = 0; index < shown; index++) {
            if (index > 0) {
                listed.append(", ");
            }
            listed.append('`').append(Bounded.path(paths.get(index).toString())).append('`');
        }
        if (paths.size() > shown) {
            listed.append(", and ").append(paths.size() - shown).append(" more");
        }
        return Diagnostic.builder(XiniExportCodes.COMPUTED_NOT_EVALUABLE,
                XiniExportCodes.COMPUTED_NOT_EVALUABLE.message(
                        Arg.count("count", paths.size(), "computed key", "computed keys"),
                        Arg.text("paths", listed))).build();
    }

    /**
     * Reports a computed key without an evaluated value.
     *
     * @param path the path of the key
     * @param site the span of the key
     * @return the {@code XINI4101} diagnostic
     */
    @NotNull
    static Diagnostic computedValueMissing(@NotNull final XiniPath path, @NotNull final Span site) {
        return Diagnostic.builder(XiniExportCodes.COMPUTED_VALUE_MISSING,
                XiniExportCodes.COMPUTED_VALUE_MISSING.message(Arg.code("path", Bounded.path(path.toString()))))
                .primary(site, "computed key").build();
    }

    /**
     * Reports a computed key whose script text is withheld.
     *
     * @param path the path of the key
     * @param site the span of the key
     * @return the {@code XINI4102} diagnostic
     */
    @NotNull
    static Diagnostic sourceUnavailable(@NotNull final XiniPath path, @NotNull final Span site) {
        return Diagnostic.builder(XiniExportCodes.SCRIPT_SOURCE_UNAVAILABLE,
                XiniExportCodes.SCRIPT_SOURCE_UNAVAILABLE.message(Arg.code("path", Bounded.path(path.toString()))))
                .primary(site, "computed key").build();
    }

    /**
     * Reports a computed key whose script cannot be written as source.
     *
     * @param path the path of the key
     * @param site the span of the key
     * @param reason the first thing the script takes from files that the export does not carry, or {@code null} for
     *         a secret key, whose script is not described
     * @return the {@code XINI4106} diagnostic
     */
    @NotNull
    static Diagnostic itemNotCarried(@NotNull final XiniPath path, @NotNull final Span site,
                                     @Nullable final String reason) {
        return Diagnostic.builder(XiniExportCodes.SCRIPT_ITEM_NOT_CARRIED,
                XiniExportCodes.SCRIPT_ITEM_NOT_CARRIED.message(Arg.code("path", Bounded.path(path.toString())),
                        Arg.text("reason", reason == null ? "it is a secret key" : Bounded.path(reason))))
                .primary(site, "computed key")
                .help("export with `Computed.EVALUATE` to write the values, with `Computed.OMIT` to leave the key out, "
                        + "or keep the file itself")
                .build();
    }

    /**
     * Reports a value that a format cannot write.
     *
     * @param path the path of the key
     * @param kind the kind of the value
     * @param format the name of the format, {@link #JSON_FORMAT} or {@link #FLAT_FORMAT}
     * @return the {@code XINI4103} diagnostic
     */
    @NotNull
    static Diagnostic notExportable(@NotNull final XiniPath path, @NotNull final XiniValueKind kind,
                                    @NotNull final String format) {
        return Diagnostic.builder(XiniExportCodes.VALUE_NOT_EXPORTABLE,
                XiniExportCodes.VALUE_NOT_EXPORTABLE.message(Arg.code("path", Bounded.path(path.toString())),
                        Arg.text("kind", kind.name().toLowerCase(Locale.ROOT)), Arg.text("format", format)))
                .build();
    }

    /**
     * Reports an export that exceeds its output limit.
     *
     * @param limit the limit in characters
     * @return the {@code XINI4105} diagnostic
     */
    @NotNull
    static Diagnostic tooLarge(final int limit) {
        return Diagnostic.builder(XiniExportCodes.EXPORT_TOO_LARGE,
                XiniExportCodes.EXPORT_TOO_LARGE.message(Arg.number("limit", limit))).build();
    }
}
