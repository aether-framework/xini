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

import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.internal.read.ReadOutcome;
import de.splatgames.aether.xini.internal.session.LoadOutcome;
import de.splatgames.aether.xini.internal.session.LoadRoot;
import de.splatgames.aether.xini.internal.session.LoadSession;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests value-free missing-key diagnostics and suggestions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AccessFailuresTest {

    @Test
    void suggestionSkipsValuelessKeysAndNotesAreOrdered() {
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("app.ini",
                name -> "[server]\nflag\nhost = hidden-value\n".getBytes(StandardCharsets.UTF_8), null));
        final PublishedState state = outcome.state();
        final XiniPath missing = XiniPath.parse("server.hots");
        final String suggestion = AccessFailures.suggestion(state.snapshot(), missing);
        assertThat(suggestion).isEqualTo("server.host");
        final Failure failure = AccessFailures.missingKey(state, missing, "getString", false, suggestion);
        assertThat(failure.message()).contains("note: read by getString(\"server.hots\")")
                .contains("help: a key with a similar name exists: `server.host`")
                .doesNotContain("hidden-value");
    }

    @Test
    void messageEscapesControlCharactersOfAnAskedPath() {
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("app.ini",
                name -> "flag = 1\n".getBytes(StandardCharsets.UTF_8), null));
        final XiniPath asked = XiniPath.of("a\u0001b\u007fc\u001bd\te");
        final Failure failure = AccessFailures.missingKey(outcome.state(), asked, "getString", false, null);
        final String text = failure.message().replace("\n", "");
        assertThat(text.chars().filter(c -> c < 0x20 || c == 0x7f)).isEmpty();
        assertThat(failure.summary().chars().filter(c -> c < 0x20 || c == 0x7f)).isEmpty();
        assertThat(failure.message()).contains("\\u{1}").contains("\\u{7F}");
    }

    @Test
    void scriptDeniedReportsReadAndDefinitionWithoutAValue() {
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("app.ini",
                name -> "workers = confidential\n".getBytes(StandardCharsets.UTF_8), null));
        final XiniPath path = XiniPath.parse("workers");
        final Failure failure = AccessFailures.scriptDenied(outcome.state(), path, "findString");
        assertThat(failure.code()).isEqualTo("XINI5004");
        assertThat(failure.message()).isEqualTo("""
                error[XINI5004]: computed key `workers` cannot be read: scripts are not allowed for its file
                error[XINI5004]: computed key `workers` cannot be read: scripts are not allowed for its file
                  |
                  | = note: read by findString("workers")
                  | = note: defined at mem:/app.ini:1:1""").doesNotContain("confidential");
        assertThatThrownBy(() -> AccessFailures.scriptDenied(outcome.state(), XiniPath.parse("missing"), "getString"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("a computed read requires a resolved entry");
    }

    @Test
    void typeFaultRendersPositionNotesHelpsAndTheHumanSourceLine() {
        final String marker = "hidden-value";
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("app.xini",
                name -> ("#xini 1\nport = " + marker + "\n").getBytes(StandardCharsets.UTF_8), null));
        final XiniPath path = XiniPath.parse("port");
        final ResolvedEntry entry = java.util.Objects.requireNonNull(outcome.state().snapshot().find(path), "entry");
        final ReadOutcome.Fault<Integer> fault = new ReadOutcome.Fault<>(
                XiniAccessCodes.TYPE_MISMATCH, "int", "string", "[0]", true, "fixed detail");
        final Failure failure = AccessFailures.typeFault(outcome.state(), entry, path, "getInt", fault);
        assertThat(failure.message())
                .contains("error[XINI5001]: `port` is of type `string`, the application reads it as `int`")
                .contains("note: read by getInt(\"port\")")
                .contains("note: at `[0]`")
                .contains("note: fixed detail")
                .contains("help: the lenient accessor reads this value: `lenient()`")
                .contains(marker);
    }

    @Test
    void rendersEachTypeFaultCodeAndRejectsNonConversionFaults() {
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("app.ini",
                name -> "flag\n".getBytes(StandardCharsets.UTF_8), null));
        final XiniPath path = XiniPath.parse("flag");
        final ResolvedEntry entry = java.util.Objects.requireNonNull(outcome.state().snapshot().find(path), "entry");
        final Failure range = AccessFailures.typeFault(outcome.state(), entry, path, "getInt",
                new ReadOutcome.Fault<>(XiniAccessCodes.NOT_REPRESENTABLE, "int", "long", "", false, null));
        final Failure lenient = AccessFailures.typeFault(outcome.state(), entry, path, "lenient().getInt",
                new ReadOutcome.Fault<>(XiniAccessCodes.NOT_LENIENT, "int", "string", "[1]", false, null));
        final Failure enumeration = AccessFailures.typeFault(outcome.state(), entry, path, "getEnum",
                new ReadOutcome.Fault<>(XiniAccessCodes.ENUM_CONSTANT_UNKNOWN, "enum Mode", "string", "", true,
                        "`FAST` and `fast` both match\u001f`FAST`, `fast`"));
        assertThat(range.message()).contains("error[XINI5002]").contains("mem:/app.ini:1:1");
        assertThat(lenient.message()).contains("error[XINI5003]").contains("at `[1]`");
        assertThat(enumeration.message()).contains("error[XINI5007]").contains("`FAST` and `fast` both match")
                .contains("constants: `FAST`, `fast`").contains("lenient accessor");
        assertThatThrownBy(() -> AccessFailures.typeFault(outcome.state(), entry, path, "getInt",
                new ReadOutcome.Fault<>(XiniAccessCodes.KEY_MISSING, "int", "string", "", false, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("not a type fault: XINI5000");
    }

    @Test
    void sectionOverloadsNameRelativeCallsAndAbsolutePaths() {
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("app.xini",
                name -> "#xini 1\n[s]\np = \"x\"\nscript = ${ 1 }\n"
                        .getBytes(StandardCharsets.UTF_8), null));
        final PublishedState state = outcome.state();
        final XiniPath base = XiniPath.of("s");
        final XiniPath path = XiniPath.of("s", "p");
        final ResolvedEntry entry = java.util.Objects.requireNonNull(state.snapshot().find(path), "entry");
        final Failure missing = AccessFailures.missingKey(state, base, XiniPath.of("s", "nope"),
                "getString", false, null);
        final Failure type = AccessFailures.typeFault(state, entry, base, path, "getInt",
                new ReadOutcome.Fault<>(XiniAccessCodes.TYPE_MISMATCH, "int", "string", "", false, null));
        final Failure script = AccessFailures.scriptDenied(
                state, base, XiniPath.of("s", "script"), "getString");
        assertAll(
                () -> assertThat(missing.message()).contains("key `s.nope` does not exist")
                        .contains("read by getString(\"nope\") on section `s`"),
                () -> assertThat(type.message()).contains("`s.p`")
                        .contains("read by getInt(\"p\") on section `s`"),
                () -> assertThat(script.message()).contains("`s.script`")
                        .contains("read by getString(\"script\") on section `s`"));
    }

    @Test
    void emptySectionPathAndMissingSectionFailuresExplainTheAccess() {
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("app.xini",
                name -> "#xini 1\na = 1\n[s]\nk = 2\n".getBytes(StandardCharsets.UTF_8), null));
        final PublishedState state = outcome.state();
        final XiniPath section = XiniPath.of("s");
        final Failure own = AccessFailures.missingKey(state, section, section, "getInt", true, null);
        final Failure key = AccessFailures.missingSection(
                state, XiniPath.root(), XiniPath.of("a"), "requireSection");
        final Failure absent = AccessFailures.missingSection(
                state, XiniPath.root(), XiniPath.of("nope"), "requireSection");
        assertAll(
                () -> assertThat(own.message()).contains("read by getInt(\"\") on section `s`")
                        .contains("the empty path names the section itself; read the value at `s` through its parent"),
                () -> assertThat(key.message()).contains("`a` is a key, not a section; read it with a getter"),
                () -> assertThat(absent.message())
                        .contains("no header names `nope` and no key lies below it"));
    }

    @Test
    void aggregateScriptFailureRetainsEveryPathInOrder() {
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("app.xini",
                name -> "#xini 1\nx = ${ 1 }\n[s]\ny = ${ 2 }\n".getBytes(StandardCharsets.UTF_8), null));
        final List<XiniPath> paths = List.of(XiniPath.of("x"), XiniPath.of("s", "y"));
        final Failure failure = AccessFailures.scriptDeniedAll(
                outcome.state(), XiniPath.root(), paths, "toMap");
        assertAll(
                () -> assertThat(failure.diagnostics().errors()).hasSize(2),
                () -> assertThat(failure.message()).contains("read by toMap()"),
                () -> assertThat(failure.message().indexOf("`x`")).isLessThan(
                        failure.message().indexOf("`s.y`")),
                () -> assertThatThrownBy(() -> AccessFailures.scriptDeniedAll(
                                outcome.state(), XiniPath.of("s"), List.of(XiniPath.of("x")), "toMap"))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> AccessFailures.scriptDeniedAll(
                                outcome.state(), XiniPath.root(), List.of(), "toMap"))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("paths must not be empty"));
    }

    @Test
    void reusableDiagnosticVariantsMatchTheirFailureFactories() {
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("app.xini",
                name -> "#xini 1\n[s]\nvalue = wrong\nscript = ${ 1 }\n".getBytes(StandardCharsets.UTF_8), null));
        final PublishedState state = outcome.state();
        final XiniPath base = XiniPath.of("s");
        final XiniPath value = XiniPath.of("s", "value");
        final XiniPath missing = XiniPath.of("s", "missing");
        final XiniPath script = XiniPath.of("s", "script");
        final ResolvedEntry entry = java.util.Objects.requireNonNull(state.snapshot().find(value), "entry");
        final ReadOutcome.Fault<Integer> fault = new ReadOutcome.Fault<>(
                XiniAccessCodes.TYPE_MISMATCH, "int", "string", "", false, null);
        assertAll(
                () -> assertThat(AccessFailures.missingKey(state, base, missing, "getInt", false, null)
                        .diagnostics().all()).containsExactly(AccessFailures.missingKeyDiagnostic(
                                state, base, missing, "getInt", false, null)),
                () -> assertThat(AccessFailures.typeFault(state, entry, base, value, "getInt", fault)
                        .diagnostics().all()).containsExactly(AccessFailures.typeFaultDiagnostic(
                                state, entry, base, value, "getInt", fault)),
                () -> assertThat(AccessFailures.scriptDenied(state, base, script, "getInt")
                        .diagnostics().all()).containsExactly(AccessFailures.scriptDeniedDiagnostic(
                                state, base, script, "getInt")),
                () -> assertThat(AccessFailures.missingSection(state, base, missing, "requireSection")
                        .diagnostics().all()).containsExactly(AccessFailures.missingSectionDiagnostic(
                                state, base, missing, "requireSection")));
    }

    @Test
    void suggestionScanStopsAtFourThousandNinetySixPaths() {
        final StringBuilder text = new StringBuilder(50_000);
        for (int index = 0; index < AccessFailures.MAX_CANDIDATES; index++) {
            text.append('k').append(Integer.toString(index, 36)).append("=v\n");
        }
        text.append("server.host=v\n");
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("app.xini",
                name -> text.toString().getBytes(StandardCharsets.UTF_8), null));
        assertThat(AccessFailures.suggestion(outcome.state().snapshot(), XiniPath.parse("server.hots"))).isNull();
    }

    @Test
    void suggestionScanIncludesTheLastCandidateWithinItsBound() {
        final StringBuilder text = new StringBuilder(50_000);
        for (int index = 0; index < AccessFailures.MAX_CANDIDATES - 1; index++) {
            text.append('k').append(Integer.toString(index, 36)).append("=v\n");
        }
        text.append("server.host=v\n");
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("app.xini",
                name -> text.toString().getBytes(StandardCharsets.UTF_8), null));
        assertThat(AccessFailures.suggestion(outcome.state().snapshot(), XiniPath.parse("server.hots")))
                .isEqualTo("server.host");
    }

    @Test
    void rootHasNoSuggestionAndCarriesItsNote() {
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(), LoadRoot.memory("app.ini",
                name -> "a = b\n".getBytes(StandardCharsets.UTF_8), null));
        final XiniPath root = XiniPath.root();
        assertThat(AccessFailures.suggestion(outcome.state().snapshot(), root)).isNull();
        assertThat(AccessFailures.missingKey(outcome.state(), root, "getString", true, null).message())
                .contains("the empty path names the configuration itself");
    }
}
