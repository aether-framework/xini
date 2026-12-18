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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies local and file-wide line-style inference.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StyleInferenceTest {

    /**
     * Copies indentation, tabs, delimiter spacing and own line ending from the nearest direct entry.
     */
    @Test
    void copiesTheNearestEntryAbove() {
        final SyntaxTree tree = EditSupport.parse("app.ini", "first=1\n  key\t=  v\n");
        final SyntaxNode root = EditSupport.nodes(tree, XiniKind.ROOT_SECTION).getFirst();
        final LineStyle style = StyleInference.forInsertion(root, tree.textLength(), "\r\n", Cancellation.NONE);
        assertThat(style).isEqualTo(LineStyle.of("  ", "\t", '=', "  ", "\n"));
    }

    /**
     * Skips a closer delimiter-less direct entry when choosing a donor.
     */
    @Test
    void skipsEntriesWithoutDelimiter() {
        final SyntaxTree tree = EditSupport.parse("app.ini", "  a = 1\nwithout\n");
        final SyntaxNode root = EditSupport.nodes(tree, XiniKind.ROOT_SECTION).getFirst();
        assertThat(StyleInference.forInsertion(root, tree.textLength(), "\n", Cancellation.NONE))
                .isEqualTo(LineStyle.of("  ", " ", '=', " ", "\n"));
    }

    /**
     * Uses first occurrence to break a most-frequent-style tie.
     */
    @Test
    void fallsBackToTheMostFrequentStyle() {
        final String text = "a = 1\nb = 2\n[s]\n\tc=3\n\td=4\n[t]\ne: 5\n";
        final SyntaxTree tree = EditSupport.parse("app.ini", text);
        final LineStyle style = StyleInference.forInsertion(tree.root(), tree.textLength(), "\r", Cancellation.NONE);
        assertThat(style).isEqualTo(LineStyle.of("", " ", '=', " ", "\r"));
    }

    /**
     * Does not use a branch entry as the nearest donor outside its group.
     */
    @Test
    void entryInABranchDoesNotDonate() {
        final String text = "#xini 1\nroot = 1\n#if X\n\tinside\t=\t2\n#endif\n";
        final SyntaxTree tree = EditSupport.parse("app.xini", text);
        final SyntaxNode root = EditSupport.nodes(tree, XiniKind.ROOT_SECTION).getFirst();
        assertThat(StyleInference.forInsertion(root, tree.textLength(), "\n", Cancellation.NONE))
                .isEqualTo(LineStyle.standard("\n"));
    }

    /**
     * Uses conventional style when no entry has a delimiter.
     */
    @Test
    void standardWhenTheFileHasNoEntry() {
        final SyntaxTree tree = EditSupport.parse("app.ini", "[s]\n");
        assertThat(StyleInference.forInsertion(tree.root(), tree.textLength(), "\r\n", Cancellation.NONE))
                .isEqualTo(LineStyle.standard("\r\n"));
    }

    /**
     * Retains the colon delimiter under the configparser profile.
     */
    @Test
    void colonUnderConfigparser() {
        final XiniParseOptions options = XiniParseOptions.defaults().withProfile(XiniProfile.CONFIGPARSER);
        final SyntaxTree tree = XiniLanguage.ini(options).parse(SourceUnit.standalone(
                SourceText.of("app.ini", "key :  value\n"))).tree();
        assertThat(StyleInference.ofEntry(EditSupport.entry(tree, 0), "\r"))
                .isEqualTo(LineStyle.of("", " ", ':', "  ", "\n"));
    }

    /**
     * Normalizes profile-specific indentation before constructing portable line styles.
     */
    @Test
    void normalizesProfileSpecificIndentation() {
        final XiniParseOptions windows = XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS);
        final SyntaxTree windowsTree = XiniLanguage.ini(windows).parse(SourceUnit.standalone(
                SourceText.of("windows.ini", "[s]\n\u000bk=1\n"))).tree();
        final XiniParseOptions configparser = XiniParseOptions.defaults().withProfile(XiniProfile.CONFIGPARSER);
        final SyntaxTree configparserTree = XiniLanguage.ini(configparser).parse(SourceUnit.standalone(
                SourceText.of("configparser.ini", "[s]\n\u00a0k=1\n"))).tree();
        final LineStyle expected = LineStyle.of(" ", "", '=', "", "\n");
        assertAll(
                () -> assertThat(StyleInference.ofEntry(EditSupport.entry(windowsTree, 0), "\n"))
                        .isEqualTo(expected),
                () -> assertThat(StyleInference.forInsertion(windowsTree.root(), windowsTree.textLength(), "\n",
                        Cancellation.NONE)).isEqualTo(expected),
                () -> assertThat(StyleInference.ofEntry(EditSupport.entry(configparserTree, 0), "\n"))
                        .isEqualTo(expected),
                () -> assertThat(StyleInference.forInsertion(configparserTree.root(), configparserTree.textLength(),
                        "\n", Cancellation.NONE)).isEqualTo(expected));
    }

    /**
     * Caps copied blank lines at two and handles files without headers.
     */
    @Test
    void blankLinesBeforeNewSection() {
        assertAll(
                () -> assertThat(StyleInference.blankLinesBeforeNewSection(
                        EditSupport.parse("a.ini", "k=1\n[a]\n"))).isZero(),
                () -> assertThat(StyleInference.blankLinesBeforeNewSection(
                        EditSupport.parse("a.ini", "k=1\n\n[a]\n"))).isEqualTo(1),
                () -> assertThat(StyleInference.blankLinesBeforeNewSection(
                        EditSupport.parse("a.ini", "k=1\n\n\n[a]\n"))).isEqualTo(2),
                () -> assertThat(StyleInference.blankLinesBeforeNewSection(
                        EditSupport.parse("a.ini", "k=1\n\n\n\n[a]\n"))).isEqualTo(2),
                () -> assertThat(StyleInference.blankLinesBeforeNewSection(
                        EditSupport.parse("a.ini", "k=1\n"))).isEqualTo(1),
                () -> assertThat(StyleInference.blankLinesBeforeNewSection(
                        EditSupport.parse("a.ini", ""))).isZero());
    }
}
