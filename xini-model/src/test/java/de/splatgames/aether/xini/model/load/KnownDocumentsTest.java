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

package de.splatgames.aether.xini.model.load;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests when a parsed document stands in for a new parse.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class KnownDocumentsTest {

    /**
     * The file of every document.
     */
    @NotNull
    private static final ResourceId FILE = ResourceId.parse("mem:/a.xini");

    /**
     * Options that no test changes.
     */
    @NotNull
    private static final XiniLoadOptions OPTIONS =
            XiniLoadOptions.of(XiniResolvers.snapshot(ResourceResolvers.denyAll()));

    @Test
    @DisplayName("the same file with the same options is not parsed again and gets the unit of the new graph")
    void sameFile() {
        final KnownDocuments known = KnownDocuments.create();
        final XiniDocument first = document("k = 1\n", SourceMap.create(), OPTIONS);
        known.replace(List.of(first));
        final SourceUnit unit = unit("k = 1\n", SourceMap.create());
        final XiniDocument found = known.find(image(FILE, "k = 1\n"), unit, OPTIONS);
        assertThat(found).isNotNull().isEqualTo(first);
        assertThat(found.unit()).isSameAs(unit).isNotSameAs(first.unit());
        assertThat(found.syntax()).isSameAs(first.syntax());
    }

    @Test
    @DisplayName("another text, another place in the source map and each option that a parse reads ask for a new parse")
    void otherInput() {
        final KnownDocuments known = KnownDocuments.create();
        known.replace(List.of(document("k = 1\n", SourceMap.create(), OPTIONS)));
        final SourceMap shifted = SourceMap.create();
        shifted.addRoot(SourceText.of("first", "x"));
        final XiniFileImage same = image(FILE, "k = 1\n");
        final SourceUnit unit = unit("k = 1\n", SourceMap.create());
        assertAll(
                () -> assertThat(known.find(image(FILE, "k = 2\n"), unit("k = 2\n", SourceMap.create()),
                        OPTIONS)).isNull(),
                () -> assertThat(known.find(image(ResourceId.parse("mem:/b.xini"), "k = 1\n"), unit,
                        OPTIONS)).isNull(),
                () -> assertThat(known.find(same, unit("k = 1\n", shifted), OPTIONS)).isNull(),
                () -> assertThat(known.find(same, unit, OPTIONS.withForcedLevel(XiniLevel.INI))).isNull(),
                () -> assertThat(known.find(same, unit, OPTIONS.withProfile(XiniProfile.WINDOWS))).isNull(),
                () -> assertThat(known.find(same, unit, OPTIONS.withMarkerRequired(true))).isNull(),
                () -> assertThat(known.find(same, unit, OPTIONS.withIniSectionSeparator('/'))).isNull(),
                () -> assertThat(known.find(same, unit, OPTIONS.withSyntaxLimits(
                        OPTIONS.syntaxLimits().withMaxTokens(9)))).isNull());
    }

    @Test
    @DisplayName("a level that was forced is not taken for one that was found")
    void forcedLevel() {
        final KnownDocuments known = KnownDocuments.create();
        final XiniLoadOptions forced = OPTIONS.withForcedLevel(XiniLevel.INI);
        known.replace(List.of(document("k = 1\n", SourceMap.create(), forced)));
        final XiniFileImage image = image(FILE, "k = 1\n");
        final SourceUnit unit = unit("k = 1\n", SourceMap.create());
        assertThat(known.find(image, unit, OPTIONS)).isNull();
        assertThat(known.find(image, unit, forced)).isNotNull();
    }

    @Test
    @DisplayName("documents that the last graph does not hold are dropped")
    void replaced() {
        final KnownDocuments known = KnownDocuments.create();
        known.replace(List.of(document("k = 1\n", SourceMap.create(), OPTIONS)));
        assertThat(known).hasToString("KnownDocuments[1]");
        known.replace(List.of());
        assertThat(known).hasToString("KnownDocuments[0]");
        assertThat(known.find(image(FILE, "k = 1\n"), unit("k = 1\n", SourceMap.create()), OPTIONS))
                .isNull();
    }

    @Test
    @DisplayName("a parse of the host stands in for a parse of the same text, level and grammar only")
    void parseOfTheHost() {
        final String text = "k = \"a\n";
        final SourceMap host = SourceMap.create();
        host.addRoot(SourceText.of("first", "x"));
        final SourceUnit opened = host.addRoot(SourceText.of("other name", text));
        final SourceUnit unit = unit(text, SourceMap.create());
        final XiniFileImage image = image(FILE, text);
        final XiniParse parse = XiniLanguage.xini().parse(opened);
        final KnownDocuments known = KnownDocuments.create(ignored -> parse);

        final XiniDocument found = known.find(image, unit, OPTIONS);
        final XiniDocument parsed = XiniDocument.parse(image, unit, OPTIONS, Cancellation.NONE);
        assertThat(found).isNotNull().isEqualTo(parsed);
        assertThat(found.syntax().green()).isSameAs(parse.tree().green());
        assertThat(found.syntax().unit()).isEqualTo(unit.id());
        assertThat(found.diagnostics()).isNotEmpty().isEqualTo(parsed.diagnostics());
        assertAll(
                () -> assertThat(known.find(image(FILE, "k = 2\n"), unit("k = 2\n", SourceMap.create()),
                        OPTIONS)).isNull(),
                () -> assertThat(known.find(image, unit, OPTIONS.withForcedLevel(XiniLevel.INI))).isNull(),
                () -> assertThat(known.find(image, unit, OPTIONS.withSyntaxLimits(
                        OPTIONS.syntaxLimits().withMaxTokens(9)))).isNull(),
                () -> assertThat(KnownDocuments.create(ignored -> XiniLanguage.library().parse(opened))
                        .find(image, unit, OPTIONS)).isNull(),
                () -> assertThat(KnownDocuments.create(ignored -> null).find(image, unit, OPTIONS)).isNull());
    }

    /**
     * Parses the file.
     *
     * @param text its text
     * @param sources the source map of the graph
     * @param options the options of the load
     * @return the document
     */
    @NotNull
    private static XiniDocument document(@NotNull final String text, @NotNull final SourceMap sources,
                                         @NotNull final XiniLoadOptions options) {
        return XiniDocument.parse(image(FILE, text), unit(text, sources), options, Cancellation.NONE);
    }

    /**
     * Adds the file to a source map.
     *
     * @param text its text
     * @param sources the source map
     * @return the unit of the file
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String text, @NotNull final SourceMap sources) {
        return sources.addRoot(image(FILE, text).text(), FILE);
    }

    /**
     * Makes the content of a file.
     *
     * @param file the file
     * @param text its text
     * @return the content
     */
    @NotNull
    private static XiniFileImage image(@NotNull final ResourceId file, @NotNull final String text) {
        return XiniFileImage.ofText(file, OriginKind.MEMORY, new LoadResult.Loaded(
                SourceText.of(file.toString(), text), StandardCharsets.UTF_8, false));
    }
}
