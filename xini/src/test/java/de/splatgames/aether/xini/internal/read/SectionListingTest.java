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

package de.splatgames.aether.xini.internal.read;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.ScriptText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests listing classification and iterative map shaping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SectionListingTest {

    @Test
    void filtersGetterAbsentDeclarationsButRetainsIniNoValueKeys() {
        final PublishedState xini = state("a.xini", "#xini 1\nlog: path?\nk = 1\n", ScriptMode.DENY);
        final PublishedState ini = state("a.ini", "flag\n", ScriptMode.DENY);
        final SectionListing xiniListing = SectionListing.of(xini, XiniPath.root());
        final SectionListing iniListing = SectionListing.of(ini, XiniPath.root());
        assertAll(
                () -> assertThat(xiniListing.keys(false)).containsExactly("k"),
                () -> assertThat(xiniListing.keys(true)).containsExactly("k"),
                () -> assertThat(xiniListing.flatMap()).containsEntry("k", 1),
                () -> assertThat(iniListing.keys(false)).containsExactly("flag"),
                () -> assertThat(iniListing.flatMap()).containsEntry("flag", ""),
                () -> assertThat(SectionListing.hasListedEntry(xini, XiniPath.root()))
                        .isEqualTo(!xiniListing.reads().isEmpty()),
                () -> assertThat(SectionListing.hasListedEntry(ini, XiniPath.root()))
                        .isEqualTo(!iniListing.reads().isEmpty()),
                () -> assertThat(xiniListing.toString()).isEqualTo("SectionListing[1 keys]"));
    }

    @Test
    void ownFilteringUsesOneRelativeSegment() {
        final PublishedState state = state("a.xini", "#xini 1\na = 1\ns.b = 2\ns.c.d = 3\n", ScriptMode.DENY);
        final SectionListing root = SectionListing.of(state, XiniPath.root());
        final SectionListing section = SectionListing.of(state, XiniPath.of("s"));
        assertAll(
                () -> assertThat(root.keys(true)).containsExactly("a"),
                () -> assertThat(root.keys(false)).containsExactly("a", "s.b", "s.c.d"),
                () -> assertThat(section.keys(true)).containsExactly("b"),
                () -> assertThat(section.keys(false)).containsExactly("b", "c.d"));
    }

    @Test
    @DisplayName("Subsection listings build and reuse the path index")
    void subsectionListingsBuildAndReuseThePathIndex() {
        final PublishedState state = state("indexed.xini", "#xini 1\none.a = 1\ntwo.b = 2\none.c = 3\n",
                ScriptMode.DENY);
        SectionListing.of(state, XiniPath.root());
        assertThat(state.cachedKeyIndex()).isNull();

        final SectionListing first = SectionListing.of(state, XiniPath.of("one"));
        final KeyIndex index = Objects.requireNonNull(state.cachedKeyIndex(), "cached index");
        final SectionListing second = SectionListing.of(state, XiniPath.of("two"));
        assertAll(
                () -> assertThat(first.keys(false)).containsExactly("a", "c"),
                () -> assertThat(second.keys(false)).containsExactly("b"),
                () -> assertThat(state.cachedKeyIndex()).isSameAs(index),
                () -> assertThat(index.below(XiniPath.of("one"))).extracting(ResolvedEntry::path)
                        .containsExactly(XiniPath.of("one", "a"), XiniPath.of("one", "c")));
    }

    @Test
    void deniedContainsOnlyComputedPathsOutsideTextMode() {
        final String content = "#xini 1\n#scripts text\na = 1\nx = ${ 1 + 2 }\n";
        final SectionListing denied = SectionListing.of(
                state("denied.xini", content, ScriptMode.DENY), XiniPath.root());
        final SectionListing text = SectionListing.of(
                state("text.xini", content, ScriptMode.TEXT), XiniPath.root());
        assertAll(
                () -> assertThat(denied.denied()).containsExactly(XiniPath.of("x")),
                () -> assertThat(text.denied()).isEmpty(),
                () -> assertThat(text.flatMap().get("x")).isInstanceOf(ScriptText.class),
                () -> assertThatThrownBy(denied::flatMap).isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(denied::treeMap).isInstanceOf(IllegalStateException.class));
    }

    @Test
    void treePlacesValueMarkerFirstInEitherInputOrderAndAtEveryDepth() {
        final SectionListing ordinary = listing("ordinary.xini",
                "#xini 1\nlog = true\nlog.level = \"info\"\n");
        final SectionListing reversed = listing("reversed.xini", "#xini 1\na.b = 2\na = 1\n");
        final SectionListing chain = listing("chain.xini", "#xini 1\na = 1\na.b = 2\na.b.c = 3\n");
        assertAll(
                () -> assertThat(ordinary.treeMap().toString())
                        .isEqualTo("{log={$value=true, level=info}}"),
                () -> assertThat(reversed.treeMap().toString()).isEqualTo("{a={$value=1, b=2}}"),
                () -> assertThat(chain.treeMap().toString())
                        .isEqualTo("{a={$value=1, b={$value=2, c=3}}}"));
    }

    @Test
    @DisplayName("Tree listings distinguish inline tables from sections and value markers")
    void treeKeepsInlineTableLeavesDistinctFromSectionsAndValueMarkers() {
        final SectionListing table = listing("table.xini", "#xini 1\nobj = {a = 1}\n");
        final SectionListing section = listing("section.xini", "#xini 1\nobj.a = 1\n");
        final SectionListing valueKey = listing("value-key.xini", "#xini 1\nobj = {\"$value\" = 1}\n");
        final SectionListing mixed = listing("mixed.xini", "#xini 1\nobj = {a = 1}\nobj.b = 2\n");
        assertAll(
                () -> assertThat(table.treeMap().toString()).isEqualTo("{obj={$map={a=1}}}"),
                () -> assertThat(section.treeMap().toString()).isEqualTo("{obj={a=1}}"),
                () -> assertThat(valueKey.treeMap().toString()).isEqualTo("{obj={$map={$value=1}}}"),
                () -> assertThat(mixed.treeMap().toString()).isEqualTo("{obj={$value={$map={a=1}}, b=2}}"));
    }

    @Test
    void listingCollectionsAreImmutableAndParallel() {
        final SectionListing listing = listing("a.xini", "#xini 1\na = 1\nb = 2\n");
        assertAll(
                () -> assertThat(listing.reads()).hasSameSizeAs(listing.relativePaths()),
                () -> assertThatThrownBy(() -> listing.reads().clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> listing.relativePaths().clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> listing.denied().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    /**
     * Loads a denied-mode root listing.
     *
     * @param name resource name
     * @param content source text
     * @return classified root listing
     */
    @NotNull
    private static SectionListing listing(@NotNull final String name, @NotNull final String content) {
        final PublishedState state = state(name, content, ScriptMode.DENY);
        return SectionListing.of(state, XiniPath.root());
    }

    /**
     * Builds one published model state with an explicit host script ceiling.
     *
     * @param name memory-resource name
     * @param content source text
     * @param ceiling host script ceiling
     * @return immutable published state
     */
    @NotNull
    private static PublishedState state(@NotNull final String name, @NotNull final String content,
                                        @NotNull final ScriptMode ceiling) {
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.memory(
                Map.of(name, content.getBytes(StandardCharsets.UTF_8)), decoder));
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(name, null);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = XiniLoadOptions.of(resources)
                .withScriptCeiling(ScriptCeiling.of(ceiling));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
        final SourceMap sources = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key).sources();
        return new PublishedState(snapshot, DiagnosticList.of(List.of()), sources, RenderPlan.human(sources), 1L);
    }
}
