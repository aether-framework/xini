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

package de.splatgames.aether.xini.syntax.parse;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.testkit.invariant.Invariants;
import de.splatgames.aether.xini.syntax.view.script.declaration.LibraryAttributeView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeParamListView;
import de.splatgames.aether.xini.syntax.view.script.declaration.WhereClauseView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes the header and the script block of library files against bounded recovery invariants.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class LibraryParseFuzzTest {

    /**
     * Maximum arbitrary input bytes decoded into one file.
     */
    private static final int MAX_BYTES = 4_096;

    /**
     * Feeds one bounded text through the script block and the header of a library file.
     *
     * @param data arbitrary bytes
     * @throws Exception if a reusable tree invariant cannot complete
     */
    @FuzzTest(maxDuration = "10s")
    @Timeout(60)
    @DisplayName("arbitrary library files preserve parser invariants")
    void arbitraryLibrary(@NotNull final byte[] data) throws Exception {
        final String text = new String(data, 0, Math.min(data.length, MAX_BYTES), StandardCharsets.UTF_8);
        verify("#xini 1.1\nscript { " + text + " }\nk = 1\n");
        verify("#xini 1.1\n" + text);
    }

    /**
     * Applies the lossless, deterministic and total-view oracles to one file.
     *
     * @param source complete library source
     * @throws Exception if a reusable tree invariant cannot complete
     */
    private static void verify(@NotNull final String source) throws Exception {
        Invariants.lossless(input -> ScriptParseSupport.library(input).tree()).check(source);
        Invariants.rangeConsistency(input -> ScriptParseSupport.library(input).tree()).check(source);
        final ScriptParseSupport.Parsed first = ScriptParseSupport.library(source);
        final ScriptParseSupport.Parsed second = ScriptParseSupport.library(source);
        assertThat(second.dump()).isEqualTo(first.dump());
        assertThat(second.diagnostics()).isEqualTo(first.diagnostics());
        assertThat(first.reported()).allSatisfy(
                diagnostic -> assertThat(diagnostic.code().id()).startsWith("XINI"));
        for (final SyntaxNode node : first.tree().root().descendants()) {
            if (LibraryAttributeView.TYPE.accepts(node.kind())) {
                assertThat(new LibraryAttributeView(node).argument("")).isNull();
            } else if (TypeParamListView.TYPE.accepts(node.kind())) {
                assertThat(new TypeParamListView(node).parameters()).doesNotContainNull();
            } else if (WhereClauseView.TYPE.accepts(node.kind())) {
                assertThat(new WhereClauseView(node).bound()).isNotNull();
            }
        }
    }
}
