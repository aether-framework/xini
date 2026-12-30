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

package de.splatgames.aether.xini.examples;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.load.XiniLintLevel;
import de.splatgames.aether.xini.load.XiniLoadResult;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Provides compiled examples of the documentation check of a load and of its lint levels.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class DocumentationExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private DocumentationExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads a file with the documentation check turned on and lists what it reports.
     *
     * @param file the file to load
     * @return one entry per diagnostic, its severity, its code and its line and column, such as
     *     {@code WARNING XINI0120 5:30}
     * @throws de.splatgames.aether.xini.exception.XiniException if the loader is misconfigured
     */
    @NotNull
    public static List<String> checkDocumentation(@NotNull final Path file) {
        // @formatter:off
        // @start region="docsCheck"
        final XiniLoadResult result = Xini.loader()
                .checkDocumentation(true)                  // off by default
                .tryLoad(file);
        final List<String> report = new ArrayList<>();
        for (final XiniDiagnostic problem : result.diagnostics()) {
            report.add(problem.severity() + " " + problem.code()
                    + " " + problem.line() + ":" + problem.column());
        }
        return report;
        // @end
        // @formatter:on
    }

    /**
     * Loads a file with the documentation check turned on and broken links raised to errors.
     *
     * @param file the file to load
     * @return whether the load failed
     * @throws de.splatgames.aether.xini.exception.XiniException if the loader is misconfigured
     */
    public static boolean denyBrokenLinks(@NotNull final Path file) {
        // @formatter:off
        // @start region="docsLintDeny"
        final XiniLoadResult result = Xini.loader()
                .checkDocumentation(true)
                .lint("broken-doc-link", XiniLintLevel.DENY)   // or by its code: "XINI0120"
                .tryLoad(file);
        return result.hasErrors();                          // true: a broken link fails the load
        // @end
        // @formatter:on
    }
}
