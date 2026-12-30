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

package de.splatgames.aether.xini.syntax.lex;

import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the immutable INI-level and XINI-level lexer mode frames.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniModeTest {

    @Test
    @DisplayName("mode frames are records with component value equality and stable summaries")
    void framesAreRecordsWithValueEquality() {
        assertAll(
                () -> assertThat(new XiniMode.Line(false)).isEqualTo(new XiniMode.Line(false)),
                () -> assertThat(new XiniMode.Line(false)).isNotEqualTo(new XiniMode.Line(true)),
                () -> assertThat(new XiniMode.SectionHeader(false))
                        .isNotEqualTo(new XiniMode.SectionHeader(true)),
                () -> assertThat(new XiniMode.Value()).isEqualTo(new XiniMode.Value()),
                () -> assertThat(new XiniMode.Key()).isEqualTo(new XiniMode.Key()),
                () -> assertThat(new XiniMode.Directive(XiniKind.KW_INCLUDE)).hasToString(
                        "Directive[name=KW_INCLUDE]"),
                () -> assertThat(new XiniMode.Type(XiniMode.Type.Form.ANNOTATION)).hasToString(
                        "Type[form=ANNOTATION]"),
                () -> assertThat(new XiniMode.Type(XiniMode.Type.Form.UNIT_HEAD))
                        .hasToString("Type[form=UNIT_HEAD]")
                        .isNotEqualTo(new XiniMode.Type(XiniMode.Type.Form.ANNOTATION)),
                () -> assertThat(new XiniMode.Composite(2))
                        .hasToString("Composite[depth=2, indent=0, passed=-1, closes=false]"),
                () -> assertThat(new XiniMode.Trailer(true)).hasToString("Trailer[spaced=true]"),
                () -> assertThat(new XiniMode.Line(false)).hasToString("Line[header=false, cuts=0, groups=0]"),
                () -> assertThat(new XiniMode.SectionHeader(true)).hasToString("SectionHeader[closed=true]"),
                () -> assertThat(new XiniMode.Value()).hasToString("Value[]"),
                () -> assertThat(new XiniMode.Key()).hasToString("Key[]"),
                () -> assertThat(new XiniMode.Script(XiniMode.Script.Region.VALUE, 1))
                        .hasToString("Script[region=VALUE, depth=1, indent=0, passed=-1, closes=false, "
                                + "resumed=false]"),
                () -> assertThat(new XiniMode.Template(XiniMode.Template.Form.STRING))
                        .hasToString("Template[form=STRING]"),
                () -> assertThat(new XiniMode.TupleIndex()).hasToString("TupleIndex[]"),
                () -> assertThat(new XiniMode.Condition(true)).hasToString("Condition[spaced=true]"));
    }

    @Test
    @DisplayName("the sealed mode set contains exactly the twelve lexer frames")
    void permittedSetIsTheTwelveFrames() {
        assertThat(XiniMode.class.getPermittedSubclasses()).extracting(Class::getSimpleName)
                .containsExactly("Line", "SectionHeader", "Value", "Key", "Directive", "Type", "Form",
                        "Trailer", "Template", "TupleIndex", "Condition");
        assertThat(XiniMode.Form.class.getPermittedSubclasses()).extracting(Class::getSimpleName)
                .containsExactly("Composite", "Script");
    }

    @Test
    @DisplayName("type and composite frames reject invalid components")
    void framesRejectInvalidComponents() {
        assertAll(
                () -> assertThatThrownBy(() -> new XiniMode.Type(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("form"),
                () -> assertThatThrownBy(() -> new XiniMode.Directive(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("name"),
                () -> assertThatThrownBy(() -> new XiniMode.Directive(XiniKind.KEY_TEXT))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("not a directive keyword: KEY_TEXT"),
                () -> assertThatThrownBy(() -> new XiniMode.Composite(0))
                        .isInstanceOf(IllegalArgumentException.class).hasMessage("depth must be positive: 0"),
                () -> assertThatThrownBy(() -> new XiniMode.Composite(-1))
                        .isInstanceOf(IllegalArgumentException.class).hasMessage("depth must be positive: -1"),
                () -> assertThatThrownBy(() -> new XiniMode.Composite(1).withPassed(-2))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("passed must be a number of lines: -2"),
                () -> assertThatThrownBy(() -> new XiniMode.Script(null, 0))
                        .isInstanceOf(NullPointerException.class).hasMessage("region"),
                () -> assertThatThrownBy(() -> new XiniMode.Script(XiniMode.Script.Region.VALUE, -1))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new XiniMode.Script(XiniMode.Script.Region.BLOCK, 0))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new XiniMode.Template(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("form"));
    }

    @Test
    @DisplayName("every frame participates in persistent mode stack operations")
    void everyFrameIsAcceptedByAModeStack() {
        final ModeStack stack = ModeStack.of(new XiniMode.Line(false))
                .push(new XiniMode.Key())
                .replaceTop(new XiniMode.Type(XiniMode.Type.Form.ANNOTATION))
                .push(new XiniMode.Value())
                .replaceTop(new XiniMode.Composite(1))
                .replaceTop(new XiniMode.Trailer(false))
                .push(new XiniMode.SectionHeader(false))
                .replaceTop(new XiniMode.SectionHeader(true));

        assertAll(
                () -> assertThat(stack.depth()).isEqualTo(4),
                () -> assertThat(stack.top()).isEqualTo(new XiniMode.SectionHeader(true)),
                () -> assertThat(stack.frames()).containsExactly(
                        new XiniMode.Line(false),
                        new XiniMode.Type(XiniMode.Type.Form.ANNOTATION),
                        new XiniMode.Trailer(false),
                        new XiniMode.SectionHeader(true)));
    }
}
