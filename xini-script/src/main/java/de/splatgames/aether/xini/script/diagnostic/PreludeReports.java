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

package de.splatgames.aether.xini.script.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Starts the reports about names of the library module {@code xini.prelude}.
 *
 * <p>The collection of items, the scopes, the types and the bodies all meet these names. They share the texts here and
 * add only what each of them knows.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class PreludeReports {
    /**
     * Prevents construction of the static helper.
     */
    private PreludeReports() {
        throw new AssertionError("no instances");
    }

    /**
     * Starts the report {@code XINI0008} for a name that the version of the file does not have.
     *
     * @param span span of the name as written
     * @param member the name as written
     * @param needed minor version that has the name
     * @param declared minor version that the file declares
     * @return the open report, with its help line
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic.Builder needsVersion(@NotNull final Span span, @NotNull final String member,
                                                  final int needed, final int declared) {
        return Diagnostic.builder(XiniSyntaxCodes.NEEDS_VERSION, XiniSyntaxCodes.NEEDS_VERSION.message(
                        Arg.code("member", member), Arg.text("n", "1." + needed), Arg.text("m", "1." + declared)))
                .primary(span, null)
                .help("raise the header to `#xini 1." + needed + "`");
    }

    /**
     * Starts the report {@code XINI2814} for a name that hides a check function.
     *
     * @param span span of the name where it is bound
     * @param name the name, already masked where a secret script needs it
     * @param path full path of the hidden function, masked like the name
     * @return the open report, without a help line
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic.Builder checkFunctionHidden(@NotNull final Span span, @NotNull final String name,
                                                         @NotNull final String path) {
        return Diagnostic.builder(XiniScriptCodes.CHECK_FUNCTION_HIDDEN, XiniScriptCodes.CHECK_FUNCTION_HIDDEN.message(
                Arg.code("name", name), Arg.code("path", path))).primary(span, null);
    }

    /**
     * Writes the help line of {@code XINI2814}, which names the hidden function.
     *
     * @param path full path of the hidden function
     * @return the help line
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public static String checkFunctionHelp(@NotNull final String path) {
        return "rename it, or call `" + path + "` where the check is meant";
    }
}
