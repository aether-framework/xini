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
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies quantity types named as {@code module::Name} in key annotations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QualifiedAnnotationTest {

    /**
     * A named file that exports one type and keeps one private.
     */
    private static final String BASE = "#xini 1\n#module app.base\npub unit Ticks { t = 1, sec = 20t }\n"
            + "unit Lives { hp = 1 }\n";

    @Test
    @DisplayName("a public type of an included named file is named as module::Name")
    void resolvesPublicType() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\nx: app.base::Ticks = 3sec\n",
                "base.xini", BASE);
        final ResolvedEntry entry = entry(load, "x");

        assertAll(
                () -> assertThat(QuantityFixtures.codes(load)).isEmpty(),
                () -> assertThat(entry.declaredType().name()).isEqualTo("Ticks"),
                () -> assertThat(entry.value()).isInstanceOf(XiniValue.Quantity.class),
                () -> assertThat(((XiniValue.Quantity) entry.value()).value().count()).isEqualTo(60L));
    }

    @Test
    @DisplayName("a type without pub reports XINI1132 with a label at its declaration")
    void reportsPrivateType() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\ny: app.base::Lives = 1hp\n",
                "base.xini", BASE);
        final Diagnostic diagnostic = QuantityFixtures.only(load, "XINI1132");

        assertAll(
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("quantity type `Lives` is private to `app.base`"),
                () -> assertThat(diagnostic.labels()).hasSize(2),
                () -> assertThat(diagnostic.labels().get(0).isPrimary()).isTrue(),
                () -> assertThat(diagnostic.labels().get(0).span().range().start()).isEqualTo(32),
                () -> assertThat(diagnostic.labels().get(0).span().range().end()).isEqualTo(47),
                () -> assertThat(QuantityFixtures.sourceOf(load, diagnostic)).isEqualTo("mem:/input.xini"),
                () -> assertThat(diagnostic.labels().get(1).span().range().start()).isEqualTo(
                        BASE.indexOf("Lives")),
                () -> assertThat(diagnostic.labels().get(1).span().range().end()).isEqualTo(
                        BASE.indexOf("Lives") + 5),
                () -> assertThat(diagnostic.labels().get(1).message().toPlainString())
                        .isEqualTo("declared here without `pub`"),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("add `pub` to the declaration in mem:/base.xini"),
                () -> assertThat(diagnostic.notes().getFirst().kind()).isEqualTo(NoteKind.HELP),
                () -> assertThat(QuantityFixtures.codes(load)).doesNotContain("XINI1100", "XINI1102", "XINI1129"));
    }

    @Test
    @DisplayName("a unit of another included type is named with its qualified type in XINI1129")
    void namesQualifiedTypeOfOtherUnit() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\nunit Beats { b = 1 }\nx: Beats = 3sec\n",
                "base.xini", "#xini 1\n#module app.base\npub unit Ticks { t = 1, sec = 20t }\n");
        final Diagnostic diagnostic = QuantityFixtures.only(load, "XINI1129");

        assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                .contains("`sec` is a unit of `app.base::Ticks`, not of `Beats`");
    }

    @Test
    @DisplayName("XINI1108 names two declarations only when the declarations differ")
    void noTwoDeclarationsNoteForOneDeclaration() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\nwait: app.base::Ticks? = 2t\n",
                "base.xini", "#xini 1\n#module app.base\npub unit Ticks { t = 1, sec = 20t }\nwait: Ticks = 1t\n");
        final Diagnostic diagnostic = QuantityFixtures.only(load, "XINI1108");

        assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                .noneMatch(text -> text.contains("two unit declarations"));
    }

    @Test
    @DisplayName("an unknown module is XINI1100 with a note that no such file is included")
    void reportsUnknownModule() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\nz: app.nope::Ticks = 1t\n");
        final Diagnostic diagnostic = QuantityFixtures.only(load, "XINI1100");

        assertAll(
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo("unknown type `app.nope::Ticks`"),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("no file named `app.nope` is included by this file"));
    }

    @Test
    @DisplayName("type arguments behind a path are wrong for a type that is there and do not matter for any other")
    void reportsArgumentsOfAPath() {
        final String file = "#xini 1\n#include 'base.xini'\nz: app.base::%s<int> = 1t\n";

        assertThat(QuantityFixtures.only(QuantityFixtures.load("input.xini", file.formatted("Ticks"),
                "base.xini", BASE), "XINI1101").message().toPlainString())
                .isEqualTo("`Ticks` takes no types in `<` `>`");
        assertThat(QuantityFixtures.only(QuantityFixtures.load("input.xini", file.formatted("Lives"),
                "base.xini", BASE), "XINI1132").message().toPlainString())
                .isEqualTo("quantity type `Lives` is private to `app.base`");
        final Diagnostic unknown = QuantityFixtures.only(QuantityFixtures.load("input.xini", file.formatted("Tick"),
                "base.xini", BASE), "XINI1100");
        assertThat(unknown.message().toPlainString()).isEqualTo("unknown type `app.base::Tick`");
        assertThat(unknown.notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("did you mean `app.base::Ticks`?");
    }

    @Test
    @DisplayName("a module name of two files is XINI1100 with a note that it names more than one file")
    void reportsDuplicatedModule() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'a.xini'\n#include 'b.xini'\nx: app.base::Ticks = 1t\n",
                "a.xini", BASE,
                "b.xini", BASE);
        final Diagnostic diagnostic = QuantityFixtures.only(load, "XINI1100");

        assertAll(
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("`app.base` names more than one file"),
                () -> assertThat(QuantityFixtures.codes(load)).contains("XINI1502"));
    }

    @Test
    @DisplayName("a named file outside the visible set is not reachable")
    void reportsFileOutsideVisibleSet() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'b.xini'\n#include 'a.xini'\n",
                "a.xini", "#xini 1\n#module app.a\npub unit T { t = 1 }\n",
                "b.xini", "#xini 1\nk: app.a::T = 1t\n");
        final Diagnostic diagnostic = QuantityFixtures.only(load, "XINI1100");

        assertAll(
                () -> assertThat(QuantityFixtures.sourceOf(load, diagnostic)).isEqualTo("mem:/b.xini"),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("no file named `app.a` is included by this file"));
    }

    @Test
    @DisplayName("an unknown type of a named file suggests the nearest public name")
    void suggestsNearestPublicName() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\nx: app.base::Tick = 1t\n",
                "base.xini", BASE);
        final Diagnostic diagnostic = QuantityFixtures.only(load, "XINI1100");

        assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("did you mean `app.base::Ticks`?");
    }

    @Test
    @DisplayName("a qualified name never asks the type resolver")
    void neverAsksTheResolver() {
        final ModelLoads.Load fixture = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\nx: app.base::Ticks = 1t\nw: app.gone::Foreign = 1\n",
                "base.xini", BASE);
        final TypeResolver failing = name -> {
            throw new AssertionError("the resolver was asked for " + name);
        };
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, fixture.key(), fixture.options())
                .input(XiniModelQueries.TYPE_RESOLVER, new FileKey(fixture.key(), fixture.key().root()), failing)
                .build();
        final ModelLoads.Load load = new ModelLoads.Load(fixture.key(), evaluator, fixture.options());

        assertThat(QuantityFixtures.codes(load)).containsExactly("XINI1100");
    }

    @Test
    @DisplayName("a public type that is poisoned resolves silently")
    void poisonedPublicTypeAddsNoSecondReport() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\nx: app.base::Bad = 1t\n",
                "base.xini", "#xini 1\n#module app.base\npub unit Bad { }\n");

        assertThat(QuantityFixtures.codes(load)).containsExactly("XINI1126");
    }

    @Test
    @DisplayName("an NFD spelling finds the NFC declaration")
    void normalizesQualifiedName() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\nx: app.base::Cafe\u0301 = 1t\n",
                "base.xini", "#xini 1\n#module app.base\npub unit Caf\u00e9 { t = 1 }\n");

        assertThat(QuantityFixtures.codes(load)).isEmpty();
    }

    @Test
    @DisplayName("a file names its own public type through its own module name")
    void qualifiesThroughItsOwnModule() {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini",
                "#xini 1\n#module app.me\npub unit T { t = 1 }\nunit P { p = 1 }\n"
                        + "a: app.me::T = 1t\nb: app.me::P = 1p\n");
        final Diagnostic diagnostic = QuantityFixtures.only(load, "XINI1132");

        assertThat(diagnostic.message().toPlainString()).isEqualTo("quantity type `P` is private to `app.me`");
    }

    @Test
    @DisplayName("an override without annotation needs no visibility of the private type")
    void overrideOfPrivateTypeNeedsNoVisibility() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\nrespawn = 80t\n",
                "base.xini", "#xini 1\nunit Ticks { t = 1, sec = 20t }\nrespawn: Ticks = 60t\n");

        assertAll(
                () -> assertThat(QuantityFixtures.codes(load)).isEmpty(),
                () -> assertThat(entry(load, "respawn").declaredType().name()).isEqualTo("Ticks"),
                () -> assertThat(((XiniValue.Quantity) entry(load, "respawn").value()).value().count())
                        .isEqualTo(80L));
    }

    @Test
    @DisplayName("a qualified annotation on a computed key resolves without XINI1100")
    void qualifiedAnnotationOnComputedKey() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\nw: app.base::Ticks = ${ 1 }\n",
                "base.xini", BASE);

        assertThat(QuantityFixtures.codes(load)).doesNotContain("XINI1100", "XINI1132");
    }

    @Test
    @DisplayName("the same lines give the same result whatever the host ceiling")
    void sameResultInEveryMode() {
        final String[] sources = {"input.xini", "#xini 1\n#include 'base.xini'\nx: app.base::Ticks = 3sec\n"
                + "y: app.base::Lives = 1hp\n", "base.xini", BASE};
        final List<String> denied = QuantityFixtures.codes(QuantityFixtures.load(
                options -> options.withScriptCeiling(
                        de.splatgames.aether.xini.model.header.ScriptCeiling.of(
                                de.splatgames.aether.xini.model.header.ScriptMode.DENY)), sources));
        final List<String> allowed = QuantityFixtures.codes(QuantityFixtures.load(
                options -> options.withScriptCeiling(
                        de.splatgames.aether.xini.model.header.ScriptCeiling.of(
                                de.splatgames.aether.xini.model.header.ScriptMode.ALLOW)), sources));

        assertAll(
                () -> assertThat(denied).containsExactly("XINI1132"),
                () -> assertThat(allowed).isEqualTo(denied));
    }

    @NotNull
    private static ResolvedEntry entry(@NotNull final ModelLoads.Load load, @NotNull final String path) {
        return load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key()).find(XiniPath.of(path));
    }
}
