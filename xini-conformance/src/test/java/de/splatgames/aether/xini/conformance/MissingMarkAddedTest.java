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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Adds the mark that the first message about a file of the corpus calls missing and parses the file again.
 *
 * <p>The message must be gone then. Another one may follow, because an added opening bracket needs its closing one.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(120)
final class MissingMarkAddedTest {

    /**
     * A message that calls one or more marks missing.
     */
    private static final Pattern MISSING = Pattern.compile("missing (`.*`) (before|at|after) .*");

    /**
     * A mark in such a message.
     */
    private static final Pattern MARK = Pattern.compile("`([^`]+)`");

    /**
     * Parses one file with structured scripts.
     *
     * @param text text of the file
     * @return its errors
     */
    @NotNull
    private static List<Diagnostic> parse(@NotNull final String text) {
        final Language language = XiniLanguage.xini(XiniParseOptions.defaults()
                .withScriptStructure(ScriptStructure.STRUCTURED)).language();
        final Diagnostics diagnostics = language.newDiagnostics();
        final var _ = language.parse(SourceUnit.standalone(SourceText.of("input.xini", text)), diagnostics,
                Cancellation.NONE);
        return diagnostics.snapshot().all().stream()
                .filter(found -> found.severity() == Severity.ERROR).toList();
    }

    /**
     * Checks every file of the corpus whose first error names a missing mark.
     */
    @Test
    @DisplayName("adding a mark that a message calls missing takes the error away")
    void theAddedMarkIsAccepted() {
        final List<String> problems = new ArrayList<>();
        int followed = 0;
        for (final CorpusInputs.Input input : CorpusInputs.every(ConformanceLayout.ROOT)) {
            final String text = new String(input.root(), StandardCharsets.UTF_8);
            if (!input.text() || !text.startsWith("#xini")) {
                continue;
            }
            final List<Diagnostic> before = parse(text);
            final Matcher missing = MISSING.matcher(
                    before.isEmpty() ? "" : before.getFirst().message().toPlainString());
            if (!missing.matches()) {
                continue;
            }
            followed++;
            final Span span = before.getFirst().anchorSpan();
            final int place = "before".equals(missing.group(2)) ? span.start() : span.end();
            final Matcher marks = MARK.matcher(missing.group(1));
            boolean gone = false;
            while (marks.find() && !gone) {
                final List<Diagnostic> after = parse(text.substring(0, place) + ' ' + marks.group(1) + ' '
                        + text.substring(place));
                gone = after.size() < before.size()
                        || !after.getFirst().message().toPlainString().equals(missing.group());
            }
            if (!gone) {
                problems.add(input.label() + ": " + missing.group());
            }
        }

        assertThat(problems).isEmpty();
        assertThat(followed).isGreaterThanOrEqualTo(10);
    }
}
