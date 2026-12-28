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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntUnaryOperator;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Applies every quick fix that the editor offers over many small files.
 *
 * <p>A fix is applied as the server sends it. The message it is offered for is gone, no error is new, the other values
 * and every comment stay, and a second file that includes the changed one and replaces values of it loads as before.
 * A change that keeps the results also keeps the number and the order of the calls that the program sees.
 * Every name that was declared somewhere is declared there still, and whole statements are also put into an {@code if}.
 * The editor also shows no error that a load of the same file does not report.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class EditorFixesSweepTest {

    /**
     * Number of files.
     */
    private static final int FILES = 240;

    /**
     * Number of files that are open at the same time.
     */
    private static final int BATCH = 20;

    /**
     * Number of servers that work at the same time.
     */
    private static final int SERVERS = 4;

    /**
     * Longest time for all files, in seconds.
     */
    private static final int BOUND = 120;

    /**
     * Fewest fixes that the files get.
     */
    private static final int MINIMUM_FIXES = 540;

    /**
     * Fewest kinds of fixes, by the title up to the first name in it.
     */
    private static final int MINIMUM_KINDS = 50;

    /**
     * A module.
     */
    private static final String LIBRARY = """
            #xini 1
            #module app.lib
            #scripts allow
            script {
                pub fn helper(x: int) -> int = x * 2;
                pub const LIMIT: int = 77;
                pub enum Mode { Fast, Slow }
            }
            """;

    /**
     * A file with values to replace.
     */
    private static final String BASE = """
            #xini 1.1
            #scripts allow
            open hook = ${ 1 }
            closed = ${ 1 }
            final fixed = 1
            open fn rate(x: int) -> int = x
            size = 4
            """;

    /**
     * Marks a line whose file is included by no other.
     */
    private static final String REQUIRED = "required ";

    /**
     * What stands in front of everything else.
     */
    private static final List<String> HEADERS = List.of("", "; keep one\n", "#define DEBUG 1\n",
            "#if 1 == 1\nearly = 5 ; keep one\n#endif\n");

    /**
     * Script blocks.
     */
    private static final List<String> BLOCKS = List.of("", "", "script { }\n",
            "script {\n    /// keep two\n    fn own(x: int) -> int = x;\n}\n",
            "script {\n    const None: int = 5;\n    fn five() -> int = None;\n}\n",
            "script {\n    /// About it.\n    use app.lib::Mode;\n    // keep two\n    fn own() -> int = 3;\n}\n",
            "script {\n    use app.lib::helper; // keep two\n    use app.lib::LIMIT;\n}\n",
            "script {\n    fn five() -> int = 5;\n\n    /// About it.\n    @deprecated(\"five\")\n"
                    + "    fn six(n: int) -> int = if n > 0 { six(n - 1) } else { five() }; // keep two\n}\n",
            "script {\n    struct Box { w: int }\n\n    // keep two\n\n"
                    + "    impl Box { fn half(self) -> int = self.w / 2; }\n}\n",
            "script {\n    const ONE: int = 1;\n    fn two() -> int = ONE; // keep two\n    type Text = string;\n}\n",
            "script {\n    /// About it.\n    unit Health { hp = 1 }\n    // keep two\n"
                    + "    const FULL: Health = 1hp;\n}\n",
            "script { unit Health { hp = 1 } }\n", "script { const N: string = 1; fn q() -> int = TOP; }\n",
            "script { fn q() { 1 } }\n", "script { fn q() -> { 1 } }\n", "script { pub fn q() -> int = 1; }\n",
            "script {\n#if DEBUG == 1\n    fn q() -> int = 1;\n#endif\n}\n", "script {\n# keep two\n}\n");

    /**
     * What stands in front of a line that calls the program: a key that gives the next number at each read, one that is
     * plain data, and functions that the program sees.
     */
    private static final String DICE = "script { @volatile extern fn next(n: int) -> int;\n"
            + "extern fn log(n: int) -> int;\n"
            + "fn roll(n: int) -> int = host::next(n); fn note(n: int) -> int = host::log(n); }\n"
            + "k = 7\ndice: int = ${ host::next(0) }\n";

    /**
     * Lines with a mistake.
     */
    private static final List<String> LINES = List.of("final a = ${ 1 }", "final open a = ${ 1 }", "final a = 1",
            "secret final a = ${ 1 }", "a = ${ \"3\" as int }", "a = ${ true as int }", "a = ${ 5s as int }",
            "a = ${ !true as string }", "n: int = 3\na = ${ self.n as long }",
            "n: int = 3\na = ${ self.n + 1 as long }",
            "n: int = 3\na = ${ (self.n + 1) as long }", "n: int = 3\na = ${ self.n as /* keep three */ long }",
            "n: int = 3\na = ${ -self.n as string }", "n: int = 3\na: string = ${ self.n }",
            "n: int = 3\na: long = ${ self.n + 1 }", "a = ${ helper(1) }", "a = helper(1)", "a = ${ LIMIT * 2 }",
            "a: Mode = Fast", "a: app.lib::Mode = Fast", "a: app.lib::Mode = Fats", "override hook = ${ 2 }",
            "override hook = ${ 2 }\noverride hoook = ${ 3 }", "override hoook = ${ 3 }", "hook = ${ 2 }",
            "override clozed = ${ 2 }", "override fixd = 2", "fn rate(x: int) -> int = x * 2",
            "/// keep three\nfn rate(x: int) -> int = x * 2", "override sise = 5", "override a = 1", "#end",
            "#includes some notes", "#If you want", "#inlcude 'more.xini'", "#include 'gone.xini'", "#defin Q 4",
            "a = ${ let n = 1; n = 2; n }", "a = ${ let n = 1; n = \"x\"; n }", "a = ${ let n = 1; 2 }",
            "a = ${ let b = true; if b = true { 1 } else { 2 } }", "a = ${ 1; }", "port 80", "int port 80",
            "a = \"C:\\data\"", "a = \"a\\nb\\q\"", "a = \"\\q\"", "debug: boolean = yes", "secret secret a = 1",
            "a: int", "a = ${ null }", "a: int = ${ self.prt }", "a = ${ self.port + 1 }",
            "a: int = ${ let m: int? = 1; match m { None => 1 } }",
            "a: int = ${ let m: int? = 1; match m { Some(x) => x } }", "opne a = 1", "a: list<int> = [1]",
            "a = ${\n    let m = 2;\n\n    let n = m + 1; // keep three\n\n    m\n}",
            "a = ${ let n: int = min(1, 2); let m = n.to_string(); 3 }", "a = ${ let n = assert(1 < 2, \"x\"); 1 }",
            "a = ${ let mut n = 1; n = 2; 3 }", "fn b(x: int) -> int = { let n = rate(x); if x > 1 { let k = 1; } x }",
            "a = ${ let n = None; let k: int? = n; let f = |x| x + 1; 1 }", "a = ${ let n = { let k = 1; }; 1 }",
            "a = ${ let (n, k) = (1, 2); if n > 0 { let q = 1; } -n }", "unit Idle { idl = 1 }",
            "xs: List<int> = [1]\na: int = ${ let i = 3; let n = self.xs[i]; i }",
            "m: Map<string, int> = { b = 1 }\na: int = ${ let n = self.m[\"c\"]; 1 }",
            "min: int = 0\na: int = ${ let n = 10 / self.min; 1 }", "a: int = ${ let m = 100000; let n = m * m; m }",
            "a: int = ${ let m = -1; let n = 1 << m; m }",
            "b: int = ${ 1 / self.q }\nq: int = 0\na: int = ${ let n = self.b; 1 }",
            "a: int = ${ let m = None; let k = m; let n: int? = k; 1 }",
            "a: int = ${ let (m, k) = (None, 1); let n: int? = m; k }",
            "a: int = ${ for x in [] { let n: int = x; } 1 }",
            "a: int = ${ match None { x => { let n: int? = x; 1 } } }",
            "a: int = ${ let n = match 1 { _ => 2 }.to_string(); 1 }",
            "a: int = ${ let mut /* keep three */ n = min(1, 2); 1 }",
            "a: int = ${ let n = { \"b\" = 1, \"b\" = 2 }; 1 }", "a: int = ${ let m = 1; let n = [m, -2]; m }",
            "n: int = 3\na: int = ${ cost(self.n, LIMIT) }", "a = ${ cost(1); 2 }", "a: int = ${ LIMITS + 1 }",
            "a: string = ${ let n = 1; greeting }", "fn b(z: Zone?) -> int = 1", "a: Speed = Fast", "w: Speed = Fast",
            "w: int",
            "a: duration = ${ 5sec }", "a: int = ${ root.rate() }", "a: int = ${ root.rate(1, 2) }",
            "a: int = ${ root.rate(1, /* keep three */ 2) }", "a = ${ let n: int = \"x\"; n }",
            "fn b() -> int = \"x\"", "a: int = ${ \"x\" }", "a: int = \"x\"",
            "a: int = ${ match 1 { 1 => 2, _ => 3, 4 => 5 } }", "a = 1\na = 2", "a = 1\n; keep three\na = ${ 2 }",
            "size = 1\nsize = 2", "m: Map<string, int> = { b = 1, b = 2 }",
            "deprecated(\"use `port`\") old = 2\na = ${ self.old }", "a = ${ let n = 1; m = n; 2 }",
            "secret k = 1\nk = 2", "k = 1\nsecret k = 2", "k = 5\nk: duration = 5s", "secret k = 1\nsecret k = 2",
            "a = ${ match 1 { 1 => 2, 1 => 3, _ => 4 } }", "a = ${ match 1 { gone::X => 2, _ => 3, 4 => 5 } }",
            "fn b(z: String?) -> int = 1", "fn b(z: T?) -> int = 1", "a: int = ${ check(LIMITS, 5); 1 }",
            "q: double = 1.5\na: decimal = ${ self.q }",
            "deprecated(\"not `port`\") old = 2\na = ${ self.old }",
            "fn b() { asdasd }", "fn b() -> int = asdasd\na: int = ${ root.b() }", "a = ${ asdasd; 1 }",
            "a = ${ let q = ASDASD; 1 }", "a: int = ${ n = 2; n = 3; n }", "a: int = ${ n += 2; n }",
            "a = ${ if asdasd { 1 } else { 2 } }", "a: int = ${ let m = Asdasd::Slow; 1 }",
            "a: int = ${ let m = Mode::Slower; 1 }", "a: int = ${ Box { w: 1 }.h }",
            "a: int = ${ Box { w: 1 }.h(2, 3) }",
            "a: int = ${ for x in asdasd { let n = x; } 1 }", "a: string = ${ \"x ${ asdasd } y\" }",
            "script { enum Kind { Old } struct Bag { w: int } }\na: int = ${ let k = Kind::New; 1 }\n"
                    + "b: int = ${ Bag { w: 1 }.h }\nc: int = ${ Bag { w: 1 }.half(2) }",
            "a: int? = ${ null }", "script { const F: Vigour = 1vp; }",
            "a: Zone = 1", "a: Zone = 5km", "a: Zone?", "a: Zone = { b = 1 }", "a: Moode = Fast",
            "a: int = ${ \"x\".half(2) }", "script { struct Bag { w: int } }\na: int = ${ Bag::new(1).w }",
            "script { enum Kind { Old } fn kind(k: Kind) -> int = match k { Kind::Old => 1 }; }\n"
                    + "a: int = ${ kind(Kind::New) }",
            "fn b(x: int) -> int = (x + 1).twice(2)", "a: int = ${ let half = |s| s == \"y\"; \"x\".half(); 1 }",
            "script {\n    fn b() -> int {\n        // keep three\n        1 + asdasd\n    }\n}",
            "script { enum Kind { Old } fn kind(k: Kind) -> int = match k { Kind::Old => 1 /* keep three */ }; }\n"
                    + "a: int = ${ kind(Kind::New) }",
            "script { enum Kind { Old, New } }\nk: Kind = Old\n"
                    + "a: int = ${ match self.k { Kind::Old => 1 // keep three\n} }",
            REQUIRED + "need: int", "secret " + REQUIRED + "need: string ; keep three", "n: int = \"5\"",
            "n: long = 5.0", "n: boolean = 'true'", "n: duration = \"5s\" ; keep three",
            "a: int = ${ let n: int = \"5\"; n }", "a = ${ let n: long = 5.0; n }",
            "fn a() -> int { let x = 1; let x = 2; x }", "fn a() -> int { let x = 1; let x = 2; let f = || x; f() }",
            "fn a() -> int { let x = 1; let x = 2; let y = x; x }", "fn a() -> int { let x = 1; let x = 2; gone(x) }",
            "fn b(x: int) -> int { let x = x * 2; x }", "fn a() -> int { let LIMIT = 2; LIMIT }",
            "fn a() -> string { let x = 1; let x = 2; \"is \\{x}\" }",
            "fn b(x: int) -> int {\n    let mut k = x;\n    k += 1;\n    k = k * 2; // keep three\n    k\n}",
            "a: int = ${ var n = 1; n }", "a: int = ${ var n = 1; n = 2; n }", "a: int = ${ val n: int = 1; n }",
            "fn a() -> int { const n = 1; n }", "a: int = ${ var /* keep three */ n = 1; n }",
            "a: int = ${ var mut n = 1; n = 2; n }", "a: int = ${ var (x, y) = (1, 2); x + y }",
            "a: int = ${ val _ = 1; 2 }", "a: int = ${ var mut /* keep three */ n = 1; n += 1; n }",
            "script { enum Kind { Old, New } fn kind() -> Kind = Old; }\na = ${ kind() == Kind::New }",
            "script { enum Kind { Old, New } fn kind(k: Kind) -> int = match k { Kind::Old => 1, New => 2 }; }\n"
                    + "a: int = ${ kind(Kind::New) }",
            "n: int = 3\na: double = ${ self.n * 1.5 }", "n: long = 3\na = ${ 1 + 2 < self.n /* keep three */ }",
            "n: float = 3\na: double = ${ 1.5 - -self.n }", "n: int = 3\na: string = ${ \"n: \" + self.n }",
            "n: int = 3\na: string = ${ \"\\{self.n}, \" + (self.n + 1) + \" pieces\" }",
            "n: int = 3\na: string = ${ self.n + \" pieces\" /* keep three */ }", "// keep three\na = 1",
            "//define keep three = 1\na = 1", "a: int = 3000000000", "a: int = 5L",
            "n: int = 3000000000\na: int = ${ self.n }", "a = ${ let n: int = 3000000000; n }",
            "a = ${ let k = 1; let n = k + 1; assert(n < 2, \"x\"); 3 }",
            "n: int = 3\na = ${ \"n: \" + self.n + self.n }",
            "n: int = 3\na = ${ self.n + self.n + \" of \" + self.n * 2 + \" pieces\" }",
            "n: int = 3\na = ${ \"n: \" + self.n /* keep three */ + self.n }",
            "// keep three\n//define later = 2\n  //\na = 1",
            "script { enum Kind { Old } enum Other { Old, New } }\nk: Other = Old\n"
                    + "a: int = ${ match self.k { Old => 1, _ => 2 } }\nb = ${ Kind::Old == Kind::Old }",
            "a: int = ${ let n = self.port * 2; n }", "a: int = ${ let n: int = helper(3); return n; }",
            "a: long = ${ let n: long = 5; n }", "a: int = ${ let n = 4; let m = n; m }",
            "fn b(x: int) -> int {\n    // keep three\n    let n = max(\n        x * 2,\n        1\n    );\n"
                    + "    return n;\n}\na: int = ${ root.b(2) }",
            "a: int = ${ if self.port > 1 { let n = self.port; n } else { 2 } }",
            "a: int = ${ match 1 { 1 => { let n = helper(1); n }, _ => 2 } }",
            "a: int = ${ let n = if self.port > 1 { 3 } else { 4 }; n }",
            "a: int = ${ if self.port < 1 { 1 }; let n = -self.port; n }",
            "a = ${ let n: long = [1, 2][0]; n }",
            "a = ${ let n: long = (1, 2).0; n }",
            "a = ${ let n: long = [\"a\": 1][\"a\"]; n }",
            "a = ${ let n: List<long> = [[1]][0]; n }",
            "a = ${ let n: long = ([1, 2])[0]; n }",
            "a = ${ let n: long = [max(1, 2)][0]; n }",
            "a = ${ let n: float = [1.5][0]; n }",
            "a = ${ let n: long = [1][0] + 1; n }",
            "a = ${ let n: long = -[1][0]; n }",
            "script { struct Pt { x: int } }\na = ${ let n: int = Pt { x: 1 }.x; n }",
            // variables with a use in the middle of something
            "a: int = ${ let n = self.port - 1; let m = 10 - n; m * n }",
            "a: int = ${ let n = 7 - 2; let m = n - 1 - n; -n + m % n }",
            "a: int = ${ let n = 2 > 1; let m = n && !n || n == true; if m { 1 } else { 2 } }",
            "a: int = ${ let mut k = 1; let n = k + 1; k = 5; n * k }",
            "a: int = ${ let mut k = 1; let n = 2; while k < 9 { k += n; }; let m = k; k = 0; m + k }",
            "a: int = ${ let n = 10 / (self.port - 8080); if self.port > 1 { 3 } else { n } }",
            "a: int = ${ let n = helper(2); let m = [n, 3]; m[0] + n }",
            "a: int = ${ let n = 5; let f = |x: int| x * n; f(2) + { let n = 1; n } }",
            "a: int = ${ let n: long = 5; let m: int? = 3; let k = n * 2; m ?? 1 }",
            "script { struct Box { x: int } fn q(n: int) -> int { let x = n + 1; let b = Box { x }; b.x * x } }\n"
                    + "a: int = ${ q(2) }",
            "k = 1\na: int = ${ let n = self.k; let m = \"n is \\{n}\"; len(m) + n }",
            // keys that give another number at each read, functions that are called by others, and what they do
            DICE + "a: int = ${ let n = self.dice; n - n }",
            DICE + "a: int = ${ let n = self.dice; let m = self.dice; n * 10 + m }",
            DICE + "a: int = ${ let n = self.dice; self.k * 10 + n + 1 }",
            DICE + "a: int = ${ let n = max(self.dice, 1); let m = self.k; m * 10 + n * 2 - self.dice }",
            DICE + "a: int = ${ let n = self.dice; len(\"\\{n} \\{n}\") }",
            DICE + "a: int = ${ let n = self.k; let m = self.dice; n + m + self.k }",
            DICE + "a: int = ${ let n = [1].map(roll); n[0] - n[0] }",
            DICE + "a: int = ${ let n = [1, 2].map(note); n[0] - n[1] }",
            DICE + "a: int = ${ let g = |x: int| roll(x) + x; let n = [1].map(g); n[0] * 2 - n[0] }",
            DICE + "a: int = ${ let n = Some(1).map(roll); (n ?? 0) * 10 - (n ?? 0) }",
            DICE + "a: int = ${ let n = [1, 2].map(note); let m = note(3); m + n[0] }",
            DICE + "a: int = ${ let n = note(1); let m = 2; let q = note(m); q + n + m }");

    /**
     * Where the line stands.
     */
    private static final List<String> PLACES = List.of("%s\n", "%s\n", "#if 1 == 1\n%s\n#endif\n", "[s]\n%s\n",
            "open [s]\n%s\n", "open [s]\n[s.t]\n%s\n");

    /**
     * The file that includes the changed one, behind its first lines.
     */
    private static final List<String> OUTER = List.of("override port = 9090\noverride z.z = 2\n",
            "override a = ${ 3 }\n", "[s]\noverride a = ${ 3 }\n", "[s.t]\noverride a = ${ 3 }\n",
            "override a = 3\noverride hook = ${ 4 }\n", "b = ${ self.port + 1 }\n");

    /**
     * A branch that is not taken. Only the check of the file itself says so, not that of a file that includes it.
     */
    private static final String INACTIVE = "#if 1 == 2\nnever = 1\n#endif\n";

    /**
     * Code of the message for {@link #INACTIVE}.
     */
    private static final String INACTIVE_CODE = "XINI7200";

    /**
     * A line with a mistake that every file has.
     */
    private static final String HINT = "last = ${ let unused = 1; 2 }\n";

    /**
     * Code of the message for {@link #HINT}.
     */
    private static final String HINT_CODE = "XINI2801";

    /**
     * The code of the hint at a redundant variable, which always has a change.
     */
    private static final String REDUNDANT_CODE = "XINI7206";

    /**
     * A whole statement, behind the start of a block or another statement.
     */
    private static final Pattern STATEMENT = Pattern.compile("(?<=[{;]\\s{1,9})[^\\s;{}][^;{}]*;");

    /**
     * What stands in front of the name of a variable.
     */
    private static final Pattern VARIABLE = Pattern.compile("\\blet\\s+(?:mut\\s+)?(?=\\w)");

    /**
     * A name, but no word that is part of the language.
     */
    private static final Pattern NAME = Pattern.compile("(?<![\\w#])(?!(?:boolean|const|else|enum|fn|for|if|impl|in|int"
            + "|keep|let|long|match|mut|override|script|scripts|string|struct|unused|xini)\\b)[A-Za-z_]\\w*");

    /**
     * Applies the fixes of every file.
     *
     * @param folder the workspace, which stays empty because the editor holds every file
     * @throws Exception if a server fails
     */
    @Test
    @Timeout(value = BOUND, unit = TimeUnit.SECONDS)
    @DisplayName("every quick fix repairs its message, adds no error and changes nothing else, also in another file")
    void sweep(@NotNull @TempDir final Path folder) throws Exception {
        final Random random = new Random(20_261_223L);
        final Set<String> failures = new ConcurrentSkipListSet<>();
        final Set<String> kinds = new ConcurrentSkipListSet<>();
        final List<Map<String, String>> batches = new ArrayList<>();
        final List<Map<String, String>> alone = new ArrayList<>();
        for (int index = 0; index < FILES; index++) {
            // a key gets a value of its own only when no branch and none of a few open files can give it
            final String line = LINES.get(index % LINES.size());
            final boolean isAlone = line.contains(REQUIRED);
            final String header = pick(random, HEADERS);
            final String block = pick(random, BLOCKS);
            final String text = "#xini 1.1\n#scripts allow\n#include 'lib.xini'\n#include 'base.xini'\n"
                    + header + (isAlone ? "" : INACTIVE)
                    // what the program sees is only known of a file that loads
                    + (line.startsWith(DICE) ? "" : block)
                    + "port = 8080\nid = " + index + "\n"
                    + pick(random, PLACES).formatted(line)
                    + "[z]\n; keep last\nz = 1\n" + HINT;
            final String outer = "#xini 1.1\n#scripts allow\n" + (isAlone ? INACTIVE
                    : "#include 'a.xini'\n" + INACTIVE + pick(random, OUTER)) + "[last]\n" + HINT;
            if (index % BATCH == 0) {
                batches.add(new LinkedHashMap<>());
            }
            if (isAlone) {
                alone.add(Map.of(text, outer));
            } else {
                batches.getLast().put(text, outer);
            }
        }
        batches.addAll(alone);
        final int applied = applied(folder, batches, kinds, failures);
        assertThat(failures.stream().limit(12)).as("%s failures", failures.size()).isEmpty();
        assertThat(applied).isGreaterThanOrEqualTo(MINIMUM_FIXES);
        assertThat(kinds).hasSizeGreaterThanOrEqualTo(MINIMUM_KINDS).contains("Create function ",
                "Create constant ", "Create local variable ", "Create parameter ", "Create key ", "Create struct ",
                "Create enum ", "Create type alias ", "Create quantity type ", "Create variant ", "Create field ",
                "Create method ", "Change to ", "Surround with ", "Add value and remove ",
                "Move unit out of the script", "Add missing argument as ", "Remove last argument",
                "Change type to ", "Remove arm that never runs", "Remove second ",
                "Allow no value with ", "Declare variable with ", "Convert ", "Write value into the text",
                "Write comment with ", "Inline variable");
    }

    /**
     * Applies the fixes of all files, on some servers at the same time.
     *
     * @param folder the workspace
     * @param batches the files that are open together, each with the including file by the text of the file
     * @param kinds receives the kinds of the fixes
     * @param failures receives the fixes that are wrong
     * @return the number of fixes
     * @throws Exception if a server fails or does not end in time
     */
    private static int applied(@NotNull final Path folder, @NotNull final List<Map<String, String>> batches,
                               @NotNull final Set<String> kinds, @NotNull final Set<String> failures)
            throws Exception {
        final ExecutorService runs = Executors.newFixedThreadPool(SERVERS,
                task -> Thread.ofPlatform().daemon().name("editor-fixes-sweep").unstarted(task));
        try {
            final List<Future<Integer>> parts = new ArrayList<>();
            for (int number = 0; number < SERVERS; number++) {
                final int part = number;
                parts.add(runs.submit(() -> {
                    int applied = 0;
                    try (EditorServer server = EditorServer.open(folder)) {
                        for (int batch = part; batch < batches.size(); batch += SERVERS) {
                            applied += batch(server, batch * BATCH, batches.get(batch), kinds, failures);
                        }
                    }
                    return applied;
                }));
            }
            int applied = 0;
            for (final Future<Integer> part : parts) {
                applied += part.get(BOUND, TimeUnit.SECONDS);
            }
            return applied;
        } finally {
            final List<Runnable> _ = runs.shutdownNow();
        }
    }

    /**
     * Applies the fixes of some files. The files with the changes are opened together, so that the server works on them
     * while the first ones are read.
     *
     * @param server the server
     * @param first the number of the first file
     * @param outers the including file by the text of each file
     * @param kinds receives the kinds of the fixes
     * @param failures receives the fixes that are wrong
     * @return the number of fixes
     */
    private static int batch(@NotNull final EditorServer server, final int first,
                             @NotNull final Map<String, String> outers, @NotNull final Set<String> kinds,
                             @NotNull final Set<String> failures) {
        final Map<EditorServer.Action, Shown> fixes = new LinkedHashMap<>();
        int index = first;
        for (final Map.Entry<String, String> file : outers.entrySet()) {
            Shown.open(server, "n" + index++, file.getKey(), file.getValue());
        }
        index = first;
        for (final Map.Entry<String, String> file : outers.entrySet()) {
            final Shown before = Shown.of(server, "n" + index, file.getKey(), file.getValue(), null);
            if (!before.foreign().isEmpty()) {
                failures.add("only in the editor: " + before.foreign() + "\n" + file.getKey());
            }
            for (final EditorServer.Action action : before.actions()) {
                if (!action.title().endsWith("'_unused'") && !action.title().endsWith(" 'unused'")) {
                    Shown.open(server, "n" + first + "-" + fixes.size(), action.changed(), file.getValue());
                    fixes.put(action, before);
                    kinds.add(action.title().split("[`']")[0]);
                }
            }
            index++;
        }
        int number = 0;
        for (final Map.Entry<EditorServer.Action, Shown> fix : fixes.entrySet()) {
            final EditorServer.Action action = fix.getKey();
            final String text = fix.getValue().text();
            final Shown after = Shown.of(server, "n" + first + "-" + number++, action.changed(), outers.get(text), fix);
            try {
                check(fix.getValue(), action, after);
            } catch (final AssertionError failure) {
                failures.add(action.title() + "\n" + failure.getMessage().lines().limit(14)
                        .collect(Collectors.joining("\n")) + "\n" + text + "-- becomes\n" + action.changed()
                        + "-- in\n" + outers.get(text));
            }
        }
        return fixes.size();
    }

    /**
     * Compares a file before and after a change.
     *
     * @param before the file with the mistake
     * @param action the change
     * @param after the file behind the change
     */
    private static void check(@NotNull final Shown before, @NotNull final EditorServer.Action action,
                              @NotNull final Shown after) {
        for (final EditorServer.Message repaired : action.repairs()) {
            assertThat(count(after.own(), repaired)).as("still there: %s", repaired)
                    .isLessThan(count(before.own(), repaired));
        }
        if (changesNoResult(action.title())) {
            // what only the removed text used is unused now
            // the documentation is checked only once no error is left, so its lints can appear only now
            final boolean failed = before.own().stream().anyMatch(EditorServer.Message::error);
            assertThat(after.own().stream().filter(message -> !message.code().equals("XINI2801")
                    && !(failed && message.code().equals("XINI0103"))
                    && count(after.own(), message) > count(before.own(), message))).as("new messages").isEmpty();
            if (!before.results().isEmpty()) {
                // without the error in a removed function the file loads for the first time
                assertThat(after.results()).as("what the scripts give").isEqualTo(before.results());
            }
            if (action.title().equals("Inline variable")) {
                // the value of the next variable can be redundant only now, but every change takes one away
                assertThat(action.changed().split("\\blet\\b", -1)).as("the variables")
                        .hasSize(before.text().split("\\blet\\b", -1).length - 1);
            } else {
                assertThat(after.actions().stream().filter(one -> one.title().equals(action.title())).count())
                        .as("the same fixes behind the change").isLessThan(before.actions().stream()
                                .filter(one -> one.title().equals(action.title())).count());
            }
        }
        if (action.title().startsWith("Remove second ")) {
            assertThat(lost(before.text(), action.changed())).as("lost modifiers and types").isEmpty();
        }
        if (action.title().matches("Create (?:constant|key|function|method) .*")) {
            assertThat(action.changed().split("todo\\(\\)", -1).length).as("an invented value")
                    .isGreaterThan(before.text().split("todo\\(\\)", -1).length);
        }
        before.names().forEach((place, declared) -> {
            final int moved = action.moved(place);
            if (moved >= 0) {
                assertThat(after.names().getOrDefault(moved, List.of()).stream()
                        .map(one -> place(after.text(), one, offset -> action.isNew(offset) ? -1 : offset)))
                        .as("the declaration of `%s`", before.text().substring(place).split("\\W", 2)[0])
                        .isEqualTo(declared.stream().map(one -> place(before.text(), one, action::moved)).toList());
            }
        });
        // a line without `=` is a key only now, which can be there twice
        assertThat(added(before.own(), after.own()).stream().filter(message -> !(message.code().equals("XINI1201")
                && action.title().equals("Write '=' between key and value")))).as("new errors").isEmpty();
        assertThat(after.foreign()).as("only in the editor").isEmpty();
        // a key that takes effect only now, or has its type only now, is checked in the including file only now
        final List<String> late = switch (action.title()) {
            case "Add 'override'", "Change to 'hook'", "Write as raw string" -> List.of("XINI1600");
            case "Change to 'List'", "Change to 'app.lib::Mode'" -> List.of("XINI1102", "XINI2301");
            default -> List.of();
        };
        assertThat(added(before.outer(), after.outer()).stream().filter(message -> !late.contains(message.code())))
                .as("new errors of the including file").isEmpty();
        if (late.isEmpty() && (action.preferred() || action.title().startsWith("Remove"))) {
            assertThat(after.outer()).as("messages of the including file").isEqualTo(before.outer());
        }
        before.values().forEach((path, value) -> {
            // a line that changed may give its own key another value
            if (path.matches("port|z\\.z|early|hook|closed|fixed|size") && action.changed().lines()
                    .noneMatch(line -> line.contains(path) && !before.text().contains(line + '\n'))) {
                assertThat(after.values()).as("value of %s", path).containsKey(path);
                assertThat(after.values().get(path)).as("value of %s", path).isEqualTo(value);
            }
        });
        for (final String note : List.of("keep one", "keep two", "keep three", "keep last")) {
            // the documentation of a removed item goes with it
            final boolean isGone = action.title().equals("Remove unused function 'own'")
                    && before.text().contains("/// " + note + "\n    fn own");
            assertThat(action.changed().contains(note)).as("the comment `%s`", note).isEqualTo(
                    before.text().contains(note) && !isGone);
        }
    }

    /**
     * Reports whether a change leaves what the scripts give as it is.
     *
     * @param title the title of the change
     * @return whether it takes away what nothing uses, or puts a value in the place of its variable
     */
    private static boolean changesNoResult(@NotNull final String title) {
        return title.startsWith("Remove ") && !title.startsWith("Remove '") || title.equals("Inline variable");
    }

    /**
     * Collects what stands in front of the values.
     *
     * @param text the file
     * @return the names with their modifiers and types, each once
     */
    @NotNull
    private static Set<String> headers(@NotNull final String text) {
        return text.lines().filter(line -> line.contains("="))
                .map(line -> line.substring(0, line.indexOf('=')).strip()).collect(Collectors.toSet());
    }

    /**
     * Finds the names that a change leaves with fewer modifiers or without their type.
     *
     * @param before the file before the change
     * @param after the changed file
     * @return what stood in front of the values and has no line left that says as much
     */
    @NotNull
    private static List<String> lost(@NotNull final String before, @NotNull final String after) {
        final List<Set<String>> left = headers(after).stream().map(EditorFixesSweepTest::words).toList();
        return headers(before).stream()
                .filter(header -> left.stream().noneMatch(words -> words.containsAll(words(header)))).toList();
    }

    /**
     * Reads the words of what stands in front of a value.
     *
     * @param header the name with its modifiers and its type
     * @return the words, each once
     */
    @NotNull
    private static Set<String> words(@NotNull final String header) {
        return Set.copyOf(List.of(header.replace(':', ' ').strip().split("\\s+")));
    }

    /**
     * Counts a message.
     *
     * @param shown the messages
     * @param wanted the message
     * @return how often it is shown
     */
    private static long count(@NotNull final List<EditorServer.Message> shown,
                              @NotNull final EditorServer.Message wanted) {
        return shown.stream().filter(wanted::equals).count();
    }

    /**
     * Finds the errors that a change adds.
     *
     * @param before the messages before the change
     * @param after the messages behind the change
     * @return the errors that are shown more often than before
     */
    @NotNull
    private static List<EditorServer.Message> added(@NotNull final List<EditorServer.Message> before,
                                                    @NotNull final List<EditorServer.Message> after) {
        return after.stream().filter(EditorServer.Message::error)
                .filter(error -> count(after, error) > count(before, error)).toList();
    }

    /**
     * Names the place of a declaration in the changed text.
     *
     * @param text the text that the position belongs to
     * @param declared the name of the file and the position
     * @param moved gives the place in the changed text, or -1 for one in the changed part
     * @return the name of the file and the place
     */
    @NotNull
    private static String place(@NotNull final String text, @NotNull final String declared,
                                @NotNull final IntUnaryOperator moved) {
        if (!declared.startsWith("a.xini ")) {
            return declared;
        }
        final String[] position = declared.substring("a.xini ".length()).split(":");
        int start = 0;
        for (int line = Integer.parseInt(position[0]); line > 1; line--) {
            start = text.indexOf('\n', start) + 1;
        }
        return "a.xini " + moved.applyAsInt(start + Integer.parseInt(position[1]) - 1);
    }

    /**
     * Picks one of several texts.
     *
     * @param random the source of the choice
     * @param choices the texts
     * @return one of them
     */
    @NotNull
    private static String pick(@NotNull final Random random, @NotNull final List<String> choices) {
        return choices.get(random.nextInt(choices.size()));
    }

    /**
     * What the editor shows for a file and for the file that includes it.
     *
     * @param text the file
     * @param own its messages
     * @param outer the messages of the including file
     * @param actions the quick fixes of the file; behind a change only where it removes something
     * @param values the values of the file, with those of the files it includes
     * @param foreign the codes of the errors that only the editor shows, and of a hint without its change
     * @param results what the scripts give, or how they fail, and what they call in the program, by path; empty for a
     *                file that does not load
     * @param names where the names of the file are declared, by where they stand
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Shown(@NotNull String text, @NotNull List<EditorServer.Message> own,
                         @NotNull List<EditorServer.Message> outer, @NotNull List<EditorServer.Action> actions,
                         @NotNull Map<String, String> values, @NotNull Set<String> foreign,
                         @NotNull Map<String, String> results, @NotNull Map<Integer, List<String>> names) {

        /**
         * Opens the files in a folder of their own.
         *
         * @param server the server
         * @param folder the folder
         * @param text the file
         * @param outer the including file
         */
        private static void open(@NotNull final EditorServer server, @NotNull final String folder,
                                 @NotNull final String text, @NotNull final String outer) {
            files(text, outer).forEach((name, content) -> server.show(folder + "/" + name, content));
        }

        /**
         * Names the files of a folder.
         *
         * @param text the file
         * @param outer the including file
         * @return the texts by name
         */
        @NotNull
        private static Map<String, String> files(@NotNull final String text, @NotNull final String outer) {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("lib.xini", LIBRARY);
            files.put("base.xini", BASE);
            files.put("more.xini", "#xini 1\nmore = 3\n");
            files.put("a.xini", text);
            files.put("outer.xini", outer);
            return files;
        }

        /**
         * Reads what the editor shows for the files of a folder, and closes them.
         *
         * @param server the server
         * @param folder the folder
         * @param text the file
         * @param outer the including file
         * @param change the change that made the text, with what the editor showed before, or {@code null}
         * @return what the editor shows
         */
        @NotNull
        private static Shown of(@NotNull final EditorServer server, @NotNull final String folder,
                                @NotNull final String text, @NotNull final String outer,
                                @Nullable final Map.Entry<EditorServer.Action, Shown> change) {
            final Map<String, String> files = files(text, outer);
            // the check of the including file sends its messages of both files at the same time
            final List<EditorServer.Message> above = server.messages(folder + "/outer.xini", INACTIVE_CODE);
            final List<EditorServer.Message> own = server.messages(folder + "/a.xini",
                    text.contains(INACTIVE) ? INACTIVE_CODE : HINT_CODE);
            // behind a change only the fixes of the same kind count, and only behind one that removes
            final List<EditorServer.Action> actions = change != null && !changesNoResult(change.getKey().title())
                    ? List.of() : new ArrayList<>(server.quickFixes(folder + "/a.xini", text));
            final boolean isMissing = (change == null || changesNoResult(change.getKey().title()))
                    && server.count(folder + "/a.xini", REDUNDANT_CODE) != actions.stream()
                    .filter(action -> action.title().equals("Inline variable")).count();
            if (change == null) {
                final Matcher variable = VARIABLE.matcher(text.substring(0, text.lastIndexOf("[z]")));
                while (variable.find()) {
                    actions.addAll(server.rewrites(folder + "/a.xini", text, variable.end(), variable.end()));
                }
                final Matcher statement = STATEMENT.matcher(text.substring(0, text.lastIndexOf("[z]")));
                while (statement.find()) {
                    actions.addAll(server.rewrites(folder + "/a.xini", text, statement.start(), statement.end()));
                }
            }
            final Map<Integer, List<String>> names = new LinkedHashMap<>();
            for (final int place : change == null ? places(text) : change.getValue().names().keySet()) {
                final int offset = change == null ? place : change.getKey().moved(place);
                final List<String> declared = offset < 0 ? List.of()
                        : server.declarations(folder + "/a.xini", text, offset);
                if (!declared.isEmpty()) {
                    names.put(offset, declared);
                }
            }
            files.keySet().forEach(name -> server.hide(folder + "/" + name));

            final Set<String> foreign = own.stream().filter(EditorServer.Message::error).map(EditorServer.Message::code)
                    .collect(Collectors.toCollection(TreeSet::new));
            final List<String> calls = Collections.synchronizedList(new ArrayList<>());
            final XiniLoadResult loaded = Xini.loader().scripts(host(calls)).build()
                    .tryLoad(XiniSource.memory(XiniMemoryFiles.of(files), "a.xini"));
            for (final XiniDiagnostic known : loaded.diagnostics()) {
                foreign.remove(known.code());
            }
            if (isMissing) {
                foreign.add(REDUNDANT_CODE + " without its change");
            }
            final Map<String, String> values = values(files);
            return new Shown(text, own, above, actions, values, foreign, results(loaded.configOrNull(),
                    values.keySet(), calls), names);
        }

        /**
         * Describes a program that writes down what the scripts call. Its function {@code next} gives another number at
         * each call, {@code log} gives its argument back.
         *
         * @param calls receives the calls in their order
         * @return the grants of the program
         */
        @NotNull
        private static ScriptPolicy host(@NotNull final List<String> calls) {
            final AtomicInteger next = new AtomicInteger();
            final FunctionResultType number = FunctionResultType.of(XiniType.INT);
            return ScriptPolicy.allow().function(HostSignature.of("next", number, XiniType.INT), call -> {
                calls.add("next " + call.argument(0).text());
                return HostResult.of(XiniValue.of(next.incrementAndGet()));
            }).function(HostSignature.of("log", number, XiniType.INT), call -> {
                calls.add("log " + call.argument(0).text());
                return HostResult.of(call.argument(0));
            }).build();
        }

        /**
         * Finds the names of a file, but for those of the lines that every file has.
         *
         * @param text the file
         * @return where they begin
         */
        @NotNull
        private static List<Integer> places(@NotNull final String text) {
            return NAME.matcher(text.substring(0, text.lastIndexOf("[z]"))).results().map(MatchResult::start).toList();
        }

        /**
         * Runs the scripts of the file.
         *
         * @param config the loaded file, or {@code null}
         * @param paths the paths of its values
         * @param calls the calls of the program, which grow while the scripts run
         * @return the number or the kind of the failure by path, with the calls of its script in their order
         */
        @NotNull
        private static Map<String, String> results(@Nullable final XiniConfig config,
                                                   @NotNull final Set<String> paths,
                                                   @NotNull final List<String> calls) {
            final Map<String, String> results = new TreeMap<>();
            for (final String path : config == null ? Set.<String>of() : paths) {
                calls.clear();
                String result;
                try {
                    result = String.valueOf(config.getInt(path));
                } catch (final XiniException failure) {
                    result = failure.getClass().getSimpleName() + ' ' + failure.code();
                }
                results.put(path, result + ' ' + calls);
            }
            return results;
        }

        /**
         * Reads the values of the file.
         *
         * @param files the files by name
         * @return the values by path
         */
        @NotNull
        private static Map<String, String> values(@NotNull final Map<String, String> files) {
            final Map<String, byte[]> bytes = new LinkedHashMap<>();
            files.forEach((name, text) -> bytes.put(name, text.getBytes(StandardCharsets.UTF_8)));
            final ScriptLoad load = ScriptLoad.of(bytes, "a.xini", XiniProfile.INI_1, ScriptLoad.CORPUS_HOST);
            final Map<String, String> values = new TreeMap<>();
            for (final ResolvedEntry entry : load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key()).entries()) {
                values.put(entry.path().toString(), FormatMeaningTest.value(entry));
            }
            return values;
        }
    }
}
