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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.store.XiniWritability;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests explicit replacement of computed configuration values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReplaceScriptTest {

    @Test
    @DisplayName("set refuses computed key and replace script makes it readable")
    void setRefusesComputedKeyAndReplaceScriptMakesItReadable() {
        final XiniConfig config = Xini.parse("#xini 1\nworkers: int = ${ 1 + 2 }\n");

        final XiniWriteException refused = org.junit.jupiter.api.Assertions.assertThrows(
                XiniWriteException.class, () -> config.set("workers", 3));
        config.replaceScript("workers", 3);
        config.set("workers", 4);

        assertAll(
                () -> assertThat(refused.code()).isEqualTo("XINI4002"),
                () -> assertThat(refused.reason()).isEqualTo(XiniWritability.COMPUTED),
                () -> assertThat(config.getInt("workers")).isEqualTo(4),
                () -> assertThat(config.isModified("workers")).isTrue(),
                () -> assertThat(config.unsavedChanges()).hasSize(1));
    }

    @Test
    @DisplayName("plain value and symbol reference report not computed")
    void plainValueAndSymbolReferenceReportNotComputed() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                #define PORT 8080
                plain = 1
                reference = ${PORT}
                """);

        final XiniTypeException plain = org.junit.jupiter.api.Assertions.assertThrows(
                XiniTypeException.class, () -> config.replaceScript("plain", 2));
        final XiniTypeException reference = org.junit.jupiter.api.Assertions.assertThrows(
                XiniTypeException.class, () -> config.replaceScript("reference", 2));

        assertAll(
                () -> assertThat(plain.code()).isEqualTo("XINI5008"),
                () -> assertThat(reference.code()).isEqualTo("XINI5008"),
                () -> assertThat(plain.summary()).doesNotContain("plain = 1"),
                () -> assertThat(config.snapshot().revision()).isEqualTo(1L));
    }

    @Test
    @DisplayName("absent path reports missing key before not computed")
    void absentPathReportsMissingKeyBeforeNotComputed() {
        final XiniConfig config = Xini.parse("#xini 1\npresent = 1\n");

        final XiniMissingKeyException failure = org.junit.jupiter.api.Assertions.assertThrows(
                XiniMissingKeyException.class, () -> config.replaceScript("absent", 2));

        assertThat(failure.code()).isEqualTo("XINI5000");
    }

    @Test
    @DisplayName("secret computed replacement retains secret classification")
    void secretComputedReplacementRetainsSecretClassification() {
        final XiniConfig config = Xini.parse("#xini 1\nsecret token = ${ \"original\" }\n");

        config.replaceScript("token", "Q7vK9mR2pL4x");

        assertAll(
                () -> assertThat(config.getString("token")).isEqualTo("Q7vK9mR2pL4x"),
                () -> assertThat(config.getValue("token"))
                        .isInstanceOf(de.splatgames.aether.xini.model.value.XiniValue.Secret.class),
                () -> assertThat(config.toMap().toString()).doesNotContain("Q7vK9mR2pL4x"),
                () -> assertThat(config.entry("token").toString()).doesNotContain("Q7vK9mR2pL4x"));
    }

    @Test
    @DisplayName("volatile computed key uses overlay and reset restores computed state")
    void volatileComputedKeyUsesOverlayAndResetRestoresComputedState() {
        final XiniConfig config = Xini.parse("#xini 1\nvolatile workers: int = ${ 1 + 2 }\n");

        config.set("workers", 7);
        final XiniSnapshot changed = config.snapshot();
        config.reset("workers");

        assertAll(
                () -> assertThat(changed.getInt("workers")).isEqualTo(7),
                () -> assertThat(changed.isModified("workers")).isTrue(),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.isModified("workers")).isFalse(),
                () -> assertThat(org.junit.jupiter.api.Assertions.assertThrows(
                        XiniScriptDeniedException.class, () -> config.getInt("workers")).code())
                        .isEqualTo("XINI5004"));
    }
}
