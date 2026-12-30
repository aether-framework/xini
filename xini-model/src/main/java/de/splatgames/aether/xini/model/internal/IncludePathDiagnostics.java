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
import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.library.LibraryModules;
import de.splatgames.aether.xini.model.load.IncludePathCheck;
import de.splatgames.aether.xini.syntax.diagnostic.MessageTexts;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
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
                .help("the standard library needs `#xini 1.1`")
                .build();
    }

    /**
     * Builds {@code XINI1401} for a request with a reason of its own.
     *
     * @param span the path-literal span to label
     * @param reason why the request names no file
     * @return a new error diagnostic
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Diagnostic invalidBecause(@NotNull final Span span, @NotNull final String reason) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(reason, "reason");
        return Diagnostic.builder(XiniIncludeCodes.INVALID_INCLUDE_PATH,
                        XiniIncludeCodes.INVALID_INCLUDE_PATH.message(Arg.text("reason", reason)))
                .primary(span, null)
                .build();
    }

    /**
     * Builds {@code XINI1418} for a module id that names no module of the standard library.
     *
     * @param span the path-literal span to label
     * @param id the module id as written
     * @return a new error diagnostic
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Diagnostic unknownModule(@NotNull final Span span, @NotNull final String id) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(id, "id");
        final String close = EditDistance.bestMatch(id, LibraryModules.includable());
        return Diagnostic.builder(XiniIncludeCodes.UNKNOWN_LIBRARY_MODULE,
                        XiniIncludeCodes.UNKNOWN_LIBRARY_MODULE.message(
                                Arg.code("module", LibraryModules.SCHEME + ':' + MessageTexts.shortened(id, 60))))
                .primary(span, null)
                .help(close != null ? "did you mean `xini:" + close + "`?"
                        : "the modules a file includes are " + listed(LibraryModules.includable()))
                .build();
    }

    /**
     * Builds {@code XINI1419} for a prefix the host has not registered.
     *
     * @param span the path-literal span to label
     * @param prefix the prefix as written
     * @param help the help line that fits the prefix
     * @return a new error diagnostic
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static Diagnostic unknownPrefix(@NotNull final Span span, @NotNull final String prefix,
                                           @NotNull final String help) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(prefix, "prefix");
        Objects.requireNonNull(help, "help");
        return Diagnostic.builder(XiniIncludeCodes.UNKNOWN_INCLUDE_PREFIX,
                        XiniIncludeCodes.UNKNOWN_INCLUDE_PREFIX.message(
                                Arg.code("prefix", MessageTexts.shortened(prefix, 60) + ':')))
                .primary(span, null)
                .help(help)
                .build();
    }

    /**
     * Builds {@code XINI1420} for a malformed request of the standard library.
     *
     * @param span the path-literal span to label
     * @param request the whole request as written
     * @param module the module whose part the request names, or {@code null}
     * @return a new error diagnostic
     * @throws NullPointerException if {@code span} or {@code request} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static Diagnostic malformedLibrary(@NotNull final Span span, @NotNull final String request,
                                              @Nullable final String module) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(request, "request");
        return Diagnostic.builder(XiniIncludeCodes.MALFORMED_LIBRARY_REQUEST,
                        XiniIncludeCodes.MALFORMED_LIBRARY_REQUEST.message(
                                Arg.code("request", MessageTexts.shortened(request, 60))))
                .primary(span, null)
                .help(libraryHelp(module))
                .build();
    }

    /**
     * Returns the help of a malformed request of the standard library.
     *
     * @param module the module that holds the requested part, or {@code null}
     * @return the help text
     * @since 0.2.0
     */
    @NotNull
    private static String libraryHelp(@Nullable final String module) {
        if (module == null) {
            return "write `xini:` and a module id in lower case, without an extension";
        }
        return LibraryModules.isAlwaysLoaded(module)
                ? "`xini:" + module + "` is always loaded; remove the include"
                : "include the module: `xini:" + module + "`";
    }

    /**
     * Builds {@code XINI1422} for the include of a module that every file sees already.
     *
     * @param span the path-literal span to label
     * @param id the module id
     * @return a new warning diagnostic
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Diagnostic alwaysLoaded(@NotNull final Span span, @NotNull final String id) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(id, "id");
        return Diagnostic.builder(XiniIncludeCodes.ALWAYS_LOADED_INCLUDE,
                        XiniIncludeCodes.ALWAYS_LOADED_INCLUDE.message(
                                Arg.code("module", LibraryModules.SCHEME + ':' + id)))
                .primary(span, null)
                .help("prelude".equals(id) ? "the prelude is always visible; remove the include"
                        : "remove the include; declare `extern " + id + "` instead")
                .build();
    }

    /**
     * Lists module requests for a help line.
     *
     * @param ids module ids in order
     * @return the requests in backticks, joined by commas and a final "and"
     * @since 0.2.0
     */
    @NotNull
    private static String listed(@NotNull final List<String> ids) {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < ids.size(); index++) {
            if (index > 0) {
                text.append(index == ids.size() - 1 ? " and " : ", ");
            }
            text.append("`xini:").append(ids.get(index)).append('`');
        }
        return text.toString();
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
