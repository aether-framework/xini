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

package de.splatgames.aether.xini.model.internal.include;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.support.ProcessorTime;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies include-directive reading and its local diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludeReaderTest {

    @Test
    @DisplayName("does not scan an include enclosed by conditional markers")
    void doesNotScanIncludeEnclosedByConditionalMarkers() {
        final XiniDocument document = XiniDocument.parse("input.xini", """
                #xini 1
                #if enabled
                #include 'hidden.xini'
                #endif
                #include 'visible.xini'
                """);
        final IncludeReader reader = new IncludeReader(options());

        final var lines = reader.scan(document, Cancellation.NONE);

        assertThat(lines).extracting(line -> line.request()).doesNotContain("hidden.xini");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a condition on the minor version decides about an include by the marker of the file")
    @CsvSource({"#xini 1, old.xini", "#xini 1.0, old.xini", "#xini 1.1, new.xini"})
    void minorVersionDecidesAboutAnInclude(@NotNull final String marker, @NotNull final String expected) {
        final XiniDocument document = XiniDocument.parse("input.xini", marker + """

                #if xini.minor >= 1
                #include 'new.xini'
                #else
                #include 'old.xini'
                #endif
                """);
        final IncludeReader reader = new IncludeReader(options());

        final var lines = reader.scan(document, Cancellation.NONE);

        assertThat(lines).extracting(line -> line.request()).containsExactly(expected);
    }

    @Test
    @DisplayName("skips a bare path and retains the following valid directive")
    void skipsBarePathAndRetainsFollowingValidDirective() {
        final XiniDocument document = XiniDocument.parse("input.xini", """
                #xini 1
                #include bare.xini
                #include 'valid.xini'
                """);
        final IncludeReader reader = new IncludeReader(options());

        final var lines = reader.scan(document, Cancellation.NONE);

        assertThat(lines).extracting(line -> line.request()).containsExactly("valid.xini");
    }

    @Test
    @DisplayName("does not scan unsupported XINI versions or INI files")
    void skipsUnsupportedVersionAndIniLevel() {
        final IncludeReader reader = new IncludeReader(options());
        final XiniDocument unsupported = XiniDocument.parse("input.xini", "#xini 2\n#include 'a.xini'\n");
        final XiniDocument ini = XiniDocument.parse("legacy.ini", "#include 'a.xini'\nkey=value\n");

        assertAll(
                () -> assertThat(reader.scan(unsupported, Cancellation.NONE)).isEmpty(),
                () -> assertThat(reader.scan(ini, Cancellation.NONE)).isEmpty());
    }

    @Test
    @DisplayName("retains raw paths verbatim and reports reserved include arguments")
    void rawPathAndReservedArgument() {
        final XiniDocument document = XiniDocument.parse("input.xini", """
                #xini 1
                #include 'a\\b.xini'
                #include 'c.xini' as c
                """);
        final IncludeReader reader = new IncludeReader(options());

        final var lines = reader.scan(document, Cancellation.NONE);
        final var diagnostics = reader.diagnostics(document.unit().id());

        assertAll(
                () -> assertThat(lines).extracting(line -> line.written()).containsExactly("a\\b.xini"),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1415", "XINI1402"),
                () -> assertThat(diagnostics.getLast().anchorSpan().start()).isEqualTo(46));
    }

    @Test
    @DisplayName("an include target with the reserved xini: prefix is XINI1417 and never a request, also optional")
    void reservedSchemeIsRejectedWithoutRequest() {
        final XiniDocument document = XiniDocument.parse("input.xini", """
                #xini 1
                #include 'xini:std/a.xini'
                #include? 'XINI:std/b.xini'
                #include 'xinix:c.xini'
                #include 'xini/d.xini'
                """);
        final IncludeReader reader = new IncludeReader(options());

        final var lines = reader.scan(document, Cancellation.NONE);
        final var diagnostics = reader.diagnostics(document.unit().id());

        assertAll(
                () -> assertThat(lines).extracting(line -> line.request()).containsExactly("xini/d.xini"),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1417", "XINI1417", "XINI1401"),
                () -> assertThat(diagnostics.getFirst().notes())
                        .anyMatch(note -> note.message().toPlainString().contains("rename the file")));
    }

    @Test
    @DisplayName("the prefix match is ASCII only and starts at the first character of the written path")
    void reservedSchemeIsAsciiAndAnchored() {
        final XiniDocument document = XiniDocument.parse("input.xini", """
                #xini 1
                #include 'x\u0131ni:a'
                #include 'x\u0130ni:a'
                #include ' xini:a'
                """);
        final IncludeReader reader = new IncludeReader(options());

        reader.scan(document, Cancellation.NONE);

        assertThat(reader.diagnostics(document.unit().id())).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI1401", "XINI1401", "XINI1401");
    }

    @Test
    @DisplayName("only includes in taken well-formed conditional branches are decoded")
    void conditionalIncludes() {
        final XiniDocument document = XiniDocument.parse("input.xini", """
                #xini 1
                #if true
                #include 'yes.xini'
                #if false
                #include "bad\\q.xini"
                #else
                #include 'nested.xini'
                #endif
                #else
                #include bare.xini
                #endif
                #include 'plain.xini'
                """);
        final IncludeReader reader = new IncludeReader(options());

        final var lines = reader.scan(document, Cancellation.NONE);

        assertAll(
                () -> assertThat(lines).extracting(line -> line.request())
                        .containsExactly("yes.xini", "nested.xini", "plain.xini"),
                () -> assertThat(reader.diagnostics(document.unit().id())).isEmpty());
    }

    @Test
    @DisplayName("an error inside an active conditional branch does not end include scanning")
    void errorInsideActiveBranchDoesNotEndScanning() {
        final XiniDocument document = XiniDocument.parse("input.xini", """
                #xini 1
                #if true
                #scripts invalid
                #include 'after-error.xini'
                #endif
                """);
        final IncludeReader reader = new IncludeReader(options());

        final var lines = reader.scan(document, Cancellation.NONE);

        assertAll(
                () -> assertThat(document.diagnostics()).isNotEmpty(),
                () -> assertThat(lines).extracting(line -> line.request()).containsExactly("after-error.xini"));
    }

    @Test
    @DisplayName("a conditional group crossing from the header into the root section can include")
    void crossingGroupInclude() {
        final XiniDocument document = XiniDocument.parse("input.xini", """
                #xini 1
                #if ENABLED
                #include 'enabled.xini'
                key = 1
                #endif
                """);
        final XiniSymbols symbols = XiniSymbols.platform().toBuilder().define("ENABLED").build();
        final IncludeReader reader = new IncludeReader(options().withSymbols(symbols));

        final var lines = reader.scan(document, Cancellation.NONE);

        assertThat(lines).extracting(line -> line.request()).containsExactly("enabled.xini");
    }

    @Test
    @DisplayName("malformed conditional groups are skipped without decoding their includes")
    void malformedConditionalGroupIsUnchecked() {
        final XiniDocument document = XiniDocument.parse("input.xini", """
                #xini 1
                #if true
                #include "bad\\q.xini"
                """);
        final IncludeReader reader = new IncludeReader(options());

        final var lines = reader.scan(document, Cancellation.NONE);

        assertAll(
                () -> assertThat(lines).isEmpty(),
                () -> assertThat(reader.diagnostics(document.unit().id())).isEmpty());
    }

    @Test
    @DisplayName("conditional scanning polls cancellation within each block of visited elements")
    void cancellationDuringConditionalScan() {
        ProcessorTime.within(Duration.ofSeconds(30), () -> {
            final StringBuilder source = new StringBuilder("#xini 1\n#if false\n");
            for (int index = 0; index < 10_000; index++) {
                source.append("#include 'inactive.xini'\n");
            }
            source.append("#endif\n");
            final XiniDocument document = XiniDocument.parse("input.xini", source.toString());
            final IncludeReader reader = new IncludeReader(options());
            final AtomicBoolean groupPoll = new AtomicBoolean();
            final Cancellation cancellation = () -> {
                final boolean fromGroup = StackWalker.getInstance().walk(frames -> frames.anyMatch(frame ->
                        frame.getClassName().equals(IncludeReader.class.getName())
                                && frame.getMethodName().equals("scanGroup")));
                groupPoll.compareAndSet(false, fromGroup);
                return groupPoll.get();
            };

            assertThatThrownBy(() -> reader.scan(document, cancellation))
                    .isInstanceOf(CancelledException.class);
            assertThat(groupPoll).isTrue();
        });
    }

    @Test
    @DisplayName("unknown escape labels include an entire astral character")
    void unknownEscapeLabelsEntireAstralCharacter() {
        final XiniDocument document = XiniDocument.parse("input.xini", "#xini 1\n#include \"a\\😀.xini\"\n");
        final IncludeReader reader = new IncludeReader(options());

        reader.scan(document, Cancellation.NONE);
        final Diagnostic diagnostic = reader.diagnostics(document.unit().id()).getFirst();

        assertAll(
                () -> assertThat(diagnostic.code().id()).isEqualTo("XINI1001"),
                () -> assertThat(diagnostic.anchorSpan().start()).isEqualTo(19),
                () -> assertThat(diagnostic.anchorSpan().end()).isEqualTo(22));
    }

    /**
     * Creates authority-free options for direct scanner tests.
     *
     * @return load options with an empty resource snapshot
     */
    @NotNull
    private static XiniLoadOptions options() {
        return XiniLoadOptions.of(XiniResolvers.snapshot(ResourceResolvers.denyAll()));
    }
}
