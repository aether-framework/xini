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

package de.splatgames.aether.xini.cli.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.xini.cli.diagnostic.XiniCliCodes;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Names what {@code xini export} does with a computed key, spelled {@code evaluate}, {@code source} and {@code omit}.
 *
 * <p>The command line grants no script, so {@code evaluate} fails a file with a computed key with {@code XINI4100}
 * and {@code source} with one {@code XINI4102} per computed key; only {@code omit} exports such a file, without the
 * computed keys. A JSON export has no form for a script, so {@code source} is accepted only with {@code --format xini}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public enum ExportComputed {

    /**
     * Each computed key is evaluated; without a granted script this fails the file. This is the default.
     */
    EVALUATE,

    /**
     * Each computed key is written as its script source; without a granted script this fails the file.
     */
    SOURCE,

    /**
     * Computed keys are not written.
     */
    OMIT;

    /**
     * Returns the store's policy for the parsed options, where {@code --omit-computed} means {@link #OMIT}.
     *
     * @param options the parsed options of an export
     * @return the policy the store applies to computed keys
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    static XiniExport.Computed policy(@NotNull final ParsedOptions options) {
        Objects.requireNonNull(options, "options");
        if (options.get(XiniDriver.OMIT_COMPUTED)) {
            return XiniExport.Computed.OMIT;
        }
        return switch (options.get(XiniDriver.COMPUTED)) {
            case EVALUATE -> XiniExport.Computed.EVALUATE;
            case SOURCE -> XiniExport.Computed.SOURCE;
            case OMIT -> XiniExport.Computed.OMIT;
        };
    }

    /**
     * Returns the refusal of {@code --computed source} in a JSON export, before the run writes anything.
     *
     * @param options the parsed options of an export
     * @return the {@code XINI7111} diagnostic, or {@code null} when the combination is accepted
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @Nullable
    public static Diagnostic refusal(@NotNull final ParsedOptions options) {
        Objects.requireNonNull(options, "options");
        if (options.get(XiniDriver.COMPUTED) != SOURCE || options.get(XiniDriver.FORMAT) != ExportFormat.JSON) {
            return null;
        }
        return Diagnostic.builder(XiniCliCodes.BAD_OPTION_VALUE, XiniCliCodes.BAD_OPTION_VALUE.message(
                Arg.code("option", "--computed"), Arg.code("value", "source"),
                Arg.text("expected", "`evaluate` or `omit` with `--format json`; `source` needs `--format xini`")))
                .build();
    }
}
