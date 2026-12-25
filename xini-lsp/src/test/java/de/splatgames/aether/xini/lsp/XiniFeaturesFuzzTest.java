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

package de.splatgames.aether.xini.lsp;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import org.jetbrains.annotations.NotNull;
import de.splatgames.aether.nodes.ide.signature.SignatureHelp;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpTrigger;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Fuzzes every syntax and navigation feature through the analysis host at INI and XINI levels.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniFeaturesFuzzTest {

    /**
     * Maximum decoded source length charged before construction.
     */
    private static final int MAX_SOURCE_BYTES = 4_096;

    /**
     * Open document of the navigation fuzz.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Number of caret offsets each navigation input is asked at.
     */
    private static final int OFFSETS = 6;

    /**
     * Files with sites of every kind that the navigation fuzz mutates: keys, sections, an include, reads, script
     * items, quantity types, units in all their places and a secret key.
     */
    private static final List<String> TEMPLATES = List.of(
            "#xini 1\n#scripts allow\nunit Ticks { t = 1, sec = 20t }\na: Ticks = 40sec\nb: Ticks = ${ 2sec }\n"
                    + "d: duration = 1min30s\nscript { fn f(v: Ticks) -> Ticks = v; }\n",
            "#xini 1\n#scripts allow\n#include 'b.xini'\n[s]\nsecret read-only k = 1\nr = ${ root.s.k }\n"
                    + "script { fn g(x: int) -> int = x; }\nc = ${ g(2) }\ny = 3\n",
            "#xini 1\n#include 'b.xini'\nx: base::Ticks = 3t\nsecret p: base::Ticks = 40t\n[s]\nk = 1\n",
            "#xini 1\n#scripts allow\n[s]\nk: int = 1\nsecret t: string = \"a\"\n"
                    + "mut fn f(v: string) { self.k += 1; root.s.k = 2; self.t = v; }\n",
            "#xini 1\n#scripts allow\nport: u16 = 1\na = ${ max(1, int::MAX).abs() }\n"
                    + "b = ${ match [1].first() { Some(x) => x, None => 0 } }\n"
                    + "script { extern clock; fn f() -> Result<int, int> { Ok(clock::now().year()) } }\n");

    /**
     * The included file of every navigation input.
     */
    private static final String INCLUDED = "#xini 1\n#module base\npub unit Ticks { t = 1 }\ny = 2\n";

    /**
     * Start of the hover of a unit: the type that holds it, then its worth.
     */
    @NotNull
    private static final Pattern UNIT_HOVER = Pattern.compile("[^\\n]+\\n\\n```xini\\n[\\w#]+ = ");

    /**
     * The head of every generated postfix input: a quantity type with three units and the include of a named file.
     */
    private static final String POSTFIX_HEAD = "#xini 1\n#scripts allow\n#include 'b.xini'\n"
            + "unit Ticks { t = 1, sec = 20t, tick = 2t }\n";

    /**
     * Key types of the generated postfix inputs.
     */
    private static final List<String> POSTFIX_TYPES = List.of("Ticks", "duration", "size", "int", "Ticks?",
            "base::Ticks");

    /**
     * Receivers of the generated postfix units: integers in several spellings, non-integers and a key read.
     */
    private static final List<String> POSTFIX_RECEIVERS = List.of("30", "0x1F", "1_000", "(2 * 3)", "-4", "2.5",
            "\"s\"", "k0", "3_000_000_000");

    /**
     * Unit names of the generated postfix units: declared, built-in, unknown, reserved and raw.
     */
    private static final List<String> POSTFIX_UNITS = List.of("sec", "t", "tick", "s", "ms", "min", "MiB", "nope",
            "if", "r#sec");

    /**
     * Number of keys a generated postfix input holds at most.
     */
    private static final int POSTFIX_KEYS = 6;

    /**
     * Number of generated postfix inputs the share check builds.
     */
    private static final int POSTFIX_SAMPLES = 64;

    /**
     * Runs highlights, folds, symbols and selection over arbitrary bounded input.
     *
     * @param data arbitrary fuzz bytes
     */
    @FuzzTest(maxDuration = "30s")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("arbitrary syntax input never fails a provider or publishes an AN code")
    void arbitrarySyntaxInputNeverFailsAProviderOrPublishesAnAnCode(@NotNull final byte[] data) {
        final int length = Math.min(data.length, MAX_SOURCE_BYTES);
        final String text = new String(data, 0, length, StandardCharsets.UTF_8);
        final int offset = text.isEmpty() ? 0 : Byte.toUnsignedInt(data[0]) % (text.length() + 1);
        assertSafe("file:///fuzz.xini", text, offset);
        assertSafe("file:///fuzz.ini", text, offset);
    }

    /**
     * Mutates a file with sites of every kind and asks hover, definition, references, links and highlights at random
     * offsets.
     *
     * @param data arbitrary fuzz bytes
     */
    @FuzzTest(maxDuration = "30s")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("navigation on a mutated file never fails a provider or publishes an AN code")
    void navigationOnAMutatedFileNeverFailsAProviderOrPublishesAnAnCode(@NotNull final byte[] data) {
        final String template = TEMPLATES.get(data.length == 0 ? 0 : Byte.toUnsignedInt(data[0]) % TEMPLATES.size());
        final int at = data.length < 2 ? 0 : Byte.toUnsignedInt(data[1]) * template.length() / 255;
        final int from = Math.min(data.length, 2 + OFFSETS);
        final String inserted = new String(data, from, Math.min(data.length - from, MAX_SOURCE_BYTES),
                StandardCharsets.UTF_8);
        final String text = template.substring(0, at) + inserted + template.substring(at);
        final int[] offsets = new int[OFFSETS];
        for (int index = 0; index < OFFSETS; index++) {
            final int seed = 2 + index < data.length ? Byte.toUnsignedInt(data[2 + index]) : index * 41;
            offsets[index] = seed * (text.length() + 1) / 256;
        }
        navigate(text, offsets);
    }

    /**
     * Proves that the navigation property is not vacuous: unmutated templates yield hovers, definitions, references,
     * links and semantic tokens at the offsets the fuzz asks at.
     */
    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("the navigation templates exercise every navigation feature")
    void theNavigationTemplatesExerciseEveryNavigationFeature() {
        final int[] totals = new int[8];
        for (final String template : TEMPLATES) {
            final int[] offsets = new int[template.length() + 1];
            for (int offset = 0; offset <= template.length(); offset++) {
                offsets[offset] = offset;
            }
            final int[] counts = navigate(template, offsets);
            for (int index = 0; index < totals.length; index++) {
                totals[index] += counts[index];
            }
        }
        assertThat(totals).as("hover, definition, references, links, highlights, marks, renames, hints")
                .doesNotContain(0);
    }

    /**
     * Generates script values that apply units in the postfix and the constructor form, then asks hover, definition,
     * references and highlights at every generated unit and at random offsets.
     *
     * @param data arbitrary fuzz bytes
     */
    @FuzzTest(maxDuration = "30s")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("generated postfix units and constructors never fail a provider or publish an AN code")
    void generatedPostfixUnitsNeverFailAProviderOrPublishAnAnCode(@NotNull final byte[] data) {
        final List<Integer> units = new ArrayList<>();
        final String text = postfix(data, units);
        final int[] offsets = new int[units.size() + 2];
        for (int index = 0; index < units.size(); index++) {
            offsets[index] = units.get(index);
        }
        offsets[units.size()] = data.length == 0 ? 0 : Byte.toUnsignedInt(data[0]) * (text.length() + 1) / 256;
        offsets[units.size() + 1] = text.length();
        navigate(text, offsets);
    }

    /**
     * Proves that the postfix property is not vacuous: of the units the generator writes, a share is typed and
     * reached as a unit site by hover.
     */
    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("generated postfix units reach unit sites")
    void generatedPostfixUnitsReachUnitSites() {
        final Random random = new Random(0x5EC);
        int written = 0;
        int reached = 0;
        for (int sample = 0; sample < POSTFIX_SAMPLES; sample++) {
            final byte[] data = new byte[1 + 4 * POSTFIX_KEYS];
            random.nextBytes(data);
            final List<Integer> units = new ArrayList<>();
            final String text = postfix(data, units);
            final MapFileLoader disk = new MapFileLoader().put("file:///w/b.xini", INCLUDED);
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), disk)) {
                for (final int offset : units) {
                    written++;
                    final Hover hover = fixture.analysis().hover(new FilePosition(fixture.file(), offset),
                            Cancellation.NONE);
                    if (hover != null && UNIT_HOVER.matcher(hover.contents().value()).lookingAt()
                            && hover.range().start() == offset) {
                        reached++;
                    }
                }
            }
        }
        assertThat(written).isGreaterThan(POSTFIX_SAMPLES);
        assertThat(reached).as("units reached of %d written", written).isGreaterThanOrEqualTo(written / 5);
    }

    /**
     * Builds a file whose keys apply units to receivers, one key per four bytes after the first.
     *
     * @param data the bytes that choose the key type, the receiver, the unit and the form of each key
     * @param units receives the offset of every unit name written
     * @return the generated text
     */
    @NotNull
    private static String postfix(@NotNull final byte[] data, @NotNull final List<Integer> units) {
        final StringBuilder text = new StringBuilder(POSTFIX_HEAD);
        final int keys = Math.min(POSTFIX_KEYS, Math.max(0, data.length - 1) / 4);
        for (int key = 0; key < keys; key++) {
            final int at = 1 + 4 * key;
            final String type = pick(POSTFIX_TYPES, data[at]);
            final String receiver = pick(POSTFIX_RECEIVERS, data[at + 1]);
            final String unit = pick(POSTFIX_UNITS, data[at + 2]);
            text.append('k').append(key).append(": ").append(type).append(" = ${ ");
            switch (Byte.toUnsignedInt(data[at + 3]) % 5) {
                case 0 -> unit(text.append(receiver).append('.'), unit, units);
                case 1 -> unit(text.append("Ticks::"), unit, units).append('(').append(receiver).append(')');
                case 2 -> unit(text.append(receiver).append('.'), unit, units).append(" + 2t");
                case 3 -> unit(text.append("base::Ticks::"), unit, units).append('(').append(receiver).append(')');
                default -> unit(text.append("-(").append(receiver).append('.'), unit, units).append(')');
            }
            text.append(" }\n");
        }
        return text.toString();
    }

    /**
     * Appends a unit name and records where it starts.
     *
     * @param text the text so far
     * @param unit the unit name
     * @param units receives the offset of the unit name
     * @return {@code text}
     */
    @NotNull
    private static StringBuilder unit(@NotNull final StringBuilder text, @NotNull final String unit,
                                      @NotNull final List<Integer> units) {
        units.add(text.length());
        return text.append(unit);
    }

    /**
     * Picks one entry of a vocabulary by a byte.
     *
     * @param vocabulary the entries
     * @param choice the byte
     * @return the entry
     */
    @NotNull
    private static String pick(@NotNull final List<String> vocabulary, final byte choice) {
        return vocabulary.get(Byte.toUnsignedInt(choice) % vocabulary.size());
    }

    /**
     * Runs every navigation feature and completion over one text with its included file and applies the host-code
     * oracle.
     *
     * @param text the root document's text
     * @param offsets caret offsets within the text
     * @return the numbers of non-empty hover, definition, references, links, semantic-token, highlight, rename
     *         and inlay-hint results
     */
    @NotNull
    private static int[] navigate(@NotNull final String text, @NotNull final int[] offsets) {
        final int[] counts = new int[8];
        final MapFileLoader disk = new MapFileLoader().put("file:///w/b.xini", INCLUDED);
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), disk)) {
            fixture.settings(Map.of("xini.inlayHints.parameterNames", "all", "xini.inlayHints.units", "true"));
            final Analysis analysis = fixture.analysis();
            for (final int offset : offsets) {
                final FilePosition position = new FilePosition(fixture.file(), offset);
                counts[0] += analysis.hover(position, Cancellation.NONE) == null ? 0 : 1;
                counts[1] += analysis.definition(position, Cancellation.NONE).isEmpty() ? 0 : 1;
                counts[2] += analysis.references(position, true, Cancellation.NONE).isEmpty() ? 0 : 1;
                counts[5] += analysis.documentHighlights(position, Cancellation.NONE).isEmpty() ? 0 : 1;
                counts[6] += analysis.rename(position, "other", Cancellation.NONE) instanceof RenameResult.Edits
                        ? 1 : 0;
                // whatever stands behind the caret is a new name too, most often one that is taken or no name at all
                analysis.rename(position, text.substring(offset, Math.min(text.length(), offset + 3)),
                        Cancellation.NONE);
                assertCompletes(fixture, text, offset);
                final int end = Math.min(text.length(), offset + 16);
                if (offset < end) {
                    analysis.highlights(fixture.file(), TextRange.of(offset, end), Cancellation.NONE);
                }
            }
            counts[7] += analysis.inlayHints(fixture.file(), TextRange.of(0, text.length()), Cancellation.NONE)
                    .isEmpty() ? 0 : 1;
            counts[3] += analysis.links(fixture.file(), Cancellation.NONE).isEmpty() ? 0 : 1;
            final boolean semantic = analysis.highlights(fixture.file(), null, Cancellation.NONE).stream()
                    .anyMatch(token -> "unit".equals(token.kind().name()));
            counts[4] += semantic ? 1 : 0;
            assertNoFrameworkCodes(analysis.diagnostics(fixture.file(), Cancellation.NONE));
        }
        return counts;
    }

    /**
     * Computes every syntax feature and applies the host-code oracle.
     *
     * @param uri level-selecting document URI
     * @param text complete decoded text
     * @param offset valid random selection offset
     */
    private static void assertSafe(@NotNull final String uri,
                                   @NotNull final String text,
                                   final int offset) {
        try (XiniAnalysis fixture = XiniAnalysis.open(uri, text)) {
            final Analysis analysis = fixture.analysis();
            analysis.highlights(fixture.file(), null, Cancellation.NONE);
            analysis.folding(fixture.file(), Cancellation.NONE);
            analysis.symbols(fixture.file(), Cancellation.NONE);
            analysis.selectionRanges(fixture.file(), new int[]{offset}, Cancellation.NONE);
            assertCompletes(fixture, text, offset);
            analysis.codeActions(CodeActionRequest.of(fixture.file(), TextRange.of(offset, offset)), Cancellation.NONE);
            analysis.codeActions(CodeActionRequest.of(fixture.file(), TextRange.of(0, text.length()))
                    .withOnly(Set.of(CodeActionKind.SOURCE_FIX_ALL)), Cancellation.NONE);
            assertNoFrameworkCodes(analysis.diagnostics(fixture.file(), Cancellation.NONE));
        }
    }

    /**
     * Requires that completion answers, with a range on the caret's line that touches the caret, and that every item
     * can be resolved. Signature help has to answer with one signature or none.
     *
     * @param fixture the open document
     * @param text its text
     * @param offset the caret
     */
    private static void assertCompletes(@NotNull final XiniAnalysis fixture, @NotNull final String text,
                                       final int offset) {
        final CompletionList list = fixture.analysis().completion(new FilePosition(fixture.file(), offset),
                CompletionTrigger.invoked(), Cancellation.NONE);
        assertThat(list.range().start()).isLessThanOrEqualTo(offset);
        assertThat(list.range().end()).isBetween(offset, text.length());
        assertThat(text.substring(list.range().start(), list.range().end())).doesNotContain("\n", "\r");
        for (final CompletionItem item : list.items()) {
            if (item.data() != null) {
                fixture.analysis().resolveCompletion(fixture.file(), item.data(), Cancellation.NONE);
                break;
            }
        }
        final SignatureHelp help = fixture.analysis().signatureHelp(new FilePosition(fixture.file(), offset),
                SignatureHelpTrigger.invoked(), Cancellation.NONE);
        assertThat(help == null ? 1 : help.signatures().size()).isEqualTo(1);
    }

    /**
     * Fails when a provider failure, relex divergence or other host condition escaped under a framework code.
     *
     * @param diagnostics current file diagnostics
     */
    private static void assertNoFrameworkCodes(@NotNull final List<FileDiagnostic> diagnostics) {
        for (final FileDiagnostic item : diagnostics) {
            final DiagnosticCode code = item.diagnostic().code();
            if (code != null && code.id().startsWith("AN")) {
                fail("framework diagnostic escaped from a feature: " + code.id());
            }
        }
    }
}
