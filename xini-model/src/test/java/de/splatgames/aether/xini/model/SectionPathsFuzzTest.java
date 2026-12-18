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
package de.splatgames.aether.xini.model;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes section path decoding and snapshot indexing through the public model pipeline.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SectionPathsFuzzTest {

    @FuzzTest
    void loadNeverThrows(@NotNull final byte[] input) {
        final byte[] bounded = input.length <= 4_096 ? input : Arrays.copyOf(input, 4_096);
        assertStableLoad(bounded, "f.xini", XiniLevel.XINI, false);
        assertStableLoad(bounded, "f.ini", XiniLevel.INI, true);
    }

    /**
     * Checks one language-level load and an equal second evaluation.
     *
     * @param bytes bounded source bytes
     * @param sourceName source name
     * @param level forced language level
     * @param splitIniSections whether INI section names are split on dots
     */
    private static void assertStableLoad(@NotNull final byte[] bytes, @NotNull final String sourceName,
                                         @NotNull final XiniLevel level, final boolean splitIniSections) {
        final Load first = load(bytes, sourceName, level, splitIniSections);
        assertThat(first.evaluator().get(XiniModelQueries.MODEL_CHECK, first.key())).isTrue();
        final XiniResolvedSnapshot snapshot = first.evaluator().get(XiniModelQueries.SNAPSHOT, first.key());
        assertThat(snapshot.size()).isLessThanOrEqualTo(256);
        assertThat(snapshot.paths()).allSatisfy(path -> assertThat(path.length()).isBetween(1, 32));
        final FileKey fileKey = new FileKey(first.key(), first.key().root());
        final XiniDocument document = first.evaluator().get(XiniModelQueries.DOCUMENT, fileKey);
        final int textLength = document.text().length();
        final var diagnostics = first.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, first.key(), Accumulator.DIAGNOSTICS);
        assertThat(diagnostics).allSatisfy(diagnostic -> {
            if (diagnostic.anchorSpan() != null) {
                assertThat(diagnostic.anchorSpan().start()).isBetween(0, textLength);
                assertThat(diagnostic.anchorSpan().end()).isBetween(diagnostic.anchorSpan().start(), textLength);
            }
        });
        assertSectionIndex(snapshot);
        final boolean hasError = document.diagnostics().all().stream()
                .anyMatch(diagnostic -> diagnostic.severity() == Severity.ERROR)
                || diagnostics.stream().anyMatch(diagnostic -> diagnostic.severity() == Severity.ERROR);
        if (!hasError) {
            final FileEntries entries = first.evaluator().get(XiniModelQueries.FILE_ENTRIES, fileKey);
            assertThat(entries.size()).isEqualTo(entryViewCount(Objects.requireNonNull(document.view(), "view")));
        }

        final Load second = load(bytes, sourceName, level, splitIniSections);
        final XiniResolvedSnapshot repeated = second.evaluator().get(XiniModelQueries.SNAPSHOT, second.key());
        assertThat(repeated).isEqualTo(snapshot);
        assertThat(repeated.hashCode()).isEqualTo(snapshot.hashCode());
    }

    /**
     * Counts all root and named-section entry views without recursive traversal.
     *
     * @param file parsed file view
     * @return number of entry views
     */
    private static int entryViewCount(@NotNull final FileView file) {
        int count = file.rootSection() == null ? 0 : file.rootSection().entries().size();
        for (final SectionView section : file.sections()) {
            count += section.entries().size();
        }
        return count;
    }

    /**
     * Checks prefix existence and the exact direct-child partition of the snapshot's section namespace.
     *
     * @param snapshot snapshot under test
     */
    private static void assertSectionIndex(@NotNull final XiniResolvedSnapshot snapshot) {
        final Set<XiniPath> sections = new HashSet<>();
        for (final var declaration : snapshot.sectionDeclarations()) {
            addWithPrefixes(sections, declaration.path());
            XiniPath prefix = declaration.path();
            while (!prefix.isRoot()) {
                assertThat(snapshot.hasSection(prefix)).isTrue();
                prefix = Objects.requireNonNull(prefix.parent(), "parent");
            }
        }
        for (final ResolvedEntry entry : snapshot.entries()) {
            XiniPath prefix = entry.path().parent();
            while (!prefix.isRoot()) {
                assertThat(snapshot.hasSection(prefix)).isTrue();
                sections.add(prefix);
                prefix = prefix.parent();
            }
        }
        final ArrayDeque<XiniPath> parents = new ArrayDeque<>();
        parents.add(XiniPath.root());
        parents.addAll(sections);
        while (!parents.isEmpty()) {
            final XiniPath parent = parents.removeFirst();
            final Set<XiniPath> expected = new HashSet<>();
            for (final XiniPath section : sections) {
                if (section.parent().equals(parent)) {
                    expected.add(section);
                }
            }
            assertThat(snapshot.childSections(parent))
                    .allSatisfy(child -> {
                        assertThat(child.parent()).isEqualTo(parent);
                        assertThat(snapshot.hasSection(child)).isTrue();
                    })
                    .containsExactlyInAnyOrderElementsOf(expected);
        }
    }

    /**
     * Adds a section and all of its proper non-root prefixes.
     *
     * @param sections destination section set
     * @param path section path
     */
    private static void addWithPrefixes(@NotNull final Set<XiniPath> sections, @NotNull final XiniPath path) {
        XiniPath current = path;
        while (!current.isRoot()) {
            sections.add(current);
            current = current.parent();
        }
    }

    /**
     * Builds one bounded query fixture over arbitrary bytes.
     *
     * @param bytes source bytes
     * @param sourceName source name
     * @param level forced language level
     * @param splitIniSections whether to split INI section names on dots
     * @return query fixture
     */
    @NotNull
    private static Load load(@NotNull final byte[] bytes, @NotNull final String sourceName,
                             @NotNull final XiniLevel level, final boolean splitIniSections) {
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, 4_096);
        final ResourceResolver resolver = XiniResolvers.memory(Map.of(sourceName, bytes), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(sourceName, null);
        final LoadKey key = LoadKey.of(found.resource());
        final LoadLimits limits = LoadLimits.defaults().withMaxFileBytes(4_096)
                .withMaxKeys(256).withMaxLoadSteps(4_096);
        final XiniLoadOptions base = XiniLoadOptions.of(resources).withProfile(XiniProfile.INI_1)
                .withForcedLevel(level).withLimits(limits)
                .withSyntaxLimits(XiniLoadOptions.of(resources).syntaxLimits().withMaxPathDepth(32));
        final XiniLoadOptions options = splitIniSections ? base.withIniSectionSeparator('.') : base;
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options).build();
        return new Load(key, evaluator);
    }

    /**
     * Holds one fuzz evaluator and root key.
     *
     * @param key root load key
     * @param evaluator query evaluator
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Load(@NotNull LoadKey key, @NotNull QueryEvaluator evaluator) {
    }
}
