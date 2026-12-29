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

package de.splatgames.aether.xini.internal.failure;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded value-free binding diagnostic factories.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BindFailuresTest {

    @Test
    void buildsEveryLocationlessDiagnosticWithItsExpectedMessage() {
        final Diagnostic notRecord = BindFailures.notBindable(String.class, "not a record", false);
        final Diagnostic missing = BindFailures.missing(
                XiniPath.of("server"), "maxPlayers", "example.Server",
                List.of("maxPlayers", "max_players", "max-players"));
        final Diagnostic unsupported = BindFailures.unsupported("value", "example.Box", "T");
        final Diagnostic rejected = BindFailures.rejected(
                null, XiniPath.of("server", "port"), "the codec refused it", "bad input");
        final Diagnostic secretRejected = BindFailures.rejected(
                null, XiniPath.of("server", "password"), "the codec refused it", null);
        final Diagnostic tooDeep = BindFailures.tooDeep(XiniPath.of("node", "child"), 64);
        assertAll(
                () -> assertThat(notRecord.code().id()).isEqualTo("XINI5050"),
                () -> assertThat(notRecord.message().toPlainString())
                        .isEqualTo("`java.lang.String` cannot be bound: not a record"),
                () -> assertThat(missing.code().id()).isEqualTo("XINI5051"),
                () -> assertThat(missing.message().toPlainString())
                        .isEqualTo("no key for component `maxPlayers` of `example.Server`"),
                () -> assertThat(missing.notes()).extracting(note -> note.message().toPlainString())
                        .singleElement().asString().startsWith(
                                "looked for `maxPlayers`, `max_players`, `max-players`").endsWith("..."),
                () -> assertThat(unsupported.code().id()).isEqualTo("XINI5054"),
                () -> assertThat(rejected.code().id()).isEqualTo("XINI5055"),
                () -> assertThat(rejected.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("reason: bad input"),
                () -> assertThat(secretRejected.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("the reason is not shown because the value is secret"),
                () -> assertThat(tooDeep.code().id()).isEqualTo("XINI5057"));
    }

    @Test
    void ambiguousSectionSitesAndUnknownSeverityAreDeterministic() {
        final Diagnostic ambiguous = BindFailures.ambiguous(
                List.of(XiniPath.of("s", "maxPlayers"), XiniPath.of("s", "max_players")),
                "maxPlayers", "example.Server");
        final Diagnostic warning = BindFailures.unknown(
                XiniPath.of("s", "extra"), null, 3, "example.Server", false, true);
        final Diagnostic error = BindFailures.unknown(
                XiniPath.of("s", "extra"), null, 0, "example.Server", true, false);
        assertAll(
                () -> assertThat(ambiguous.code().id()).isEqualTo("XINI5052"),
                () -> assertThat(ambiguous.message().toPlainString())
                        .contains("`s.maxPlayers`", "`s.max_players`"),
                () -> assertThat(ambiguous.notes()).hasSize(2),
                () -> assertThat(warning.severity()).isEqualTo(Severity.WARNING),
                () -> assertThat(warning.notes()).extracting(note -> note.message().toPlainString())
                        .contains("3 keys below `s.extra`"),
                () -> assertThat(warning.notes()).extracting(note -> note.message().toPlainString())
                        .contains("remove it, or bind with ignoreUnknownKeys()"),
                () -> assertThat(error.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("remove it, or use bind(path, type, "
                                + "BindOptions.defaults().ignoreUnknownKeys())"),
                () -> assertThat(error.severity()).isEqualTo(Severity.ERROR));
    }

    @Test
    void validatesFactoryPreconditionsAndBoundsArguments() {
        final String longName = "x".repeat(10_000);
        final Diagnostic bounded = BindFailures.unsupported(longName, longName, longName);
        assertAll(
                () -> assertThat(bounded.message().toPlainString().length()).isLessThan(2_000),
                () -> assertThatThrownBy(() -> BindFailures.ambiguous(
                        List.of(XiniPath.of("one")), "value", "Record"))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> BindFailures.unknown(
                        XiniPath.of("extra"), null, -1, "Record", false, true))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> BindFailures.tooDeep(XiniPath.root(), -1))
                        .isInstanceOf(IllegalArgumentException.class));
    }
}
