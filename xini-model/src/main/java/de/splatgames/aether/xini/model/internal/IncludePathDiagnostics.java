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

package de.splatgames.aether.xini.model.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.load.IncludePathCheck;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Builds include-path diagnostics at the model package-graph join point.
 *
 * <p>The path checker remains independent of diagnostics. This factory combines its result with a caller-selected span
 * while avoiding the rejected path as a diagnostic argument.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class IncludePathDiagnostics {

    /**
     * Prevents construction of the diagnostic factory.
     *
     * @throws AssertionError always
     */
    private IncludePathDiagnostics() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds {@code XINI1401} from a rejected path without retaining its written text as an argument.
     *
     * @param span the path-literal span to label
     * @param rejected the rejected check carrying the stable reason
     * @return a new error diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Diagnostic invalid(@NotNull final Span span, @NotNull final IncludePathCheck.Rejected rejected) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(rejected, "rejected");
        return Diagnostic.builder(XiniIncludeCodes.INVALID_INCLUDE_PATH,
                        XiniIncludeCodes.INVALID_INCLUDE_PATH.message(Arg.text("reason", rejected.reason())))
                .primary(span, null)
                .build();
    }

    /**
     * Builds {@code XINI1417} for a target with the reserved prefix.
     *
     * @param span the path-literal span to label
     * @return a new error diagnostic
     * @throws NullPointerException if {@code span} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Diagnostic reservedScheme(@NotNull final Span span) {
        Objects.requireNonNull(span, "span");
        return Diagnostic.builder(XiniIncludeCodes.RESERVED_SCHEME, XiniIncludeCodes.RESERVED_SCHEME.message())
                .primary(span, null)
                .help("rename the file or use a relative path")
                .build();
    }

    /**
     * Builds {@code XINI1415} and ordered repair help for a platform-dependent spelling.
     *
     * @param span the path-literal span to label
     * @param accepted the accepted check carrying written and portability facts
     * @return a new warning diagnostic, or {@code null} when the path is portable
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static Diagnostic nonPortable(@NotNull final Span span, @NotNull final IncludePathCheck.Accepted accepted) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(accepted, "accepted");
        if (accepted.isPortable()) {
            return null;
        }
        final String reason;
        if (accepted.backslash() && accepted.isAbsolute()) {
            reason = "it contains a backslash and is absolute";
        } else if (accepted.backslash()) {
            reason = "it contains a backslash";
        } else {
            reason = "it is absolute";
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniIncludeCodes.NON_PORTABLE_INCLUDE,
                        XiniIncludeCodes.NON_PORTABLE_INCLUDE.message(
                                Arg.path("path", accepted.written()), Arg.text("reason", reason)))
                .primary(span, null);
        if (accepted.backslash()) {
            final String slashes = accepted.written().replace('\\', '/');
            final Diagnostic.Builder _ = builder.help(slashes.indexOf('\'') >= 0
                    ? "use \"/\" as the separator" : "write '" + slashes + "'");
        }
        if (accepted.isAbsolute()) {
            final Diagnostic.Builder _ = builder.help(
                    "an absolute path ties this file to one machine layout; use a path relative to this file");
        }
        return builder.build();
    }
}
