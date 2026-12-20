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

package de.splatgames.aether.xini.script.name;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import de.splatgames.aether.xini.script.type.PreludeNames;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the names that a file takes from the library module and the clashes of declared and imported names.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class OwnNamesTest {
    @Test
    @DisplayName("a 1.1 file may declare functions and constants with names of the library")
    void ownNamesAreAccepted() {
        final ScriptLoads.Load load = file("1.1", """
                fn clamp(a: int) -> int = a;
                const max: int = 3;
                fn Some(a: int) -> int = a;
                const None: int = 1;
                """);

        assertAll(
                () -> assertThat(items(load).declarations()).extracting(ScriptItems.Declaration::isAccepted)
                        .containsExactly(true, true, true, true),
                () -> assertThat(codes(load)).isEmpty()
        );
    }

    @Test
    @DisplayName("a 1.0 file keeps the error and learns which header allows the name")
    void olderFileKeepsTheError() {
        final ScriptLoads.Load load = file("1.0", "fn clamp(a: int) -> int = a;\nfn assert(a: int) -> int = a;");

        assertAll(
                () -> assertThat(codes(load)).containsExactly("XINI2203", "XINI2203"),
                () -> assertThat(helps(load).getFirst())
                        .isEqualTo("raise the header to `#xini 1.1`, where a file may use this name")
        );
    }

    @Test
    @DisplayName("a declaration named like a symbol still clashes when the library has the name too")
    void symbolStillClashes() {
        final ScriptLoads.Load load = ScriptLoads.load("app.xini",
                "#xini 1.1\n#scripts allow\n#define None 1\nscript {\n  const None: int = 1;\n}\n");

        assertThat(codes(load)).containsExactly("XINI1726");
    }

    @Test
    @DisplayName("a declaration that hides a check function is a warning, which an attribute silences")
    void hiddenCheckFunctions() {
        final ScriptLoads.Load load = file("1.1", """
                fn assert(a: int) -> int = a;
                const fail: int = 1;
                @allow("shadowed-check") fn todo() -> int = 1;
                @allow("unused") fn unreachable() -> int = 1;
                struct assert {}
                """);

        assertAll(
                () -> assertThat(codes(load)).containsExactly("XINI2814", "XINI2814", "XINI2814"),
                () -> assertThat(helps(load).getFirst()).isEqualTo(
                        "rename it, or call `xini.prelude::assert` where the check is meant")
        );
    }

    @Test
    @DisplayName("a symbol that hides a check function is a warning in a 1.1 file only")
    void hiddenBySymbols() {
        final String text = """
                #scripts allow
                #define assert 1
                #define clamp 1
                #if false
                #define fail 1
                #endif
                script { fn t() -> int = assert; }
                """;
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", "#xini 1.1\n" + text);

        assertAll(
                () -> assertThat(codes(load)).containsExactly("XINI2814"),
                () -> assertThat(reports(load).getFirst().anchorSpan().start()).isEqualTo(33),
                () -> assertThat(codes(ScriptLoads.load("app.xini", "#xini 1.0\n" + text))).isEmpty()
        );
    }

    @Test
    @DisplayName("an import that is named like a symbol of the file points at the definition")
    void importNamedLikeSymbol() {
        final String text = "#xini 1.1\n#scripts allow\n#define LIMIT 1\n"
                + "script { use xini.prelude::max as LIMIT; }\n";
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text);
        final Diagnostic clash = reports(load).getFirst();

        assertAll(
                () -> assertThat(codes(load)).containsExactly("XINI2203"),
                () -> assertThat(clash.labels()).filteredOn(label -> !label.isPrimary()).singleElement()
                        .satisfies(label -> assertThat(label.span().start()).isEqualTo(text.indexOf("LIMIT"))),
                () -> assertThat(clash.notes()).noneMatch(note -> note.kind() == NoteKind.NOTE)
        );
    }

    @Test
    @DisplayName("imports from the library are bound under their own or another name")
    void importsMembers() {
        final ScriptLoads.Load load = file("1.1", """
                use xini.prelude::clamp;
                use xini.prelude::max as larger;
                use xini.prelude::assert;
                use xini.prelude::min as fail;
                """);
        final ResourceId root = load.key().root();
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());

        assertAll(
                () -> assertThat(codes(load)).containsExactly("XINI2814"),
                () -> assertThat(items(load).uses()).isEmpty(),
                () -> assertThat(items(load).preludeUses()).extracting(use -> use.localName().text())
                        .containsExactly("clamp", "larger", "assert", "fail"),
                () -> assertThat(scopes.preludeImport(root, "larger")).isEqualTo("max"),
                () -> assertThat(scopes.preludeImport(root, "clamp")).isEqualTo("clamp"),
                () -> assertThat(scopes.preludeImport(root, "max")).isNull(),
                () -> assertThat(scopes.minor(root)).isEqualTo(1)
        );
    }

    @Test
    @DisplayName("an import of an unknown name, a hidden type or a second name is an error")
    void refusesImports() {
        final ScriptLoads.Load load = file("1.1", """
                use xini.prelude::clmp;
                use xini.prelude::Option;
                use xini.prelude::max as a;
                use xini.prelude::min as a;
                use xini.other::min;
                """);

        assertAll(
                () -> assertThat(codes(load)).containsExactly("XINI2201", "XINI2201", "XINI2203", "XINI2513"),
                () -> assertThat(helps(load).getFirst()).isEqualTo("did you mean `clamp`?")
        );
    }

    @Test
    @DisplayName("an import from the library binds a type in the namespace of types and a function in that of values")
    void importsTypes() {
        final ScriptLoads.Load load = file("1.1", """
                use xini.prelude::List as Seq;
                use xini.prelude::clamp as Map;
                use xini.prelude::Result;
                fn Seq() -> int = 1;
                struct Value {}
                """);
        final ResourceId root = load.key().root();
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());

        assertAll(
                () -> assertThat(codes(load)).isEmpty(),
                () -> assertThat(PreludeNames.typeOf(scopes, root, "Seq")).isEqualTo("List"),
                () -> assertThat(PreludeNames.typeOf(scopes, root, "Map")).isEqualTo("Map"),
                () -> assertThat(PreludeNames.typeOf(scopes, root, "Result")).isEqualTo("Result"),
                () -> assertThat(PreludeNames.typeOf(scopes, root, "Value")).isNull(),
                () -> assertThat(PreludeNames.typeOf(scopes, root, "Other")).isNull(),
                () -> assertThat(PreludeNames.typeOf(scopes, root, "int")).isEqualTo("int")
        );
    }

    @ParameterizedTest
    @DisplayName("no file declares a type under a primitive name or imports one, but a function may have the name")
    @ValueSource(strings = {"string", "char", "bool", "boolean", "i8", "i16", "i32", "int", "i64", "long", "u8", "u16",
            "u32", "u64", "f32", "float", "f64", "double", "bigint", "decimal", "duration", "period", "size", "date",
            "time", "datetime", "offsetdatetime", "path", "uri", "never"})
    void primitiveNamesStay(@NotNull final String name) {
        assertAll(
                () -> assertThat(codes(file("1.1", "struct " + name + " {}"))).containsExactly("XINI2203"),
                () -> assertThat(codes(file("1.1", "enum " + name + " { A }"))).containsExactly("XINI2203"),
                () -> assertThat(codes(file("1.1", "type " + name + " = List<int>;"))).containsExactly("XINI2203"),
                () -> assertThat(codes(file("1.1", "use xini.prelude::List as " + name + ";")))
                        .containsExactly("XINI2203"),
                () -> assertThat(helps(file("1", "struct " + name + " {}"))).isEmpty(),
                () -> assertThat(codes(file("1.1", "fn " + name + "() -> int = 1;"))).isEmpty(),
                () -> assertThat(codes(file("1.1", "use xini.prelude::clamp as " + name + ";"))).isEmpty()
        );
    }

    @ParameterizedTest
    @DisplayName("the five generic and dynamic types are free in a 1.1 file, and a 1.0 file learns that")
    @ValueSource(strings = {"List", "Map", "Result", "Section", "Value"})
    void otherTypesAreFree(@NotNull final String name) {
        assertAll(
                () -> assertThat(codes(file("1.1", "struct " + name + " {}"))).isEmpty(),
                () -> assertThat(codes(file("1", "struct " + name + " {}"))).containsExactly("XINI2203"),
                () -> assertThat(helps(file("1", "struct " + name + " {}")))
                        .containsExactly("raise the header to `#xini 1.1`, where a file may use this name")
        );
    }

    @Test
    @DisplayName("a 1.0 file cannot import from the library and learns the version that can")
    void olderFileNeedsVersion() {
        final ScriptLoads.Load load = file("1", "use xini.prelude::clamp;\nuse xini.prelude::nothing;");

        assertAll(
                () -> assertThat(codes(load)).containsExactly("XINI0008", "XINI0008"),
                () -> assertThat(helps(load)).containsExactly("raise the header to `#xini 1.1`",
                        "raise the header to `#xini 1.1`")
        );
    }

    @Test
    @DisplayName("a 1.1 file that declares and imports one name gets an error in the namespace of the clash only")
    void declaredAndImported() {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(
                "app.xini", """
                        #xini 1.1
                        #scripts allow
                        #include "lib.xini"
                        #define LIMIT 1
                        unit Weight { g = 1 }
                        script {
                          use m::x;
                          use m::both;
                          use m::both as Weight;
                          use m::x as LIMIT;
                          use xini.prelude::max as y;
                          fn x() -> int = 1;
                          fn both() -> int = 1;
                          fn y() -> int = 1;
                        }
                        """,
                "lib.xini", """
                        #xini 1
                        #module m
                        #scripts allow
                        script {
                          pub fn x() -> int = 2;
                          pub fn both() -> int = 2;
                          pub struct both {}
                        }
                        """), "app.xini");
        final ResourceId root = load.key().root();
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());

        assertAll(
                () -> assertThat(codes(load)).containsExactly("XINI2203", "XINI2203", "XINI2203", "XINI2203",
                        "XINI2203"),
                () -> assertThat(helps(load)).containsOnly("rename the import with `as`"),
                () -> assertThat(isImported(scopes, root, "both", XiniNamespace.TYPE)).isTrue(),
                () -> assertThat(isImported(scopes, root, "both", XiniNamespace.VALUE)).isFalse(),
                () -> assertThat(isImported(scopes, root, "Weight", XiniNamespace.VALUE)).isTrue(),
                () -> assertThat(isImported(scopes, root, "Weight", XiniNamespace.TYPE)).isFalse(),
                () -> assertThat(scopes.preludeImport(root, "y")).isNull()
        );
    }

    @Test
    @DisplayName("a 1.0 file that declares and imports one name keeps its declaration without a report")
    void olderFileMayDeclareAndImport() {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(
                "app.xini", """
                        #xini 1
                        #scripts allow
                        #include "lib.xini"
                        script {
                          use m::x;
                          use m::x as assert;
                          fn x() -> int = 1;
                        }
                        """,
                "lib.xini", """
                        #xini 1.1
                        #module m
                        #scripts allow
                        script {
                          pub fn x() -> int = 2;
                        }
                        """), "app.xini");

        assertThat(codes(load)).isEmpty();
    }

    @Test
    @DisplayName("thousands of clashing imports end at the report limit")
    void clashesAreBounded() {
        final String uses = IntStream.range(0, 5_000).mapToObj(index -> "use m::x as n" + index + ";\nconst n" + index
                + ": int = 1;\n").collect(Collectors.joining());
        final ScriptLoads.Load load = ScriptLoads.files(Map.of(
                "app.xini", "#xini 1.1\n#scripts allow\n#include \"lib.xini\"\nscript {\n" + uses + "}\n",
                "lib.xini", "#xini 1\n#module m\n#scripts allow\nscript {\n  pub fn x() -> int = 2;\n}\n"),
                "app.xini");

        assertThat(codes(load)).hasSize(4_096).containsOnly("XINI2203");
    }

    @NotNull
    private static ScriptLoads.Load file(@NotNull final String version, @NotNull final String declarations) {
        return ScriptLoads.load("app.xini", "#xini " + version + "\n#scripts allow\nscript {\n" + declarations
                + "\n}\n");
    }

    @NotNull
    private static ScriptItems items(@NotNull final ScriptLoads.Load load) {
        return load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, new FileKey(load.key(), load.key().root()));
    }

    @NotNull
    private static List<Diagnostic> reports(@NotNull final ScriptLoads.Load load) {
        load.evaluator().get(XiniScriptQueries.SCOPES, load.key());
        return load.evaluator().accumulated(XiniScriptQueries.SCOPES, load.key(), Accumulator.DIAGNOSTICS)
                .stream().filter(report -> report.code().id().startsWith("XINI2")
                        || report.code().id().equals("XINI1726") || report.code().id().equals("XINI0008")).toList();
    }

    @NotNull
    private static List<String> codes(@NotNull final ScriptLoads.Load load) {
        return reports(load).stream().map(report -> report.code().id()).toList();
    }

    @NotNull
    private static List<String> helps(@NotNull final ScriptLoads.Load load) {
        return reports(load).stream().flatMap(report -> report.notes().stream())
                .filter(note -> note.kind() == NoteKind.HELP).map(note -> note.message().toPlainString()).toList();
    }

    private static boolean isImported(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
                                      @NotNull final String name, @NotNull final XiniNamespace namespace) {
        return scopes.resolve(file, name, namespace).edge() == XiniEdge.IMPORT;
    }
}
