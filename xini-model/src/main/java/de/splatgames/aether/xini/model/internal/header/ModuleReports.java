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

package de.splatgames.aether.xini.model.internal.header;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.diagnostic.XiniModuleCodes;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Builds module-name diagnostics with bounded source text and both conflict sites.
 *
 * <p>Every user-controlled module name in a message is truncated to 63 UTF-16 units, including the ellipsis. Conflict
 * include notes compensate for renderers that reconstruct the include chain of the primary source unit only.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleReports {

    /**
     * Paths that a message can show inside single quotes without an escape or a cut.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final Pattern PLAIN_PATH = Pattern.compile("[A-Za-z0-9_./-]{1,60}");

    /**
     * Prevents construction of the static report factory.
     */
    private ModuleReports() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports one syntactically present but semantically invalid module name.
     *
     * @param diagnostics active query collector
     * @param token exact candidate token
     * @param reason stable lower-case validation reason
     * @throws NullPointerException if an argument is {@code null}
     */
    static void invalidName(@NotNull final Diagnostics diagnostics, @NotNull final SyntaxToken token,
                            @NotNull final String reason) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(token, "token");
        Objects.requireNonNull(reason, "reason");
        final Diagnostic diagnostic = Diagnostic.builder(XiniModuleCodes.INVALID_MODULE_NAME,
                        XiniModuleCodes.INVALID_MODULE_NAME.message(
                                Arg.code("text", ModelReports.bounded(token.text())), Arg.text("reason", reason)))
                .primary(token.span(), null)
                .help("write a dotted name of ASCII letters, digits and `_`, for example `#module app.base`")
                .build();
        diagnostics.emit(diagnostic);
    }

    /**
     * Reports a module name whose first part uses the reserved namespace.
     *
     * @param diagnostics active query collector
     * @param token exact validated candidate token
     * @throws NullPointerException if an argument is {@code null}
     */
    static void reservedName(@NotNull final Diagnostics diagnostics, @NotNull final SyntaxToken token) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(token, "token");
        final Diagnostic diagnostic = Diagnostic.builder(XiniModuleCodes.RESERVED_MODULE_NAMESPACE,
                        XiniModuleCodes.RESERVED_MODULE_NAMESPACE.message())
                .primary(token.span(), null)
                .help("choose a first part other than `xini`")
                .build();
        diagnostics.emit(diagnostic);
    }

    /**
     * Builds one two-site duplicate or case-only module-name diagnostic.
     *
     * @param conflict validated ordered conflict
     * @param graph source graph that owns both entries
     * @return a new diagnostic with the second entry as its primary site
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Diagnostic conflict(@NotNull final ModuleTable.Conflict conflict,
                               @NotNull final XiniSourceGraph graph) {
        Objects.requireNonNull(conflict, "conflict");
        Objects.requireNonNull(graph, "graph");
        final ModuleTable.Entry first = conflict.first();
        final ModuleTable.Entry second = conflict.second();
        final ModuleName firstName = Objects.requireNonNull(first.name(), "first name");
        final ModuleName secondName = Objects.requireNonNull(second.name(), "second name");
        final boolean stranger = ModuleTable.isModuleFile(first.resource())
                && !ModuleTable.isModuleFile(second.resource());
        final Diagnostic.Builder builder = switch (conflict.kind()) {
            case DUPLICATE_NAME -> Diagnostic.builder(XiniModuleCodes.DUPLICATE_MODULE_NAME,
                            XiniModuleCodes.DUPLICATE_MODULE_NAME.message(
                                    Arg.code("name", ModelReports.bounded(secondName.text()))))
                    .primary(Objects.requireNonNull(second.nameSpan(), "second name span"),
                            stranger ? "not a file of this module" : "second file with this name")
                    .secondary(Objects.requireNonNull(first.nameSpan(), "first name span"),
                            stranger ? "the `module.xini` of the module" : "first file with this name");
            case CASE_ONLY -> Diagnostic.builder(XiniModuleCodes.MODULE_NAMES_DIFFER_BY_CASE,
                            XiniModuleCodes.MODULE_NAMES_DIFFER_BY_CASE.message(
                                    Arg.code("a", ModelReports.bounded(secondName.text())),
                                    Arg.code("b", ModelReports.bounded(firstName.text()))))
                    .primary(Objects.requireNonNull(second.nameSpan(), "second name span"), "this name")
                    .secondary(Objects.requireNonNull(first.nameSpan(), "first name span"),
                            "differs only by case from this name");
        };
        ModelReports.enteringNote(builder, second.resource(), graph);
        ModelReports.enteringNote(builder, first.resource(), graph);
        final String help = switch (conflict.kind()) {
            case DUPLICATE_NAME -> duplicateHelp(first, second);
            case CASE_ONLY -> "module names are compared exactly; use one spelling for one module and distinct names "
                    + "otherwise";
        };
        final Diagnostic.Builder _ = builder.help(help);
        return builder.build();
    }

    /**
     * Says how a file with a taken name becomes part of the module, or what else ends the conflict.
     *
     * @param first entry that stands for the name
     * @param second reported entry
     * @return help text with at most one short relative path
     * @since 0.2.0
     */
    @NotNull
    private static String duplicateHelp(@NotNull final ModuleTable.Entry first,
                                        @NotNull final ModuleTable.Entry second) {
        if (!ModuleTable.isModuleFile(first.resource())) {
            return "remove one include or give one file another module name; a module of several files has a "
                    + "`module.xini` that includes the others";
        }
        if (ModuleTable.isModuleFile(second.resource())) {
            return "a module has one `module.xini`; remove one include or give one of the two another module name";
        }
        final String path = ModuleTable.pathFromModuleFile(first.resource(), second.resource());
        if (path == null) {
            return "the files of a module lie in the folder of its `module.xini` or below; move this file there and "
                    + "include it, or give it another module name";
        }
        return PLAIN_PATH.matcher(path).matches()
                ? "add `#include '" + path + "'` to `module.xini`, or give this file another module name"
                : "include this file in `module.xini`, or give it another module name";
    }
}
