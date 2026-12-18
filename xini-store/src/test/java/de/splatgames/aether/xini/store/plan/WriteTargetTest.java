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
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies definition and insertion write target contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WriteTargetTest {

    @Test
    @DisplayName("definition targets retain anchors, lines, and conditional state")
    void createsDefinitionTarget() {
        final ResourceId file = ResourceId.parse("mem:/app.xini");
        final AnchorId anchor = entryAnchor();
        final WriteTarget target = WriteTarget.definition(file, anchor, 6, true);

        assertAll(
                () -> assertThat(target.kind()).isEqualTo(WriteTarget.Kind.DEFINITION),
                () -> assertThat(target.file()).isEqualTo(file),
                () -> assertThat(target.anchor()).isEqualTo(anchor),
                () -> assertThat(target.line()).isEqualTo(6),
                () -> assertThat(target.insertion()).isNull(),
                () -> assertThat(target.isConditional()).isTrue(),
                () -> assertThat(target).hasToString("WriteTarget[DEFINITION mem:/app.xini:6]"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> WriteTarget.definition(file, anchor, 0, false)));
    }

    @Test
    @DisplayName("insertion targets derive file and conditional state from their point")
    void createsInsertionTarget() {
        final InsertionPoint point = InsertionPoint.of(ResourceId.parse("mem:/app.xini"), XiniPath.root(),
                InsertionPoint.Kind.START_OF_BODY, null, 8, true, null, 0, "\n");
        final WriteTarget target = WriteTarget.insertion(point);
        final WriteTarget equal = WriteTarget.insertion(point);
        final WriteTarget apart = WriteTarget.insertion(InsertionPoint.of(ResourceId.parse("mem:/app.xini"),
                XiniPath.root(), InsertionPoint.Kind.START_OF_BODY, null, 9, true, null, 0, "\n"));

        assertAll(
                () -> assertThat(target.kind()).isEqualTo(WriteTarget.Kind.INSERTION),
                () -> assertThat(target.line()).isZero(),
                () -> assertThat(target.insertion()).isSameAs(point),
                () -> assertThat(target.isConditional()).isTrue(),
                () -> assertThat(target).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(target).isNotEqualTo(apart),
                () -> assertThat(target.hashCode()).isNotEqualTo(apart.hashCode()));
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
