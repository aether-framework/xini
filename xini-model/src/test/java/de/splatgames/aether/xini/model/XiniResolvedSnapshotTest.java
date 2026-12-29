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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.internal.merge.LoadedXiniFile;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies immutable resolved snapshot lookup and ordering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniResolvedSnapshotTest {
    @Test
    @DisplayName("snapshots expose stable ordered indexes without values in display text")
    void orderedLookup() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "secret=password\nport=8080\n");
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        assertThat(snapshot.paths()).containsExactly(XiniPath.of("secret"), XiniPath.of("port"));
        assertThat(snapshot.find(XiniPath.of("secret"))).isNotNull();
        assertThat(snapshot.find(XiniPath.of("missing"))).isNull();
        assertThat(snapshot.toString()).doesNotContain("password", "8080");
        assertThatThrownBy(() -> snapshot.entries().clear()).isInstanceOf(UnsupportedOperationException.class);
        final ModelLoads.Load otherLoad = ModelLoads.load("app.ini", "secret=password\nport=8080\n");
        final XiniResolvedSnapshot other = otherLoad.evaluator().get(XiniModelQueries.SNAPSHOT, otherLoad.key());
        assertThat(snapshot).isEqualTo(other);
        assertThat(snapshot.resource(other.root())).isEqualTo(load.key().root());
    }

    @Test
    @DisplayName("snapshot equality includes written section headers")
    @SuppressWarnings("removal")
    void equalityIncludesSectionDeclarations() {
        final ModelLoads.Load firstLoad = ModelLoads.load("app.xini", "k = 1\n[a]\n");
        final ModelLoads.Load secondLoad = ModelLoads.load("app.xini", "k = 1\n[b]\n");
        final XiniResolvedSnapshot first = firstLoad.evaluator().get(XiniModelQueries.SNAPSHOT, firstLoad.key());
        final XiniResolvedSnapshot second = secondLoad.evaluator().get(XiniModelQueries.SNAPSHOT, secondLoad.key());
        final XiniResolvedSnapshot differentHeaders = new XiniResolvedSnapshot(first.load(), first.isLoaded(),
                first.isTruncated(), first.files(), first.entries(), second.sectionDeclarations());

        assertThat(first).isNotEqualTo(differentHeaders);
    }

    @Test
    @DisplayName("loaded file equality and hashing include the module name")
    void loadedFileEqualityIncludesModule() {
        final ResourceId resource = ResourceId.parse("mem:/app.xini");
        final XiniFileImage image = XiniFileImage.ofText(resource, OriginKind.HOST,
                new LoadResult.Loaded(SourceText.of("mem:/app.xini", "#xini 1\n"),
                        StandardCharsets.UTF_8, false));
        final LoadedXiniFile first = new LoadedXiniFile(image, true, XiniLevel.XINI, 0,
                ScriptMode.DENY, ScriptMode.DENY, "app.first", List.of());
        final LoadedXiniFile second = new LoadedXiniFile(image, true, XiniLevel.XINI, 0,
                ScriptMode.DENY, ScriptMode.DENY, "app.second", List.of());
        final LoadedXiniFile equal = new LoadedXiniFile(image, true, XiniLevel.XINI, 0,
                ScriptMode.DENY, ScriptMode.DENY, "app.first", List.of());
        assertThat(first.module()).isEqualTo("app.first");
        assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal).isNotEqualTo(second);
        assertThat(first.hashCode()).isNotEqualTo(second.hashCode());
    }

    @Test
    @DisplayName("a loaded file knows the minor version of its header, and zero at INI level")
    void loadedFileKnowsItsMinorVersion() {
        assertThat(minorOf("#xini 1\na = 1\n")).isZero();
        assertThat(minorOf("#xini 1.0\na = 1\n")).isZero();
        assertThat(minorOf("#xini 1.1\na = 1\n")).isOne();
        assertThat(minorOf("a=1\n")).isZero();
    }

    private static int minorOf(@NotNull final String text) {
        final ModelLoads.Load load = ModelLoads.load("app.xini", text);
        return load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key()).files().getFirst().versionMinor();
    }

    @Test
    @DisplayName("section queries expose implicit parents in appearance order")
    void sectionQueries() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "[b]\nx=1\n[a.deep]\ny=2\n");
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());

        assertThat(snapshot.hasSection(XiniPath.root())).isTrue();
        assertThat(snapshot.hasSection(XiniPath.of("a"))).isTrue();
        assertThat(snapshot.childSections(XiniPath.root()))
                .containsExactly(XiniPath.of("b"), XiniPath.of("a"));
        assertThat(snapshot.sectionDeclarations()).hasSize(2);
        assertThat(snapshot).hasToString("XiniResolvedSnapshot[mem:/app.xini, 2 keys, 2 sections]");
        assertThatThrownBy(() -> snapshot.hasSection(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("path");
        assertThatThrownBy(() -> snapshot.childSections(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("parent");
    }
}
