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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the prepared document that a sink receives: entries, sections, script flag and descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExportDocumentTest {

    @NotNull
    private static ExportDocument document(@NotNull final String source, @NotNull final XiniExport options) {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(source, ScriptMode.ALLOW);
        final AtomicReference<ExportDocument> captured = new AtomicReference<>();
        XiniExporter.export(snapshot, ExportFixtures.SELF_CONTAINED, options, (document, cancellation) -> {
            captured.set(document);
            return ExportResult.written("recorded\n");
        }, Cancellation.NONE);
        return captured.get();
    }

    @Test
    @DisplayName("sections are the parents of keys in first-appearance order, then headers without keys")
    void sectionsInFirstAppearanceOrder() {
        final ExportDocument document = document(
                "#xini 1\n[b]\nk = 1\n[a]\nk = 2\n[b]\nj = 3\n[empty]\n[a.c]\nx = 4\nr = 5\n",
                XiniExport.flatXini());
        assertThat(document.sections()).containsExactly(XiniPath.of("b"), XiniPath.of("a"), XiniPath.of("a", "c"),
                XiniPath.of("empty"));
    }

    @Test
    @DisplayName("sorted order sorts the sections by path")
    void sectionsAreSortedUnderSortedOrder() {
        final ExportDocument document = document("#xini 1\n[b]\nk = 1\n[a]\nk = 2\n[a.c]\nx = 4\n[0]\n",
                XiniExport.flatXini().withOrder(XiniExport.Order.SORTED));
        assertAll(
                () -> assertThat(document.sections()).containsExactly(XiniPath.of("0"), XiniPath.of("a"),
                        XiniPath.of("a", "c"), XiniPath.of("b")),
                () -> assertThat(document.entries()).extracting(entry -> entry.path().toString())
                        .containsExactly("a.c.x", "a.k", "b.k").doesNotContain("0"));
    }

    @Test
    @DisplayName("an entry holds the path, the type annotation, the kept modifiers and the origin")
    void entryFields() {
        final ExportDocument document = document(
                "#xini 1\nread-only final volatile k: long = 5\nplain = \"x\"\nsecret s = 1\n",
                XiniExport.flatXini());
        final ExportEntry first = document.entries().getFirst();
        assertAll(
                () -> assertThat(first.path()).isEqualTo(XiniPath.of("k")),
                () -> assertThat(first.type()).isEqualTo(XiniType.LONG),
                () -> assertThat(first.modifiers().asSet()).extracting(Enum::name)
                        .containsExactlyInAnyOrder("READ_ONLY", "VOLATILE"),
                () -> assertThat(first.origin().line()).isEqualTo(2),
                () -> assertThat(document.entries().get(1).type()).isEqualTo(XiniType.STRING),
                () -> assertThat(document.entries().get(2).type()).isNull(),
                () -> assertThat(document.entries().get(2).content()).isInstanceOf(ExportContent.Redacted.class),
                () -> assertThat(first).hasToString("ExportEntry[k, Value[integer]]"));
    }

    @Test
    @DisplayName("script text sets the script flag and a script without a declared type has no annotation")
    void scriptFlag() {
        final ExportDocument document = document("#xini 1\n#scripts allow\nc = ${ 1 }\n",
                XiniExport.flatXini().withComputed(XiniExport.Computed.SOURCE));
        assertAll(
                () -> assertThat(document.hasScript()).isTrue(),
                () -> assertThat(document.entries().getFirst().type()).isNull(),
                () -> assertThat(document.entries().getFirst().content())
                        .isEqualTo(new ExportContent.Source(" 1 ")));
    }

    @Test
    @DisplayName("a document without script text has no script flag and describes only counts")
    void noScript() {
        final ExportDocument document = document("#xini 1\n[s]\na = 1\nb = 2\n", XiniExport.json());
        assertAll(
                () -> assertThat(document.hasScript()).isFalse(),
                () -> assertThat(document.quantityTypes()).isEmpty(),
                () -> assertThat(document.options()).isEqualTo(XiniExport.json()),
                () -> assertThat(document).hasToString("ExportDocument[2 entries, 1 sections]"));
    }
}
