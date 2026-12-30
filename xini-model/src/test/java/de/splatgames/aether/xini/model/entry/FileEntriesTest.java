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
package de.splatgames.aether.xini.model.entry;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies immutable per-file entry indexes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FileEntriesTest {
    @Test
    @DisplayName("file entries preserve occurrence order and immutable lookups")
    void orderedImmutableIndex() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "a=1\nb=2\na=3\n");
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));
        assertThat(entries.paths()).containsExactly(XiniPath.of("a"), XiniPath.of("b"));
        assertThat(entries.find(XiniPath.of("a"))).extracting(declaration -> declaration.ordinal())
                .containsExactly(0, 2);
        assertThat(entries.find(XiniPath.of("missing"))).isEmpty();
        assertThatThrownBy(() -> entries.declarations().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("section lists participate in file-entry equality and constructor validation")
    @SuppressWarnings("removal")
    void sectionListsAreStructuralAndValidated() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "[a]\nk = 1\n");
        final FileEntries read = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));
        final SectionDeclaration section = read.sections().getFirst();
        final SectionDeclaration wrongOrdinal = SectionDeclaration.of(section.path(), section.resource(), 1,
                section.span(), section.pathSpan(), section.line(), section.column());
        final FileEntries withoutSections = new FileEntries(read.file(), read.declarations(), List.of(), read.steps(),
                FileEntries.WalkTermination.COMPLETE);
        final FileEntries withSections = new FileEntries(read.file(), read.declarations(), read.sections(),
                read.steps(), FileEntries.WalkTermination.COMPLETE);

        assertThat(withSections).isNotEqualTo(withoutSections);
        assertThatThrownBy(() -> new FileEntries(read.file(), read.declarations(), List.of(wrongOrdinal), read.steps(),
                FileEntries.WalkTermination.COMPLETE)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FileEntries(read.file(), read.declarations(), Collections.singletonList(null),
                read.steps(), FileEntries.WalkTermination.COMPLETE)).isInstanceOf(NullPointerException.class)
                .hasMessage("sections element");
    }

    @Test
    @DisplayName("inactive declarations stay outside every active index")
    void inactiveDeclarationsAreIndependentAndImmutable() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #if true
                active = 1
                #else
                hidden = 2
                #endif
                plain = 3
                """);
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));
        final Declaration active = entries.declarations().getFirst();
        final Declaration plain = entries.declarations().getLast();

        assertThat(entries.inactive()).extracting(Declaration::path).containsExactly(XiniPath.of("hidden"));
        assertThat(entries.paths()).containsExactly(XiniPath.of("active"), XiniPath.of("plain"));
        assertThat(entries.find(XiniPath.of("hidden"))).isEmpty();
        assertThat(entries.size()).isEqualTo(2);
        assertThat(entries.isConditional(active)).isTrue();
        assertThat(entries.isConditional(plain)).isFalse();
        assertThatThrownBy(() -> entries.inactive().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("conditional membership requires the exact declaration owned by the result")
    void conditionalMembershipRejectsForeignDeclarations() {
        final ModelLoads.Load first = ModelLoads.load("app.xini", "#xini 1\n#if true\nx = 1\n#endif\n");
        final ModelLoads.Load second = ModelLoads.load("app.xini", "#xini 1\n#if true\nx = 1\n#endif\n");
        final FileEntries firstEntries = first.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(first.key(), first.key().root()));
        final FileEntries secondEntries = second.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(second.key(), second.key().root()));

        assertThatThrownBy(() -> firstEntries.isConditional(secondEntries.declarations().getFirst()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("declaration does not belong to this result");
        assertThatThrownBy(() -> firstEntries.isConditional(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("declaration");
    }

    @Test
    @DisplayName("inactive ordinals and conditional bits are validated independently")
    @SuppressWarnings("removal")
    void activityMetadataIsValidated() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #if false
                a = 1
                b = 2
                #endif
                """);
        final FileEntries read = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));
        final BitSet outOfBounds = new BitSet();
        outOfBounds.set(0);

        assertThatThrownBy(() -> new FileEntries(read.file(), List.of(), List.of(),
                List.of(read.inactive().get(1)), new BitSet(), read.steps(),
                FileEntries.WalkTermination.COMPLETE)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FileEntries(read.file(), List.of(), List.of(),
                read.inactive(), outOfBounds, read.steps(), FileEntries.WalkTermination.COMPLETE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("file entries retain written section headers and their ordinals")
    void sectionDeclarations() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "[a.b]\nk=1\n[a]\nx=2\n");
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));

        assertThat(entries.sections()).extracting(section -> section.path())
                .containsExactly(XiniPath.of("a", "b"), XiniPath.of("a"));
        assertThat(entries.sections()).extracting(section -> section.ordinal()).containsExactly(0, 1);
        assertThat(entries).hasToString("FileEntries[mem:/app.xini, 2 declarations, 2 keys, 2 sections]");
        assertThatThrownBy(() -> entries.sections().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("the definitions of one key share its path and equal annotations")
    void equalPathsAndAnnotationsAreKeptOnce() {
        final ModelLoads.Load load = ModelLoads.load("app.xini",
                "#xini 1\n[server]\nport: List<int> = [1]\nport: List<int> = [2]\nhosts: List<int> = [3]\n");
        final List<Declaration> declarations = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root())).declarations();

        assertThat(declarations).extracting(Declaration::path).containsExactly(XiniPath.of("server", "port"),
                XiniPath.of("server", "port"), XiniPath.of("server", "hosts"));
        assertThat(declarations.get(1).path()).isSameAs(declarations.get(0).path());
        assertThat(declarations.get(1).typeRef()).isNotNull().isSameAs(declarations.get(0).typeRef());
        assertThat(declarations.get(2).typeRef()).isSameAs(declarations.get(0).typeRef());
        assertThat(declarations.get(1).typeSpan()).isNotEqualTo(declarations.get(0).typeSpan());
    }

    @Test
    @DisplayName("a declaration behind a withheld value is found by its ordinal")
    void declarationsBehindAGapAreFound() {
        final ModelLoads.Load load = ModelLoads.load("app.xini",
                "#xini 1\n#define PORT 8080\nwaves = [20t]\n#if true\nport = ${PORT}\n#endif\nlast = 1\n");
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));
        final Declaration port = entries.declarations().getFirst();
        final Declaration last = entries.declarations().getLast();

        assertThat(entries.declarations()).extracting(Declaration::ordinal).containsExactly(1, 2);
        assertThat(entries.symbolReference(port)).isNotNull();
        assertThat(entries.symbolReference(last)).isNull();
        assertThat(entries.isConditional(port)).isTrue();
        assertThat(entries.isConditional(last)).isFalse();
    }

    @Test
    @DisplayName("symbol references are looked up only for declarations belonging to the result")
    @SuppressWarnings("removal")
    void symbolReferenceLookup() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\n#define PORT 8080\nport = ${PORT}\n");
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));
        final Declaration declaration = entries.declarations().getFirst();
        final ModelLoads.Load foreign = ModelLoads.load("app.xini", "#xini 1\nport = 9090\n");
        final Declaration foreignDeclaration = foreign.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(foreign.key(), foreign.key().root())).declarations().getFirst();

        assertThat(entries.symbolReference(declaration).name()).isEqualTo("PORT");
        assertThat(entries.symbolReferenceCount()).isEqualTo(1);
        assertThatThrownBy(() -> entries.symbolReference(foreignDeclaration))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("declaration does not belong to this result");
        assertThatThrownBy(() -> entries.symbolReference(null))
                .isInstanceOf(NullPointerException.class).hasMessage("declaration");
        assertThatThrownBy(() -> new FileEntries(entries.file(), entries.declarations(), entries.sections(),
                entries.inactive(), new BitSet(), entries.steps(), FileEntries.WalkTermination.COMPLETE,
                entries.maskedRanges(), entries.maskedRangesComplete(),
                Map.of(entries.declarations().size(), entries.symbolReference(declaration)), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("symbol-reference classification participates in structural equality")
    @SuppressWarnings("removal")
    void equalityIncludesSymbolReferences() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\n#define PORT 8080\nport = ${PORT}\n");
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));
        final FileEntries withoutReferences = new FileEntries(entries.file(), entries.declarations(),
                entries.sections(), entries.inactive(), new BitSet(), entries.steps(),
                FileEntries.WalkTermination.COMPLETE, entries.maskedRanges(), entries.maskedRangesComplete(),
                Map.of(), List.of());

        assertThat(withoutReferences).isNotEqualTo(entries);
        assertThat(withoutReferences.hashCode()).isNotEqualTo(entries.hashCode());
    }

    @Test
    @DisplayName("deferred unit elements are retained without becoming file declarations")
    @SuppressWarnings("removal")
    void deferredUnitElementsAreIndexed() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\nplain = [1]\nwaves = [20t]\nlast = 1\n");
        final FileKey file = new FileKey(load.key(), load.key().root());
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES, file);
        final Declaration plain = entries.declarations().getFirst();
        final FileEntries.DeferredComposite deferred = entries.deferredFind(XiniPath.of("waves")).getFirst();
        final FileEntries withoutDeferred = new FileEntries(entries.file(), entries.declarations(),
                entries.sections(), entries.inactive(), new BitSet(), entries.steps(),
                FileEntries.WalkTermination.COMPLETE, entries.maskedRanges(), entries.maskedRangesComplete(),
                Map.of(), List.of());

        assertThat(entries.declarations()).containsExactly(plain, entries.declarations().getLast());
        assertThat(entries.find(XiniPath.of("waves"))).isEmpty();
        assertThat(entries.chainFind(XiniPath.of("waves"))).isEmpty();
        assertThat(entries.deferredFind(XiniPath.of("waves"))).containsExactly(deferred);
        assertThat(entries.findWithheld(XiniPath.of("waves"))).singleElement().satisfies(declaration -> {
            assertThat(declaration.value()).isNull();
            assertThat(declaration.line()).isEqualTo(3);
            assertThat(entries.hasDeferredUnits(declaration)).isTrue();
        });
        assertThat(entries.findWithheld(XiniPath.of("plain"))).isEmpty();
        assertThat(entries.find(XiniPath.of("waves"))).isEmpty();
        assertThat(entries.writtenKeys()).extracting(Declaration::path)
                .containsExactly(XiniPath.of("plain"), XiniPath.of("waves"), XiniPath.of("last"));
        assertThat(entries.paths()).containsExactly(XiniPath.of("plain"), XiniPath.of("last"));
        assertThat(entries.chainPaths()).containsExactly(XiniPath.of("plain"), XiniPath.of("waves"),
                XiniPath.of("last"));
        assertThat(load.evaluator().accumulated(
                XiniModelQueries.FILE_ENTRIES, file, Accumulator.DIAGNOSTICS)).isEmpty();
        assertThat(withoutDeferred).isNotEqualTo(entries);
        assertThat(withoutDeferred.hashCode()).isNotEqualTo(entries);
        assertThatThrownBy(() -> new FileEntries(entries.file(), entries.declarations(), entries.sections(),
                entries.inactive(), new BitSet(), entries.steps(), FileEntries.WalkTermination.COMPLETE,
                entries.maskedRanges(), entries.maskedRangesComplete(), Map.of(), Collections.singletonList(null)))
                .isInstanceOf(NullPointerException.class).hasMessage("deferredComposites element");
    }
}
