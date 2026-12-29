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

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeAction;
import de.splatgames.aether.nodes.lsp.protocol.action.LspTextDocumentEdit;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import de.splatgames.aether.nodes.lsp.LanguageServer;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.xini.lsp.analysis.XiniCodeActions;
import de.splatgames.aether.xini.lsp.analysis.XiniDiagnostics;
import de.splatgames.aether.xini.lsp.navigation.ClosedIncludingTexts;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the quick fixes through the protocol: the editor asks at the mistake, applies the edit and sends the changed
 * text, and the message is gone.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class QuickFixServerTest {

    /**
     * Start of a file with scripts.
     */
    private static final String HEAD = "#xini 1.1\n#scripts allow\n";

    /**
     * A file that takes a number from an included one, which has to be an {@code int}.
     */
    private static final String GIVEN = HEAD + "#include 'd.xini'\nscript { use app.lib::give; }\n"
            + "a: int = ${ let v: int = give(); 1 + v }\n";

    /**
     * The file that {@link #GIVEN} includes, without the type and the body of its function.
     */
    private static final String GIVING = HEAD + "#module app.lib\nscript { pub fn give() -> %s }\n";

    /**
     * An included file whose function takes every type.
     */
    private static final String GENERIC = HEAD
            + "#module app.lib\nscript { pub fn lim<T>(n: T) { let _ = n; } }\n";

    /**
     * An included file whose function takes one type alone.
     */
    private static final String NARROW = HEAD + "#module app.lib\nscript { pub fn lim(n: int) { let _ = n; } }\n";

    /**
     * Complete title of the change that removes a variable together with its value; another one keeps the value.
     */
    private static final String WHOLE_REMOVAL = "Remove unused variable 'n'\n";

    /**
     * A struct with a method that gives nothing back.
     */
    private static final String BOX = "script { struct Box { w: int } impl Box { fn go(self) { } } }\n";

    /**
     * The address of the document.
     */
    private static final String URI = "file:///w/a.xini";

    /**
     * Fewest quick fixes that the list holds.
     */
    private static final int MINIMUM_FIXES = 40;

    /**
     * Lists one mistake for every quick fix.
     *
     * @return the mistakes; {@code <|>} marks where the editor asks
     */
    @NotNull
    static Stream<Fix> fixes() {
        return Stream.of(
                new Fix("Add missing fields", false, """
                        script {
                            struct Box { width: int, height: string }
                            fn width(b: Box) -> int = b.width;
                        }
                        a = ${ width(<|>Box { width: 3 }) }
                        """, """
                        script {
                            struct Box { width: int, height: string }
                            fn width(b: Box) -> int = b.width;
                        }
                        a = ${ width(Box { width: 3, height: "" }) }
                        """),
                new Fix("Convert with '.to<long>()'", true, """
                        script { fn wide(x: long) -> long = x; }
                        n: int = 3
                        a = ${ wide(<|>self.n + 1) }
                        """, """
                        script { fn wide(x: long) -> long = x; }
                        n: int = 3
                        a = ${ wide((self.n + 1).to<long>()) }
                        """),
                new Fix("Convert with '.to_string()'", false, """
                        script { fn text(x: string) -> string = x; }
                        n: int = 3
                        a = ${ text(<|>self.n) }
                        """, """
                        script { fn text(x: string) -> string = x; }
                        n: int = 3
                        a = ${ text(self.n.to_string()) }
                        """),
                new Fix("Add a '_' arm that panics (todo())", false, """
                        script {
                            fn kind(v: Value) -> int = match <|>v {
                                Value::Bool(_) => 1, Value::Int(_) => 2, Value::UInt(_) => 3, Value::Float(_) => 4,
                                Value::Char(_) => 5, Value::Text(_) => 6, Value::Duration(_) => 7, Value::Size(_) => 8,
                                Value::List(_) => 9, Value::Map(_) => 10, Value::Other(_) => 11
                            };
                        }
                        n = 1
                        a = ${ kind(root.get("n").unwrap()) }
                        """, """
                        script {
                            fn kind(v: Value) -> int = match v {
                                Value::Bool(_) => 1, Value::Int(_) => 2, Value::UInt(_) => 3, Value::Float(_) => 4,
                                Value::Char(_) => 5, Value::Text(_) => 6, Value::Duration(_) => 7, Value::Size(_) => 8,
                                Value::List(_) => 9, Value::Map(_) => 10, Value::Other(_) => 11, _ => todo()
                            };
                        }
                        n = 1
                        a = ${ kind(root.get("n").unwrap()) }
                        """),
                new Fix("Add missing arms, each with 'todo()'", false, """
                        script {
                            enum Mode { Fast, Slow }
                            fn mode(m: Mode) -> int = match <|>m { Mode::Fast => 1 };
                        }
                        a = ${ mode(Mode::Fast) }
                        """, """
                        script {
                            enum Mode { Fast, Slow }
                            fn mode(m: Mode) -> int = match m { Mode::Fast => 1, Mode::Slow => todo() };
                        }
                        a = ${ mode(Mode::Fast) }
                        """),
                new Fix("Add missing arms, each with 'todo()'", false,
                        "script { enum M { A, B } }\nm: M = A\n"
                                + "a: int = ${ match <|>self.m { M::A => 1 /* one */ } }\n",
                        "script { enum M { A, B } }\nm: M = A\n"
                                + "a: int = ${ match self.m { M::A => 1, /* one */ M::B => todo() } }\n"),
                new Fix("Add missing arms, each with 'todo()'", false,
                        "script { enum M { A, B } }\nm: M = A\n"
                                + "a: int = ${ match <|>self.m { M::A => 1, /* one */ } }\n",
                        "script { enum M { A, B } }\nm: M = A\n"
                                + "a: int = ${ match self.m { M::A => 1, /* one */ M::B => todo(), } }\n"),
                new Fix("Add missing arms, each with 'todo()'", false,
                        "script { enum M { A, B } }\nm: M = A\n"
                                + "a: int = ${ match <|>self.m { \n    M::A => 1, /* one */\n } }\n",
                        "script { enum M { A, B } }\nm: M = A\n"
                                + "a: int = ${ match self.m { \n    M::A => 1, /* one */\n    M::B => todo(),\n } }\n"),
                new Fix("Add missing arms, each with 'todo()'", false,
                        "script { enum M { A, B } }\nm: M = A\n"
                                + "a: int = ${ match <|>self.m { \n    M::A => 1 /* one\n    more */\n } }\n",
                        "script { enum M { A, B } }\nm: M = A\n"
                                + "a: int = ${ match self.m { \n    M::A => 1, /* one\n    more */\n"
                                + "    M::B => todo()\n } }\n"),
                new Fix("Add missing arms, each with 'todo()'", false,
                        "script { enum M { A, B } }\nm: M = A\n"
                                + "a: int = ${ match <|>self.m { M::A => 1 // one\n } }\n",
                        "script { enum M { A, B } }\nm: M = A\n"
                                + "a: int = ${ match self.m { M::A => 1, // one\n    M::B => todo()\n } }\n"),
                new Fix("Convert with '.to<long>()'", false, "n: int = 3\na = ${ (self.n + 1) <|>as long }\n",
                        "n: int = 3\na = ${ (self.n + 1).to<long>() }\n"),
                new Fix("Convert with '.to<long>()'", false, "n: int = 3\na = ${ self.n + 1 <|>as long }\n",
                        "n: int = 3\na = ${ (self.n + 1).to<long>() }\n"),
                new Fix("Add 'override'", false, "#include 'b.xini'\n<|>fn rate(x: int) -> int = x * 2\n",
                        "#include 'b.xini'\noverride fn rate(x: int) -> int = x * 2\n"),
                new Fix("Write backslash as '\\\\'", false, "text = \"a\\nb<|>\\q\"\n", "text = \"a\\nb\\\\q\"\n"),
                new Fix("Remove unused import 'min'", true, """
                        script {
                            /// About it.
                            /// More.
                            use xini.prelude::<|>min;
                            fn one() -> int = 1;
                        }
                        a = ${ one() }
                        """, """
                        script {
                            fn one() -> int = 1;
                        }
                        a = ${ one() }
                        """),
                new Fix("Add 'override'", false, "#include 'b.xini'\n<|>hook = ${ 2 }\n",
                        "#include 'b.xini'\noverride hook = ${ 2 }\n"),
                new Fix("Remove unused variable 'n'", false, "a = ${ let <|>n = 2; 1 }\n", "a = ${ 1 }\n"),
                new Fix("Remove unused variable 'n'", false, """
                        a = ${
                            let m = 1;

                            let mut <|>n: int = m;

                            m
                        }
                        """, """
                        a = ${
                            let m = 1;

                            m
                        }
                        """),
                new Fix("Remove unused variable 'n' but keep its value", false, """
                        script {
                            fn one(items: List<int>) -> int {
                                let <|>n = items.len(); // the size
                                items.len() + 1
                            }
                        }
                        a = ${ one([]) }
                        """, """
                        script {
                            fn one(items: List<int>) -> int {
                                let _ = items.len(); // the size
                                items.len() + 1
                            }
                        }
                        a = ${ one([]) }
                        """),
                new Fix("Remove unused variable 'n' but keep its value", false,
                        "script { fn one() -> int = 1; }\na = ${ let mut <|>n: int = one() + 1; 1 }\n",
                        "script { fn one() -> int = 1; }\na = ${ let _: int = one() + 1; 1 }\n"),
                new Fix("Remove unused variable 'n' but keep its value", false,
                        "a = ${ let <|>n = assert(1 < 2, \"x\"); 1 }\n", "a = ${ assert(1 < 2, \"x\"); 1 }\n"),
                new Fix("Remove unused variable 'n' but keep its value", false,
                        "a = ${ let <|>n = debug(\"x\"); 1 }\n", "a = ${ debug(\"x\"); 1 }\n"),
                new Fix("Remove unused variable 'n' but keep its value", false,
                        "xs: List<int> = [1]\na = ${ let i = 3; let <|>n = self.xs[i]; i }\n",
                        "xs: List<int> = [1]\na = ${ let i = 3; let _ = self.xs[i]; i }\n"),
                new Fix("Remove unused variable 'n' but keep its value", false,
                        BOX + "a = ${ let <|>n = match 1 { _ => Box { w: 1 } }.go(); 1 }\n",
                        BOX + "a = ${ let _ = match 1 { _ => Box { w: 1 } }.go(); 1 }\n"),
                new Fix("Remove unused variable 'n' but keep its value", false,
                        BOX + "a = ${ let <|>n = if 1 < 2 { Box { w: 1 } } else { Box { w: 2 } }.go(); 1 }\n",
                        BOX + "a = ${ let _ = if 1 < 2 { Box { w: 1 } } else { Box { w: 2 } }.go(); 1 }\n"),
                new Fix("Remove unused variable 'n' but keep its value", false,
                        BOX + "a = ${ let <|>n = { Box { w: 1 } }.go(); 1 }\n",
                        BOX + "a = ${ let _ = { Box { w: 1 } }.go(); 1 }\n"),
                new Fix("Remove unused variable 'n' but keep its value", false,
                        BOX + "a = ${ let <|>n = Box { w: 1 }.go(); 1 }\n", BOX + "a = ${ Box { w: 1 }.go(); 1 }\n"),
                new Fix("Remove unused variable 'n' but keep its value", false,
                        "script { fn one() -> int = 1; }\na = ${ let mut /* c */ <|>n = one(); 1 }\n",
                        "script { fn one() -> int = 1; }\na = ${ let /* c */ _ = one(); 1 }\n"),
                new Fix("Remove unused constant 'A'", false, """
                        script {
                            fn one() -> int = 1;

                            /// Doc of A.
                            // a note
                            const <|>A: int = 1;

                            /// Doc of B.
                            const B: int = 2;
                        }
                        a = ${ one() + B }
                        """, """
                        script {
                            fn one() -> int = 1;

                            // a note

                            /// Doc of B.
                            const B: int = 2;
                        }
                        a = ${ one() + B }
                        """),
                new Fix("Remove unused constant 'A'", false, """
                        script {
                            /// Doc of A.

                            const <|>A: int = 1;

                            const B: int = 2;
                        }
                        a = ${ B }
                        """, """
                        script {
                            const B: int = 2;
                        }
                        a = ${ B }
                        """),
                new Fix("Remove unused function 'idle'", false, """
                        script {
                            fn one() -> int = 1;

                            /// About it.
                            /// More.
                            @deprecated("use `one`")
                            fn <|>idle(n: int) -> int {
                                if n > 0 { idle(n - 1) } else { 0 }
                            }

                            const TWO: int = 2;
                        }
                        a = ${ one() + TWO }
                        """, """
                        script {
                            fn one() -> int = 1;

                            const TWO: int = 2;
                        }
                        a = ${ one() + TWO }
                        """),
                new Fix("Remove unused constant 'S'", false, "script {\n    const <|>S: int = 1;\n}\na = 1\n",
                        "script {\n}\na = 1\n"),
                new Fix("Remove unused constant 'S'", false,
                        "script {\n    fn one() -> int = 1;\n\n    const <|>S: int = 1;\n}\na = ${ one() }\n",
                        "script {\n    fn one() -> int = 1;\n}\na = ${ one() }\n"),
                new Fix("Remove unused constant 'S'", false, "script { const <|>S: int = 1; }\na = 1\n",
                        "script { }\na = 1\n"),
                new Fix("Remove unused constant 'S'", false, """
                        script {
                            const <|>S: int = 1

                            fn one() -> int = 1;
                        }
                        a = ${ one() }
                        """, """
                        script {
                            fn one() -> int = 1;
                        }
                        a = ${ one() }
                        """),
                new Fix("Remove unused type alias 'Name'", false,
                        "script {\n    /** About it. */\n    type <|>Name = string;\n}\na = 1\n",
                        "script {\n}\na = 1\n"),
                new Fix("Remove unused enum 'Mode'", false, "script {\n    enum <|>Mode { Fast, Slow }\n}\na = 1\n",
                        "script {\n}\na = 1\n"),
                new Fix("Remove unused struct 'Box'", false, """
                        script {
                            fn one() -> int = 1;

                            /// A box.
                            struct <|>Box { width: int }

                            /// Its methods.
                            impl Box {
                                fn half(self) -> int = self.width / 2;
                                fn twice(self) -> int = self.half() * 2;
                            }
                        }
                        a = ${ one() }
                        """, """
                        script {
                            fn one() -> int = 1;
                        }
                        a = ${ one() }
                        """),
                new Fix("Remove unused method 'twice'", false, """
                        script {
                            struct Box { width: int }
                            impl Box {
                                fn half(self) -> int = self.width / 2;
                                fn <|>twice(self) -> int = self.width * 2;
                            }
                        }
                        a = ${ Box { width: 3 }.half() }
                        """, """
                        script {
                            struct Box { width: int }
                            impl Box {
                                fn half(self) -> int = self.width / 2;
                            }
                        }
                        a = ${ Box { width: 3 }.half() }
                        """),
                new Fix("Remove unused quantity type 'Health'", false,
                        "/// Hearts.\nunit <|>Health { hp = 1 }\n\na = 1\n",
                        "\na = 1\n"),
                new Fix("Change to '_n'", false, "a = ${ let <|>n = 2; 1 }\n", "a = ${ let _n = 2; 1 }\n"),
                new Fix("Write as raw string", false, "dir = \"C:<|>\\data\"\n", "dir = 'C:\\data'\n"),
                new Fix("Declare with 'let mut'", false, "a = ${ let n = 1; <|>n = 2; n }\n",
                        "a = ${ let mut n = 1; n = 2; n }\n"),
                new Fix("Add result type '-> int'", false, "script { fn one() { <|>1 } }\na = ${ one() }\n",
                        "script { fn one() -> int { 1 } }\na = ${ one() }\n"),
                new Fix("Remove unused import 'min'", true, """
                        script {
                            // the smaller one
                            use xini.prelude::<|>min;
                            use xini.prelude::max;
                        }
                        a = ${ max(1, 2) }
                        """, """
                        script {
                            // the smaller one
                            use xini.prelude::max;
                        }
                        a = ${ max(1, 2) }
                        """),
                new Fix("Remove unused import 'min'", true, "script { use xini.prelude::<|>min; }\na = 1\n",
                        "script { }\na = 1\n"),
                new Fix("Change to 'slots'", false, "slots = 1\na = ${ self.<|>slost }\n",
                        "slots = 1\na = ${ self.slots }\n"),
                new Fix("Compare with '=='", false, "a = ${ let b = true; if b <|>= true { 1 } else { 2 } }\n",
                        "a = ${ let b = true; if b == true { 1 } else { 2 } }\n"),
                new Fix("Write '=' between key and value", false, "<|>port 80\n", "port = 80\n"),
                new Fix("Convert with '.to<long>()'", false, "n: int = 3\na = ${ self.n <|>as long }\n",
                        "n: int = 3\na = ${ self.n.to<long>() }\n"),
                new Fix("Change to 'true'", false, "debug: bool = <|>yes\n", "debug: bool = true\n"),
                new Fix("Remove 'final'", false, "<|>final a = ${ 1 }\n", "a = ${ 1 }\n"),
                new Fix("Remove 'pub'", false, "script { <|>pub fn one() -> int = 1; }\na = ${ one() }\n",
                        "script { fn one() -> int = 1; }\na = ${ one() }\n"),
                new Fix("Remove 'override'", false, "<|>override a = 1\n", "a = 1\n"),
                new Fix("Remove last ';'", false, "a = ${ 1<|>; }\n", "a = ${ 1 }\n"),
                new Fix("Change to 'hook'", false, "#include 'b.xini'\n<|>override hoook = ${ 2 }\n",
                        "#include 'b.xini'\noverride hook = ${ 2 }\n"),
                new Fix("Allow no value with '?'", false, "<|>a: int\n", "a: int?\n"),
                new Fix("Change to '#include'", false, "<|>#inlcude 'b.xini'\n", "#include 'b.xini'\n"),
                new Fix("Allow missing file with '#include?'", false, "#include <|>'gone.xini'\n",
                        "#include? 'gone.xini'\n"),
                new Fix("Declare with 'let mut'", false, "secret a = ${ let n = 1; <|>n = 2; n }\n",
                        "secret a = ${ let mut n = 1; n = 2; n }\n"),
                new Fix("Inline variable", false, """
                        script {
                            fn reward(kills: int) -> int {
                                let <|>coins = kills * 25;
                                return coins;
                            }
                        }
                        a = ${ reward(2) }
                        """, """
                        script {
                            fn reward(kills: int) -> int {
                                return kills * 25;
                            }
                        }
                        a = ${ reward(2) }
                        """),
                new Fix("Inline variable", false, """
                        script {
                            fn reward(kills: int) -> int {
                                // more than before
                                let <|>coins: int = max(
                                    kills * 25, // each
                                    10
                                );
                                coins
                            }
                        }
                        a = ${ reward(2) }
                        """, """
                        script {
                            fn reward(kills: int) -> int {
                                // more than before
                                max(
                                    kills * 25, // each
                                    10
                                )
                            }
                        }
                        a = ${ reward(2) }
                        """),
                new Fix("Inline variable", false, "secret a = ${ let <|>n = 1; n }\n", "secret a = ${ 1 }\n"),
                new Fix("Inline variable", false,
                        "b = 2\na = ${ if self.b > 1 { let <|>n = self.b; n } else { 1 } }\n",
                        "b = 2\na = ${ if self.b > 1 { self.b } else { 1 } }\n"),
                new Fix("Inline variable", false,
                        "b = 2\na = ${ match self.b { 1 => { let <|>n = 3; n }, _ => 1 } }\n",
                        "b = 2\na = ${ match self.b { 1 => { 3 }, _ => 1 } }\n"),
                new Fix("Inline variable", false, "a = ${ let <|>n = { let k = 1; k + 1 }; n }\n",
                        "a = ${ { let k = 1; k + 1 } }\n"),
                new Fix("Inline variable", false, "a = ${ let <|>n = if 1 < 2 { 1 } else { 2 }; n }\n",
                        "a = ${ if 1 < 2 { 1 } else { 2 } }\n"));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("a quick fix removes the message it is offered for, with every kind of line end")
    @MethodSource("fixes")
    void fix(@NotNull final Fix fix) {
        assertThat(fixes().count()).isGreaterThanOrEqualTo(MINIMUM_FIXES);
        for (final String end : List.of("\n", "\r\n")) {
            final String marked = (HEAD + fix.before()).replace("\n", end);
            final String text = marked.replace("<|>", "");
            try (LspTestClient client = start(text)) {
                final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
                final List<LspCodeAction> offered = actions(client, text, marked.indexOf("<|>"), "", shown);
                assertThat(offered).extracting(LspCodeAction::title).as(shown.toString()).contains(fix.title());
                final LspCodeAction action = offered.stream()
                        .filter(one -> one.title().equals(fix.title())).findFirst().orElseThrow();

                // a fix that writes a todo() names it for selection
                assertThat(action.kind()).matches(fix.after().contains("todo()") && !fix.before().contains("todo()")
                        ? "quickfix\\.xini\\.select\\.\\d+\\.6" : "quickfix");
                assertThat(Boolean.TRUE.equals(action.isPreferred())).isEqualTo(fix.preferred());
                assertThat(action.diagnostics()).isNotEmpty();
                final String changed = apply(text, action);
                assertThat(changed).isEqualTo((HEAD + fix.after()).replace("\n", end));
                client.change(URI, List.of(new LspContentChange(null, changed)));
                // a new declaration does not use its parameters yet, and a short example can hand back its variable
                assertThat(client.awaitDiagnostics(URI).diagnostics()).extracting(LspDiagnostic::message)
                        .allMatch(message -> fix.title().startsWith("Create ")
                                && message.startsWith("parameter `") && message.endsWith("` is never used")
                                || !fix.title().startsWith("Inline ") && message.startsWith("local variable `")
                                && message.endsWith("` is redundant"));
                assertThat(client.serverRequests()).noneMatch(sent -> sent.method().equals("workspace/applyEdit"));
            }
        }
    }

    /**
     * Lists the mistakes for which a change could be wrong.
     *
     * @return the file, with {@code <|>} at the mistake, and the title that is not offered
     */
    @NotNull
    static Stream<Arguments> refusals() {
        return Stream.concat(Stream.of("\"3\" <|>as int", "true <|>as int", "5s <|>as int", "!true <|>as string",
                        "-1 <|>as long", "self.n <|>as /* why */ long", "self.n /* why */ <|>as long",
                        "(self.n == 1) <|>as int", "self.n == 1 <|>as int", "self.n <|>as long + self.n",
                        "\"x\" + self.n <|>as int", "[1] <|>as int", "self.n <|>as Mode")
                .map(cast -> Arguments.of(HEAD + "n: int = 3\na = ${ " + cast + " }\n", "Convert with")),
                Stream.of(Arguments.of(HEAD + "open [s]\n<|>final a = ${ 1 }\n", "Remove 'final'"),
                Arguments.of(HEAD + "a = ${ let mut <|>n = 2; n = 3; 1 }\n", "Remove"),
                Arguments.of(HEAD + "a: long = ${ let <|>n: long = 5; n }\nb = ${ let unused = 1; 2 }\n", "Inline"),
                Arguments.of(HEAD + "a = ${ let mut <|>n = 2; n = 3; n }\nb = ${ let unused = 1; 2 }\n", "Inline"),
                Arguments.of(HEAD + "a = ${ let <|>n = 2; /* why */ n }\nb = ${ let unused = 1; 2 }\n", "Inline"),
                Arguments.of(HEAD + "a = ${ let mut <|>n = [1]; n = [2]; 1 }\n", "Remove"),
                Arguments.of(HEAD + "a = ${ let (<|>n, m) = (1, 2); m }\n", "Remove"),
                Arguments.of(HEAD + "script { fn one() -> int = 1; }\na = ${ let <|>n = one(); 1 }\n",
                        WHOLE_REMOVAL),
                Arguments.of(HEAD + "a = ${ let <|>n = todo(); 1 }\n", WHOLE_REMOVAL),
                Arguments.of(HEAD + "a = ${ let m = None; let <|>n: int? = m; 1 }\n", "Remove"),
                Arguments.of(HEAD + "a = ${ let m = None; let k = m; let <|>n: int? = k; 1 }\n", "Remove"),
                Arguments.of(HEAD + "a = ${ let (m, k) = (None, 1); let <|>n: int? = m; k }\n", "Remove"),
                Arguments.of(HEAD + "a = ${ for x in [] { let <|>n: int = x; } 1 }\n", "Remove"),
                Arguments.of(HEAD + "a = ${ match None { x => { let <|>n: int? = x; 1 } } }\n", "Remove"),
                Arguments.of(HEAD + "m: Map<string, int> = { a = 1 }\na = ${ let <|>n = self.m[\"b\"]; 1 }\n",
                        WHOLE_REMOVAL),
                Arguments.of(HEAD + "min: int = 0\na = ${ let <|>n = 10 / self.min; 1 }\n", WHOLE_REMOVAL),
                Arguments.of(HEAD + "a = ${ let m = 100000; let <|>n = m * m; m }\n", WHOLE_REMOVAL),
                Arguments.of(HEAD + "a = ${ let m = -1; let <|>n = 1 << m; m }\n", WHOLE_REMOVAL),
                Arguments.of(HEAD + "b: int = ${ 1 / self.z }\nz: int = 0\na = ${ let <|>n = root.b; 1 }\n",
                        WHOLE_REMOVAL),
                Arguments.of(HEAD + "script { fn <|>zaehlen(x: int) -> int = x; }\na = ${ zaelen(1) }\n",
                        "Remove unused function"),
                Arguments.of(HEAD + "script { const <|>LIMIT: int = 1; }\na = ${ LIMT }\n", "Remove unused constant"),
                Arguments.of(HEAD + "script { enum <|>Modus { An, Aus } }\na: Modu = An\n", "Remove unused enum"),
                Arguments.of(HEAD + "a = ${ let <|>zaehler = 1; zaeler }\n", "Remove"),
                Arguments.of(HEAD + "script { fn one(<|>n: int) -> int = 1; }\na = ${ one(1) }\n", "Remove"),
                Arguments.of(HEAD + "script { fn <|>one() -> int = 1; fn two() -> int = one(); }\na = 1\n",
                        "Remove unused function 'one'"),
                Arguments.of(HEAD + "script { struct <|>Box { w: int } fn two(b: Box) -> int = b.w; }\na = 1\n",
                        "Remove unused struct"),
                Arguments.of(HEAD + "script { fn <|>helper(x: int) -> int = x; }\na = helper(1)\n",
                        "Remove unused function"),
                Arguments.of(HEAD + "script { pub fn <|>one() -> int = 1; }\na = 1\n", "Remove unused function"),
                Arguments.of("#xini 1\n#module app.lib\n#scripts allow\nscript { pub fn <|>one() -> int = 1; }\n"
                        + "a = ${ let unused = 1; 2 }\n", "Remove unused function"),
                Arguments.of(HEAD + "pub unit <|>Health { hp = 1 }\na = 1\n", "Remove unused quantity"),
                Arguments.of(HEAD + "script {\n    fn <|>one() -> int = 1;\n    const = ;\n}\na = 1\n",
                        "Remove unused function"),
                Arguments.of("#xini 1\na = 1\n<|>#inlcude 'b.xini'\n", "Change to"),
                Arguments.of("#xini 1\n[s]\n<|>#defin Q 4\n", "Change to"),
                Arguments.of(HEAD + "a = ${ <|>null }\n", "Change to 'None'"),
                Arguments.of(HEAD + "a = ${ <|>val n = 1; n += 1; n }\n", "Declare variable with 'let'\n"),
                Arguments.of(HEAD + "a = ${ <|>val n = [1]; n[0] = 2; n }\n", "Declare variable with 'let'\n"),
                Arguments.of(HEAD + "a = ${ <|>var mut n = 1; n += 1; n }\n", "Declare variable with 'let mut'"),
                Arguments.of(HEAD + "a = ${ <|>var (x, y) = (1, 2); x + y }\n", "Declare variable with 'let mut'"),
                Arguments.of(HEAD + "a = ${ <|>var _ = 1; 2 }\n", "Declare variable with 'let mut'"),
                Arguments.of(HEAD + "open [s]\n[s.t]\n<|>final a = ${ 1 }\n", "Remove 'final'"),
                Arguments.of(HEAD + "<|>final open a = ${ 1 }\n", "Remove 'final'"),
                Arguments.of(HEAD + "script { fn helper(x: int) -> int = x; fn q() -> { <|>helper(1) } }\n",
                        "Add result type"),
                Arguments.of(HEAD + """
                        script {
                            const None: int = 5;
                            struct Box { width: int, height: int? }
                            fn width(b: Box) -> int = b.width;
                        }
                        a = ${ width(<|>Box { width: 3 }) + None }
                        """, "Add missing fields"),
                Arguments.of(HEAD + """
                        script {
                            const None: int = 5;
                            fn mode(m: int?) -> int = match <|>m { Some(x) => x };
                        }
                        a = ${ mode(1) + None }
                        """, "Add missing arms"),
                Arguments.of(HEAD + "#include 'b.xini'\noverride hook = ${ 2 }\n<|>override hoook = ${ 3 }\n",
                        "Change to"),
                Arguments.of(HEAD + "#include 'b.xini'\n<|>override hoook = ${ 3 }\noverride hook = ${ 2 }\n",
                        "Change to"),
                Arguments.of("// About it.\n<|>#xini 1\na = 1\n", "Add '#xini"),
                Arguments.of("\n<|>#xini 1.1\na = 1\n", "Add '#xini"),
                Arguments.of("<|>a = 1\n\n  #xini 1\n", "Add '#xini"),
                Arguments.of(HEAD + "a = 1\n<|>#end\n", "Change to"),
                Arguments.of(HEAD + "a = 1\n<|>#includes some notes\n", "Change to"),
                Arguments.of(HEAD + "a = 1\n<|>#include? some notes\n", "Change to"),
                Arguments.of(HEAD + "a = 1\n<|>#If you want\n", "Change to"),
                Arguments.of(HEAD + "a = 1\n<|>#els\n", "Change to"),
                Arguments.of(HEAD + "a = 1\n<|>#defin the word\n", "Change to"),
                Arguments.of(HEAD + "script {\n<|>#if DEBUG == 1\n    fn q() -> int = 1;\n#endif\n}\na = ${ q() }\n",
                        "script comments"),
                Arguments.of(HEAD + "<|>int port 80\n", "Write '='"),
                Arguments.of(HEAD + "text = \"a\\nb<|>\\q\"\n", "Write as raw string"),
                Arguments.of(HEAD + "a = ${ let n = 1; <|>n = \"x\"; n }\n", "Declare with"),
                Arguments.of(HEAD + "#include 'lib.xini'\nscript { use app.lib::<|>helper; }\na = helper(1)\n"
                                + "last = ${ let unused = 1; 2 }\n",
                        "Remove unused import")));
    }

    /**
     * Checks that a change which could be wrong is not offered.
     *
     * @param marked the file, with {@code <|>} at the mistake
     * @param title the start of the title, whose end is a line break
     */
    @ParameterizedTest(name = "[{index}] {1}: {0}")
    @DisplayName("a change that could be wrong is not offered")
    @MethodSource("refusals")
    void refused(@NotNull final String marked, @NotNull final String title) {
        final String text = marked.replace("<|>", "");
        try (LspTestClient client = start(text)) {
            client.awaitDiagnostics(URI);
            assertThat(actions(client, text, 0, text.length(), "", List.of())).extracting(LspCodeAction::title)
                    .noneMatch(offered -> (offered + "\n").startsWith(title));
        }
    }

    /**
     * Lists the mistakes that take a look at the whole file to repair.
     *
     * @return the title, the file with {@code <|>} at the mistake, and the file after the change
     */
    @NotNull
    static Stream<Fix> mistakes() {
        return Stream.of(
                new Fix("Create function 'cost'", false,
                        "script {\n    const N: int = 1;\n}\nn: int = 3\na: int = ${ <|>cost(self.n, N) }\n",
                        "script {\n    const N: int = 1;\n\n    fn cost(n: int, value: int) -> int = todo();\n}\n"
                                + "n: int = 3\na: int = ${ cost(self.n, N) }\n"),
                new Fix("Declare variable with 'let'", false,
                        "a = ${ <|>var n = 1; n }\n",
                        "a = ${ let n = 1; n }\n"),
                new Fix("Declare variable with 'let mut'", false,
                        "a = ${ <|>var n = 1; n += 1; n }\n",
                        "a = ${ let mut n = 1; n += 1; n }\n"),
                new Fix("Declare variable with 'let mut'", false,
                        "a = ${ <|>val n = 1; n += 1; n }\n",
                        "a = ${ let mut n = 1; n += 1; n }\n"),
                new Fix("Declare variable with 'let mut'", false,
                        "a = ${ <|>val n = [1]; n[0] = 2; n[0] }\n",
                        "a = ${ let mut n = [1]; n[0] = 2; n[0] }\n"),
                new Fix("Declare variable with 'let'", false,
                        "a = ${ <|>val n: int = 1; n }\n",
                        "a = ${ let n: int = 1; n }\n"),
                new Fix("Declare variable with 'let'", false,
                        "a = ${ <|>var mut n = 1; n += 1; n }\n",
                        "a = ${ let mut n = 1; n += 1; n }\n"),
                new Fix("Declare variable with 'let'", false,
                        "a = ${ <|>val mut n: int = 1; n = 2; n }\n",
                        "a = ${ let mut n: int = 1; n = 2; n }\n"),
                new Fix("Declare variable with 'let'", false,
                        "a = ${ <|>var (x, y) = (1, 2); x + y }\n",
                        "a = ${ let (x, y) = (1, 2); x + y }\n"),
                new Fix("Declare variable with 'let'", false,
                        "a = ${ <|>val (x, y): (int, int) = (1, 2); x + y }\n",
                        "a = ${ let (x, y): (int, int) = (1, 2); x + y }\n"),
                new Fix("Declare variable with 'let'", false,
                        "a = ${ <|>var _ = 1; 2 }\n",
                        "a = ${ let _ = 1; 2 }\n"),
                new Fix("Declare variable with 'let'", false,
                        "script {\n    fn cost(count: int) -> int {\n        <|>var price = 4;\n"
                                + "        price * count\n    }\n}\na = ${ cost(2) }\n",
                        "script {\n    fn cost(count: int) -> int {\n        let price = 4;\n"
                                + "        price * count\n    }\n}\na = ${ cost(2) }\n"),
                new Fix("Change to 'None'", false,
                        "script { fn q() -> int? { let n: int? = <|>null; n } }\na: int? = ${ q() }\n",
                        "script { fn q() -> int? { let n: int? = None; n } }\na: int? = ${ q() }\n"),
                new Fix("Change to 'fn'", false,
                        "script { <|>function q() -> int { 1 } }\na = ${ q() }\n",
                        "script { fn q() -> int { 1 } }\na = ${ q() }\n"),
                new Fix("Change to 'else if'", false,
                        "a = ${ if self.n > 2 { 1 } <|>elif self.n > 1 { 2 } else { 3 } }\nn: int = 1\n",
                        "a = ${ if self.n > 2 { 1 } else if self.n > 1 { 2 } else { 3 } }\nn: int = 1\n"),
                new Fix("Change to 'match'", false,
                        "a = ${ <|>switch self.n { 1 => 2, _ => 3 } }\nn: int = 1\n",
                        "a = ${ match self.n { 1 => 2, _ => 3 } }\nn: int = 1\n"),
                new Fix("Change to 'i16'", false,
                        "a = ${ let n: <|>short = 1; n }\n",
                        "a = ${ let n: i16 = 1; n }\n"),
                new Fix("Declare variable with 'let'", false,
                        "script { fn q() -> int { <|>const n = 1; n } }\na = ${ q() }\n",
                        "script { fn q() -> int { let n = 1; n } }\na = ${ q() }\n"),
                new Fix("Change to 'Mode::Fast'", false,
                        "script { enum Mode { Fast, Slow } fn q() -> Mode = <|>Fast; }\na = ${ q() == Mode::Fast }\n",
                        "script { enum Mode { Fast, Slow } fn q() -> Mode = Mode::Fast; }\n"
                                + "a = ${ q() == Mode::Fast }\n"),
                new Fix("Change to 'Mode::Slow'", false,
                        "script { enum Mode { Fast, Slow }\n"
                                + "    fn q(m: Mode) -> int = match m { Mode::Fast => 1, <|>Slow => 2 }; }\n"
                                + "a = ${ q(Mode::Fast) }\n",
                        "script { enum Mode { Fast, Slow }\n"
                                + "    fn q(m: Mode) -> int = match m { Mode::Fast => 1, Mode::Slow => 2 }; }\n"
                                + "a = ${ q(Mode::Fast) }\n"),
                new Fix("Convert 'n' to 'double'", false,
                        "script { fn q(n: int) -> double = <|>n * 1.5; }\na = ${ q(2) }\n",
                        "script { fn q(n: int) -> double = n.to<double>() * 1.5; }\na = ${ q(2) }\n"),
                new Fix("Convert 'n + 1' to 'long'", false,
                        "script { fn q(n: int, m: long) -> boolean = <|>m > n + 1; }\na = ${ q(2, 3L) }\n",
                        "script { fn q(n: int, m: long) -> boolean = m > (n + 1).to<long>(); }\na = ${ q(2, 3L) }\n"),
                new Fix("Write value into the text", false,
                        "script { fn q(n: int) -> string = <|>\"n: \" + n; }\na = ${ q(2) }\n",
                        "script { fn q(n: int) -> string = \"n: \\{n}\"; }\na = ${ q(2) }\n"),
                new Fix("Write value into the text", false,
                        "a = ${ <|>self.b * 2 + \" pieces\" }\nb: int = 3\n",
                        "a = ${ \"\\{self.b * 2} pieces\" }\nb: int = 3\n"),
                new Fix("Write value into the text", false,
                        "a = ${ <|>\"n: \" + self.n + self.m }\nn: int = 1\nm: int = 2\n",
                        "a = ${ \"n: \\{self.n}\\{self.m}\" }\nn: int = 1\nm: int = 2\n"),
                new Fix("Write value into the text", false,
                        "a = ${ <|>\"n: \" + self.n + \" of \" + self.m + \".\" }\nn: int = 1\nm: int = 2\n",
                        "a = ${ \"n: \\{self.n} of \\{self.m}.\" }\nn: int = 1\nm: int = 2\n"),
                new Fix("Write value into the text", false,
                        "a = ${ <|>self.n + 1 + \" of \" + self.m }\nn: int = 1\nm: int = 2\n",
                        "a = ${ \"\\{self.n + 1} of \\{self.m}\" }\nn: int = 1\nm: int = 2\n"),
                new Fix("Write value into the text", false,
                        "a = ${ <|>\"Hi \" + self.s + self.n * 2 }\ns: string = \"x\"\nn: int = 1\n",
                        "a = ${ \"Hi \\{self.s}\\{self.n * 2}\" }\ns: string = \"x\"\nn: int = 1\n"),
                new Fix("Write 3 comment lines with '#'", false,
                        "port = 1\n// one\n  <|>//two\n//\nhost = 2\n",
                        "port = 1\n# one\n  # two\n#\nhost = 2\n"),
                new Fix("Write comment with '#'", false,
                        "<|>// how many\nport = 1\n",
                        "# how many\nport = 1\n"),
                new Fix("Write comment with '#'", false,
                        "port = 1\n  <|>//define later = 5\n",
                        "port = 1\n  # define later = 5\n"),
                new Fix("Change type to 'long'", false,
                        "port: int = <|>3000000000\n",
                        "port: long = 3000000000\n"),
                new Fix("Change type to 'long'", false,
                        "port: int = <|>5L\n",
                        "port: long = 5L\n"),
                new Fix("Change type to 'long'", false,
                        "a = ${ let n: int = <|>3000000000; n }\n",
                        "a = ${ let n: long = 3000000000; n }\n"),
                new Fix("Create constant 'LIMIT'", false,
                        "script {\n    fn q() -> int = <|>LIMIT;\n}\na = ${ q() }\n",
                        "script {\n    const LIMIT: int = todo();\n    fn q() -> int = LIMIT;\n}\na = ${ q() }\n"),
                new Fix("Create local variable 'sum'", false,
                        "script {\n    fn q() -> int {\n        <|>sum\n    }\n}\na = ${ q() }\n",
                        "script {\n    fn q() -> int {\n        let sum: int = todo();\n        sum\n    }\n}\n"
                                + "a = ${ q() }\n"),
                new Fix("Create local variable 'asdasd'", false,
                        "script {\n    fn q() {\n        <|>asdasd\n    }\n}\na = ${ q(); 1 }\n",
                        "script {\n    fn q() {\n        let asdasd = todo();\n"
                                + "        asdasd;\n    }\n}\na = ${ q(); 1 }\n"),
                new Fix("Create local variable 'n'", false, "a = ${ <|>n = 2; n }\n", "a = ${ let n = 2; n }\n"),
                new Fix("Create local variable 'n'", false, "a = ${ <|>n = 2; n = 3; n }\n",
                        "a = ${ let mut n = 2; n = 3; n }\n"),
                new Fix("Create local variable 'n'", false, "a = ${ <|>n += 2; n }\n",
                        "a = ${ let mut n: int = todo(); n += 2; n }\n"),
                new Fix("Create local variable 'sum'", false,
                        "script {\n    fn q() -> int {\n        /* one\n        two */ // three\n        <|>sum\n"
                                + "    }\n}\na = ${ q() }\n",
                        "script {\n    fn q() -> int {\n        let sum: int = todo();\n        /* one\n"
                                + "        two */ // three\n        sum\n    }\n}\na = ${ q() }\n"),
                new Fix("Create local variable 'sum'", false,
                        "script {\n    fn q() -> int { /* one\n        two */ // three\n        <|>sum\n    }\n}\n"
                                + "a = ${ q() }\n",
                        "script {\n    fn q() -> int { /* one\n        two */ // three\n"
                                + "        let sum: int = todo();\n        sum\n    }\n}\na = ${ q() }\n"),
                new Fix("Create constant 'asdasd'", false,
                        "script {\n    fn q() -> int = <|>asdasd;\n}\na = ${ q() }\n",
                        "script {\n    const asdasd: int = todo();\n    fn q() -> int = asdasd;\n}\na = ${ q() }\n"),
                new Fix("Create key 'asdasd'", false, "[s]\n; the sum\na: string = ${ <|>asdasd }\n",
                        "[s]\nasdasd: string = ${ todo() }\n; the sum\na: string = ${ self.asdasd }\n"),
                new Fix("Create key 'asdasd'", false, "secret a: string = ${ <|>asdasd }\n",
                        "secret asdasd: string = ${ todo() }\nsecret a: string = ${ self.asdasd }\n"),
                new Fix("Create key 'asdasd'", false, "secret [s]\na: string = ${ <|>asdasd }\n",
                        "secret [s]\nasdasd: string = ${ todo() }\na: string = ${ self.asdasd }\n"),
                new Fix("Create local variable 'sum'", false, """
                        script {
                            fn g(x: int) -> int {
                                <|>sum = sum + x;
                                sum
                            }
                        }
                        a = ${ g(1) }
                        """, """
                        script {
                            fn g(x: int) -> int {
                                let mut sum: int = todo();
                                sum = sum + x;
                                sum
                            }
                        }
                        a = ${ g(1) }
                        """),
                new Fix("Create function 'asdasd'", false,
                        "script {\n    fn q() -> int = <|>asdasd;\n}\na = ${ q() }\n",
                        "script {\n    fn q() -> int = asdasd();\n\n    fn asdasd() -> int = todo();\n}\n"
                                + "a = ${ q() }\n"),
                new Fix("Create parameter 'by'", false,
                        "script {\n    fn q(n: int) -> int = if n > 9 { n } else { q(n * <|>by) };\n}\n"
                                + "a: int = ${ q(1) }\n",
                        "script {\n    fn q(n: int, by: int) -> int = if n > 9 { n } else { q(n * by, by) };\n}\n"
                                + "a: int = ${ q(1, todo()) }\n"),
                new Fix("Create variant 'Slow' in 'M'", false,
                        "script {\n    enum M {\n        Fast\n    }\n}\na: int = ${ let m = M::<|>Slow; "
                                + "if m == M::Fast { 1 } else { 2 } }\n",
                        "script {\n    enum M {\n        Fast,\n        Slow\n    }\n}\na: int = ${ let m = M::Slow; "
                                + "if m == M::Fast { 1 } else { 2 } }\n"),
                new Fix("Create field 'h' in 'P'", false,
                        "script { struct P { w: int } }\na: int = ${ let p = P { w: 1 }; p.<|>h + p.w }\n",
                        "script { struct P { w: int, h: int } }\n"
                                + "a: int = ${ let p = P { w: 1, h: todo() }; p.h + p.w }\n"),
                new Fix("Create method 'area' in 'P'", false,
                        "script {\n    struct P { w: int }\n}\na: int = ${ P { w: 1 }.<|>area(2) }\n",
                        "script {\n    struct P { w: int }\n\n"
                                + "    impl P { fn area(self, value: int) -> int = todo(); }\n}\n"
                                + "a: int = ${ P { w: 1 }.area(2) }\n"),
                new Fix("Create function 'cost'", false, 
                        "script { fn q() -> int = <|>cost(None, 1, [], [[2]]); }\na = ${ q() }\n",
                        "script { fn q() -> int = cost(None, 1, [], [[2]]); "
                                + "fn cost(value: int?, value2: int, value3: List<int>, value4: List<List<int>>) -> int"
                                + " = todo(); }\na = ${ q() }\n"),
                new Fix("Create struct 'Tee'", false,
                        "script { fn q(l: List<int>) -> int { let t = <|>Tee { a: \"x\", l, c: None }; t.l[0] } }\n"
                                + "a = ${ q([1]) }\n",
                        "script { fn q(l: List<int>) -> int { let t = Tee { a: \"x\", l, c: None }; t.l[0] } "
                                + "struct Tee { a: string, l: List<int>, c: int? } }\na = ${ q([1]) }\n"),
                new Fix("Create field 'c' in 'T'", false,
                        "script { struct T { a: int } fn q(t: T) -> int = match t { T { a } => a + t.<|>c }; }\n"
                                + "script { fn g() -> int = q(T { a: 1 }); }\na = ${ g() }\n",
                        "script { struct T { a: int, c: int } fn q(t: T) -> int = "
                                + "match t { T { a, c: _ } => a + t.c }; }\n"
                                + "script { fn g() -> int = q(T { a: 1, c: todo() }); }\na = ${ g() }\n"),
                new Fix("Create field 'c' in 'T'", false,
                        "script { struct T { a: int } fn q(t: T) -> int { let T { a, .. } = t; a + t.<|>c } }\n"
                                + "script { fn g() -> int = q(T { a: 1 }); }\na = ${ g() }\n",
                        "script { struct T { a: int, c: int } fn q(t: T) -> int { let T { a, .. } = t; a + t.c } }\n"
                                + "script { fn g() -> int = q(T { a: 1, c: todo() }); }\na = ${ g() }\n"),
                new Fix("Create quantity type 'Hp'", false,
                        "; the players\n[s]\nb = 1\nscript { fn q(h: <|>Hp) -> int = 1; }\na = ${ q(1hp) }\n",
                        "unit Hp { hp = 1 }\n\n; the players\n[s]\nb = 1\nscript { fn q(h: Hp) -> int = 1; }\n"
                                + "a = ${ q(1hp) }\n"),
                new Fix("Create quantity type 'Health'", false,
                        "script {\n    const F: <|>Health = 1hp;\n}\na: Health = ${ F }\n",
                        "unit Health { hp = 1 }\n\nscript {\n    const F: Health = 1hp;\n}\na: Health = ${ F }\n"),
                new Fix("Change to 'None'", true, "a: int? = ${ <|>nil }\n", "a: int? = ${ None }\n"),
                new Fix("Create struct 'Zone'", false,
                        "script {\n    fn q(z: <|>Zone?) -> int = 1;\n}\na = ${ q(None) }\n",
                        "script {\n    fn q(z: Zone?) -> int = 1;\n\n    struct Zone { }\n}\na = ${ q(None) }\n"),
                new Fix("Create enum 'Mode' with 'Fast'", false,
                        "script {\n    fn q() -> int = 1;\n}\nm: <|>Mode = Fast\na = ${ q() }\n",
                        "script {\n    fn q() -> int = 1;\n\n    enum Mode { Fast }\n}\n"
                                + "m: Mode = Fast\na = ${ q() }\n"),
                new Fix("Create local variable 'total'", false, """
                        script {
                            fn g(n: int) -> int {
                                if n > 1 { <|>total = 5; } else { total = 6; }
                                total
                            }
                        }
                        a = ${ g(1) }
                        """, """
                        script {
                            fn g(n: int) -> int {
                                let mut total: int = todo();
                                if n > 1 { total = 5; } else { total = 6; }
                                total
                            }
                        }
                        a = ${ g(1) }
                        """),
                new Fix("Create local variable 'total'", false, """
                        script {
                            fn g(n: int) -> int {
                                if n > 1 { total = 5; } else { total = 6; }
                                <|>total
                            }
                        }
                        a = ${ g(1) }
                        """, """
                        script {
                            fn g(n: int) -> int {
                                let mut total: int = todo();
                                if n > 1 { total = 5; } else { total = 6; }
                                total
                            }
                        }
                        a = ${ g(1) }
                        """),
                new Fix("Create local variable 'sum'", false, """
                        script {
                            fn g(l: List<int>) -> int {
                                for x in l {
                                    <|>sum += x;
                                }
                                sum
                            }
                        }
                        a = ${ g([1]) }
                        """, """
                        script {
                            fn g(l: List<int>) -> int {
                                let mut sum: int = todo();
                                for x in l {
                                    sum += x;
                                }
                                sum
                            }
                        }
                        a = ${ g([1]) }
                        """),
                new Fix("Create local variable 'sum'", false, """
                        script {
                            fn g(l: List<int>) -> int {
                                for x in l {
                                    <|>sum = sum + x;
                                }
                                sum
                            }
                        }
                        a = ${ g([1]) }
                        """, """
                        script {
                            fn g(l: List<int>) -> int {
                                let mut sum: int = todo();
                                for x in l {
                                    sum = sum + x;
                                }
                                sum
                            }
                        }
                        a = ${ g([1]) }
                        """),
                new Fix("Create local variable 'total'", false, """
                        script {
                            fn g(n: int) -> int {
                                if n > 1 { <|>total } else { total + 1 }
                            }
                        }
                        a = ${ g(1) }
                        """, """
                        script {
                            fn g(n: int) -> int {
                                let total: int = todo();
                                if n > 1 { total } else { total + 1 }
                            }
                        }
                        a = ${ g(1) }
                        """),
                new Fix("Create variant 'Lazy' in 'M'", false, """
                        script {
                            enum M {
                                Fast, // the fast one
                                Slow // the slow one
                            }
                        }
                        a = ${ M::<|>Lazy == M::Slow }
                        """, """
                        script {
                            enum M {
                                Fast, // the fast one
                                Slow, // the slow one
                                Lazy
                            }
                        }
                        a = ${ M::Lazy == M::Slow }
                        """),
                new Fix("Create variant 'Lazy' in 'M'", false, """
                        script {
                            enum M {
                                Fast, // the fast one
                                Slow, // the slow one
                            }
                        }
                        a = ${ M::<|>Lazy == M::Slow }
                        """, """
                        script {
                            enum M {
                                Fast, // the fast one
                                Slow, // the slow one
                                Lazy,
                            }
                        }
                        a = ${ M::Lazy == M::Slow }
                        """),
                new Fix("Create variant 'Lazy' in 'M'", false, """
                        script { enum M { Slow /* the /* slow */ one */ } }
                        a = ${ M::<|>Lazy == M::Slow }
                        """, """
                        script { enum M { Slow, /* the /* slow */ one */ Lazy } }
                        a = ${ M::Lazy == M::Slow }
                        """),
                new Fix("Create field 'width' in 'B'", false, """
                        script {
                            struct B { // the box
                            }
                        }
                        a: int = ${ B { }.<|>width }
                        """, """
                        script {
                            struct B { // the box
                                width: int
                            }
                        }
                        a: int = ${ B { width: todo() }.width }
                        """),
                new Fix("Create field 'width' in 'B'", false, """
                        script {
                            struct B {
                                a: int // the a
                            }
                            fn f(b: B) -> int = b.<|>width;
                        }
                        b: int = ${ f(B {
                            a: 1 // one
                        }) }
                        """, """
                        script {
                            struct B {
                                a: int, // the a
                                width: int
                            }
                            fn f(b: B) -> int = b.width;
                        }
                        b: int = ${ f(B {
                            a: 1, // one
                            width: todo()
                        }) }
                        """),
                new Fix("Create parameter 'width'", false, """
                        script {
                            fn f(
                                a: int // the a
                            ) -> int { a + <|>width }
                        }
                        b: int = ${ f(
                            1 // one
                        ) }
                        """, """
                        script {
                            fn f(
                                a: int, // the a
                                width: int
                            ) -> int { a + width }
                        }
                        b: int = ${ f(
                            1, // one
                            todo()
                        ) }
                        """),
                new Fix("Add missing argument as 'todo()'", false, """
                        script { fn f(a: int, b: int) -> int = a + b; }
                        b: int = ${ f<|>(
                            1 // one
                        ) }
                        """, """
                        script { fn f(a: int, b: int) -> int = a + b; }
                        b: int = ${ f(
                            1, // one
                            todo()
                        ) }
                        """),
                new Fix("Create enum 'B' with 'Y'", false, """
                        script { enum A { X } // the a
                        }
                        b = ${ <|>B::Y == B::Y }
                        c = ${ A::X == A::X }
                        """, """
                        script { enum A { X } // the a
                            enum B { Y }
                        }
                        b = ${ B::Y == B::Y }
                        c = ${ A::X == A::X }
                        """),
                new Fix("Create enum 'Zone' with 'Fast'", false, "z: <|>Zone? = Fast\n",
                        "\nscript {\n    enum Zone { Fast }\n}\n\nz: Zone? = Fast\n"),
                new Fix("Create quantity type 'Zone'", false,
                        "; how far\nz: <|>Zone = 5km\n", "unit Zone { km = 1 }\n\n; how far\nz: Zone = 5km\n"),
                new Fix("Create struct 'Zone'", false, "z: <|>Zone = ${ todo() }\n",
                        "\nscript {\n    struct Zone { }\n}\n\nz: Zone = ${ todo() }\n"),
                new Fix("Change to 'app.lib::Shade'", true, "#include 'lib.xini'\nz: <|>Shade = Dark\n",
                        "#include 'lib.xini'\nz: app.lib::Shade = Dark\n"),
                new Fix("Change to 'Zone'", false, "script { enum Zone { Fast } }\nz: <|>Zon = Fast\n",
                        "script { enum Zone { Fast } }\nz: Zone = Fast\n"),
                new Fix("Change to 'Zone'", false, "unit Zone { km = 1 }\nz: List<<|>zone> = [5km]\n",
                        "unit Zone { km = 1 }\nz: List<Zone> = [5km]\n"),
                new Fix("Change type to 'int'", false, "z: <|>Zone = 1\n", "z: int = 1\n"),
                new Fix("Change type to 'Map<string, int>'", false, "z: <|>Zone = { a = 1 }\n",
                        "z: Map<string, int> = { a = 1 }\n"),
                new Fix("Change type to 'duration'", false, "z: <|>Zone = 5s\n", "z: duration = 5s\n"),
                new Fix("Change type to 'long'", false, "z: <|>Zone = ${ 1L + 2L }\n",
                        "z: long = ${ 1L + 2L }\n"),
                new Fix("Change to 'Zed { a: 1, b: todo() }'", false,
                        "script { struct Zed { a: int, b: string } }\na: int = ${ let z = Zed::<|>new(1); z.a }\n",
                        "script { struct Zed { a: int, b: string } }\n"
                                + "a: int = ${ let z = Zed { a: 1, b: todo() }; z.a }\n"),
                new Fix("Create variant 'Slow' in 'M' and the missing arms", false,
                        "script {\n    enum M { Fast }\n    fn q(m: M) -> int {\n        match m {\n"
                                + "            M::Fast => 1,\n        }\n    }\n}\na: int = ${ q(M::<|>Slow) }\n",
                        "script {\n    enum M { Fast, Slow }\n    fn q(m: M) -> int {\n        match m {\n"
                                + "            M::Fast => 1,\n            M::Slow => todo(),\n        }\n    }\n}\n"
                                + "a: int = ${ q(M::Slow) }\n"),
                new Fix("Create variant 'Slow' in 'M'", false,
                        "script { enum M { Fast } }\na: int = ${ match M::Fast { M::Fast => 1, M::<|>Slow => 2 } }\n",
                        "script { enum M { Fast, Slow } }\n"
                                + "a: int = ${ match M::Fast { M::Fast => 1, M::Slow => 2 } }\n"),
                new Fix("Create function 'half'", false,
                        "script {\n    fn q(s: string) -> int = s.<|>half(2);\n}\na = ${ q(\"x\") }\n",
                        "script {\n    fn q(s: string) -> int = half(s, 2);\n\n"
                                + "    fn half(s: string, value: int) -> int = todo();\n}\na = ${ q(\"x\") }\n"),
                new Fix("Create function 'twice'", false,
                        "script {\n    fn q(n: int) -> int = (n + 1).<|>twice();\n}\na = ${ q(1) }\n",
                        "script {\n    fn q(n: int) -> int = twice(n + 1);\n\n"
                                + "    fn twice(value: int) -> int = todo();\n}\na = ${ q(1) }\n"),
                new Fix("Create function 'times'", false,
                        "script {\n    fn q(n: int) -> int = (n + 1).<|>times(2);\n}\na = ${ q(1) }\n",
                        "script {\n    fn q(n: int) -> int = times(n + 1, 2);\n\n"
                                + "    fn times(value: int, value2: int) -> int = todo();\n}\na = ${ q(1) }\n"),
                new Fix("Create local variable 'extra'", false,
                        "script {\n    fn q(n: int) -> int {\n        let k = n;\n\n        // The sum.\n"
                                + "        /* It is\n\n           wide. */\n        k + <|>extra\n    }\n}\n"
                                + "a = ${ q(1) }\n",
                        "script {\n    fn q(n: int) -> int {\n        let k = n;\n\n"
                                + "        let extra: int = todo();\n        // The sum.\n"
                                + "        /* It is\n\n           wide. */\n        k + extra\n    }\n}\n"
                                + "a = ${ q(1) }\n"),
                new Fix("Create local variable 'extra'", false,
                        "script {\n    fn q(n: int) -> int { // the sum\n        // of others\n\n"
                                + "        n + <|>extra\n    }\n}\na = ${ q(1) }\n",
                        "script {\n    fn q(n: int) -> int { // the sum\n        // of others\n\n"
                                + "        let extra: int = todo();\n        n + extra\n    }\n}\n"
                                + "a = ${ q(1) }\n"),
                new Fix("Create local variable 'extra'", false,
                        "script {\n    fn q(n: int) -> int { // the sum\n"
                                + "        // of others\n        n + <|>extra\n    }\n}\na = ${ q(1) }\n",
                        "script {\n    fn q(n: int) -> int { // the sum\n"
                                + "        // of others\n        let extra: int = todo();\n"
                                + "        n + extra\n    }\n}\n"
                                + "a = ${ q(1) }\n"),
                new Fix("Create local variable 'extra'", false,
                        "script {\n    fn q(n: int) -> int {\n        let k = n; // one\n"
                                + "                   // and more\n        n + k + <|>extra\n    }\n}\na = ${ q(1) }\n",
                        "script {\n    fn q(n: int) -> int {\n        let k = n; // one\n"
                                + "                   // and more\n        let extra: int = todo();\n"
                                + "        n + k + extra\n    }\n}\n"
                                + "a = ${ q(1) }\n"),
                new Fix("Create local variable 'extra'", false,
                        "script {\n    fn q(n: int) -> int {\n        let k = n; // one\n"
                                + "        // The sum.\n        n + k + <|>extra\n    }\n}\na = ${ q(1) }\n",
                        "script {\n    fn q(n: int) -> int {\n        let k = n; // one\n"
                                + "        let extra: int = todo();\n        // The sum.\n"
                                + "        n + k + extra\n    }\n}\n"
                                + "a = ${ q(1) }\n"),
                new Fix("Change to 's'", false, "t: duration = ${ <|>5sec }\n", "t: duration = ${ 5s }\n"),
                new Fix("Move unit out of the script", false,
                        "script {\n    <|>unit Health { hp = 1 }\n    fn q() -> int = 1;\n}\na = ${ q() }\n"
                                + "h: Health = 3hp\n",
                        "unit Health { hp = 1 }\n\nscript {\n    fn q() -> int = 1;\n}\na = ${ q() }\n"
                                + "h: Health = 3hp\n"),
                new Fix("Add missing argument as 'todo()'", false,
                        "script { fn q(n: int, m: int) -> int = n + m; }\na: int = ${ <|>q(1) }\n",
                        "script { fn q(n: int, m: int) -> int = n + m; }\na: int = ${ q(1, todo()) }\n"),
                new Fix("Remove last argument", false,
                        "script { fn q(n: int) -> int = n; }\na = ${ <|>q(1, 2) }\n",
                        "script { fn q(n: int) -> int = n; }\na = ${ q(1) }\n"),
                new Fix("Change type to 'string'", false, "a = ${ let n: int = <|>\"x\"; n }\n",
                        "a = ${ let n: string = \"x\"; n }\n"),
                new Fix("Change type to 'string'", false, "port: int = <|>\"many\"\n", "port: string = \"many\"\n"),
                new Fix("Change type to 'string'", false, "port: int = <|>many\n", "port: string = many\n"),
                new Fix("Change type to 'double'", false, "size: int = <|>1.5\n", "size: double = 1.5\n"),
                new Fix("Change type to 'boolean'", false, "loud: int = <|>true\n", "loud: boolean = true\n"),
                new Fix("Change type to 'string'", false, "loud: bool = <|>\"ja\"\n", "loud: string = \"ja\"\n"),
                new Fix("Change type to 'long'", false, "size: i32 = <|>3000000000\n", "size: long = 3000000000\n"),
                new Fix("Change to 'true'", false, "loud: bool = <|>\"true\"\n", "loud: bool = true\n"),
                new Fix("Change to '80'", false, "port: i32 = <|>\"80\"\n", "port: i32 = 80\n"),
                new Fix("Remove arm that never runs", false,
                        "a = ${ match 1 { 1 => 2, _ => 3, <|>4 => 5 } }\n", "a = ${ match 1 { 1 => 2, _ => 3 } }\n"),
                new Fix("Remove second 'port'", false, "port = 1\n<|>port = 2\nb = 3\n", "port = 1\nb = 3\n"),
                new Fix("Change to '5s'", false, "timeout: duration = <|>5\n", "timeout: duration = 5s\n"),
                new Fix("Change to 'float'", false,
                        "script { fn q(x: <|>Float) -> float = x; }\na = ${ q(1.5f) }\n",
                        "script { fn q(x: float) -> float = x; }\na = ${ q(1.5f) }\n"),
                new Fix("Remove second 'port'", false,
                        "secret port: int = 1\nsecret <|>port: int = 2\n", "secret port: int = 1\n"),
                new Fix("Remove second 'b'", false,
                        "m: Map<string, int> = { b = 1, <|>b = 2 }\n", "m: Map<string, int> = { b = 1 }\n"),
                new Fix("Remove second 'a.b'", false, "a.b = 1\n<|>a.b = 2\n", "a.b = 1\n"),
                new Fix("Remove second 'half'", false,
                        "fn half(n: int) -> int = n\n<|>fn half(n: int) -> int = n / 2\n",
                        "fn half(n: int) -> int = n\n"),
                new Fix("Create function 'check'", false,
                        "script {\n    fn q(n: int) -> int { <|>check(n); n }\n}\na = ${ q(-4) }\n",
                        "script {\n    fn q(n: int) -> int { check(n); n }\n\n    fn check(n: int) { todo(); }\n}\n"
                                + "a = ${ q(-4) }\n"),
                new Fix("Remove arm that never runs", false,
                        "a = ${ match 1 { 1 => 2, <|>1 => 3, _ => 4 } }\n", "a = ${ match 1 { 1 => 2, _ => 4 } }\n"),
                new Fix("Remove arm that never runs", false,
                        "a = ${\n    match 1 {\n        1 => 2,\n        <|>1 => 3,\n        _ => 4,\n    }\n}\n",
                        "a = ${\n    match 1 {\n        1 => 2,\n        _ => 4,\n    }\n}\n"),
                new Fix("Remove arm that never runs", false,
                        "a = ${\n    match 1 {\n        _ => 3,\n        <|>4 => 5,\n    }\n}\n",
                        "a = ${\n    match 1 {\n        _ => 3,\n    }\n}\n"),
                new Fix("Remove arm that never runs", false,
                        "a = ${\n    match 1 {\n        _ => 3,\n        <|>4 => 5\n    }\n}\n",
                        "a = ${\n    match 1 {\n        _ => 3,\n    }\n}\n"),
                new Fix("Change to 'string'", false,
                        "script { fn q(n: <|>String?) -> string? = n; }\na = ${ q(None) }\n",
                        "script { fn q(n: string?) -> string? = n; }\na = ${ q(None) }\n"),
                new Fix("Change to 'int'", false,
                        "script { fn q(n: <|>Integer?) -> int? = n; }\na = ${ q(None) }\n",
                        "script { fn q(n: int?) -> int? = n; }\na = ${ q(None) }\n"),
                new Fix("Move unit out of the script", false,
                        "script {\n    fn q() -> int = 1;\n\n    // About it.\n    /// More.\n    <|>unit Health {\n"
                                + "        hp = 1,\n        big = 20\n    } // Points.\n}\n"
                                + "a = ${ q() }\nh: Health = 3hp\n",
                        "# About it.\n# More.\n# Points.\nunit Health {\n    hp = 1,\n    big = 20\n}\n\n"
                                + "script {\n    fn q() -> int = 1;\n}\na = ${ q() }\nh: Health = 3hp\n"),
                new Fix("Move unit out of the script", false,
                        "#module app.own\nscript {\n    /// More.\n    pub <|>unit Health { hp = 1 }\n"
                                + "    fn q() -> int = 1;\n}\na = ${ q() }\nh: Health = 3hp\n",
                        "#module app.own\n# More.\npub unit Health { hp = 1 }\n\n"
                                + "script {\n    fn q() -> int = 1;\n}\na = ${ q() }\nh: Health = 3hp\n"),
                new Fix("Change to 'self.port'", false,
                        "port = 1\ndeprecated(\"Replaced by `port`.\") old = 2\na = ${ self.<|>old }\n",
                        "port = 1\ndeprecated(\"Replaced by `port`.\") old = 2\na = ${ self.port }\n"),
                new Fix("Change type to 'double'", false,
                        "base: double = 1.5\nprice: decimal = ${ <|>self.base }\n",
                        "base: double = 1.5\nprice: double = ${ self.base }\n"),
                new Fix("Change type of 'base' to 'decimal'", false,
                        "base: double = 1.5\nprice: decimal = ${ <|>self.base }\n",
                        "base: decimal = 1.5\nprice: decimal = ${ self.base }\n"),
                new Fix("Change to 'self.port'", false,
                        "port = 1\ndeprecated(\"use `port`\") old = 2\na = ${ self.<|>old }\n",
                        "port = 1\ndeprecated(\"use `port`\") old = 2\na = ${ self.port }\n"),
                new Fix("Add value and remove 'required'", false, "required <|>port: int\n",
                        "port: int = ${ todo() }\n"),
                new Fix("Add value and remove 'required'", false,
                        "[s]\n; the port\n  required <|>port: int ; of the server\nx = 1\n",
                        "[s]\n; the port\n  port: int = ${ todo() } ; of the server\nx = 1\n"),
                new Fix("Add value and remove 'required'", false, "secret  required <|>port: string",
                        "secret  port: string = ${ todo() }"),
                new Fix("Change to '5'", false, "port: int = <|>\"5\"\n",
                        "port: int = 5\n"),
                new Fix("Change to '-5'", false, "port: long = <|>'-5' ; low\n",
                        "port: long = -5 ; low\n"),
                new Fix("Change to '5.5'", false, "port: decimal = <|>\"5.5\"\n",
                        "port: decimal = 5.5\n"),
                new Fix("Change to 'true'", false, "on: boolean = <|>\"true\"\n",
                        "on: boolean = true\n"),
                new Fix("Change to '5s'", false, "wait: duration = <|>\"5s\"\n",
                        "wait: duration = 5s\n"),
                new Fix("Change to '5'", false, "port: int = <|>5.0\n",
                        "port: int = 5\n"),
                new Fix("Change to '5'", false, "port: long = ${ let n: long = <|>\"5\"; n }\n",
                        "port: long = ${ let n: long = 5; n }\n"),
                new Fix("Change to '5'", false, "port: int = ${ let n: int = <|>5.0; n }\n",
                        "port: int = ${ let n: int = 5; n }\n"),
                new Fix("Change to '5s'", false,
                        "script { fn f(n: duration) -> duration = n; }\na = ${ f(<|>\"5s\") }\n",
                        "script { fn f(n: duration) -> duration = n; }\na = ${ f(5s) }\n"));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("a mistake that takes a look at the whole file has a change that removes it")
    @MethodSource("mistakes")
    void mistake(@NotNull final Fix fix) {
        this.fix(fix);
    }

    /**
     * Lists what is offered for a name that does not exist, in the order of the editor.
     *
     * @return the file, with {@code <|>} at the name, and the titles behind {@code Create }
     */
    @NotNull
    static Stream<Arguments> unknownNames() {
        return Stream.of(
                Arguments.of("script { fn q() { <|>asdasd } }", List.of("local variable 'asdasd'",
                        "parameter 'asdasd'", "constant 'asdasd'", "function 'asdasd'")),
                Arguments.of("script { fn q() { <|>asdasd; } }", List.of("local variable 'asdasd'",
                        "parameter 'asdasd'", "constant 'asdasd'", "function 'asdasd'")),
                Arguments.of("script { fn q() { <|>ASDASD } }", List.of("constant 'ASDASD'",
                        "local variable 'ASDASD'", "parameter 'ASDASD'")),
                Arguments.of("script { fn q() -> int = <|>asdasd; }", List.of("parameter 'asdasd'",
                        "constant 'asdasd'", "function 'asdasd'")),
                Arguments.of("a = ${ <|>asdasd }", List.of("local variable 'asdasd'", "constant 'asdasd'",
                        "key 'asdasd'", "function 'asdasd'")),
                Arguments.of("script { fn q() -> string { <|>asdasd.trim() } }", List.of("local variable 'asdasd'",
                        "parameter 'asdasd'", "constant 'asdasd'", "function 'asdasd'")),
                Arguments.of("script { fn q() -> int { <|>asdasd[0] } }", List.of("local variable 'asdasd'",
                        "parameter 'asdasd'", "constant 'asdasd'", "function 'asdasd'")),
                Arguments.of("script { fn q() { let v = <|>asdasd[\"a\"]; } }", List.of("local variable 'asdasd'",
                        "parameter 'asdasd'", "constant 'asdasd'", "function 'asdasd'")),
                Arguments.of("script { fn q() -> boolean { !<|>asdasd } }", List.of("local variable 'asdasd'",
                        "parameter 'asdasd'", "constant 'asdasd'", "function 'asdasd'")),
                Arguments.of("script { fn q() { for x in <|>asdasd { } } }", List.of("local variable 'asdasd'",
                        "parameter 'asdasd'", "constant 'asdasd'", "function 'asdasd'")),
                Arguments.of("script { struct P { w: int } fn q() -> int { <|>asdasd.w } }",
                        List.of("local variable 'asdasd'", "parameter 'asdasd'", "constant 'asdasd'",
                                "function 'asdasd'")),
                Arguments.of("script { fn q() { for x in <|>items(1) { } } }", List.of("function 'items'")),
                Arguments.of("script { fn q(n: int) { let v = <|>load(n).size(); } }",
                        List.of("function 'load'")),
                Arguments.of("script { fn q() -> int { <|>Tee { ..1 }; 1 } }", List.of()),
                Arguments.of("a = ${ <|>ASDASD + 1 }", List.of("constant 'ASDASD'", "local variable 'ASDASD'")),
                Arguments.of("a = ${ let q = <|>asdasd; 1 }", List.of("local variable 'asdasd'",
                        "constant 'asdasd'", "key 'asdasd'", "function 'asdasd'")),
                Arguments.of("a: string = ${ \"x\" + <|>ASDASD }", List.of("constant 'ASDASD'",
                        "local variable 'ASDASD'")),
                Arguments.of("a = ${ <|>asdasd = 2; 1 }", List.of("local variable 'asdasd'")),
                Arguments.of("a = ${ <|>asdasd += 2; 1 }", List.of("local variable 'asdasd'")),
                Arguments.of("a = ${ <|>asdasd(1, 2) }", List.of("function 'asdasd'")),
                Arguments.of("a = ${ let q = <|>asdasd(1); 1 }", List.of("function 'asdasd'")),
                Arguments.of("a: int = ${ <|>Asdasd(1) }", List.of("function 'Asdasd'")),
                Arguments.of("a: int = ${ <|>cost(gone) }", List.of("function 'cost'")),
                Arguments.of("script { fn q(d: duration) -> int = 1; }\na = ${ q(<|>LIMIT) }",
                        List.of("constant 'LIMIT'", "local variable 'LIMIT'")),
                Arguments.of("script { fn q(a: <|>Asdasd) -> int = 1; }", List.of("struct 'Asdasd'",
                        "enum 'Asdasd'", "type alias 'Asdasd'", "quantity type 'Asdasd'")),
                Arguments.of("script { const F: <|>Health = 1hp; }\na = 1", List.of("quantity type 'Health'")),
                Arguments.of("a: int = ${ let m = <|>Asdasd::Slow; 1 }", List.of("enum 'Asdasd' with 'Slow'")),
                Arguments.of("script { enum M { Fast } }\na: int = ${ let m = M::<|>Slow; 1 }",
                        List.of("variant 'Slow' in 'M'")),
                Arguments.of("script { struct P { w: int } fn q(p: P) -> int = p.<|>asd; }",
                        List.of("field 'asd' in 'P'")),
                Arguments.of("script { struct P { w: int } fn q(p: P) -> int = p.<|>asd(1); }",
                        List.of("method 'asd' in 'P'")),
                Arguments.of("z: <|>Zone?", List.of("enum 'Zone'", "struct 'Zone'", "quantity type 'Zone'")),
                Arguments.of("z: List<<|>Zone> = []", List.of("enum 'Zone'", "struct 'Zone'",
                        "quantity type 'Zone'")),
                Arguments.of("a: int = ${ 5.<|>half() }", List.of("function 'half'")),
                Arguments.of("a: int = ${ \"x\".<|>half() }", List.of("function 'half'")),
                Arguments.of("script { struct P { w: int } }\na: int = ${ P::<|>neu(1).w }",
                        List.of("function 'neu' in 'P'")));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("an unknown name in a script always gets declarations, the best one first")
    @MethodSource("unknownNames")
    void unknownName(@NotNull final String line, @NotNull final List<String> kinds) {
        final String marked = HEAD + line + "\n";
        final String text = marked.replace("<|>", "");
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            assertThat(actions(client, text, marked.indexOf("<|>"), "", shown)).extracting(LspCodeAction::title)
                    .containsExactlyElementsOf(kinds.stream().map(kind -> "Create " + kind).toList());
        }
    }

    @ParameterizedTest(name = "[{index}] {0}: {1}")
    @DisplayName("an unknown name in a script has a quick fix for every name that its message suggests")
    @CsvSource(delimiter = '~', quoteCharacter = '^', value = {
            "XINI2201 ~ a: int = ${ let count = 1; <|>cuont }",
            "XINI2202 ~ script { struct Point { x: int } fn f(p: <|>Piont) -> int = 1; }",
            "XINI2209 ~ a: string = ${ 1.<|>to_strin() }",
            "XINI2209 ~ script { enum Mode { Fast } }\\na: int = ${ let m = Mode::<|>Fats; 1 }",
            "XINI2209 ~ script { struct Point { width: int } }\\na: int = ${ Point { width: 1 }.<|>widht }",
            "XINI2310 ~ script { struct Point { width: int } }\\na: int = ${ Point { <|>widht: 1 }.width }",
            "XINI2501 ~ port = 1\\na: int = ${ self.<|>prot }",
            "XINI2513 ~ #include 'lib.xini'\\nscript { use <|>app.lbi::helper; }"})
    void suggested(@NotNull final String code, @NotNull final String lines) {
        final String marked = HEAD + lines.replace("\\n", "\n") + "\n";
        final String text = marked.replace("<|>", "");
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            final LspDiagnostic mistake = shown.stream().filter(one -> code.equals(one.code())).findFirst()
                    .orElseThrow();
            final Matcher meant = Pattern.compile("help: did you mean `([^`]+)`\\?").matcher(mistake.message());
            assertThat(meant.find()).as(mistake.message()).isTrue();
            assertThat(actions(client, text, marked.indexOf("<|>"), "", List.of(mistake)))
                    .extracting(LspCodeAction::title).contains("Change to '" + meant.group(1) + "'");
        }
    }

    @Test
    @DisplayName("a similar name stands above the declarations of an unknown one")
    void similarNameFirst() {
        final String text = HEAD + "script { fn shipping(n: int) -> int = n; }\na = ${ shiping(1) }\n";
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            assertThat(actions(client, text, text.indexOf("shiping"), "", shown)).extracting(LspCodeAction::title)
                    .containsExactly("Change to 'shipping'", "Create function 'shiping'");
        }
    }

    /**
     * Lists the places where such a change could be wrong.
     *
     * @return the file, with {@code <|>} at the mistake, and the title that is not offered
     */
    @NotNull
    static Stream<Arguments> unsureMistakes() {
        return Stream.of(
                Arguments.of(HEAD + "a: int = ${ let n: int = <|>3000000000; n }\n", "Change type"),
                Arguments.of(HEAD + "port: int = <|>99999999999999999999\n", "Change type"),
                Arguments.of(HEAD + "script { fn q(n: int, m: float) -> float = <|>n * m; }\n", "Convert"),
                Arguments.of(HEAD + "script { fn q(n: int, m: double) -> int = <|>n * m; }\n", "Convert"),
                Arguments.of(HEAD + "script { fn q(n: int, s: string) -> boolean = <|>n == s; }\n", "Convert"),
                Arguments.of(HEAD + "script { fn q(n: int) -> string = <|>\"n: \" /* keep */ + n; }\n",
                        "Write value"),
                Arguments.of(HEAD + "script { fn q(n: int, s: string) -> string = <|>s + n; }\n", "Write value"),
                Arguments.of(HEAD + "a = ${ <|>\"n: \" + self.n /* keep */ + self.m }\nn: int = 1\nm: int = 2\n",
                        "Write value"),
                Arguments.of(HEAD + "a = ${ <|>\"n: $\" + \"{\" + self.n }\nn: int = 1\n", "Write value"),
                Arguments.of(HEAD + "a = ${ <|>\"n: \" + self.n - 1 }\nn: int = 1\n", "Write value"),
                Arguments.of(HEAD + "<|>// one\nport = 1\n// two\n", "Write 2 comment"),
                Arguments.of(HEAD + "script { fn q() { <|>var = 1; } }\n", "Declare variable"),
                Arguments.of(HEAD + "a = ${ <|>var n = 1; n += 1; n }\n", "Declare variable with 'let'"),
                Arguments.of(HEAD + "a = ${ <|>switch self.n { case 1: 2 } }\nn: int = 1\n", "Change to"),
                Arguments.of(HEAD + "script { fn q() -> int { let n: int = <|>null; n } }\n", "Change to"),
                Arguments.of(HEAD + "a: int = <|>5 // five\n", "Write comment"),
                Arguments.of("#xini 1\n<|>required port: int\n", "Add value"),
                Arguments.of(HEAD + "<|>required [s]\n", "Add value"),
                Arguments.of(HEAD + "<|>required port: int\n#if DEBUG == 1\nport = 1\n#endif\n", "Add value"),
                Arguments.of(HEAD + "port: int = <|>\"007\"\n", "Change to"),
                Arguments.of(HEAD + "port: int = <|>\"99999999999\"\n", "Change to"),
                Arguments.of(HEAD + "port: int = <|>\"\\u0035\"\n", "Change to"),
                Arguments.of(HEAD + "port: int = <|>5.5\n", "Change to"),
                Arguments.of(HEAD + "on: boolean = <|>\"yes\"\n", "Change to"),
                Arguments.of(HEAD + "on: boolean = <|>1\n", "Change to"),
                Arguments.of(HEAD + "wait: duration = <|>\"5 apples\"\n", "Change to"),
                Arguments.of(HEAD + "wait: duration = <|>\"5apples\"\n", "Change to"),
                Arguments.of(HEAD + "<|>port: int\nd: int = ${ self.port + 1 }\n", "Allow no value"),
                Arguments.of(HEAD + "script { fn w(n: int) -> int = n; }\n<|>port: int\nd: int = ${ w(self.port) }\n",
                        "Allow no value"),
                Arguments.of(HEAD + "<|>host: string\nd: string = ${ \"http://\" + self.host }\n", "Allow no value"),
                Arguments.of(HEAD + "script { enum M { Fast, Slow } fn q(m: M) -> int = "
                        + "match m { fast => 1, <|>M::Slow => 2 }; }\na = ${ q(M::Fast) }\n", "Remove arm"),
                Arguments.of(HEAD + "deprecated(\"a\") port = 1\n<|>deprecated(\"b\") port = 2\n",
                        "Remove second"),
                Arguments.of(HEAD + "m: <|>String = Fast\n", "Create"),
                Arguments.of(HEAD + "size: int = <|>1.5\n#if DEBUG == 1\nb: int = ${ self.size }\n#endif\n",
                        "Change type"),
                Arguments.of(HEAD + "z: <|>zone = 1\n", "Create"),
                Arguments.of(HEAD + "a: List<<|>Mode> = [Fast]\n", "Create"),
                Arguments.of(HEAD + "z: <|>Zone = 1\n", "Create"),
                // the constant would turn the binding into a comparison
                Arguments.of(HEAD + "script { fn f(n: int) -> int = match n { limit if limit > 5 => limit, _ => 0 };\n"
                        + "fn g(n: int) -> int { n + <|>limit } }\na = ${ f(7) + g(1) }\n", "Create constant"),
                Arguments.of(HEAD + "script { struct Zed { a: int } }\na = ${ Zed::<|>new(1, 2).a }\n", "Change to"),
                Arguments.of(HEAD + "script { struct Zed { a: int } }\na = ${ Zed::<|>new(\"x\").a }\n", "Change to"),
                Arguments.of(HEAD + "script { struct Zed { a: int } }\na = ${ Zed::<|>new(/* one */ 1).a }\n",
                        "Change to"),
                Arguments.of(HEAD + "a = ${ gone.<|>half() }\n", "Create function"),
                // the call would mean the local value
                Arguments.of(HEAD + "a = ${ let half = |s| s == \"y\"; \"x\".<|>half() }\n", "Create function"),
                // the value of a secret stands in a key that nothing masks, or needs a second change
                Arguments.of(HEAD + "#include 'b.xini'\noverride pass: string = ${ <|>asdasd }\n", "Create key"),
                // the comment between the value and the call would be lost
                Arguments.of(HEAD + "a = ${ [1, 2] // the numbers\n    .<|>total() }\n", "Create function"),
                Arguments.of(HEAD + "a = ${ [1, 2] /* the numbers */ .<|>total(1) }\n", "Create function"),
                // the words of the comment stand in the new text, but as code
                Arguments.of(HEAD + "a = ${ let prices = [1, 2]; prices // prices\n    .<|>total() }\n",
                        "Create function"),
                Arguments.of(HEAD + "a = ${ \"// two\" // two\n    .<|>total() }\n", "Create function"),
                Arguments.of(HEAD + "a = ${ [1, 2]. /* all */ <|>total() }\n", "Create function"),
                Arguments.of(HEAD + "t: duration = ${ <|>5parsec }\n", "Change to"),
                Arguments.of(HEAD + "script { unit <|>Health { hp = 1 } const F: Health = 1hp; }\na = 1\n", "Create"),
                Arguments.of(HEAD + "a = ${ match 1 { _ => 3, /* why */ <|>4 => 5 } }\n", "Remove arm"),
                Arguments.of(HEAD + "script { fn q(n: int) -> int = n; }\na = ${ <|>q(1, /* why */ 2) }\n", "Remove"),
                Arguments.of(HEAD + "a = ${ let n: int = <|>\"x\"; n + 1 }\n", "Change type"),
                Arguments.of(HEAD + "a: int = <|>[1, 2]\n", "Change type"),
                Arguments.of(HEAD + "a: int = <|>1.5\nscript { fn q() -> int = root.a; }\n", "Change type"),
                // the invisible character is one of the text and not a mark of the server
                Arguments.of(HEAD + "port = 1\ndeprecated(\"use `\u2060port`\") old = 2\na = ${ self.<|>old }\n",
                        "Change to"),
                Arguments.of(HEAD + "deprecated(\"use `gone`\") old = 2\na = ${ self.<|>old }\n", "Change to"),
                Arguments.of(HEAD + "p = 1\nq = 1\ndeprecated(\"use `p` or `q`\") old = 2\na = ${ self.<|>old }\n",
                        "Change to"),
                Arguments.of(HEAD + "port = 1\n#if DEBUG == 1\n<|>port = 2\n#endif\n", "Remove second"),
                Arguments.of(HEAD + "password = \"one\"\n<|>secret password = \"two\"\n", "Remove second"),
                Arguments.of(HEAD + "timeout = 5\n<|>timeout: duration = 5s\n", "Remove second"),
                Arguments.of(HEAD + "timeout: duration = 5s\n<|>timeout = 5\n", "Remove second"),
                Arguments.of(HEAD + "fn q(n: int) -> int = n\n<|>fn q() -> int = 2\n", "Remove second"),
                Arguments.of(HEAD + "script { enum M { Fast, Slow } fn q(m: M) -> int = "
                        + "match m { Fast => 1, <|>M::Slow => 2 }; }\na = ${ q(M::Fast) }\n", "Remove arm"),
                Arguments.of(HEAD + "script { struct P { name: <|>String } }\na = 1\n", "Create"),
                Arguments.of(HEAD + "script { fn q(n: <|>Integer) -> int = 1; }\na = 1\n", "Create"),
                Arguments.of(HEAD + "script {\n    /* About it. */\n    <|>unit Health { hp = 1 }\n}\n"
                        + "h: Health = 3hp\n",
                        "Move unit"),
                Arguments.of(HEAD + "script { fn q<T>(n: <|>T) -> int = 1; }\na = 1\n", "Create"),
                Arguments.of(HEAD + "script { const F: <|>Health = 1hp; }\na = 1\n", "Create struct"),
                Arguments.of(HEAD + "script { fn q(h: <|>Health) -> int = 1; }\na = ${ q(1hp) }\n",
                        "Create struct"),
                Arguments.of(HEAD + "script { fn q(h: <|>Health) -> int = 1; }\nh: Health = 1hp\n",
                        "Create struct"),
                Arguments.of(HEAD + "port = 5\ndeprecated(\"do not use `port` for this\") old = 80\n"
                        + "a = ${ self.<|>old }\n", "Change to"),
                Arguments.of(HEAD + "port = 5\ndeprecated(\"the sibling of `port`\") old = 80\n"
                        + "a = ${ self.<|>old }\n", "Change to"),
                Arguments.of(HEAD + "port = 5\ndeprecated(\"use `port` only for tests\") old = 80\n"
                        + "a = ${ self.<|>old }\n", "Change to"));
    }

    @ParameterizedTest(name = "[{index}] {1}: {0}")
    @DisplayName("a change of the whole file that could be wrong is not offered")
    @MethodSource("unsureMistakes")
    void unsureMistake(@NotNull final String marked, @NotNull final String title) {
        this.refused(marked, title);
    }

    @Test
    @DisplayName("a key that is there twice can go in a file that runs no scripts")
    void secondKeyWithoutScripts() {
        final String text = "#xini 1\nport = 1\nport = 2\n";
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            assertThat(actions(client, text, text.lastIndexOf("port"), "", shown)).singleElement()
                    .satisfies(one -> assertThat(one.title()).isEqualTo("Remove second 'port'"))
                    .satisfies(one -> assertThat(apply(text, one)).isEqualTo("#xini 1\nport = 1\n"));
        }
    }

    @ParameterizedTest(name = "beside `{0}` and `{1}`: {2}")
    @DisplayName("a key keeps its type when an open file that includes it names it")
    @CsvSource({"#include 'a.xini', override size = 3, false", "#include 'a.xini', sizes = 3, true",
            "#include 'b.xini', size = 3, true"})
    void keyOfAnotherFile(@NotNull final String include, @NotNull final String line, final boolean isOffered) {
        final String text = HEAD + "size: int\n";
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            client.open("file:///w/c.xini", "xini", HEAD + include + "\n" + line + "\n");

            assertThat(actions(client, text, text.indexOf("size: int"), "", shown).stream()
                    .anyMatch(one -> one.title().equals("Allow no value with '?'"))).isEqualTo(isOffered);
        }
    }

    /**
     * Lists selections in a script.
     *
     * @return the text behind the header, with the selection between {@code <|} and {@code |>}, and the text after the
     *         change, or an empty text when there is none
     */
    @NotNull
    static Stream<Arguments> selections() {
        final String start = "script {\n    fn q(n: int) -> int {\n        let mut k = n;\n";
        final String end = "        k\n    }\n}\na = ${ q(1) }\n";
        return Stream.of(
                Arguments.of(start + "        <|k = 2;|>\n" + end,
                        start + "        if todo() {\n            k = 2;\n        }\n" + end),
                Arguments.of(start + "<|        // two\n        k = 2;\n\n        k += 1; // more\n|>" + end,
                        start + "        if todo() {\n            // two\n            k = 2;\n\n"
                                + "            k += 1; // more\n        }\n" + end),
                Arguments.of(start + "        <|if k > 2 {\n            k = 2;\n        }|>\n" + end,
                        start + "        if todo() {\n            if k > 2 {\n                k = 2;\n            }\n"
                                + "        }\n" + end),
                Arguments.of("script { fn q() -> int { let mut k = 1; <|k = 2;|> k } }\na = ${ q() }\n",
                        "script { fn q() -> int { let mut k = 1; if todo() { k = 2; } k } }\na = ${ q() }\n"),
                Arguments.of(start + "        <||>k = 2;\n" + end, ""),
                Arguments.of(start + "        <|k = |>2;\n" + end, ""),
                Arguments.of(start + "        k = 2; // <|two|>\n" + end, ""),
                Arguments.of(start + "        <|k = 2; // t|>wo\n" + end, ""),
                Arguments.of(start + "        k = 2;\n<|" + end.replaceFirst("k\n", "k|>\n"), ""),
                Arguments.of("script {\n    fn q(n: int) -> int {\n        <|let k = n;|>\n" + end, ""),
                Arguments.of("script { <|fn q() -> int = 1;|> }\na = ${ q() }\n", ""),
                Arguments.of("<|a = 1|>\n", ""),
                // another value of the same name would take the place of the one in the block
                Arguments.of("script { fn a() -> int { let x = 1; <|let x = 2;|> x } }\n", ""),
                Arguments.of("script { fn a() -> int { let x = 1; <|let x = 2; let y = x;|> x } }\n", ""),
                Arguments.of("script { fn a() -> int { let x = 1; <|let (y, x) = (2, 3);|> x } }\n", ""),
                Arguments.of("script { fn a() -> int { let x = 1; <|let x = 2;|> let f = || x; f() } }\n", ""),
                Arguments.of("script { fn a() -> string { let x = 1; <|let x = 2;|> \"is \\{x}\" } }\n", ""),
                Arguments.of("script { fn a() -> int { let x = 1; <|let x = 2;|> gone(x) } }\n", ""),
                Arguments.of("script { fn a() -> int { let mut x = 1; <|let mut x = 2;|> x = 3; 4 } }\n", ""),
                Arguments.of("script { struct Box { x: int } "
                        + "fn a() -> int { let x = 1; <|let Box { x } = Box { x: 2 };|> x } }\n", ""),
                Arguments.of("script {\n    fn q(n: int) -> int {\n        <|let n = n * 2;|>\n        n\n    }\n}\n",
                        ""),
                Arguments.of("script { const N: int = 1; fn a() -> int { <|let N = 2;|> N } }\n", ""),
                Arguments.of("script { fn q() -> int = 1; fn a() -> int { <|let q = || 2;|> q() } }\n", ""),
                Arguments.of("script { struct Box { x: int } impl Box { fn a(self) -> int { "
                                + "let x = 1; <|let y = 2; let z = y;|> self.x + x } } }\n",
                        "script { struct Box { x: int } impl Box { fn a(self) -> int { "
                                + "let x = 1; if todo() { let y = 2; let z = y; } self.x + x } } }\n"),
                Arguments.of("script { struct Box { x: int } impl Box { fn a(self) -> int { "
                                + "<|let x = 2;|> self.x } } }\n",
                        "script { struct Box { x: int } impl Box { fn a(self) -> int { "
                                + "if todo() { let x = 2; } self.x } } }\n"),
                // a computed value holds statements without a block of its own
                Arguments.of("a = ${ let mut x = 1; <|x = 2;|> x }\n",
                        "a = ${ let mut x = 1; if todo() { x = 2; } x }\n"),
                Arguments.of("a = ${ <|let mut x = 1; x = 2;|> 3 }\n",
                        "a = ${ if todo() { let mut x = 1; x = 2; } 3 }\n"),
                Arguments.of("a = ${\n    let mut x = 1;\n    <|x = 2;\n    x += 1;|>\n    x\n}\n",
                        "a = ${\n    let mut x = 1;\n    if todo() {\n        x = 2;\n        x += 1;\n    }\n"
                                + "    x\n}\n"),
                Arguments.of("[s]\na = ${ let mut x = 1; if true { <|x = 2;|> } x }\n",
                        "[s]\na = ${ let mut x = 1; if true { if todo() { x = 2; } } x }\n"),
                Arguments.of("a = ${ let x = 1; <|let x = 2;|> x }\n", ""),
                Arguments.of("a = ${ <|let x = 2;|> x }\n", ""),
                Arguments.of("a = ${ let mut x = 1; <|x = 2; x|> }\n", ""),
                Arguments.of("a = ${ let mut x = 1; x = 2; <|x|> }\n", ""),
                Arguments.of("a = ${ <|1|> }\n", ""),
                Arguments.of("a = <|${ let mut x = 1; x = 2; x }|>\n", ""),
                Arguments.of("a = ${ let mut x = 1; <|x = 2; x }\nb = 2|>\n", ""));
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("whole statements can be put into an `if` where that adds no message")
    @MethodSource("selections")
    void surround(@NotNull final String marked, @NotNull final String after) {
        for (final String end : List.of("\n", "\r\n")) {
            final String before = (HEAD + marked).replace("\n", end);
            final int from = before.indexOf("<|");
            final int to = before.indexOf("|>") - 2;
            final String text = before.replace("<|", "").replace("|>", "");
            try (LspTestClient client = start(text)) {
                final List<LspCodeAction> offered = actions(client, URI, text, from, to, "refactor", List.of());

                assertThat(offered).extracting(LspCodeAction::title)
                        .isEqualTo(after.isEmpty() ? List.of() : List.of("Surround with 'if'"));
                if (!after.isEmpty()) {
                    assertThat(offered.getFirst().kind()).isEqualTo("refactor.rewrite");
                    assertThat(apply(text, offered.getFirst())).isEqualTo((HEAD + after).replace("\n", end));
                }
                assertThat(actions(client, URI, text, from, to, "quickfix", List.of()))
                        .extracting(LspCodeAction::title).doesNotContain("Surround with 'if'");
            }
        }
    }

    /**
     * Lists variables whose value could stand at their uses.
     *
     * @return the text behind the header, with {@code <|>} at the name in the declaration, and the text after the
     *         change, or an empty text when there is none
     */
    @NotNull
    static Stream<Arguments> inlines() {
        final String start = "script {\n    fn q(n: int, b: boolean) -> int {\n";
        final String end = "    }\n}\na = ${ q(1, true) }\n";
        final String box = "script { struct Box { x: int } fn q(n: int) -> int { ";
        final String log = "script { fn log(n: int) -> int { self.k = n; n } fn q(n: int) -> int { ";
        return Stream.of(
                Arguments.of(start + "        let <|>x = n + 1;\n        let y = x * 2;\n        y - x\n" + end,
                        start + "        let y = (n + 1) * 2;\n        y - (n + 1)\n" + end),
                Arguments.of(start + "        let x<|> = n * 2;\n        x + 1 + x\n" + end,
                        start + "        n * 2 + 1 + n * 2\n" + end),
                Arguments.of(start + "        let <|>x = n - 1;\n        x - 2\n" + end,
                        start + "        n - 1 - 2\n" + end),
                Arguments.of(start + "        let <|>x = n - 1;\n        max(x, 2)\n" + end,
                        start + "        max(n - 1, 2)\n" + end),
                Arguments.of(start + "        let <|>x = n > 1;\n        if x { 1 } else { 2 }\n" + end,
                        start + "        if n > 1 { 1 } else { 2 }\n" + end),
                Arguments.of(start + "        let <|>x = n > 1;\n        if !x { 1 } else { 2 }\n" + end,
                        start + "        if !(n > 1) { 1 } else { 2 }\n" + end),
                Arguments.of(start + "        let <|>x = b || n > 1;\n        if x && b { 1 } else { 2 }\n" + end,
                        start + "        if (b || n > 1) && b { 1 } else { 2 }\n" + end),
                Arguments.of(start + "        let <|>x = max(\n            n, // each\n            2\n        );\n"
                                + "        let y = x;\n        y + 1\n" + end,
                        start + "        let y = max(\n            n, // each\n            2\n        );\n"
                                + "        y + 1\n" + end),
                Arguments.of(start + "        let mut <|>x = 3;\n        n + x\n" + end,
                        start + "        n + 3\n" + end),
                Arguments.of("a: int = ${ let <|>x = 5; x + 1 }\n", "a: int = ${ 5 + 1 }\n"),
                Arguments.of("k = 1\na: int = ${ let <|>x = self.k; x + 1 }\n", "k = 1\na: int = ${ self.k + 1 }\n"),
                Arguments.of("a: string = ${ let <|>x = 5; \"is \\{x}\" }\n", "a: string = ${ \"is \\{5}\" }\n"),
                Arguments.of(box + "let <|>x = n; let c = Box { x }; c.x } }\n",
                        box + "let c = Box { x: n }; c.x } }\n"),
                Arguments.of(box + "let <|>x = n; let c = Box { x: 1 }; c.x + x } }\n",
                        box + "let c = Box { x: 1 }; c.x + n } }\n"),
                Arguments.of(log + "let <|>x = n; let y = log(1); x + y } }\nk: int = 1\n",
                        log + "let y = log(1); n + y } }\nk: int = 1\n"),
                // a comment would be lost
                Arguments.of(start + "        let <|>x = n; // one\n        x + 1\n" + end, ""),
                Arguments.of(start + "        let <|>x = /* one */ n;\n        x + 1\n" + end, ""),
                // the type at the variable decides the type of the value
                Arguments.of("a: long = ${ let <|>x: long = 5; x * 2 }\n", "a: long = ${ 5 * 2 }\n"),
                Arguments.of("a: string = ${ let <|>x: long = 5; str(x) }\n", ""),
                // the variable or what it reads changes
                Arguments.of(start + "        let mut <|>x = n;\n        x += 1;\n        x + 1\n" + end, ""),
                Arguments.of(start + "        let mut m = n;\n        let <|>x = m;\n        m = 5;\n        x + m\n"
                        + end, ""),
                Arguments.of(start + "        let mut m = n;\n        let <|>x = m;\n        while m < 5 {\n"
                        + "            m += x;\n        }\n        m\n" + end, ""),
                Arguments.of(start + "        let mut m = [n];\n        let <|>x = m;\n        m.push(2);\n"
                        + "        x.len()\n" + end, ""),
                Arguments.of(start + "        let <|>x = n;\n        let n = 5;\n        x + n\n" + end, ""),
                Arguments.of(start + "        let <|>x = n;\n        let y = { let x = 2; x };\n        x + y\n" + end,
                        ""),
                // a call can do something
                Arguments.of(log + "let <|>x = log(1); x + 1 } }\nk: int = 1\n", ""),
                Arguments.of(log + "let <|>x = self.k; let y = log(2); x + y } }\nk: int = 1\n", ""),
                Arguments.of(log + "let <|>x = n + 1; let y = log(2); x + y } }\nk: int = 1\n", ""),
                // it could fail where it is not computed any more
                Arguments.of(start + "        let <|>x = 10 / n;\n        if b { x } else { 2 }\n" + end, ""),
                Arguments.of(start + "        let <|>x = 10 / n > 1;\n        if b && x { 1 } else { 2 }\n" + end, ""),
                // several lines at another depth, and braces where a block would begin
                Arguments.of(start + "        let <|>x = max(\n            n,\n            2\n        );\n"
                        + "        if b {\n            1\n        } else {\n            x\n        }\n" + end, ""),
                // not at a use, not at a pattern, without a use, in a file with an error
                Arguments.of(start + "        let x = n;\n        <|>x + 1\n" + end, ""),
                Arguments.of(start + "        let (<|>x, y) = (n, 2);\n        x + y\n" + end, ""),
                Arguments.of(start + "        let <|>x = n;\n        2\n" + end, ""),
                Arguments.of(start + "        let <|>x = n;\n        x + gone\n" + end, ""),
                Arguments.of("a = 1 # let <|>x = 2; x\n", ""));
    }

    /**
     * Lists variables whose value can be another one when it is computed again, and what stands beside them.
     *
     * @return the text behind the header, with {@code <|>} at the name in the declaration, and the text after the
     *         change, or an empty text when there is none
     */
    @NotNull
    static Stream<Arguments> changingValues() {
        final String dice = "script { extern fn roll() -> int; }\nk = 7\ndice: int = ${ host::roll() }\n"
                + "z.w = 1\nz.d: int = ${ host::roll() }\ny.w = 1\n";
        final String rolls = "script { extern fn roll() -> int; fn rnd(n: int) -> int = host::roll() + n;\n"
                + "fn t(n: int) -> int { self.k = n; n } }\nk: int = 7\n";
        final String box = "script { struct Box { x: int } fn q(n: int) -> int { ";
        return Stream.of(
                // a key with a script can give another value at each read
                Arguments.of(dice + "a: int = ${ let <|>x = self.dice; x - x }\n", ""),
                Arguments.of(dice + "a: int = ${ let <|>x = self.dice; let y = self.dice; x * 10 + y }\n", ""),
                Arguments.of(dice + "a: int = ${ let <|>x = self.dice; self.dice * 10 + x }\n", ""),
                Arguments.of(dice + "a: int = ${ let <|>x = self.dice; self.k * 10 + x }\n", ""),
                Arguments.of(dice + "a: string = ${ let <|>x = self.dice; \"\\{x} \\{x}\" }\n", ""),
                Arguments.of(dice + "a: string = ${ let <|>x = self.dice; \"\\{self.dice} \\{x}\" }\n", ""),
                Arguments.of(dice + "a: string = ${ let <|>x = \"\\{self.dice}\"; x + x }\n", ""),
                Arguments.of(dice + "a: int = ${ let <|>x = max(self.dice, 1) + 1; x - x }\n", ""),
                Arguments.of(dice + "a: int = ${ let <|>x = self.dice; while x > 9 { }; 1 }\n", ""),
                Arguments.of(dice + "a: int = ${ let <|>x = self.dice; let f = |n: int| n + x; f(1) }\n", ""),
                Arguments.of(dice + "a: int = ${ let <|>x = self.z.d; x - x }\n", ""),
                Arguments.of("script { extern fn roll() -> int; }\nsecret d: int = ${ host::roll() }\n"
                        + "secret a: int = ${ let <|>x = self.d; x - x }\n", ""),
                // a file that includes this one can give an open key a script
                Arguments.of("open d: int = 5\n"
                        + "a: int = ${ let <|>x = self.d; x - x }\n", ""),
                Arguments.of("open d: int = 5\n"
                        + "a: int = ${ let <|>x = self.d; x + 1 }\n",
                        "open d: int = 5\n"
                        + "a: int = ${ self.d + 1 }\n"),
                Arguments.of("open [s]\nd: int = 5\n"
                        + "a: int = ${ let <|>x = self.d; x - x }\n", ""),
                Arguments.of("open [s]\nfinal d: int = 5\n"
                        + "a: int = ${ let <|>x = self.d; x - x }\n",
                        "open [s]\nfinal d: int = 5\n"
                        + "a: int = ${ self.d - self.d }\n"),
                Arguments.of("open d: int = 5\nk = 7\n"
                        + "a: int = ${ let <|>x = self.k; self.d + x }\n", ""),
                // so can a branch of this file that is not taken now
                Arguments.of("script { extern fn roll() -> int; }\n"
                        + "#if 1 == 2\nd: int = ${ host::roll() }\n#else\nd: int = 5\n#endif\n"
                        + "a: int = ${ let <|>x = self.d; x - x }\n", ""),
                Arguments.of("#if 1 == 2\nopen d: int = 6\n#else\nd: int = 5\n#endif\n"
                        + "a: int = ${ let <|>x = self.d; x - x }\n", ""),
                Arguments.of("#if 1 == 2\nd: int = 6\n#else\nd: int = 5\n#endif\n"
                        + "a: int = ${ let <|>x = self.d; x - x }\n",
                        "#if 1 == 2\nd: int = 6\n#else\nd: int = 5\n#endif\n"
                        + "a: int = ${ self.d - self.d }\n"),
                Arguments.of("secret d: int = 3\nsecret a: int = ${ let <|>x = self.d; x - x }\n",
                        "secret d: int = 3\nsecret a: int = ${ self.d - self.d }\n"),
                // its script can change what a key without one gives
                Arguments.of(dice + "a: int = ${ let <|>x = self.k; self.dice + x }\n", ""),
                Arguments.of(dice + "a: int = ${ let <|>x = self.dice; x + 1 }\n",
                        dice + "a: int = ${ self.dice + 1 }\n"),
                Arguments.of(dice + "a: int = ${ let x = self.dice; let <|>y = self.dice; x * 10 + y }\n",
                        dice + "a: int = ${ let x = self.dice; x * 10 + self.dice }\n"),
                Arguments.of(dice + "a: int = ${ let <|>x = self.dice; x * 10 + self.k }\n",
                        dice + "a: int = ${ self.dice * 10 + self.k }\n"),
                // plain data stays the same
                Arguments.of(dice + "a: int = ${ let <|>x = self.k; let y = self.k; x * 10 + y - x }\n",
                        dice + "a: int = ${ let y = self.k; self.k * 10 + y - self.k }\n"),
                Arguments.of(dice + "a: int = ${ let <|>x = self.y.w; x - x }\n",
                        dice + "a: int = ${ self.y.w - self.y.w }\n"),
                Arguments.of("xs: List<int> = [1, 2]\na: int = ${ let <|>x = self.xs; x[0] + x[1] }\n",
                        "xs: List<int> = [1, 2]\na: int = ${ self.xs[0] + self.xs[1] }\n"),
                // a function that is given to another one is called there
                Arguments.of(rolls + "a: int = ${ let <|>x = [1].map(rnd); x[0] - x[0] }\n", ""),
                Arguments.of(rolls + "a: int = ${ let <|>x = [1].map(rnd); x[0] }\n", ""),
                Arguments.of(rolls + "a: int = ${ let <|>x = [1, 2].map(t); x[0] - x[1] }\n", ""),
                Arguments.of(rolls + "a: int = ${ let g = |n: int| host::roll() + n; let <|>x = [1].map(g);"
                        + " x[0] - x[0] }\n", ""),
                Arguments.of(rolls + "a: int = ${ let <|>x = Some(1).map(rnd); (x ?? 0) - (x ?? 0) }\n", ""),
                Arguments.of(rolls + "a: int = ${ let <|>x = self.k; let y = [1, 2].map(t); x + y[0] }\n", ""),
                Arguments.of(rolls + "a: int = ${ let <|>x = self.k; let y = Some(1).map(t); x + (y ?? 0) }\n", ""),
                Arguments.of(rolls + "a: int = ${ let <|>x = [3, 1].len(); x - x }\n",
                        rolls + "a: int = ${ [3, 1].len() - [3, 1].len() }\n"),
                // a script that is not read to its end
                Arguments.of(box + "let <|>x = n + 1; if Box { x: 1 }.x > x { 1 } else { x } } }\n", ""),
                Arguments.of(box + "let <|>x = n + 1; x * 2 } fn p() -> int = if Box { x: 1 }.x > 1 { 1 } else { 2 }; }"
                        + "\n", ""));
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("the value of a variable can take the place of its uses where the script means the same")
    @MethodSource({"inlines", "changingValues"})
    void inline(@NotNull final String marked, @NotNull final String after) {
        for (final String end : List.of("\n", "\r\n")) {
            final String before = (HEAD + marked).replace("\n", end);
            final int place = before.indexOf("<|>");
            final String text = before.replace("<|>", "");
            try (LspTestClient client = start(text)) {
                for (final String wanted : List.of("refactor", "refactor.inline")) {
                    final List<LspCodeAction> offered = actions(client, URI, text, place, place, wanted, List.of());

                    assertThat(offered).extracting(LspCodeAction::title)
                            .isEqualTo(after.isEmpty() ? List.of() : List.of("Inline variable"));
                    if (!after.isEmpty()) {
                        assertThat(offered.getFirst().kind()).isEqualTo("refactor.inline");
                        assertThat(apply(text, offered.getFirst())).isEqualTo((HEAD + after).replace("\n", end));
                    }
                }
                assertThat(actions(client, URI, text, place, place, "quickfix", List.of()))
                        .extracting(LspCodeAction::title).doesNotContain("Inline variable");
            }
        }
    }

    @Test
    @DisplayName("a redundant variable has the same change once, as the fix of its hint")
    void inlinesOnce() {
        final String text = HEAD + "a: int = ${ let x = 5; x }\n";
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            final List<LspCodeAction> offered = actions(client, text, text.indexOf("x = 5"), "", shown);

            assertThat(offered).extracting(LspCodeAction::title).containsOnlyOnce("Inline variable");
            assertThat(offered).filteredOn(one -> one.title().equals("Inline variable"))
                    .extracting(LspCodeAction::kind).containsExactly("quickfix");
        }
    }

    /**
     * Lists the names that are nearly right.
     *
     * @return the text behind the header, with {@code <|>} at the name, the similar name, and whether it is offered
     */
    @NotNull
    static Stream<Arguments> similarNames() {
        return Stream.of(
                Arguments.of("a: int = ${ <|>NONE }\n", "None", false),
                Arguments.of("a: int? = ${ <|>NONE }\n", "None", true),
                Arguments.of("a: string = ${ let total = 2; let t: string = <|>totla; t }\n", "total", false),
                Arguments.of("a: int = ${ let total = 2; let t: int = <|>totla; t }\n", "total", true),
                Arguments.of("script { fn count(n: int) -> int = n; }\na: string = ${ <|>coutn(1) }\n", "count", false),
                Arguments.of("script { fn count(n: int) -> int = n; }\na: int = ${ <|>coutn(\"x\") }\n", "count", true),
                Arguments.of("script { struct Box { width: int } fn f(b: Box) -> string = b.<|>widht; }\n", "width",
                        true),
                Arguments.of("hosts = 1\na: string = ${ self.<|>host }\n", "hosts", true));
    }

    @ParameterizedTest(name = "[{index}] `{1}`: {2}")
    @DisplayName("a similar name is offered first, but not when its type does not fit and there is another change")
    @MethodSource("similarNames")
    void similarName(@NotNull final String marked, @NotNull final String name, final boolean isOffered) {
        final String text = HEAD + marked.replace("<|>", "");
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            final List<String> titles = actions(client, text, (HEAD + marked).indexOf("<|>"), "", shown).stream()
                    .map(LspCodeAction::title).toList();

            assertThat(titles).isNotEmpty();
            assertThat(titles.getFirst().equals("Change to '" + name + "'")).as(titles.toString())
                    .isEqualTo(isOffered);
            assertThat(titles.contains("Change to '" + name + "'")).isEqualTo(isOffered);
        }
    }

    @ParameterizedTest(name = "beside `{0}`: {1}")
    @DisplayName("a required key gets no value of its own when an open file includes it, which has to give the value")
    @CsvSource({"#include 'a.xini', false", "#include 'b.xini', true"})
    void requiredByAnotherFile(@NotNull final String include, final boolean isOffered) {
        final String text = HEAD + "required size: int\n";
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            client.open("file:///w/c.xini", "xini", HEAD + include + "\nother = 3\n");

            assertThat(actions(client, text, text.indexOf("size: int"), "", shown).stream()
                    .anyMatch(one -> one.title().equals("Add value and remove 'required'"))).isEqualTo(isOffered);
        }
    }

    @ParameterizedTest(name = "`{0}` beside `{1}`: {2}")
    @DisplayName("an item or key keeps its type when a file that includes it names it, open or closed")
    @CsvSource(delimiter = '|', value = {
        "script { pub fn size() -> int = 5L; } | b: int = ${ size() } | false",
        "script { pub const size: int = 5L; }  | b: int = ${ size } | false",
        "script { pub fn size() -> int = 5L; } | b: int = ${ sizes() } | true",
        "size: int = 1.5                       | b: int = ${ self.size } | false",
        "size: int = 1.5                       | b: int = 3 | true",
        "\"size\": int = 1.5                     | b: int = ${ self.size } | false",
        "\"size\": int = 1.5                     | b: int = 3 | true",
        "srv.\"size\": int = 1.5                 | b: int = ${ self.srv.size } | false",
        "\"s\\u0069ze\": int = 1.5                | b: int = ${ self.size } | false",
        "size: int = 1.5                       | override \"s\\u0069ze\" = 3 | false",
        "script { pub fn /* x */ size() -> int = 5L; } | b: int = ${ size() } | false",
        "script { pub const /* x */ size: int = 5L; } | b: int = ${ size } | false"})
    void typeOfAnotherFile(@NotNull final String line, @NotNull final String user, final boolean isOffered,
                           @NotNull @TempDir final Path folder) throws IOException {
        final String text = HEAD + "#module app.own\n" + line + "\n";
        final String outer = HEAD + "#include 'a.xini'\n" + user + "\n";
        final String uri = folder.resolve("a.xini").toUri().toString();
        for (final boolean isOpen : new boolean[] {true, false}) {
            try (LspTestClient client = LspTestClient.start(server(() -> 0L), Duration.ofSeconds(20))) {
                client.initialize(new LspInitializeParams(null, null, null, null,
                        ClientCapabilityPresets.vscodeLike(), null, null,
                        List.of(new LspWorkspaceFolder(folder.toUri().toString(), "own"))));
                if (isOpen) {
                    client.open(folder.resolve("c.xini").toUri().toString(), "xini", outer);
                } else {
                    Files.writeString(folder.resolve("c.xini"), outer);
                }
                client.open(uri, "xini", text);
                final List<LspDiagnostic> shown = client.awaitDiagnostics(uri).diagnostics();

                final int offset = text.indexOf(line.contains("5L") ? "5L" : "1.5");
                assertThat(actions(client, uri, text, offset, offset, "", shown).stream()
                        .anyMatch(one -> one.title().startsWith("Change type to"))).isEqualTo(isOffered);
            }
        }
    }

    @Test
    @DisplayName("a request never searches the workspace, and the found files are read again for each question")
    void searchInTheBackground(@NotNull @TempDir final Path folder) throws IOException {
        final String text = HEAD + "size: int = 1.5\n";
        final Path other = folder.resolve("c.conf");
        Files.writeString(other, HEAD + "#include 'a.xini'\nb: int = 3\n");
        final Queue<Runnable> searches = new ConcurrentLinkedQueue<>();
        try (LspTestClient client = inFolder(server(new ClosedIncludingTexts(searches::add, () -> 0L), () -> 0L),
                folder, text)) {
            assertThat(isTypeOffered(client, folder, text)).isFalse();
            assertThat(isTypeOffered(client, folder, text)).isFalse();
            assertThat(searches).as("one search for one document").hasSize(1);
            searches.remove().run();
            assertThat(isTypeOffered(client, folder, text)).isTrue();
            assertThat(searches).isEmpty();

            final String edited = text + "b = 2\n";
            client.change(folder.resolve("a.xini").toUri().toString(), List.of(new LspContentChange(null, edited)));
            assertThat(isTypeOffered(client, folder, edited)).as("an edit asks nothing new").isTrue();
            assertThat(searches).isEmpty();

            Files.writeString(other, HEAD + "#include 'a.xini'\nb: int = ${ self.size }\n");
            assertThat(isTypeOffered(client, folder, edited)).isFalse();
            assertThat(searches).isEmpty();
        }
    }

    @Test
    @DisplayName("an answer that is some seconds old is used while a new one is searched")
    void answerIsRenewed(@NotNull @TempDir final Path folder) throws IOException {
        final String text = HEAD + "size: int = 1.5\n";
        final Queue<Runnable> searches = new ConcurrentLinkedQueue<>();
        final AtomicLong clock = new AtomicLong();
        try (LspTestClient client = inFolder(server(new ClosedIncludingTexts(searches::add, clock::get), () -> 0L),
                folder, text)) {
            assertThat(isTypeOffered(client, folder, text)).isFalse();
            searches.remove().run();
            clock.set(Duration.ofSeconds(6).toNanos());
            assertThat(isTypeOffered(client, folder, text)).isTrue();
            assertThat(isTypeOffered(client, folder, text)).isTrue();
            assertThat(searches).hasSize(1);
            Files.writeString(folder.resolve("c.xini"), HEAD + "#include 'a.xini'\nb: int = ${ self.size }\n");
            searches.remove().run();
            assertThat(isTypeOffered(client, folder, text)).isFalse();

            client.open(folder.resolve("d.xini").toUri().toString(), "xini", HEAD + "#include 'c.xini'\n");
            assertThat(isTypeOffered(client, folder, text)).as("other include lines are open").isFalse();
            assertThat(searches).isNotEmpty();
        }
    }

    @Test
    @DisplayName("closing a file as it is on disk asks nothing new, and its text on disk counts from then on")
    void closedFile(@NotNull @TempDir final Path folder) throws IOException {
        final String text = HEAD + "size: int = 1.5\n";
        final Path file = folder.resolve("c.xini");
        final String other = file.toUri().toString();
        final String including = HEAD + "#include 'a.xini'\nb: int = 3\n";
        Files.writeString(file, including);
        final Queue<Runnable> searches = new ConcurrentLinkedQueue<>();
        try (LspTestClient client = inFolder(server(new ClosedIncludingTexts(searches::add, () -> 0L), () -> 0L),
                folder, text)) {
            client.open(other, "xini", including);
            assertThat(isTypeOffered(client, folder, text)).isFalse();
            searches.remove().run();
            assertThat(isTypeOffered(client, folder, text)).isTrue();

            client.close(other);
            assertThat(isTypeOffered(client, folder, text)).isTrue();
            assertThat(searches).isEmpty();
            Files.writeString(file, HEAD + "#include 'a.xini'\nb: int = ${ self.size }\n");
            assertThat(isTypeOffered(client, folder, text)).as("the closed file names the key").isFalse();
        }
    }

    @Test
    @DisplayName("closing a file whose include lines were never saved asks again")
    void closedUnsavedFile(@NotNull @TempDir final Path folder) throws IOException {
        final String text = HEAD + "size: int = 1.5\n";
        final Path file = folder.resolve("c.xini");
        final String other = file.toUri().toString();
        Files.writeString(file, HEAD + "#include 'a.xini'\nb: int = ${ self.size }\n");
        Files.writeString(folder.resolve("d.xini"), HEAD + "d: int = 1\n");
        final Queue<Runnable> searches = new ConcurrentLinkedQueue<>();
        try (LspTestClient client = inFolder(server(new ClosedIncludingTexts(searches::add, () -> 0L), () -> 0L),
                folder, text)) {
            client.open(other, "xini", HEAD + "#include 'd.xini'\nb: int = 3\n");
            assertThat(isTypeOffered(client, folder, text)).isFalse();
            searches.remove().run();
            assertThat(isTypeOffered(client, folder, text)).isTrue();

            client.close(other);
            assertThat(isTypeOffered(client, folder, text)).as("what the file on disk includes is unknown").isFalse();
            searches.remove().run();
            assertThat(isTypeOffered(client, folder, text)).as("it names the key").isFalse();
        }
    }

    @Test
    @DisplayName("closing a file whose include line was deleted and not saved asks again")
    void closedWithoutIncludeLine(@NotNull @TempDir final Path folder) throws IOException {
        final String text = HEAD + "size: int = 1.5\n";
        final Path file = folder.resolve("c.xini");
        final String other = file.toUri().toString();
        Files.writeString(file, HEAD + "#include 'a.xini'\nb: int = ${ self.size }\n");
        final Queue<Runnable> searches = new ConcurrentLinkedQueue<>();
        try (LspTestClient client = inFolder(server(new ClosedIncludingTexts(searches::add, () -> 0L), () -> 0L),
                folder, text)) {
            client.open(other, "xini", HEAD + "b: int = 3\n");
            assertThat(isTypeOffered(client, folder, text)).isFalse();
            while (!searches.isEmpty()) {
                searches.remove().run();
            }
            assertThat(isTypeOffered(client, folder, text)).isTrue();

            client.close(other);
            assertThat(isTypeOffered(client, folder, text)).as("the file on disk includes the document").isFalse();
            searches.remove().run();
            assertThat(isTypeOffered(client, folder, text)).as("it names the key").isFalse();
        }
    }

    @Test
    @DisplayName("the check of a document reads no closed file, only a request does")
    void observationReadsNothing(@NotNull @TempDir final Path folder) throws IOException {
        final String text = HEAD + "size: int = 1.5\n";
        final String uri = folder.resolve("a.xini").toUri().toString();
        final Path file = folder.resolve("c.xini");
        final String other = file.toUri().toString();
        Files.writeString(file, HEAD + "#include 'a.xini'\nb: int = ${ self.size }\n");
        Files.writeString(folder.resolve("d.xini"), HEAD + "d: int = 1\n");
        final Queue<Runnable> searches = new ConcurrentLinkedQueue<>();
        try (LspTestClient client = inFolder(observing(new ClosedIncludingTexts(searches::add, () -> 0L)),
                folder, text)) {
            client.open(other, "xini", HEAD + "#include 'd.xini'\nb: int = 3.5\n");
            client.awaitDiagnostics(uri);
            client.awaitDiagnostics(other);
            assertThat(isTypeOffered(client, folder, text)).isFalse();
            while (!searches.isEmpty()) {
                searches.remove().run();
            }
            assertThat(isTypeOffered(client, folder, text)).isTrue();

            client.close(other);
            final String changed = text + "b: int = 2.5\n";
            client.change(uri, List.of(new LspContentChange(null, changed)));
            while (client.awaitDiagnostics(uri).diagnostics().size() < 2) {
                // the messages for the text before
                assertThat(searches).isEmpty();
            }
            assertThat(searches).as("nothing knows yet what the closed file says").isEmpty();

            assertThat(isTypeOffered(client, folder, changed)).isFalse();
            assertThat(searches).hasSize(1);
        }
    }

    @Test
    @DisplayName("the server of a user finds the including files without being asked")
    void searchOfTheServer(@NotNull @TempDir final Path folder) throws InterruptedException {
        final String text = HEAD + "size: int = 1.5\n";
        try (LspTestClient client = inFolder(XiniServer.builder(XiniLanguageFeatures.create()), folder, text)) {
            final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            boolean isOffered = isTypeOffered(client, folder, text);
            while (!isOffered && System.nanoTime() < end) {
                Thread.sleep(50);
                isOffered = isTypeOffered(client, folder, text);
            }
            assertThat(isOffered).isTrue();
        }
    }

    /**
     * Asks whether the wrong value of a key can change its type.
     *
     * @param client the client
     * @param folder the folder of the document
     * @param text the text of the document
     * @return whether the server offers it
     */
    private static boolean isTypeOffered(@NotNull final LspTestClient client, @NotNull final Path folder,
                                         @NotNull final String text) {
        final int offset = text.indexOf("1.5");
        return actions(client, folder.resolve("a.xini").toUri().toString(), text, offset, offset, "", List.of())
                .stream().anyMatch(one -> one.title().startsWith("Change type to"));
    }

    @Test
    @DisplayName("a lone variant of the enum comes before the name of a value that nothing uses")
    void variantBeforeUnused() {
        final String text = HEAD + "script { enum A { Fast } enum B { Fast, Slow } }\n"
                + "a = ${ let b = B::Slow; match b { Fast => 1, _ => 2 } }\nb = ${ A::Fast == A::Fast }\n";
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            assertThat(actions(client, text, text.indexOf("Fast => 1"), "", shown)).extracting(LspCodeAction::title)
                    .containsExactly("Change to 'B::Fast'", "Change to '_Fast'");
        }
    }

    @Test
    @DisplayName("several comment lines can be written one by one or together")
    void commentLines() {
        final String text = HEAD + "port = 1\n// one\n// two\nhost = 2\n// three\n";
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            assertThat(actions(client, text, text.indexOf("// two"), "", shown)).extracting(LspCodeAction::title)
                    .containsExactly("Write comment with '#'", "Write 2 comment lines with '#'");
            assertThat(actions(client, text, text.indexOf("// three"), "", shown)).extracting(LspCodeAction::title)
                    .containsExactly("Write comment with '#'");
        }
    }

    /**
     * Verifies that a change is checked again after a closed file that the document includes was written.
     *
     * @param keys how many keys the document has besides, of which a long file leaves out most in its checks
     * @param folder the workspace
     * @throws IOException if a file cannot be written
     */
    @ParameterizedTest
    @ValueSource(ints = {0, 400})
    @DisplayName("a closed included file that changes on disk without a notice changes what is offered")
    void changedIncludedFile(final int keys, @NotNull @TempDir final Path folder) throws IOException {
        final StringBuilder text = new StringBuilder(HEAD).append("#include 'd.xini'\n")
                .append("script { use app.lib::lim; }\na: int = ${ let v: int = 1.5; lim(v); 1 }\n");
        for (int key = 0; key < keys; key++) {
            text.append("key").append(key).append(": int = ").append(key).append('\n');
        }
        final Path included = folder.resolve("d.xini");
        Files.writeString(included, GENERIC);
        try (LspTestClient client = inFolder(server(() -> 0L), folder, text.toString())) {
            assertThat(isTypeOffered(client, folder, text.toString())).isTrue();
            assertThat(isTypeOffered(client, folder, text.toString())).isTrue();
            Files.writeString(included, NARROW);
            try (LspTestClient other = inFolder(server(() -> 0L), folder, text.toString())) {
                assertThat(isTypeOffered(other, folder, text.toString())).as("a new server").isFalse();
            }
            assertThat(isTypeOffered(client, folder, text.toString())).isFalse();
            Files.writeString(included, GENERIC);
            assertThat(isTypeOffered(client, folder, text.toString())).isTrue();
        }
    }

    /**
     * Verifies that a fix comes from the text on disk at once, in the workspace and outside of it.
     *
     * @param within whether the included file lies in the folder of the workspace
     * @param folder the folder of both
     * @throws IOException if a file cannot be written
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("a closed included file that changed without a notice does not take the fixes away")
    void changedFileKeepsFixes(final boolean within, @NotNull @TempDir final Path folder) throws IOException {
        final Path work = Files.createDirectory(folder.resolve("w"));
        final Path included = (within ? work : folder).resolve("d.xini");
        final String text = including(within);
        Files.writeString(included, GENERIC);
        try (LspTestClient client = inFolder(server(() -> 0L), work, text)) {
            assertThat(isTypeOffered(client, work, text)).isTrue();
            Files.writeString(included, GENERIC + "// longer\n");
            assertThat(isTypeOffered(client, work, text)).as("the first request").isTrue();
            assertThat(isTypeOffered(client, work, text)).as("the second request").isTrue();
            Files.writeString(included, NARROW);
            assertThat(isTypeOffered(client, work, text)).as("the fix does not suit").isFalse();
            Files.writeString(included, GENERIC);
            assertThat(isTypeOffered(client, work, text)).as("it suits again").isTrue();
        }
    }

    /**
     * Verifies that a message that no longer holds has no fix until the editor reports the change, others keep theirs.
     *
     * @param isDeleted whether the file goes, else its function gets the right type
     * @param folder the workspace
     * @throws IOException if a file cannot be written
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("a message that an unnoticed change made wrong has no fix, and the others keep theirs")
    void obsoleteMessage(final boolean isDeleted, @NotNull @TempDir final Path folder) throws IOException {
        final String text = GIVEN + "port = 1\nport = 2\n";
        final Path included = folder.resolve("d.xini");
        final String uri = folder.resolve("a.xini").toUri().toString();
        Files.writeString(included, GIVING.formatted("long { 1L }"));
        final int at = text.indexOf("give();");
        final int other = text.lastIndexOf("port");
        try (LspTestClient client = inFolder(server(() -> 0L), folder, text)) {
            assertThat(client.awaitDiagnostics(uri).diagnostics()).hasSize(2);
            assertThat(actions(client, uri, text, at, at, "", List.of())).isNotEmpty();
            if (isDeleted) {
                Files.delete(included);
            } else {
                Files.writeString(included, GIVING.formatted("int { 1 }"));
            }
            for (int request = 0; request < 2; request++) {
                assertThat(actions(client, uri, text, at, at, "", List.of())).isEmpty();
                assertThat(actions(client, uri, text, other, other, "", List.of())).isNotEmpty();
                assertThat(actions(client, uri, text, 0, text.length(), "", List.of())).isNotEmpty()
                        .extracting(LspCodeAction::toString).noneMatch(action -> action.contains("d.xini"));
            }
            client.notify("workspace/didChangeWatchedFiles", Json.parse("{\"changes\":[{\"uri\":\""
                    + included.toUri() + "\",\"type\":" + (isDeleted ? 3 : 2) + "}]}"));
            final List<LspDiagnostic> next = client.awaitDiagnostics(uri).diagnostics();
            assertThat(next.stream().anyMatch(message -> message.message().contains("d.xini"))).isEqualTo(isDeleted);
        }
    }

    /**
     * Verifies that a file keeps its known text when its folder is gone as well, as on a drive out of reach.
     *
     * @param folder the workspace
     * @throws IOException if a file cannot be written
     */
    @Test
    @DisplayName("the fixes rest on the known text of an included file whose folder is gone")
    void missingFolder(@NotNull @TempDir final Path folder) throws IOException {
        final String text = GIVEN.replace("d.xini", "drive/d.xini");
        final Path included = Files.createDirectory(folder.resolve("drive")).resolve("d.xini");
        final String uri = folder.resolve("a.xini").toUri().toString();
        Files.writeString(included, GIVING.formatted("long { 1L }"));
        final int at = text.indexOf("give();");
        try (LspTestClient client = inFolder(server(() -> 0L), folder, text)) {
            final List<String> before = actions(client, uri, text, at, at, "", List.of()).stream()
                    .map(LspCodeAction::title).toList();
            assertThat(before).isNotEmpty();
            Files.delete(included);
            assertThat(actions(client, uri, text, at, at, "", List.of())).as("only the file is gone").isEmpty();
            Files.delete(included.getParent());
            assertThat(actions(client, uri, text, at, at, "", List.of())).extracting(LspCodeAction::title)
                    .isEqualTo(before);
        }
    }

    /**
     * Verifies that an included file that is or becomes empty is read like any other and never edited.
     *
     * @param folder the workspace
     * @throws IOException if a file cannot be written
     */
    @Test
    @DisplayName("an included file that was empty or is empty now gets no edit")
    void emptyFile(@NotNull @TempDir final Path folder) throws IOException {
        final String text = GIVEN;
        final Path included = folder.resolve("d.xini");
        final String uri = folder.resolve("a.xini").toUri().toString();
        final int at = text.indexOf("give();");
        Files.writeString(included, "");
        try (LspTestClient client = inFolder(server(() -> 0L), folder, text)) {
            assertThat(client.awaitDiagnostics(uri).diagnostics()).isNotEmpty();
            Files.writeString(included, GIVING.formatted("int { 1 }"));
            assertThat(actions(client, uri, text, 0, text.length(), "", List.of())).isEmpty();
        }
        Files.writeString(included, GIVING.formatted("long { 1L }"));
        try (LspTestClient client = inFolder(server(() -> 0L), folder, text)) {
            assertThat(actions(client, uri, text, at, at, "", List.of())).isNotEmpty();
            Files.writeString(included, "");
            assertThat(actions(client, uri, text, at, at, "", List.of())).isEmpty();
        }
        assertThat(included).isEmptyFile();
    }

    /**
     * Verifies that a file that is deleted without a notice is missing for the fixes as well.
     *
     * @param folder the workspace
     * @throws IOException if a file cannot be written
     */
    @Test
    @DisplayName("the fixes stay when a closed included file is deleted without a notice")
    void deletedFile(@NotNull @TempDir final Path folder) throws IOException {
        final String text = including(true);
        final Path included = folder.resolve("d.xini");
        final String uri = folder.resolve("a.xini").toUri().toString();
        Files.writeString(included, GENERIC);
        try (LspTestClient client = inFolder(server(() -> 0L), folder, text)) {
            assertThat(client.awaitDiagnostics(uri).diagnostics()).extracting(LspDiagnostic::message)
                    .noneMatch(message -> message.contains("d.xini"));
            assertThat(isTypeOffered(client, folder, text)).isTrue();
            Files.delete(included);
            final int offset = text.indexOf("1.5");
            for (int request = 0; request < 2; request++) {
                assertThat(actions(client, uri, text, offset, offset, "", List.of())).extracting(LspCodeAction::title)
                        .contains("Change type to 'double'");
            }
        }
    }

    /**
     * Verifies that line ends and a byte order mark alone make no file a changed one.
     *
     * @param start what the file begins with
     * @param end its line end
     * @param folder the workspace
     * @throws IOException if a file cannot be written
     */
    @ParameterizedTest
    @CsvSource({"'', CRLF", "BOM, LF", "BOM, CRLF"})
    @DisplayName("line ends and a byte order mark of an included file do not count as a change")
    void writtenOtherwise(@NotNull final String start, @NotNull final String end, @NotNull @TempDir final Path folder)
            throws IOException {
        final String text = including(true);
        final String uri = folder.resolve("a.xini").toUri().toString();
        final Path included = folder.resolve("d.xini");
        final String other = (start.isEmpty() ? "" : "\uFEFF")
                + GENERIC.replace("\n", end.equals("LF") ? "\n" : "\r\n");
        for (final String first : List.of(other, GENERIC)) {
            Files.writeString(included, first);
            try (LspTestClient client = inFolder(server(() -> 0L), folder, text)) {
                assertThat(client.awaitDiagnostics(uri).diagnostics()).isNotEmpty();
                assertThat(isTypeOffered(client, folder, text)).isTrue();
                Files.writeString(included, first.equals(other) ? GENERIC : other);
                assertThat(isTypeOffered(client, folder, text)).isTrue();
                assertThat(client.notifications()).extracting(RpcNotification::method)
                        .doesNotContain("window/logMessage");
            }
        }
    }

    /**
     * Writes a file that includes another one and has a mistake whose fix depends on it.
     *
     * @param within whether the other file lies in the same folder, else in the one above
     * @return the text
     */
    @NotNull
    private static String including(final boolean within) {
        return HEAD + "#include '" + (within ? "" : "../") + "d.xini'\n"
                + "script { use app.lib::lim; }\na: int = ${ let v: int = 1.5; lim(v); 1 }\n";
    }

    @Test
    @DisplayName("a request on a slow machine offers what it could check in time")
    void timeLimit() {
        final String text = HEAD + "port = 1\nport = 2\nhost = 1\nhost = 2\n";
        final AtomicLong clock = new AtomicLong();
        for (final long step : new long[] {0, 300}) {
            try (LspTestClient client = LspTestClient.start(
                    server(() -> clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(step))), Duration.ofSeconds(20))) {
                client.initialize(ClientCapabilityPresets.vscodeLike());
                client.open(URI, "xini", text);
                final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
                assertThat(actions(client, text, 0, text.length(), "", shown)).extracting(LspCodeAction::title)
                        .filteredOn(title -> title.startsWith("Remove second")).hasSize(step == 0 ? 2 : 1);
            }
        }
    }

    @Test
    @DisplayName("the next request at a mistake checks what the one before did not reach, and an edit begins anew")
    void timeLimitGoesOn() {
        final String text = HEAD + "script { fn f() -> int { if 20 >= asdasd { 0 } else { 5 } } }\n";
        final AtomicLong clock = new AtomicLong();
        try (LspTestClient client = LspTestClient.start(
                server(() -> clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(300))), Duration.ofSeconds(20))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "xini", text);
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            final List<String> all = List.of("Create local variable 'asdasd'", "Create parameter 'asdasd'",
                    "Create constant 'asdasd'", "Create function 'asdasd'");
            for (int request = 1; request <= 5; request++) {
                assertThat(actions(client, text, text.indexOf("asdasd"), "", shown)).extracting(LspCodeAction::title)
                        .as("request %d", request).containsExactlyElementsOf(all.subList(0, Math.min(request, 4)));
            }
            final String edited = text + "a = 1\n";
            client.change(URI, List.of(new LspContentChange(null, edited)));
            assertThat(actions(client, edited, edited.indexOf("asdasd"), "", client.awaitDiagnostics(URI)
                    .diagnostics())).hasSize(1);
        }
    }

    @ParameterizedTest(name = "a load takes {0} ms: {1} offers")
    @DisplayName("a request has half a second for three checks and a fifth of a second for more")
    @CsvSource({"10, 4", "40, 3", "1000, 1"})
    void timeOfRequest(final long load, final int offers) {
        final String text = HEAD + "script { fn f() -> int { if 20 >= asdasd { 0 } else { 5 } } }\n";
        final AtomicLong clock = new AtomicLong();
        // the clock is read three times for a check
        try (LspTestClient client = LspTestClient.start(
                server(() -> clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(load))), Duration.ofSeconds(20))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "xini", text);
            assertThat(actions(client, text, text.indexOf("asdasd"), "", client.awaitDiagnostics(URI).diagnostics()))
                    .hasSize(offers);
        }
    }

    @Test
    @DisplayName("requests at several places of a long file offer the same as requests in a file of its own")
    void severalPlaces() {
        final StringBuilder keys = new StringBuilder();
        for (int key = 0; key < 400; key++) {
            keys.append("key").append(key).append(": int = ").append(key).append('\n');
        }
        final String text = HEAD + "[a]\nport: int = \"5\"\n[b]\nhost: boolean = \"true\"\n[c]\n" + keys;
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            for (int round = 0; round < 2; round++) {
                assertThat(actions(client, text, text.indexOf("\"5\""), "", shown)).extracting(LspCodeAction::title)
                        .containsExactly("Change type to 'string'", "Change to '5'");
                assertThat(actions(client, text, text.indexOf("\"true\""), "", shown))
                        .extracting(LspCodeAction::title)
                        .containsExactly("Change type to 'string'", "Change to 'true'");
            }
            // now another place needs the type of the first key
            final String edited = text.replace("[b]\n", "[b]\nsum: int = ${ root.a.port + 1 }\n");
            client.change(URI, List.of(new LspContentChange(null, edited)));
            assertThat(actions(client, edited, edited.indexOf("\"5\""), "", client.awaitDiagnostics(URI)
                    .diagnostics())).extracting(LspCodeAction::title).containsExactly("Change to '5'");
        }
    }

    @Test
    @DisplayName("a call under a key without a type gets its missing argument, and only `todo()` is left to write")
    void missingArgumentWithoutType() {
        final String text = HEAD + "a = ${ max(1) }\n";
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            final LspCodeAction action = actions(client, text, text.indexOf("max"), "", shown).stream()
                    .filter(one -> one.title().startsWith("Add missing")).findFirst().orElseThrow();
            final String changed = apply(text, action);
            assertThat(changed).isEqualTo(HEAD + "a = ${ max(1, todo()) }\n");

            client.change(URI, List.of(new LspContentChange(null, changed)));
            assertThat(client.awaitDiagnostics(URI).diagnostics()).allSatisfy(
                    left -> assertThat(left.message()).contains("`never`"));
        }
    }

    @Test
    @DisplayName("the caret in an inner call repairs that call only")
    void innerCall() {
        final String text = HEAD + "script { fn q(n: int) -> int = n; }\na = ${ q(q(1, 2), 3) }\n";
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            assertThat(actions(client, text, text.indexOf("q(1"), "", shown)).filteredOn(
                    one -> one.title().startsWith("Remove last")).singleElement()
                    .satisfies(one -> assertThat(apply(text, one)).endsWith("a = ${ q(q(1), 3) }\n"));
            assertThat(actions(client, text, text.indexOf("q(q"), "", shown)).filteredOn(
                    one -> one.title().startsWith("Remove last")).singleElement()
                    .satisfies(one -> assertThat(apply(text, one)).endsWith("a = ${ q(q(1, 2)) }\n"));
        }
    }

    /**
     * Checks the file that includes the changed one: a word that it relies on does not leave with a change of the whole
     * file.
     */
    @Test
    @DisplayName("the action for the whole file leaves the word `final`")
    void finalStays() {
        final String text = HEAD + "final a = ${ 1 }\nopen [s]\nfinal b = ${ 1 }\nfinal open c = ${ 1 }\n";
        try (LspTestClient client = start(text)) {
            assertThat(client.awaitDiagnostics(URI).diagnostics()).isNotEmpty();
            assertThat(actions(client, text, 0, "source.fixAll", List.of())).isEmpty();
        }
    }

    @ParameterizedTest(name = "{0} lines: {1}")
    @DisplayName("a removal is offered up to 4,000 lines, where checking it is quick enough")
    @CsvSource({"4000, true", "4001, false"})
    void removalInLongFile(final int lines, final boolean isOffered) {
        final String text = HEAD + "a = ${ let n = 2; 1 }\n"
                + "; more\n".repeat(lines - 1 - (int) HEAD.lines().count());
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            final List<String> titles = actions(client, text, text.indexOf("n = 2"), "", shown).stream()
                    .map(LspCodeAction::title).toList();

            assertThat(titles).contains("Change to '_n'");
            assertThat(titles.contains("Remove unused variable 'n'")).isEqualTo(isOffered);
        }
    }

    @Test
    @DisplayName("a variable can go when that leaves another one unused, which can go next")
    void removalAfterRemoval() {
        final String text = HEAD + "a = ${ let m = 1; let n = m; 3 }\n";
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            final LspCodeAction first = actions(client, text, text.indexOf("n = m"), "", shown).stream()
                    .filter(one -> one.title().equals("Remove unused variable 'n'")).findFirst().orElseThrow();
            final String between = apply(text, first);
            assertThat(between).isEqualTo(HEAD + "a = ${ let m = 1; 3 }\n");

            client.change(URI, List.of(new LspContentChange(null, between)));
            final List<LspDiagnostic> left = client.awaitDiagnostics(URI).diagnostics();
            assertThat(left).extracting(LspDiagnostic::message).containsExactly("variable `m` is never used");
            final LspCodeAction second = actions(client, between, between.indexOf("m = 1"), "", left).stream()
                    .filter(one -> one.title().equals("Remove unused variable 'm'")).findFirst().orElseThrow();
            assertThat(apply(between, second)).isEqualTo(HEAD + "a = ${ 3 }\n");
        }
    }

    @Test
    @DisplayName("removing a function leaves the methods of a structure with the same name")
    void functionBesideStructure() {
        final String text = HEAD + """
                script {
                    struct Box { w: int }
                    impl Box { fn half(self) -> int = self.w; }
                    fn Box() -> int = 1;
                }
                a = 1
                """;
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            final LspCodeAction action = actions(client, text, text.indexOf("Box()"), "", shown).stream()
                    .filter(one -> one.title().equals("Remove unused function 'Box'")).findFirst().orElseThrow();

            assertThat(apply(text, action)).isEqualTo(HEAD + """
                    script {
                        struct Box { w: int }
                        impl Box { fn half(self) -> int = self.w; }
                    }
                    a = 1
                    """);
        }
    }

    @Test
    @DisplayName("removing an unused variable stands before marking it, and neither is applied to a whole file")
    void removalIsFirst() {
        final String text = HEAD + "script { const S: int = 1; }\na = ${ let n = 2; 1 }\n";
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();

            assertThat(actions(client, text, text.indexOf("n = 2"), "", shown)).extracting(LspCodeAction::title)
                    .startsWith("Remove unused variable 'n'", "Change to '_n'");
            assertThat(actions(client, text, 0, "source.fixAll", List.of())).isEmpty();
        }
    }

    @Test
    @DisplayName("an unused constant can be removed although its own value is wrong")
    void removalDespiteAnError() {
        final String text = HEAD + "script {\n    const S: Health1 = 1hb;\n\n    type ZoneName = string;\n}\na = 1\n";
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            final LspCodeAction action = actions(client, text, text.indexOf("S:"), "", shown).stream()
                    .filter(one -> one.title().equals("Remove unused constant 'S'")).findFirst().orElseThrow();

            assertThat(apply(text, action)).isEqualTo(HEAD
                    + "script {\n    type ZoneName = string;\n}\na = 1\n");
        }
    }

    @Test
    @DisplayName("a file without a marker gets one")
    void marker() {
        final String text = "a = 1\n";
        try (LspTestClient client = start(text)) {
            assertThat(client.awaitDiagnostics(URI).diagnostics()).hasSize(1);
            final LspCodeAction action = actions(client, text, 0, "", List.of()).getFirst();

            assertThat(action.title()).isEqualTo("Add '#xini 1' as first line");
            assertThat(apply(text, action)).isEqualTo("#xini 1\na = 1\n");
        }
    }

    @Test
    @DisplayName("the action for the whole file applies the certain fixes and no other")
    void fixAll() {
        final String text = HEAD + """
                script {
                    fn wide(x: long) -> long = x;
                    fn text(x: string) -> string = x;
                }
                n: int = 3
                a = ${ wide(self.n) }
                b = ${ text(self.n) }
                c = ${ wide(self.n) }
                """;
        try (LspTestClient client = start(text)) {
            client.awaitDiagnostics(URI);
            final List<LspCodeAction> actions = actions(client, text, 0, "source.fixAll", List.of());

            assertThat(actions).hasSize(1);
            assertThat(apply(text, actions.getFirst())).isEqualTo(HEAD + """
                    script {
                        fn wide(x: long) -> long = x;
                        fn text(x: string) -> string = x;
                    }
                    n: int = 3
                    a = ${ wide(self.n.to<long>()) }
                    b = ${ text(self.n) }
                    c = ${ wide(self.n.to<long>()) }
                    """);
        }
    }

    @Test
    @DisplayName("two missing imports of a file without a script block never give two blocks")
    void importsTogether() {
        final String text = "#xini 1\n#scripts allow\n#include 'lib.xini'\na = ${ helper(2) }\nb = ${ LIMIT }\n";
        try (LspTestClient client = start(text)) {
            client.awaitDiagnostics(URI);
            final String once = apply(text, actions(client, text, 0, "source.fixAll", List.of()).getFirst());

            assertThat(once.split("script \\{", -1)).hasSize(2);
            client.change(URI, List.of(new LspContentChange(null, once)));
            assertThat(client.awaitDiagnostics(URI).diagnostics()).hasSize(1);
            final String twice = apply(once, actions(client, once, 0, "source.fixAll", List.of()).getFirst());

            assertThat(twice.split("script \\{", -1)).hasSize(2);
            assertThat(twice).contains("use app.lib::helper;", "use app.lib::LIMIT;");
            client.change(URI, List.of(new LspContentChange(null, twice)));
            assertThat(client.awaitDiagnostics(URI).diagnostics()).isEmpty();
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the first request for a file that was opened right after another one has its fixes")
    @ValueSource(strings = {"", "#include 'v.xini'\n"})
    void firstRequest(@NotNull final String line, @NotNull @TempDir final Path folder) throws IOException {
        final String text = HEAD + "#include 'u.xini'\nm: Wight = 5kg\n";
        final String uri = folder.resolve("a.xini").toUri().toString();
        final String other = folder.resolve("u.xini").toUri().toString();
        Files.writeString(folder.resolve("v.xini"), HEAD + "n: int = 1\n");
        final Queue<Runnable> searches = new ConcurrentLinkedQueue<>();
        final ClosedIncludingTexts including = new ClosedIncludingTexts(searches::add, () -> 0L);
        try (LspTestClient client = LspTestClient.start(observing(including), Duration.ofSeconds(20))) {
            client.initialize(new LspInitializeParams(null, null, null, null, ClientCapabilityPresets.vscodeLike(),
                    null, null, List.of(new LspWorkspaceFolder(folder.toUri().toString(), "own"))));
            client.open(other, "xini", HEAD + line + "unit Weight: long { g = 1, kg = 1000g }\n");
            client.open(uri, "xini", text);
            client.awaitDiagnostics(uri);
            client.awaitDiagnostics(other);
            for (int left = 20; left > 0 && !searches.isEmpty(); left--) {
                searches.remove().run();
            }

            final int place = text.indexOf("Wight");
            assertThat(actions(client, uri, text, place, place, "quickfix", List.of()))
                    .extracting(LspCodeAction::title).contains("Create quantity type 'Wight'");
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a file that begins with a comment, or has no place for a new item, has its other fixes")
    @CsvSource(delimiter = '|', value = {
            "#!/usr/bin/xini\\n#xini 1\\nname: strin = \"a\"\\n | strin | Change to 'string'",
            "; Server settings of the shop\\n; Do not edit by hand\\n[server]\\nport = 8080\\nname: strin = \"a\"\\n"
                    + "| strin | Change to 'string'",
            "; my file\\n#xini 1\\n#scripts allow\\nfn f(n: int) -> int = n\\nname: strin = \"a\"\\n | strin "
                    + "| Change to 'string'",
            "#xini 1\\n#scripts allow\\n#scripts allow\\nname: strin = ${ double(2) }\\n | strin | Change to 'string'",
            "; my file\\n#xini 1\\n#scripts allow\\nname: strin = ${ Color::Red }\\n | strin | Change to 'string'"})
    void behindComment(@NotNull final String written, @NotNull final String word, @NotNull final String title) {
        final String text = written.replace("\\n", "\n");
        try (LspTestClient client = start(text)) {
            client.awaitDiagnostics(URI);
            assertThat(actions(client, text, text.indexOf(word), "quickfix", List.of()))
                    .extracting(LspCodeAction::title).contains(title);
            // the whole file, with every mistake in it
            assertThat(actions(client, URI, text, 0, text.length(), "quickfix", List.of()))
                    .extracting(LspCodeAction::title).contains(title);
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a new item stands above the comments of its key, and below a licence with a blank line below it")
    @CsvSource(delimiter = '|', value = {
            "; how far\\nz: Zone = 5km\\n | unit Zone { km = 1 }\\n\\n; how far\\nz: Zone = 5km\\n",
            "\uFEFF; how\\n; far\\nz: Zone = 5km\\n | \uFEFFunit Zone { km = 1 }\\n\\n; how\\n; far\\n"
                    + "z: Zone = 5km\\n",
            "#!/usr/bin/xini\\n; how far\\nz: Zone = 5km\\n | #!/usr/bin/xini\\nunit Zone { km = 1 }\\n\\n"
                    + "; how far\\nz: Zone = 5km\\n",
            "; Licence\\n\\n/// How far.\\nz: Zone = 5km\\n | ; Licence\\n\\nunit Zone { km = 1 }\\n\\n"
                    + "/// How far.\\nz: Zone = 5km\\n",
            "; Licence\\n\\n; how far\\nz: Zone = 5km\\n | ; Licence\\n\\nunit Zone { km = 1 }\\n\\n; how far\\n"
                    + "z: Zone = 5km\\n"})
    void aboveComments(@NotNull final String before, @NotNull final String after) {
        final String text = before.replace("\\n", "\n");
        try (LspTestClient client = start(text)) {
            client.awaitDiagnostics(URI);
            final LspCodeAction action = actions(client, text, text.indexOf("Zone"), "quickfix", List.of()).stream()
                    .filter(one -> one.title().equals("Create quantity type 'Zone'")).findFirst().orElseThrow();

            assertThat(apply(text, action)).isEqualTo(after.replace("\\n", "\n"));
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a `#xini` line that is not the first one moves to the top")
    @CsvSource(delimiter = '|', quoteCharacter = '^', value = {
            "; my file\\n#xini 1\\na = 1\\n | Move '#xini' to the top | #xini 1\\n; my file\\na = 1\\n",
            "; my file\\r\\n#xini 1\\r\\na = 1\\r\\n | Move '#xini' to the top "
                    + "| #xini 1\\r\\n; my file\\r\\na = 1\\r\\n",
            "\uFEFF; my file\\n#xini 1 | Move '#xini' to the top | \uFEFF#xini 1\\n; my file\\n",
            "#!/usr/bin/xini\\n; my file\\n  #xini 1\\na = 1\\n | Move '#xini' to the top "
                    + "| #!/usr/bin/xini\\n#xini 1\\n; my file\\na = 1\\n",
            "^  #xini 1\\na = 1\\n^ | Remove indentation of '#xini' | #xini 1\\na = 1\\n"})
    void marker(@NotNull final String before, @NotNull final String title, @NotNull final String after) {
        final String text = before.replace("\\n", "\n").replace("\\r", "\r");
        try (LspTestClient client = start(text)) {
            client.awaitDiagnostics(URI);
            final List<LspCodeAction> offered = actions(client, text, text.indexOf("#xini"), "quickfix", List.of());

            assertThat(offered).extracting(LspCodeAction::title).containsExactly(title);
            assertThat(apply(text, offered.getFirst()))
                    .isEqualTo(after.replace("\\n", "\n").replace("\\r", "\r"));
        }
    }

    @Test
    @DisplayName("a second `#xini` line does not move above the first one")
    void secondMarker() {
        final String text = "#xini 1\na = 1\n#xini 1\n";
        try (LspTestClient client = start(text)) {
            client.awaitDiagnostics(URI);
            assertThat(actions(client, text, text.lastIndexOf("#xini"), "quickfix", List.of()))
                    .extracting(LspCodeAction::title).doesNotContain("Move '#xini' to the top");
        }
    }

    @Test
    @DisplayName("a quantity type can go in a long file when a key above it has documentation")
    void removalBehindDocumentation() {
        final StringBuilder lines = new StringBuilder(HEAD);
        for (int key = 0; key < 250; key++) {
            final StringBuilder _ = lines.append("k").append(key).append(" = 1\n");
        }
        final String text = lines + "/// Where it listens.\nport = 80\nunit Health { hp = 1 }\nlast = 1\n";
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();

            assertThat(actions(client, text, text.indexOf("Health"), "", shown)).extracting(LspCodeAction::title)
                    .contains("Remove unused quantity type 'Health'");
        }
    }

    @Test
    @DisplayName("a fix that fails leaves the others, and the log names the failure without a text of the file")
    void failure() {
        final String text = HEAD + "name: Wight = 5kg\nn: int = ${ double(2) }\n";
        final PrintStream before = System.err;
        final ByteArrayOutputStream errors = new ByteArrayOutputStream();
        System.setErr(new PrintStream(errors, true, StandardCharsets.UTF_8));
        final LanguageFeatures features = XiniLanguageFeatures.builder(XiniParseOptions.defaults()).codeActions(
                new XiniCodeActions((_, word, _) -> {
                    throw new IllegalStateException(word.pattern());
                }, () -> 0L, XiniDiagnostics.INSTANCE), Set.of(CodeActionKind.QUICK_FIX)).build();
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(features), Duration.ofSeconds(20))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "xini", text);
            client.awaitDiagnostics(URI);
            // the second request fails at the same place, which the log has already
            for (int request = 0; request < 2; request++) {
                assertThat(actions(client, URI, text, 0, text.length(), "quickfix", List.of()))
                        .extracting(LspCodeAction::title).contains("Create function 'double'")
                        .doesNotContain("Create quantity type 'Wight'");
            }
        } finally {
            System.setErr(before);
        }
        assertThat(errors.toString(StandardCharsets.UTF_8).lines()).singleElement().asString()
                .matches("a quick fix failed and is left out: java\\.lang\\.IllegalStateException at "
                        + "QuickFixServerTest\\.java:\\d+");
    }

    @Test
    @DisplayName("a similar quantity type of an included file comes first, with the name of the file")
    void includedQuantity() {
        final String text = HEAD + "#include 'u.xini'\nunit Wights: long { kg = 1 }\nm: Wight = 5kg\n";
        try (LspTestClient client = LspTestClient.start(server(() -> 0L), Duration.ofSeconds(20))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open("file:///w/u.xini", "xini", "#xini 1.1\n#module app.u\n"
                    + "pub unit Weight: long { g = 1, kg = 1000g }\nunit Wighd: long { kg = 1 }\n");
            client.open(URI, "xini", text);
            client.awaitDiagnostics(URI);

            final List<LspCodeAction> offered = actions(client, text, text.indexOf("Wight ="), "quickfix", List.of());
            assertThat(offered).extracting(LspCodeAction::title)
                    .containsExactly("Change to 'app.u::Weight' from 'u.xini'", "Change to 'Wights'",
                            "Create quantity type 'Wight'");
            assertThat(apply(text, offered.getFirst())).contains("m: app.u::Weight = 5kg");
        }
    }

    @Test
    @DisplayName("the missing arms of a new variant take part of the time and are remembered")
    void armsInTime() {
        final String text = HEAD + "script {\n    enum M { Fast }\n    fn q(m: M) -> int {\n"
                + "        match m {\n            M::Fast => 1,\n        }\n    }\n}\na: int = ${ q(M::Slow) }\n";
        final AtomicLong clock = new AtomicLong();
        try (LspTestClient client = LspTestClient.start(server(() -> clock.addAndGet(1_000_000_000L)),
                Duration.ofSeconds(20))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "xini", text);
            client.awaitDiagnostics(URI);

            final int place = text.indexOf("Slow");
            assertThat(actions(client, text, place, "quickfix", List.of())).extracting(LspCodeAction::title)
                    .noneMatch(title -> title.startsWith("Create variant"));
            assertThat(actions(client, text, place, "quickfix", List.of())).extracting(LspCodeAction::title)
                    .contains("Create variant 'Slow' in 'M' and the missing arms");
        }
    }

    @Test
    @DisplayName("a file of thousands of lines has the same fixes as a short one, at the same places")
    void longFile() {
        final String use = "script {\n    fn half(n: int) -> int = n / 2;\n}\n[own]\na: int = ${ hlaf(asdasd) }\n";
        final StringBuilder keys = new StringBuilder("[data]\n");
        for (int key = 0; key < 1_500; key++) {
            final StringBuilder _ = keys.append("key_").append(key).append(": int = ").append(key).append('\n');
        }
        final String shortText = HEAD + use;
        final String longText = HEAD + keys + use + keys.toString().replace("key_", "late_")
                .replace("[data]", "[more]");
        final List<List<String>> results = new ArrayList<>();
        for (final String text : List.of(shortText, longText)) {
            try (LspTestClient client = LspTestClient.start(server(() -> 0L), Duration.ofSeconds(20))) {
                client.initialize(ClientCapabilityPresets.vscodeLike());
                client.open(URI, "xini", text);
                client.awaitDiagnostics(URI);
                final List<String> found = new ArrayList<>();
                for (final String name : List.of("hlaf", "asdasd")) {
                    for (final LspCodeAction action : actions(client, text, text.indexOf(name), "quickfix",
                            List.of())) {
                        final String changed = apply(text, action);
                        found.add(action.title() + "\n" + changed.replaceAll(
                                "(?m)^(?:(?:key_|late_)\\d+: int = \\d+|\\[data]|\\[more])\n", ""));
                    }
                }
                results.add(found);
            }
        }

        assertThat(results.getFirst()).hasSizeGreaterThan(4);
        assertThat(results.getLast()).isEqualTo(results.getFirst());
    }

    @Test
    @DisplayName("a fix that two mistakes share is listed once")
    void sharedFix() {
        final String text = "#xini 1\n#scripts allow\n#include 'lib.xini'\na = ${ helper(2) + helper(3) }\n";
        try (LspTestClient client = start(text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(URI).diagnostics();
            assertThat(shown).hasSize(2);
            final List<LspCodeAction> actions = actions(client, text, text.indexOf("helper"),
                    text.lastIndexOf("helper") + 1, "quickfix", shown);

            assertThat(actions).extracting(LspCodeAction::title).containsExactly("Add 'use app.lib::helper;'",
                    "Create function 'helper'");
            assertThat(actions).allSatisfy(action -> assertThat(action.diagnostics()).hasSize(2));
        }
    }

    @Test
    @DisplayName("the request to run scripts is offered by hand only and grants nothing")
    void scripts() {
        final String text = "#xini 1\na = ${ 1 }\n";
        try (LspTestClient client = start(text)) {
            client.awaitDiagnostics(URI);
            final LspCodeAction action = actions(client, text, text.indexOf("${"), "", List.of()).getFirst();

            assertThat(action.title()).isEqualTo("Request script execution with '#scripts allow' "
                    + "(the host must still grant it)");
            assertThat(action.kind()).isEqualTo("quickfix.scripts.allow");
            assertThat(action.isPreferred()).isNotEqualTo(Boolean.TRUE);
            assertThat(apply(text, action)).isEqualTo("#xini 1\n#scripts allow\na = ${ 1 }\n");
            assertThat(actions(client, text, text.indexOf("${"), "source.fixAll", List.of())).isEmpty();
            assertThat(actions(client, text, text.indexOf("${"), "source", List.of())).isEmpty();
        }
    }

    @ParameterizedTest
    @DisplayName("nobody is asked to run scripts where the author has decided")
    @ValueSource(strings = {"deny", "text"})
    void decided(@NotNull final String word) {
        final String text = "#xini 1\n#scripts " + word + "\na = ${ 1 }\n";
        try (LspTestClient client = start(text)) {
            client.awaitDiagnostics(URI);
            assertThat(actions(client, text, text.indexOf("${"), "", List.of())).isEmpty();
        }
    }

    @Test
    @DisplayName("an edit names the version of the text it was made for")
    void version() {
        final String text = HEAD + "a = ${ let n = 1; n = 2; n }\n";
        final int place = text.indexOf("n = 2");
        try (LspTestClient client = start(text)) {
            client.awaitDiagnostics(URI);
            assertThat(edit(actions(client, text, place, "", List.of()).getFirst()).textDocument().version())
                    .isEqualTo(1);
            final String moved = text.replace("a = ", "# moved\na = ");
            client.change(URI, List.of(new LspContentChange(null, moved)));
            final LspCodeAction action = actions(client, moved, moved.indexOf("n = 2"), "", List.of()).getFirst();
            assertThat(edit(action).textDocument().version()).isEqualTo(2);
            assertThat(apply(moved, action)).isEqualTo(HEAD + "# moved\na = ${ let mut n = 1; n = 2; n }\n");
        }
    }

    /**
     * Starts a server with one open document beside the files {@code b.xini} and {@code lib.xini}.
     *
     * @param text the text of the document
     * @return the client of the server
     */
    @NotNull
    private static LspTestClient start(@NotNull final String text) {
        final LspTestClient client = LspTestClient.start(server(() -> 0L), Duration.ofSeconds(20));
        client.initialize(ClientCapabilityPresets.vscodeLike());
        client.open("file:///w/b.xini", "xini", HEAD
                + "open hook = ${ 1 }\nopen fn rate(x: int) -> int = x\nopen spare = ${ 1 }\n"
                + "open secret pass = \"x\"\n");
        client.open("file:///w/lib.xini", "xini", """
                #xini 1
                #module app.lib
                #scripts allow
                script {
                    pub fn helper(x: int) -> int = x * 2;
                    pub const LIMIT: int = 5;
                    pub enum Shade { Dark }
                }
                """);
        client.open(URI, "xini", text);
        return client;
    }

    /**
     * Asks for the actions at a place.
     *
     * @param client the client
     * @param text the text of the document
     * @param offset the place
     * @param only the kind to ask for, or an empty text for every kind
     * @param shown the diagnostics that the editor shows there
     * @return the actions in the order of the server
     */
    @NotNull
    private static List<LspCodeAction> actions(@NotNull final LspTestClient client, @NotNull final String text,
                                               final int offset, @NotNull final String only,
                                               @NotNull final List<LspDiagnostic> shown) {
        return actions(client, text, offset, offset, only, shown);
    }

    /**
     * Asks for the actions of a selection.
     *
     * @param client the client
     * @param text the text of the document
     * @param from the start of the selection
     * @param to the end of the selection
     * @param only the kind to ask for, or an empty text for every kind
     * @param shown the diagnostics that the editor shows there
     * @return the actions in the order of the server
     */
    @NotNull
    private static List<LspCodeAction> actions(@NotNull final LspTestClient client, @NotNull final String text,
                                               final int from, final int to, @NotNull final String only,
                                               @NotNull final List<LspDiagnostic> shown) {
        return actions(client, URI, text, from, to, only, shown);
    }

    /**
     * Prepares a server whose checks see a clock of the test, so that the load of the machine decides nothing.
     *
     * @param clock the clock, in nanoseconds
     * @return the server
     */
    @NotNull
    private static LanguageServer.Builder server(@NotNull final LongSupplier clock) {
        return server(new ClosedIncludingTexts(Runnable::run, () -> 0L), clock);
    }

    /**
     * Prepares a server with a search for including files that the test controls.
     *
     * @param including the search
     * @param clock the clock of the checks, in nanoseconds
     * @return the server
     */
    @NotNull
    private static LanguageServer.Builder server(@NotNull final ClosedIncludingTexts including,
                                                 @NotNull final LongSupplier clock) {
        return XiniServer.builder(XiniLanguageFeatures.builder(XiniParseOptions.defaults()).codeActions(
                new XiniCodeActions(including, clock, XiniDiagnostics.INSTANCE,
                        QuickFixServerTest::unexpected),
                Set.of(CodeActionKind.QUICK_FIX, CodeActionKind.REFACTOR_REWRITE,
                        CodeActionKind.REFACTOR_INLINE)).build());
    }

    /**
     * Prepares a server that shows a search every document that it checks, as the server of a user does.
     *
     * @param including the search
     * @return the server
     */
    @NotNull
    private static LanguageServer.Builder observing(@NotNull final ClosedIncludingTexts including) {
        return XiniServer.builder(XiniLanguageFeatures.builder(XiniParseOptions.defaults())
                .diagnostics((context, diagnostics) -> {
                    including.observe(context);
                    XiniDiagnostics.INSTANCE.diagnostics(context, diagnostics);
                })
                .codeActions(new XiniCodeActions(including, () -> 0L, XiniDiagnostics.INSTANCE,
                        QuickFixServerTest::unexpected),
                        Set.of(CodeActionKind.QUICK_FIX, CodeActionKind.REFACTOR_REWRITE,
                        CodeActionKind.REFACTOR_INLINE)).build());
    }

    /**
     * Ends a request in which a fix failed, which would look like a mistake without a fix otherwise.
     *
     * @param line the line for the log
     * @throws AssertionError always
     */
    private static void unexpected(@NotNull final String line) {
        throw new AssertionError(line);
    }

    /**
     * Opens a document in a workspace folder.
     *
     * @param server the server
     * @param folder the folder
     * @param text the text of the document {@code a.xini} there
     * @return the client of the server
     */
    @NotNull
    private static LspTestClient inFolder(@NotNull final LanguageServer.Builder server, @NotNull final Path folder,
                                          @NotNull final String text) {
        final LspTestClient client = LspTestClient.start(server, Duration.ofSeconds(20));
        client.initialize(new LspInitializeParams(null, null, null, null, ClientCapabilityPresets.vscodeLike(), null,
                null, List.of(new LspWorkspaceFolder(folder.toUri().toString(), "own"))));
        client.open(folder.resolve("a.xini").toUri().toString(), "xini", text);
        return client;
    }

    /**
     * Asks for the actions of a range in any document.
     *
     * @param client the client
     * @param uri the address of the document
     * @param text the text of the document
     * @param from the start of the range
     * @param to the end of the range
     * @param only the kind to ask for, or an empty text for every kind
     * @param shown the diagnostics that the editor shows there
     * @return the actions in the order of the server
     */
    @NotNull
    private static List<LspCodeAction> actions(@NotNull final LspTestClient client, @NotNull final String uri,
                                               @NotNull final String text, final int from, final int to,
                                               @NotNull final String only,
                                               @NotNull final List<LspDiagnostic> shown) {
        final JsonValue answer = client.request("textDocument/codeAction", Json.parse("{\"textDocument\":{\"uri\":\""
                + uri + "\"},\"range\":{\"start\":" + position(text, from) + ",\"end\":" + position(text, to)
                + "},\"context\":{\"diagnostics\":" + Json.write(JsonCodecs.listOf(LspDiagnostic.CODEC).encode(shown))
                + (only.isEmpty() ? "" : ",\"only\":[\"" + only + "\"]") + "}}"));
        return answer instanceof final JsonArray array
                ? array.elements().stream().map(LspCodeAction.CODEC::decode).toList() : List.of();
    }

    /**
     * Writes an offset as a position of the protocol.
     *
     * @param text the text of the document
     * @param offset the offset
     * @return the position as JSON
     */
    @NotNull
    private static String position(@NotNull final String text, final int offset) {
        final int start = text.lastIndexOf('\n', offset - 1) + 1;
        return "{\"line\":" + text.substring(0, start).chars().filter(unit -> unit == '\n').count()
                + ",\"character\":" + (offset - start) + "}";
    }

    /**
     * Returns the edit of the one document that an action changes.
     *
     * @param action the action
     * @return the edit
     */
    @NotNull
    private static LspTextDocumentEdit edit(@NotNull final LspCodeAction action) {
        final List<LspTextDocumentEdit> edits = Objects.requireNonNull(Objects.requireNonNull(action.edit(), "edit")
                .documentChanges(), "documentChanges");
        assertThat(edits).hasSize(1);
        assertThat(edits.getFirst().textDocument().uri()).isEqualTo(URI);
        return edits.getFirst();
    }

    /**
     * Applies an action like an editor does.
     *
     * @param text the text of the document
     * @param action the action
     * @return the changed text
     */
    @NotNull
    private static String apply(@NotNull final String text, @NotNull final LspCodeAction action) {
        final List<LspTextEdit> edits = new ArrayList<>(edit(action).edits());
        edits.sort(Comparator.comparingInt((LspTextEdit change) -> offset(text, change.range().start())).reversed());
        final StringBuilder changed = new StringBuilder(text);
        for (final LspTextEdit change : edits) {
            changed.replace(offset(text, change.range().start()), offset(text, change.range().end()),
                    change.newText());
        }
        return changed.toString();
    }

    /**
     * Finds a position in a text.
     *
     * @param text the text
     * @param position the line and the character, from zero
     * @return the offset
     */
    private static int offset(@NotNull final String text, @NotNull final LspPosition position) {
        int start = 0;
        for (int line = 0; line < position.line(); line++) {
            start = text.indexOf('\n', start) + 1;
        }
        return start + position.character();
    }

    /**
     * One mistake and its quick fix.
     *
     * @param title the title of the fix
     * @param preferred whether its result is certain
     * @param before the text behind the header
     * @param after the changed text behind the header
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Fix(@NotNull String title, boolean preferred, @NotNull String before, @NotNull String after) {

        @Override
        @NotNull
        public String toString() {
            return this.title;
        }
    }
}
