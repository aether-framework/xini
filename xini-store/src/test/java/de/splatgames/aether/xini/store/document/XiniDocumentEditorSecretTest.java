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

package de.splatgames.aether.xini.store.document;

import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.internal.TreeEdits;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that document-editor descriptions and failures never disclose secret values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniDocumentEditorSecretTest {

    @Test
    @DisplayName("typed secret replacements stay out of descriptions and failures")
    void setValueKeepsSecretOutOfDescriptionsAndFailures() {
        final String secret = "set-secret-271849";
        final XiniDocument document = XiniDocument.parse("secret.xini",
                "#xini 1\nsecret token = \"old\"\n");
        final AtomicReference<XiniDocumentEditor> leaked = new AtomicReference<>();
        final AtomicReference<String> openDescription = new AtomicReference<>();
        final AtomicReference<IllegalStateException> failure = new AtomicReference<>();

        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> {
            leaked.set(editor);
            editor.setValue("token", XiniValue.secret(XiniValue.of(secret)));
            openDescription.set(editor.toString());
            try {
                editor.remove("token", CommentPolicy.ATTACHED);
            } catch (final IllegalStateException conflict) {
                failure.set(conflict);
            }
        });

        assertAll(
                () -> assertThat(result.text()).contains(secret),
                () -> assertThat(openDescription.get()).doesNotContain(secret),
                () -> assertThat(leaked.get()).asString().doesNotContain(secret),
                () -> assertThat(result).asString().doesNotContain(secret),
                () -> assertThat(failure.get()).hasMessageNotContaining(secret));
    }

    @Test
    @DisplayName("refusing a value after a recorded secret replacement hides the secret")
    void setValueRefusalAfterSecretReplacementHidesTheSecret() {
        final String secret = "replacement-refusal-secret-462913";
        final XiniDocument document = XiniDocument.parse("secret.xini",
                "#xini 1\nsecret token = \"old\"\nrequired port: int\n");
        final AtomicReference<IllegalArgumentException> failure = new AtomicReference<>();
        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> {
            editor.setValue("token", XiniValue.secret(XiniValue.of(secret)));
            try {
                editor.setValue("port", XiniValue.secret(XiniValue.of(secret)));
            } catch (final IllegalArgumentException refusal) {
                failure.set(refusal);
            }
        });

        assertAll(
                () -> assertThat(result.text()).contains(secret),
                () -> assertThat(result).asString().doesNotContain(secret),
                () -> assertThat(failure.get()).isNotNull().hasMessageNotContaining(secret));
    }

    @Test
    @DisplayName("secret additions stay out of descriptions and failures")
    void addKeepsSecretOutOfDescriptionsAndFailures() {
        final String secret = "add-secret-681305";
        final XiniDocument document = XiniDocument.parse("secret.xini", "#xini 1\n");
        final AtomicReference<IllegalStateException> failure = new AtomicReference<>();
        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> {
            editor.add("token", XiniValue.secret(XiniValue.of(secret)), XiniModifier.SECRET);
            try {
                editor.add("token", XiniValue.secret(XiniValue.of(secret)));
            } catch (final IllegalStateException conflict) {
                failure.set(conflict);
            }
        });
        final XiniDocument helper = XiniDocument.parse("secret.ini", "k=old\n");
        final TreeEdits edits = TreeEdits.on(helper.syntax());
        assertThat(edits.replaceValue(helper.view().rootSection().entries().getFirst().syntax(), secret)).isTrue();

        assertAll(
                () -> assertThat(result.text()).contains(secret),
                () -> assertThat(result).asString().doesNotContain(secret),
                () -> assertThat(failure.get()).hasMessageNotContaining(secret),
                () -> assertThat(edits).asString().doesNotContain(secret));
    }

    @Test
    @DisplayName("refusing a value after a recorded secret addition hides the secret")
    void addRefusalAfterSecretAdditionHidesTheSecret() {
        final String secret = "addition-refusal-secret-937421";
        final XiniDocument document = XiniDocument.parse("secret.xini", "#xini 1\nrequired port: int\n");
        final AtomicReference<IllegalArgumentException> failure = new AtomicReference<>();
        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> {
            editor.add("token", XiniValue.secret(XiniValue.of(secret)), XiniModifier.SECRET);
            try {
                editor.setValue("port", XiniValue.secret(XiniValue.of(secret)));
            } catch (final IllegalArgumentException refusal) {
                failure.set(refusal);
            }
        });

        assertAll(
                () -> assertThat(result.text()).contains(secret),
                () -> assertThat(result).asString().doesNotContain(secret),
                () -> assertThat(failure.get()).isNotNull().hasMessageNotContaining(secret));
    }

}
