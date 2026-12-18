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

package de.splatgames.aether.xini.internal.read;

import de.splatgames.aether.xini.internal.session.LoadOutcome;
import de.splatgames.aether.xini.internal.session.LoadRoot;
import de.splatgames.aether.xini.internal.session.LoadSession;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests value, secret, absence and computed read classification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SnapshotReadsTest {

    @Test
    void stringOfConvertsLiteralsAndRevealsExactlyOneSecret() {
        assertThat(SnapshotReads.stringOf(XiniValue.of("text"), false).text()).isEqualTo("text");
        assertThat(SnapshotReads.stringOf(XiniValue.of(42), false).text()).isEqualTo("42");
        final StringRead secret = SnapshotReads.stringOf(XiniValue.secret(XiniValue.of("hunter2")), false);
        assertThat(secret.text()).isEqualTo("hunter2");
        assertThat(secret.toString()).isEqualTo("StringRead[VALUE]").doesNotContain("hunter2");
    }

    @Test
    void readDistinguishesValuesIniNoEqualsAbsenceAndScripts() {
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("app.xini",
                name -> "#xini 1\nvalue = 1\noptional: int?\nscript = ${ one + two }\n"
                        .getBytes(StandardCharsets.UTF_8), null));
        final EntryRead value = SnapshotReads.read(outcome.state().snapshot(), XiniPath.parse("value"));
        final EntryRead absent = SnapshotReads.read(outcome.state().snapshot(), XiniPath.parse("optional"));
        final EntryRead missing = SnapshotReads.read(outcome.state().snapshot(), XiniPath.parse("missing"));
        final EntryRead computed = SnapshotReads.read(outcome.state().snapshot(), XiniPath.parse("script"));
        final LoadOutcome iniOutcome = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("app.ini",
                name -> "flag\n".getBytes(StandardCharsets.UTF_8), null));
        final EntryRead flag = SnapshotReads.read(iniOutcome.state().snapshot(), XiniPath.parse("flag"));
        assertAll(
                () -> assertThat(value.kind()).isEqualTo(EntryRead.Kind.VALUE),
                () -> assertThat(absent.kind()).isEqualTo(EntryRead.Kind.ABSENT),
                () -> assertThat(missing.kind()).isEqualTo(EntryRead.Kind.ABSENT),
                () -> assertThat(computed.kind()).isEqualTo(EntryRead.Kind.COMPUTED),
                () -> assertThat(flag.kind()).isEqualTo(EntryRead.Kind.VALUE),
                () -> assertThat(flag.value()).isEqualTo(XiniValue.of("")));
    }

    @Test
    void classifyAndReadPreserveLiteralKindsAndSingleSecretMasking() {
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("app.xini",
                name -> """
                        #xini 1
                        value = 1
                        optional: int?
                        script = ${ one + two }
                        secret plain = "plain-secret"
                        secret deferred = ${ secretSymbol }
                        """.getBytes(StandardCharsets.UTF_8), null));
        final var snapshot = outcome.state().snapshot();
        final EntryRead readValue = SnapshotReads.read(snapshot, XiniPath.parse("value"));
        final EntryRead classifyValue = SnapshotReads.classify(
                java.util.Objects.requireNonNull(snapshot.find(XiniPath.parse("value")), "value entry"));
        final EntryRead readOptional = SnapshotReads.read(snapshot, XiniPath.parse("optional"));
        final EntryRead classifyOptional = SnapshotReads.classify(
                java.util.Objects.requireNonNull(snapshot.find(XiniPath.parse("optional")), "optional entry"));
        final EntryRead readScript = SnapshotReads.read(snapshot, XiniPath.parse("script"));
        final EntryRead classifyScript = SnapshotReads.classify(
                java.util.Objects.requireNonNull(snapshot.find(XiniPath.parse("script")), "script entry"));
        final EntryRead readPlainSecret = SnapshotReads.read(snapshot, XiniPath.parse("plain"));
        final EntryRead classifyPlainSecret = SnapshotReads.classify(
                java.util.Objects.requireNonNull(snapshot.find(XiniPath.parse("plain")), "plain entry"));
        final EntryRead readSecretScript = SnapshotReads.read(snapshot, XiniPath.parse("deferred"));
        final EntryRead classifySecretScript = SnapshotReads.classify(
                java.util.Objects.requireNonNull(snapshot.find(XiniPath.parse("deferred")), "deferred entry"));
        assertAll(
                () -> assertThat(readValue.kind()).isEqualTo(EntryRead.Kind.VALUE),
                () -> assertThat(readValue.value()).isInstanceOfSatisfying(XiniValue.Int.class,
                        value -> assertThat(value.toJava()).isEqualTo(1)),
                () -> assertThat(classifyValue.kind()).isEqualTo(EntryRead.Kind.VALUE),
                () -> assertThat(classifyValue.value()).isInstanceOfSatisfying(XiniValue.Int.class,
                        value -> assertThat(value.toJava()).isEqualTo(1)),
                () -> assertThat(readOptional.kind()).isEqualTo(EntryRead.Kind.ABSENT),
                () -> assertThat(classifyOptional.kind()).isEqualTo(EntryRead.Kind.ABSENT),
                () -> assertThat(readScript.kind()).isEqualTo(EntryRead.Kind.COMPUTED),
                () -> assertThat(readScript.value()).isInstanceOf(XiniValue.Script.class),
                () -> assertThat(classifyScript.kind()).isEqualTo(EntryRead.Kind.COMPUTED),
                () -> assertThat(classifyScript.value()).isInstanceOf(XiniValue.Script.class),
                () -> assertThat(readPlainSecret.kind()).isEqualTo(EntryRead.Kind.VALUE),
                () -> assertThat(readPlainSecret.value()).isInstanceOfSatisfying(XiniValue.Secret.class,
                        secret -> assertThat(SecretPayloads.reveal(secret)).isInstanceOfSatisfying(XiniValue.Text.class,
                                text -> assertThat(text.toJava()).isEqualTo("plain-secret"))),
                () -> assertThat(classifyPlainSecret.kind()).isEqualTo(EntryRead.Kind.VALUE),
                () -> assertThat(classifyPlainSecret.value()).isInstanceOfSatisfying(XiniValue.Secret.class,
                        secret -> assertThat(SecretPayloads.reveal(secret)).isInstanceOfSatisfying(XiniValue.Text.class,
                                text -> assertThat(text.toJava()).isEqualTo("plain-secret"))),
                () -> assertThat(readSecretScript.kind()).isEqualTo(EntryRead.Kind.COMPUTED),
                () -> assertThat(readSecretScript.value()).isInstanceOfSatisfying(XiniValue.Secret.class,
                        secret -> assertThat(SecretPayloads.reveal(secret)).isInstanceOf(XiniValue.Script.class)),
                () -> assertThat(classifySecretScript.kind()).isEqualTo(EntryRead.Kind.COMPUTED),
                () -> assertThat(classifySecretScript.value()).isInstanceOfSatisfying(XiniValue.Secret.class,
                        secret -> assertThat(SecretPayloads.reveal(secret)).isInstanceOf(XiniValue.Script.class)));
    }

    @Test
    void stringOfKeepsAbsenceAndScriptsDistinct() {
        final XiniValue.Script script = new XiniValue.Script(ScriptText.of("cpus * 2", "app.xini", 1, 1));
        assertThat(SnapshotReads.stringOf(null, false).kind()).isEqualTo(StringRead.Kind.ABSENT);
        assertThat(SnapshotReads.stringOf(null, true).isSection()).isTrue();
        assertThat(SnapshotReads.stringOf(script, false).kind()).isEqualTo(StringRead.Kind.COMPUTED);
        assertThat(SnapshotReads.stringOf(XiniValue.secret(script), false).kind())
                .isEqualTo(StringRead.Kind.COMPUTED);
    }
}
