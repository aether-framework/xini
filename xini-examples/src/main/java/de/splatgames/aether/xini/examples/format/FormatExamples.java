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

package de.splatgames.aether.xini.examples.format;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.format.XiniFormatOptions;
import de.splatgames.aether.xini.format.XiniFormatResult;
import de.splatgames.aether.xini.format.XiniFormatter;
import org.jetbrains.annotations.NotNull;

/**
 * Demonstrates verified formatting and immutable formatter options.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FormatExamples {

    /**
     * Prevents construction of the examples namespace.
     */
    private FormatExamples() {
    }

    /**
     * Formats one XINI source unit and returns verified complete output.
     *
     * @return canonical XINI text with a final line terminator
     */
    @NotNull
    public static String formatXini() {
        // @formatter:off
        // @start region="formatXini"
        final XiniFormatResult result = XiniFormatter.create().format(SourceUnit.standalone(
                SourceText.of("app.xini", "#xini 1\nsecret read-only [db]\nport:int=5432\n")));
        return result.text();
        // @end
        // @formatter:on
    }

    /**
     * Formats a structured check expression after the file explicitly allows scripts.
     *
     * @return canonical XINI text with script operator spacing
     */
    @NotNull
    public static String formatScript() {
        // @formatter:off
        // @start region="formatScript"
        final XiniFormatResult result = XiniFormatter.create().format(SourceUnit.standalone(SourceText.of("app.xini",
                """
                #xini 1
                #scripts allow
                [db]
                port: int = 5432
                check valid = self.port>0&&self.port<65536
                """)));
        return result.text();
        // @end
        // @formatter:on
    }

    /**
     * Formats one XINI source unit with options that indent conditional branches.
     *
     * @return canonical XINI text with the branch items indented
     */
    @NotNull
    public static String formatOptions() {
        // @formatter:off
        // @start region="formatOptions"
        final XiniFormatOptions options = XiniFormatOptions.builder()
                .indentBranches(true)
                .build();
        final XiniFormatResult result = XiniFormatter.create(options).format(SourceUnit.standalone(
                SourceText.of("app.xini", "#xini 1\n#if DEBUG\nlevel=\"debug\"\n#endif\n")));
        return result.text();
        // @end
        // @formatter:on
    }
}
