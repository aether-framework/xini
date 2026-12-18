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

package de.splatgames.aether.xini.syntax.view.script.expression;

import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies accessors of {@link FieldExprView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FieldExprViewTest {

    /**
     * Reads every public component from representative syntax.
     */
    @Test
    @DisplayName("FieldExprView exposes its direct syntax components")
    void exposesComponents() {
        final FieldExprView name = ScriptViewTest.view("value.name", FieldExprView.TYPE);
        final FieldExprView tuple = ScriptViewTest.view("value.1", FieldExprView.TYPE);
        final FieldExprView quoted = ScriptViewTest.view("value.\"key\"", FieldExprView.TYPE);
        final FieldExprView templateReceiver = ScriptViewTest.view("\"a\\{b}\".name", FieldExprView.TYPE);
        assertThat(name.form()).isEqualTo(FieldExprView.Form.NAME);
        assertThat(tuple.form()).isEqualTo(FieldExprView.Form.TUPLE_INDEX);
        assertThat(quoted.form()).isEqualTo(FieldExprView.Form.QUOTED);
        assertThat(templateReceiver.form()).isEqualTo(FieldExprView.Form.NAME);
        assertThat(templateReceiver.receiver()).isInstanceOf(TemplateExprView.class);
        assertThat(templateReceiver.template()).isNull();
        assertThat(name.receiver()).isInstanceOf(NameExprView.class);
        assertThat(name.nameToken()).isNotNull();
    }

    /**
     * Does not mistake a template field name for a missing receiver.
     */
    @Test
    @DisplayName("FieldExprView keeps receiver and template slots distinct under recovery")
    void missingReceiverDoesNotBecomeTemplate() {
        final FieldExprView view = ScriptViewTest.view(".\"a\\{b}\"", FieldExprView.TYPE);

        assertThat(view.receiver()).isNull();
        assertThat(view.form()).isEqualTo(FieldExprView.Form.TEMPLATE);
        assertThat(view.template()).isNotNull();
    }
}
