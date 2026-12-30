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

package de.splatgames.aether.xini.load;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.read.XiniRender;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests successful and failed load result access, rendering and duplicate code projection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("removal")
class XiniLoadResultTest {

    /**
     * Temporary directory for unreadable-path cases.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("successful results publish the configuration, warnings and a content-free summary")
    void successfulResultPublishesConfigWarningsAndContentFreeSummary() {
        final XiniLoadResult result = Xini.tryLoad(XiniSource.text("markerless.xini", "key = value\n"));
        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.configOrNull()).isSameAs(result.config()),
                () -> assertThat(result.configOrThrow()).isSameAs(result.config()),
                () -> assertThat(result.codes()).containsExactly("XINI0005"),
                () -> assertThat(result.diagnostics()).singleElement().satisfies(diagnostic -> {
                    assertThat(diagnostic.file()).isEqualTo("mem:/markerless.xini");
                    assertThat(diagnostic.line()).isOne();
                    assertThat(diagnostic.column()).isOne();
                }),
                () -> assertThat(result.toString()).isEqualTo("XiniLoadResult[loaded, 1 diagnostic]"));
    }

    @Test
    @DisplayName("failed results separate checked and throwing access")
    void failedResultSeparatesCheckedAndThrowingAccess() {
        final XiniLoadResult result = Xini.tryParse("#xini 1\n = invalid\n");
        final XiniLoadException first = assertThrows(XiniLoadException.class, result::configOrThrow);
        final XiniLoadException second = assertThrows(XiniLoadException.class, result::configOrThrow);
        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.configOrNull()).isNull(),
                () -> assertThatThrownBy(result::config).isInstanceOf(IllegalStateException.class)
                        .hasMessage("the load result has errors"),
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first.diagnostics()).isEqualTo(result.diagnostics()),
                () -> assertThat(first.result()).isNotSameAs(first.result()),
                () -> assertThat(result.toString()).startsWith("XiniLoadResult[failed, "));
    }

    @Test
    @DisplayName("codes contain one entry per diagnostic and rendering reports an omitted tail")
    void codesContainOneEntryPerDiagnosticAndRenderMaximumAddsTail() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("three.xini", "abc"));
        final List<Diagnostic> diagnostics = new ArrayList<>();
        for (int offset = 0; offset < 3; offset++) {
            diagnostics.add(Diagnostic.builder(XiniSyntaxCodes.UNCLOSED_SECTION_HEADER,
                            Message.text("unclosed section " + offset))
                    .primary(unit.span(offset, offset + 1), null).build());
        }
        final Failure failure = Failure.of(DiagnosticList.of(diagnostics), RenderPlan.shortPlan(sources));
        final XiniLoadResult result = XiniLoadResult.failed(failure);
        assertAll(
                () -> assertThat(result.codes()).containsExactly("XINI0020", "XINI0020", "XINI0020"),
                () -> assertThat(result.diagnostics()).hasSize(3),
                () -> assertThat(result.render(XiniRender.plain().withMaxDiagnostics(1)))
                        .contains("unclosed section 0").doesNotContain("unclosed section 1")
                        .endsWith("... and 2 more diagnostics"));
    }

    @Test
    @DisplayName("a real load reports the complete count after the error limit")
    void realLoadReportsTheCompleteCountAfterTheErrorLimit() {
        final XiniLoadResult result = Xini.tryParse("#xini 1\n" + " = bad\n".repeat(150));
        final XiniLoadException exception = assertThrows(XiniLoadException.class, result::configOrThrow);
        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(exception.code()).isEqualTo("XINI0024"),
                () -> assertThat(result.diagnostics()).hasSize(101),
                () -> assertThat(result.codes()).containsOnly("XINI0024", "XINI5010"),
                () -> assertThat(result.diagnostics().getLast().message())
                        .isEqualTo("50 further errors not reported; a load reports at most 100"),
                () -> assertThat(exception.getMessage()).endsWith("... and 145 more errors"));
    }

    @Test
    @DisplayName("a real successful load caps duplicate-key warnings once")
    void realSuccessfulLoadCapsDuplicateKeyWarningsOnce() {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < 300; index++) {
            text.append("key = ").append(index).append('\n');
        }
        final XiniLoadResult result = Xini.tryLoad(XiniSource.text("duplicates.ini", text.toString()));
        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.diagnostics()).hasSize(101),
                () -> assertThat(result.codes()).containsOnly("XINI1202", "XINI5010"),
                () -> assertThat(result.diagnostics().getLast().message())
                        .isEqualTo("199 further warnings not reported; a load reports at most 100"));
    }

    @Test
    @DisplayName("load renderings name the load limit that refused the file")
    void loadRenderingsNameTheLoadLimit() {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        for (int index = 0; index <= 20; index++) {
            files.put("file" + index + ".xini", "#xini 1\n#include 'file" + (index + 1) + ".xini'\n");
        }
        files.put("file21.xini", "#xini 1\nkey = value\n");
        final XiniLoadResult result = Xini.tryLoad(XiniSource.memory(files, "file0.xini"));
        final XiniLoadException exception = assertThrows(XiniLoadException.class, result::configOrThrow);
        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.render()).contains("`LoadLimits.withMaxIncludeDepth(int)`"),
                () -> assertThat(exception.render()).contains("`LoadLimits.withMaxIncludeDepth(int)`"),
                () -> assertThat(result.diagnostics()).allSatisfy(diagnostic ->
                        assertThat(diagnostic.render()).contains("`LoadLimits.withMaxIncludeDepth(int)`")));
    }

    @Test
    @DisplayName("a missing path is a locationless diagnostic failure")
    void missingPathIsALocationlessDiagnosticFailure() {
        final XiniLoadResult result = Xini.tryLoad(this.tempDir.resolve("missing.xini"));
        assertThat(result.hasErrors()).isTrue();
        assertThat(result.diagnostics()).singleElement().satisfies(diagnostic -> assertAll(
                () -> assertThat(diagnostic.code()).isEqualTo("XINI1405"),
                () -> assertThat(diagnostic.file()).isNull(),
                () -> assertThat(diagnostic.line()).isZero(),
                () -> assertThat(diagnostic.column()).isZero(),
                () -> assertThat(diagnostic.message()).contains("file does not exist")));
    }

    @Test
    @DisplayName("non-throwing loads retain programming errors as exceptions")
    void tryLoadRetainsProgrammingErrors() {
        final XiniSource foreign = new ForeignSource();
        assertAll(
                () -> assertThatThrownBy(() -> Xini.tryLoad((Path) null))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> Xini.tryLoad((XiniSource) null))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> Xini.tryLoad(foreign))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> Xini.tryParse(null))
                        .isInstanceOf(NullPointerException.class));
    }

    /**
     * Supplies a source implementation not created by the facade.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ForeignSource implements XiniSource {

        /**
         * Creates the foreign test source.
         */
        private ForeignSource() {
        }

        /**
         * Returns a fixed source name.
         *
         * @return {@code foreign}
         */
        @NotNull
        @Override
        public String name() {
            return "foreign";
        }
    }
}
