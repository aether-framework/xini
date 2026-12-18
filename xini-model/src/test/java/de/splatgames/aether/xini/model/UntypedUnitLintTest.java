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

package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the lint for a unit literal on a key without a declared type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UntypedUnitLintTest {

    private static final String OWN = "#xini 1\nunit Ticks { t = 1, sec = 20t }\n";

    @Test
    @DisplayName("a literal of an own type on an untyped key warns at the value and changes no value")
    void warnsForOwnType() {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini", OWN + "delay = 40t\n");
        final Diagnostic diagnostic = QuantityFixtures.only(load, "XINI1032");
        final XiniValue value = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key())
                .find(XiniPath.of("delay")).value();

        assertAll(
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("`40t` is text, not a `Ticks`; `delay` has no declared type"),
                () -> assertThat(diagnostic.labels()).hasSize(1),
                () -> assertThat(diagnostic.labels().getFirst().span().range().start()).isEqualTo(OWN.length() + 8),
                () -> assertThat(diagnostic.labels().getFirst().span().range().end()).isEqualTo(OWN.length() + 11),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("declare `delay: Ticks`"),
                () -> assertThat(diagnostic.notes().getFirst().kind()).isEqualTo(NoteKind.HELP),
                () -> assertThat(value).isInstanceOf(XiniValue.Text.class),
                () -> assertThat(((XiniValue.Text) value).value()).isEqualTo("40t"));
    }

    @Test
    @DisplayName("quoted text, an unknown unit case and a built-in duration never warn")
    void ignoresQuotedUnknownAndBuiltIn() {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini", OWN
                + "quoted = \"40t\"\nupper = 40T\nbuiltin = 30s\nplain = 40\n");

        assertThat(QuantityFixtures.codes(load)).doesNotContain("XINI1032");
    }

    @Test
    @DisplayName("a literal that is not a whole number of base units still warns")
    void warnsForFractionalLiteral() {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini", OWN + "delay = 1.5t\n");

        assertThat(QuantityFixtures.codes(load)).contains("XINI1032");
    }

    @Test
    @DisplayName("a path declared by another file is not linted")
    void ignoresDeclaredPath() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\ndelay = 40t\n",
                "base.xini", "#xini 1\n#module app.base\npub unit Ticks { t = 1 }\ndelay: Ticks = 1t\n");

        assertThat(QuantityFixtures.codes(load)).isEmpty();
    }

    @Test
    @DisplayName("a secret occurrence or a path made secret elsewhere is never linted")
    void ignoresSecretValues() {
        final ModelLoads.Load direct = QuantityFixtures.load("input.xini", OWN + "secret delay = 40t\n");
        final ModelLoads.Load elsewhere = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\nunit Ticks { t = 1 }\ndelay = 40t\n",
                "base.xini", "#xini 1\nsecret delay = 1\n");

        assertAll(
                () -> assertThat(QuantityFixtures.codes(direct)).doesNotContain("XINI1032"),
                () -> assertThat(QuantityFixtures.codes(elsewhere)).doesNotContain("XINI1032"),
                () -> assertThat(QuantityFixtures.diagnostics(direct).toString()).doesNotContain("40t"),
                () -> assertThat(QuantityFixtures.diagnostics(elsewhere).toString()).doesNotContain("40t"));
    }

    @Test
    @DisplayName("a type of an included unnamed file cannot be named and is not linted")
    void ignoresUnnamedIncludedFile() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'u.xini'\ndelay = 40t\n",
                "u.xini", "#xini 1\nunit Ticks { t = 1 }\n");

        assertThat(QuantityFixtures.codes(load)).doesNotContain("XINI1032");
    }

    @Test
    @DisplayName("a public type of an included named file is named with its module")
    void warnsForPublicForeignType() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\ndelay = 40t\n",
                "base.xini", "#xini 1\n#module app.base\npub unit Ticks { t = 1 }\n");
        final Diagnostic diagnostic = QuantityFixtures.only(load, "XINI1032");

        assertAll(
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("`40t` is text, not a `app.base::Ticks`; `delay` has no declared type"),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("declare `delay: app.base::Ticks`"));
    }

    @Test
    @DisplayName("a private type of an included named file is not nameable and not linted")
    void ignoresPrivateForeignType() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\ndelay = 40t\n",
                "base.xini", "#xini 1\n#module app.base\nunit Ticks { t = 1 }\n");

        assertThat(QuantityFixtures.codes(load)).isEmpty();
    }

    @Test
    @DisplayName("a second matching type is named in a note")
    void namesSecondMatch() {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini",
                "#xini 1\nunit Ticks { t = 1 }\nunit Beats { t = 1 }\ndelay = 40t\n");
        final Diagnostic diagnostic = QuantityFixtures.only(load, "XINI1032");

        assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("declare `delay: Ticks`", "also a unit literal of `Beats`");
    }

    @Test
    @DisplayName("the lint is silenced by its configured level")
    void policyCanSilenceTheLint() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder()
                .level("untyped-unit-literal", LintLevel.ALLOW).build();
        final ModelLoads.Load load = ModelLoads.files(Map.of("input.xini", OWN + "delay = 40t\n"),
                "input.xini", options -> options, policy);

        assertThat(QuantityFixtures.codes(load)).isEmpty();
    }

    @Test
    @DisplayName("an INI-level file is never linted")
    void ignoresIniLevelFile() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'a.ini'\nunit Ticks { t = 1 }\n",
                "a.ini", "delay = 40t\n");

        assertThat(QuantityFixtures.codes(load)).doesNotContain("XINI1032");
    }
}
