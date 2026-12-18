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

package de.splatgames.aether.xini.store.internal;

import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Applies seeded batches to independently rendered INI and XINI line models.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TreeEditsPropertyTest {

    /**
     * Seed printed by a failing generated case.
     */
    private static final long SEED = 0x54_52_45_45_45_44_49_54L;

    /**
     * Runs 500 deterministic files with one to five replacements, removals, insertions or appends.
     */
    @Test
    void everyEditIsLosslessOutsideItsRanges() {
        final SplittableRandom random = new SplittableRandom(SEED);
        for (int sample = 0; sample < 500; sample++) {
            try {
                runCase(random, sample);
            } catch (final AssertionError error) {
                throw new AssertionError("seed=" + SEED + ", sample=" + sample, error);
            }
        }
    }

    /**
     * Mixes all edit kinds around an unterminated delimiter-only entry with comments and mixed endings.
     */
    @Test
    void mixedBatchIsLosslessForAnUnterminatedFile() {
        final String source = "#xini 1\n# comment\r\ndrop = 0\nj = 1 ; same\r\nk =";
        final SyntaxTree tree = EditSupport.parse("mixed.xini", source);
        final TreeEdits edits = TreeEdits.on(tree);
        assertThat(edits.remove(EditSupport.entry(tree, 0), CommentRemoval.SAME_LINE)).isTrue();
        assertThat(edits.insertAfter(EditSupport.entry(tree, 1), List.of("between = 3"), "\n")).isTrue();
        assertThat(edits.append(List.of("z = 2"), "\r")).isTrue();
        assertThat(edits.replaceValue(EditSupport.entry(tree, 2), "5")).isTrue();
        EditSupport.assertEdit(tree, edits.finish(),
                "#xini 1\n# comment\r\nj = 1 ; same\r\nbetween = 3\nk = 5\rz = 2");
    }

    /**
     * Generates files with independently chosen line endings and one to five mixed edit operations.
     */
    @Test
    void mixedEditsAreLosslessForGeneratedFiles() {
        final SplittableRandom random = new SplittableRandom(SEED ^ 0x4D_49_58_45_44L);
        for (int sample = 0; sample < 500; sample++) {
            try {
                runMixedCase(random, sample);
            } catch (final AssertionError error) {
                throw new AssertionError("seed=" + SEED + ", mixed sample=" + sample, error);
            }
        }
    }

    /**
     * Records a mixed batch over a generated file and applies every independent losslessness oracle.
     *
     * @param random deterministic source
     * @param sample sample number
     */
    private static void runMixedCase(@NotNull final SplittableRandom random, final int sample) {
        final boolean xini = (sample & 1) != 0;
        final String source = mixedSource(random, xini, sample);
        final SyntaxTree tree = EditSupport.parse(xini ? "mixed-property.xini" : "mixed-property.ini", source);
        final int entryCount = EditSupport.nodes(tree, de.splatgames.aether.xini.syntax.kind.XiniKind.ENTRY).size();
        final TreeEdits edits = TreeEdits.on(tree);
        final List<Integer> targets = distinctTargets(random, entryCount, 5);
        final int count = 1 + random.nextInt(5);
        for (int index = 0; index < count; index++) {
            final int operation = random.nextInt(4);
            if (operation == 0) {
                final String literal = "\"changed" + sample + '_' + index + "\"";
                assertThat(edits.replaceValue(EditSupport.entry(tree, targets.get(index)), literal)).isTrue();
            } else if (operation == 1) {
                assertThat(edits.remove(EditSupport.entry(tree, targets.get(index)), CommentRemoval.ATTACHED)).isTrue();
            } else if (operation == 2) {
                assertThat(edits.insertAfter(EditSupport.entry(tree, targets.get(index)),
                        List.of("", "inserted" + sample + '_' + index + " = " + index), randomEnding(random))).isTrue();
            } else {
                assertThat(edits.append(List.of("tail" + sample + '_' + index + " = " + index), randomEnding(random)))
                        .isTrue();
            }
        }
        final EditedText edited = edits.finish();
        EditSupport.assertEdit(tree, edited, edited.text());
        assertThat(TextChanges.apply(source, edited.changes())).isEqualTo(edited.text());
    }

    /**
     * Renders a generated file with comment blocks, blank lines, indentation, sections, same-line comments and EOF.
     *
     * @param random deterministic source
     * @param xini whether the source uses XINI syntax
     * @param sample sample number
     * @return exact generated source
     */
    @NotNull
    private static String mixedSource(@NotNull final SplittableRandom random, final boolean xini, final int sample) {
        final StringBuilder result = new StringBuilder();
        if (sample % 3 == 0) {
            result.append('﻿');
        }
        if (xini) {
            appendLine(result, "#xini 1", randomEnding(random));
        }
        appendLine(result, "; global comment " + sample, randomEnding(random));
        appendLine(result, "", randomEnding(random));
        appendLine(result, entryLine(xini, "root0", "0", " ; root"), randomEnding(random));
        appendLine(result, entryLine(xini, "root1", "1", ""), randomEnding(random));
        appendLine(result, "[alpha]", randomEnding(random));
        appendLine(result, "# attached alpha", randomEnding(random));
        appendLine(result, entryLine(xini, "  alpha0", "20", ""), randomEnding(random));
        appendLine(result, entryLine(xini, "  alpha1", "21", xini ? " # alpha" : ""), randomEnding(random));
        appendLine(result, "", randomEnding(random));
        if (xini && sample % 3 == 0) {
            appendLine(result, "#if FLAG", randomEnding(random));
            appendLine(result, "[conditional]", randomEnding(random));
            appendLine(result, "conditional0 = 40", randomEnding(random));
            appendLine(result, "#else", randomEnding(random));
            appendLine(result, "conditional1 = 41", randomEnding(random));
            appendLine(result, "#endif", randomEnding(random));
        }
        appendLine(result, "[beta]", randomEnding(random));
        appendLine(result, entryLine(xini, "beta0", "30", ""), randomEnding(random));
        result.append(entryLine(xini, "beta1", "31", xini ? " ; beta" : ""));
        if (sample % 4 != 0 || sample % 5 == 0) {
            result.append(randomEnding(random));
        }
        if (sample % 5 == 0) {
            result.append('\u001a');
        }
        return result.toString();
    }

    /**
     * Renders one entry in the selected language level.
     *
     * @param xini whether the source uses XINI syntax
     * @param key key text including optional indentation
     * @param value bare literal text
     * @param comment optional XINI same-line comment
     * @return one complete line without a terminator
     */
    @NotNull
    private static String entryLine(final boolean xini, @NotNull final String key, @NotNull final String value,
                                    @NotNull final String comment) {
        return xini ? key + " = " + value + comment : key + '=' + value + comment;
    }

    /**
     * Appends one complete line and its independently selected terminator.
     *
     * @param result destination source text
     * @param line line content without a terminator
     * @param ending exact line terminator
     */
    private static void appendLine(@NotNull final StringBuilder result, @NotNull final String line,
                                   @NotNull final String ending) {
        result.append(line).append(ending);
    }

    /**
     * Chooses one of the three supported line terminators.
     *
     * @param random deterministic source
     * @return LF, CRLF or CR
     */
    @NotNull
    private static String randomEnding(@NotNull final SplittableRandom random) {
        return switch (random.nextInt(3)) {
            case 0 -> "\n";
            case 1 -> "\r\n";
            default -> "\r";
        };
    }

    /**
     * Generates and edits one model.
     *
     * @param random deterministic source
     * @param sample sample number
     */
    private static void runCase(@NotNull final SplittableRandom random, final int sample) {
        final String[] endings = {"\n", "\r\n", "\r"};
        final String ending = endings[random.nextInt(endings.length)];
        final boolean xini = (sample & 1) != 0;
        final boolean mark = sample % 7 == 0;
        final boolean finalTerminator = sample % 5 != 0 || sample % 4 >= 2;
        final Fixture fixture = fixture(xini, mark, finalTerminator, ending, sample);
        final String source = fixture.render();
        final SyntaxTree tree = EditSupport.parse(xini ? "property.xini" : "property.ini", source);
        assertThat(EditSupport.nodes(tree, de.splatgames.aether.xini.syntax.kind.XiniKind.ENTRY))
                .hasSize(fixture.entryLines().size());
        final TreeEdits edits = TreeEdits.on(tree);
        final List<String> expected = new ArrayList<>(fixture.lines());
        final int editsToMake = 1 + random.nextInt(Math.min(5, fixture.entryLines().size()));
        final List<Integer> targets = distinctTargets(random, fixture.entryLines().size(), editsToMake);
        final int operation = sample % 4;
        final boolean removesUnterminatedLastLine = operation == 1 && !fixture.finalTerminator()
                && targets.stream().anyMatch(target -> fixture.entryLines().get(target) == fixture.lines().size() - 1);
        if (operation == 0) {
            replaceValues(edits, tree, expected, fixture.entryLines(), targets, random);
        } else if (operation == 1) {
            removeLines(edits, tree, expected, fixture.entryLines(), targets);
        } else if (operation == 2) {
            insertLines(edits, tree, expected, fixture.entryLines(), targets, ending, sample);
        } else {
            appendLines(edits, expected, ending, editsToMake, sample);
        }
        final EditedText result = edits.finish();
        final String expectedText = render(expected, ending,
                operation == 3 || fixture.finalTerminator() || removesUnterminatedLastLine, fixture.mark());
        EditSupport.assertEdit(tree, result, expectedText);
        assertThat(TextChanges.apply(source, result.changes())).isEqualTo(result.text());
        assertThat(result.isUnchanged()).isFalse();
    }

    /**
     * Replaces selected entry values in the independent line model.
     *
     * @param edits edit batch
     * @param tree parsed tree
     * @param lines mutable expected lines
     * @param entryLines original entry line indexes
     * @param targets selected entry indexes
     * @param random deterministic source
     */
    private static void replaceValues(@NotNull final TreeEdits edits, @NotNull final SyntaxTree tree,
                                      @NotNull final List<String> lines, @NotNull final List<Integer> entryLines,
                                      @NotNull final List<Integer> targets,
                                      @NotNull final SplittableRandom random) {
        for (final int target : targets) {
            final String replacement = Integer.toString(random.nextInt(100_000));
            assertThat(edits.replaceValue(EditSupport.entry(tree, target), replacement)).isTrue();
            final int line = entryLines.get(target);
            final String old = lines.get(line);
            lines.set(line, old.substring(0, old.indexOf('=') + 1) + " " + replacement);
        }
    }

    /**
     * Removes selected complete entry lines in descending physical order.
     *
     * @param edits edit batch
     * @param tree parsed tree
     * @param lines mutable expected lines
     * @param entryLines original entry line indexes
     * @param targets selected entry indexes
     */
    private static void removeLines(@NotNull final TreeEdits edits, @NotNull final SyntaxTree tree,
                                    @NotNull final List<String> lines, @NotNull final List<Integer> entryLines,
                                    @NotNull final List<Integer> targets) {
        final List<Integer> descendingTargets = targets.stream().sorted(Comparator.reverseOrder()).toList();
        for (final int target : descendingTargets) {
            assertThat(edits.remove(EditSupport.entry(tree, target), CommentRemoval.ATTACHED)).isTrue();
            lines.remove(entryLines.get(target).intValue());
        }
    }

    /**
     * Inserts one line after each selected old entry.
     *
     * @param edits edit batch
     * @param tree parsed tree
     * @param lines mutable expected lines
     * @param entryLines original entry line indexes
     * @param targets selected entry indexes
     * @param ending line ending
     * @param sample sample number
     */
    private static void insertLines(@NotNull final TreeEdits edits, @NotNull final SyntaxTree tree,
                                    @NotNull final List<String> lines, @NotNull final List<Integer> entryLines,
                                    @NotNull final List<Integer> targets, @NotNull final String ending,
                                    final int sample) {
        for (final int target : targets) {
            assertThat(edits.insertAfter(EditSupport.entry(tree, target),
                    List.of("added" + sample + '_' + target + " = " + target), ending)).isTrue();
        }
        final List<Integer> descendingTargets = targets.stream().sorted(Comparator.reverseOrder()).toList();
        for (final int target : descendingTargets) {
            lines.add(entryLines.get(target) + 1, "added" + sample + '_' + target + " = " + target);
        }
    }

    /**
     * Appends independently modeled lines in recording order.
     *
     * @param edits edit batch
     * @param lines mutable expected lines
     * @param ending line ending
     * @param count number of appends
     * @param sample sample number
     */
    private static void appendLines(@NotNull final TreeEdits edits, @NotNull final List<String> lines,
                                    @NotNull final String ending, final int count, final int sample) {
        for (int index = 0; index < count; index++) {
            final String line = "tail" + sample + '_' + index + " = " + index;
            assertThat(edits.append(List.of(line), ending)).isTrue();
            lines.add(line);
        }
    }

    /**
     * Selects distinct entry indexes.
     *
     * @param random deterministic source
     * @param bound entry count
     * @param count desired count
     * @return selected indexes in generation order
     */
    @NotNull
    private static List<Integer> distinctTargets(@NotNull final SplittableRandom random, final int bound,
                                                 final int count) {
        final List<Integer> available = new ArrayList<>();
        for (int index = 0; index < bound; index++) {
            available.add(index);
        }
        final List<Integer> result = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            final Integer selected = available.get(random.nextInt(available.size()));
            result.add(selected);
            available.remove(/* element */ selected);
        }
        return List.copyOf(result);
    }

    /**
     * Builds one INI or XINI fixture with sections, comments, blank lines and optionally a conditional group.
     *
     * @param xini whether to build XINI level
     * @param mark whether to prefix a byte-order mark
     * @param finalTerminator whether the original has a final terminator
     * @param ending line ending
     * @param sample sample number
     * @return independent fixture model
     */
    @NotNull
    private static Fixture fixture(final boolean xini, final boolean mark, final boolean finalTerminator,
                                   @NotNull final String ending, final int sample) {
        final List<String> lines = new ArrayList<>();
        final List<Integer> entries = new ArrayList<>();
        if (xini) {
            lines.add("#xini 1");
        }
        lines.add("# generated " + sample);
        lines.add("");
        entries.add(lines.size());
        lines.add("root0 = 10");
        entries.add(lines.size());
        lines.add("root1 = 11");
        lines.add("[section]");
        entries.add(lines.size());
        lines.add("item0 = 20");
        entries.add(lines.size());
        lines.add("item1 = 21");
        if (xini && sample % 3 == 0) {
            lines.add("#if FLAG");
            lines.add("[nested]");
            entries.add(lines.size());
            lines.add("branch0 = 30");
            entries.add(lines.size());
            lines.add("branch1 = 31");
            lines.add("#else");
            entries.add(lines.size());
            lines.add("other0 = 40");
            entries.add(lines.size());
            lines.add("other1 = 41");
            lines.add("#endif");
        } else {
            entries.add(lines.size());
            lines.add("item2 = 22");
            entries.add(lines.size());
            lines.add("item3 = 23");
        }
        return new Fixture(List.copyOf(lines), List.copyOf(entries), ending, mark, finalTerminator);
    }

    /**
     * Renders logical lines with optional mark and final terminator.
     *
     * @param lines logical lines
     * @param ending selected line ending
     * @param finalTerminator whether the last line is terminated
     * @param mark whether to prefix a byte-order mark
     * @return complete source text
     */
    @NotNull
    private static String render(@NotNull final List<String> lines, @NotNull final String ending,
                                 final boolean finalTerminator, final boolean mark) {
        final StringBuilder result = new StringBuilder();
        if (mark) {
            result.append('﻿');
        }
        for (int index = 0; index < lines.size(); index++) {
            result.append(lines.get(index));
            if (index + 1 < lines.size() || finalTerminator) {
                result.append(ending);
            }
        }
        return result.toString();
    }

    /**
     * Holds one independently rendered file.
     *
     * @param lines logical lines
     * @param entryLines physical line index for each parsed entry
     * @param ending line ending
     * @param mark whether a byte-order mark is present
     * @param finalTerminator whether the original last line is terminated
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fixture(@NotNull List<String> lines, @NotNull List<Integer> entryLines,
                           @NotNull String ending, boolean mark, boolean finalTerminator) {

        /**
         * Renders this fixture exactly.
         *
         * @return complete source
         */
        @NotNull
        private String render() {
            return TreeEditsPropertyTest.render(this.lines, this.ending, this.finalTerminator, this.mark);
        }
    }
}
