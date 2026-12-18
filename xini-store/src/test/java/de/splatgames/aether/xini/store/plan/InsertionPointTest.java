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

package de.splatgames.aether.xini.store.plan;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.anchor.AnchorId;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.store.internal.XiniAnchors;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies insertion-point invariants, location identity, and safe descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InsertionPointTest {

    @Test
    @DisplayName("factories preserve all style and conditional metadata")
    void preservesMetadata() {
        final ResourceId file = ResourceId.parse("mem:/app.xini");
        final AnchorId after = entryAnchor();
        final InsertionPoint point = InsertionPoint.of(file, XiniPath.of("server"),
                InsertionPoint.Kind.AFTER_ITEM, after, 12, true, null, 0, "\r\n");

        assertAll(
                () -> assertThat(point.file()).isEqualTo(file),
                () -> assertThat(point.section()).isEqualTo(XiniPath.of("server")),
                () -> assertThat(point.kind()).isEqualTo(InsertionPoint.Kind.AFTER_ITEM),
                () -> assertThat(point.after()).isEqualTo(after),
                () -> assertThat(point.offset()).isEqualTo(12),
                () -> assertThat(point.isConditional()).isTrue(),
                () -> assertThat(point.header()).isNull(),
                () -> assertThat(point.blankLinesBefore()).isZero(),
                () -> assertThat(point.lineEnding()).isEqualTo("\r\n"));
    }

    @Test
    @DisplayName("location equality intentionally ignores rendering style")
    void ignoresStyleFieldsInEquality() {
        final ResourceId file = ResourceId.parse("mem:/app.xini");
        final InsertionPoint first = InsertionPoint.of(file, XiniPath.of("server"),
                InsertionPoint.Kind.NEW_SECTION, null, 20, false, "[server]", 1, "\n");
        final InsertionPoint equal = InsertionPoint.of(file, XiniPath.of("server"),
                InsertionPoint.Kind.NEW_SECTION, null, 20, true, "[other]", 2, "\r\n");
        final InsertionPoint apart = InsertionPoint.of(file, XiniPath.of("server"),
                InsertionPoint.Kind.NEW_SECTION, null, 21, false, "[server]", 1, "\n");

        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(apart),
                () -> assertThat(first.hashCode()).isNotEqualTo(apart.hashCode()),
                () -> assertThat(first).hasToString("InsertionPoint[NEW_SECTION server in mem:/app.xini]"));
    }

    @Test
    @DisplayName("kind-specific and line-style invariants reject inconsistent points")
    void validatesInvariants() {
        final ResourceId file = ResourceId.parse("mem:/app.xini");
        final XiniPath section = XiniPath.of("server");
        final AnchorId after = entryAnchor();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> InsertionPoint.of(file, section,
                        InsertionPoint.Kind.AFTER_ITEM, null, 0, false, null, 0, "\n")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> InsertionPoint.of(file, section,
                        InsertionPoint.Kind.START_OF_BODY, after, 0, false, null, 0, "\n")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> InsertionPoint.of(file, section,
                        InsertionPoint.Kind.NEW_SECTION, null, 0, false, null, 0, "\n")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> InsertionPoint.of(file, section,
                        InsertionPoint.Kind.START_OF_BODY, null, 0, false, null, 1, "\n")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> InsertionPoint.of(file, section,
                        InsertionPoint.Kind.NEW_SECTION, null, 0, false, "[server]", 3, "\n")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> InsertionPoint.of(file, section,
                        InsertionPoint.Kind.NEW_SECTION, null, 0, false, "[server]", 0, "x")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> InsertionPoint.of(file, section,
                        InsertionPoint.Kind.NEW_SECTION, null, 0, false, "server", 0, "\n")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> InsertionPoint.of(file, section,
                        InsertionPoint.Kind.NEW_SECTION, null, 0, false, "[server]\n", 0, "\n")),
                () -> assertThatNullPointerException().isThrownBy(() -> InsertionPoint.of(null, section,
                        InsertionPoint.Kind.START_OF_BODY, null, 0, false, null, 0, "\n")));
    }

    /**
     * Returns the anchor of one parsed root entry.
     *
     * @return stable entry anchor
     */
    @NotNull
    private static AnchorId entryAnchor() {
        final XiniDocument document = XiniDocument.parse("app.xini", "#xini 1\nk = 1\n");
        final SyntaxNode rootSection = document.syntax().root().child(XiniKind.ROOT_SECTION.kind());
        final SyntaxNode entry = rootSection.child(XiniKind.ENTRY.kind());
        return XiniAnchors.map(document.syntax()).idOf(entry);
    }
}
