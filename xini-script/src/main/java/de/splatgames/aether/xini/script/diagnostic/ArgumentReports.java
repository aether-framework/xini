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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Writes the report about a wrong number of arguments, which calls in bodies and type annotations share.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class ArgumentReports {
    /**
     * Prevents construction of the static helper.
     */
    private ArgumentReports() {
        throw new AssertionError("no instances");
    }

    /**
     * Writes the report {@code XINI2305}.
     *
     * @param span span of the call or of the type
     * @param name the name of what takes the arguments
     * @param expected number of arguments it takes
     * @param found number of arguments written
     * @return the report
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic wrongCount(@NotNull final Span span, @NotNull final String name, final int expected,
                                        final int found) {
        return Diagnostic.builder(XiniScriptCodes.WRONG_ARGUMENT_COUNT, XiniScriptCodes.WRONG_ARGUMENT_COUNT.message(
                Arg.code("name", name), Arg.text("expected", expected + (expected == 1 ? " argument" : " arguments")),
                Arg.number("found", found))).primary(span, null).build();
    }
}
