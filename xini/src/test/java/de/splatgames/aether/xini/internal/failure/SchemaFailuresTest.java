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
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.internal.session.LoadOutcome;
import de.splatgames.aether.xini.internal.session.LoadRoot;
import de.splatgames.aether.xini.internal.session.LoadSession;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies schema diagnostic positions, children and severity promotion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SchemaFailuresTest {

    @Test
    @DisplayName("Missing diagnostics distinguish explicit, implicit and absent sections.")
    void missingUsesNearestSectionAndSafeChildren() {
        final PublishedState state = state("#xini 1\n[server]\nhost = \"h\"\n");
        final Diagnostic diagnostic = SchemaFailures.missing(state.snapshot(),
                XiniPath.parse("server.port"), "listener port", "server.host");
        final Diagnostic implicit = SchemaFailures.missing(
                state("#xini 1\nserver.host = \"h\"\n").snapshot(),
                XiniPath.parse("server.port"), null, null);
        final Diagnostic absent = SchemaFailures.missing(
                state("#xini 1\n").snapshot(), XiniPath.parse("server.port"), null, null);

        assertAll(
                () -> assertThat(diagnostic.code().id()).isEqualTo("XINI5060"),
                () -> assertThat(diagnostic.anchorSpan()).isNotNull(),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .contains("`server.port`: listener port", "a key with a similar name exists: `server.host`"),
                () -> assertThat(implicit.notes()).extracting(note -> note.message().toPlainString())
                        .doesNotContain("no section `server` exists"),
                () -> assertThat(absent.notes()).extracting(note -> note.message().toPlainString())
                        .contains("no section `server` exists"));
    }

    @Test
    @DisplayName("Wrong-type diagnostics replace the code and message while copying positions, notes and help.")
    void wrongTypeCopiesOriginalDiagnosticStructure() {
        final ResolvedEntry entry = entry("#xini 1\nvalue = \"wrong\"\n", "value");
        final Diagnostic original = Diagnostic.builder(XiniAccessCodes.TYPE_MISMATCH,
                XiniAccessCodes.TYPE_MISMATCH.message(
                        de.splatgames.aether.nodes.diagnostic.message.Arg.code("key", "value"),
                        de.splatgames.aether.nodes.diagnostic.message.Arg.type("found", "string"),
                        de.splatgames.aether.nodes.diagnostic.message.Arg.type("expected", "int")))
                .primary(entry.winner().declaration().valueSpan(), "wrong type")
                .note("safe note").help("safe help").tag(DiagnosticTag.UNNECESSARY)
                .payload("source payload").build();
        final Diagnostic translated = SchemaFailures.wrongType(original, XiniPath.of("value"), "int");

        assertAll(
                () -> assertThat(translated.code().id()).isEqualTo("XINI5061"),
                () -> assertThat(translated.anchorSpan()).isEqualTo(original.anchorSpan()),
                () -> assertThat(translated.notes()).isEqualTo(original.notes()),
                () -> assertThat(translated.tags()).isEmpty(),
                () -> assertThat(translated.payload()).isNull(),
                () -> assertThat(translated.message().toPlainString()).isEqualTo("`value` cannot be read as int"));
    }

    @Test
    @DisplayName("Constraint diagnostics show only supplied values and add the fixed secret note when requested.")
    void violatedControlsValueDisclosure() {
        final ResolvedEntry entry = entry("#xini 1\nvalue = 12\n", "value");
        final Diagnostic shown = SchemaFailures.violated(
                entry, XiniPath.of("value"), "be small", "12", false);
        final Diagnostic secret = SchemaFailures.violated(
                entry, XiniPath.of("value"), "be small", null, true);

        assertAll(
                () -> assertThat(shown.code().id()).isEqualTo("XINI5062"),
                () -> assertThat(shown.labels()).extracting(label -> label.message().toPlainString())
                        .contains("this is 12"),
                () -> assertThat(secret.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("the value is not shown because it is secret"));
    }

    @Test
    @DisplayName("Unknown-key diagnostics select suggestion or generic help and can be promoted to errors.")
    void unknownSeverityAndHelpAreDeterministic() {
        final ResolvedEntry entry = entry("#xini 1\nprot = 1\n", "prot");
        final Diagnostic warning = SchemaFailures.unknown(
                entry, XiniPath.of("prot"), "port", false);
        final Diagnostic error = SchemaFailures.unknown(
                entry, XiniPath.of("prot"), null, true);

        assertAll(
                () -> assertThat(warning.severity()).isEqualTo(Severity.WARNING),
                () -> assertThat(warning.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("a key with a similar name exists: `port`"),
                () -> assertThat(error.severity()).isEqualTo(Severity.ERROR),
                () -> assertThat(error.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("remove it, or declare it in the schema"));
    }

    /**
     * Loads one source and returns its published state.
     *
     * @param text valid XINI text
     * @return published state
     */
    @NotNull
    private static PublishedState state(@NotNull final String text) {
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(),
                LoadRoot.memory("app.xini", ignored -> text.getBytes(StandardCharsets.UTF_8), null));
        assertThat(outcome.isLoaded()).isTrue();
        return outcome.state();
    }

    /**
     * Loads and locates one resolved entry.
     *
     * @param text valid XINI text
     * @param path entry path
     * @return resolved entry
     */
    @NotNull
    private static ResolvedEntry entry(@NotNull final String text, @NotNull final String path) {
        return java.util.Objects.requireNonNull(state(text).snapshot().find(XiniPath.parse(path)), "entry");
    }
}
