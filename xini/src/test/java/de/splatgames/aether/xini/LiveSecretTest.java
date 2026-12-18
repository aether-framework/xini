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

import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.store.XiniWriteDecision;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that live writes preserve secret classification and masked views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiveSecretTest {

    /**
     * Marker alphabet chosen not to occur in fixture or view metadata.
     */
    @NotNull
    private static final String MARKER = "Q7vK9mR2pL4x";

    @Test
    @DisplayName("set secret remains secret across every untyped live view")
    void setSecretRemainsSecretAcrossEveryUntypedLiveView() {
        final XiniConfig config = Xini.load(XiniSource.text("secret.xini", """
                #xini 1
                [auth]
                secret password = "file-secret"
                """));

        config.set("auth.password", MARKER);
        final XiniEntry entry = config.entry("auth.password");
        final List<String> masked = new ArrayList<>();
        masked.add(config.getValue("auth.password").toString());
        masked.add(config.getValue("auth.password").text());
        masked.add(entry.value().toString());
        masked.add(entry.value().text());
        masked.add(String.valueOf(entry.fileValue()));
        masked.add(config.toMap().toString());
        masked.add(config.toTree().toString());
        masked.add(config.toString());
        masked.add(config.snapshot().toString());
        masked.add(entry.toString());
        masked.add(config.trySet("auth.password", MARKER).toString());
        masked.add(config.trySet("auth.password", 5).render());
        masked.add(config.trySet("auth.password", 5).toString());
        final XiniTypeException failure = org.junit.jupiter.api.Assertions.assertThrows(
                XiniTypeException.class, () -> config.set("auth.password", 5));
        masked.add(failure.getMessage());
        masked.add(failure.summary());
        masked.add(failure.render());
        masked.add(failure.toString());
        masked.add(failure.diagnostics().toString());

        assertAll(
                () -> assertThat(config.getString("auth.password")).isEqualTo(MARKER),
                () -> assertThat(config.getValue("auth.password")).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(entry.value()).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(entry.fileValue()).isInstanceOf(XiniValue.Secret.class),
                () -> assertNoMarkerWindow(masked),
                () -> assertThat(masked).allSatisfy(surface -> assertThat(surface)
                        .doesNotContain("file-secret")));
    }

    @Test
    @DisplayName("volatile secret update stays masked and out of the pending log")
    void volatileSecretUpdateStaysMaskedAndOutOfThePendingLog() {
        final XiniConfig config = Xini.parse("#xini 1\nvolatile secret token = \"file-secret\"\n");

        config.set("token", MARKER);

        assertAll(
                () -> assertThat(config.getString("token")).isEqualTo(MARKER),
                () -> assertThat(config.getValue("token")).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.toMap().toString()).doesNotContain(MARKER),
                () -> assertThat(config.entry("token").toString()).doesNotContain(MARKER));
    }

    @Test
    @DisplayName("secret section protects an inserted key after set")
    void secretSectionProtectsAnInsertedKeyAfterSet() {
        final XiniConfig config = Xini.load(XiniSource.text("secret.xini", """
                #xini 1
                secret [auth]
                existing = "value"
                """));

        config.set("auth.inserted", MARKER);

        assertAll(
                () -> assertThat(config.getString("auth.inserted")).isEqualTo(MARKER),
                () -> assertThat(config.getValue("auth.inserted")).isInstanceOf(XiniValue.Secret.class),
                () -> assertNoMarkerWindow(List.of(config.toMap().toString(), config.toTree().toString(),
                        config.entry("auth.inserted").toString(), config.toString())));
    }

    @ParameterizedTest
    @CsvSource({
            "WINDOWS, '', false, NET.PassWord", "WINDOWS, '', false, VAULT.tok",
            "WINDOWS, '', true, NET.PassWord", "WINDOWS, '', true, VAULT.tok",
            "WINDOWS, 'volatile [NET]', true, NET.PassWord", "WINDOWS, 'volatile [VAULT]', true, VAULT.tok",
            "CONFIGPARSER, '', false, Net.PassWord", "CONFIGPARSER, 'volatile [Net]', true, Net.PassWord"
    })
    @DisplayName("a new key with the profile's name of a secret is masked wherever it is kept")
    void otherSpellingOfSecretIsMaskedWhereverItIsKept(@NotNull final XiniProfile profile,
                                                       @NotNull final String extra, final boolean writableInclude,
                                                       @NotNull final String path) {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "app.xini", "#xini 1\n#include 'net.ini'\nsecret [Vault]\n[Net]\nsecret password = old\n" + extra
                        + "\n",
                "net.ini", "[NET]\nhost=a\n[VAULT]\n"));
        final XiniConfig config = Xini.loader().profile(profile).writePolicy(request -> {
            final XiniFileImage target = request.defaultTarget();
            return !writableInclude && target != null && target.resource().toString().endsWith("net.ini")
                    ? XiniWriteDecision.writeTo(request.files().getFirst()) : XiniWriteDecision.proceed();
        }).load(XiniSource.memory(files, "app.xini"));
        final List<String> masked = new ArrayList<>();
        config.onChange(event -> masked.add(event + " " + event.current().findValue(path)));

        config.set(path, MARKER);
        masked.add(config.getValue(path).toString());
        masked.add(config.getValue(path).text());
        masked.add(config.entry(path).toString());
        masked.add(config.entry(path).value().toString());
        masked.add(String.valueOf(config.snapshot().findValue(path)));
        masked.add(config.snapshot().toString());
        masked.add(config.toMap().toString());
        masked.add(config.toTree().toString());
        masked.add(config.toString());

        assertAll(
                () -> assertThat(config.getString(path)).isEqualTo(MARKER),
                () -> assertThat(config.getValue(path)).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(masked).hasSize(10),
                () -> assertNoMarkerWindow(masked));
    }

    /**
     * Requires every four-character marker window to be absent from masked text.
     *
     * @param surfaces rendered masked surfaces
     */
    private static void assertNoMarkerWindow(@NotNull final List<String> surfaces) {
        for (int offset = 0; offset <= MARKER.length() - 4; offset++) {
            final String window = MARKER.substring(offset, offset + 4);
            assertThat(surfaces).allSatisfy(surface -> assertThat(surface).doesNotContain(window));
        }
    }
}
