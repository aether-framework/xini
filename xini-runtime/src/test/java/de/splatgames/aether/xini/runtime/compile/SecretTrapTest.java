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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.GuestFrame;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies that no trap of a secret value shows what the value is computed from.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SecretTrapTest {

    /**
     * Unit declarations before the script block.
     */
    @NotNull
    private static final String UNITS = "unit Ticks: long { t = 1 }\nunit Health: int { hp = 1, heart = 2hp }\n";

    /**
     * Items the bodies use.
     */
    @NotNull
    private static final String ITEMS = "struct Node { next: List<Node> }"
            + " fn find(key: string) -> int { [\"a\": 1][key] }"
            + " fn grow(count: int, twice: boolean) -> Node { let mut node = Node { next: [] };"
            + " for _ in 0..count { node = Node { next: if twice { [node, node] } else { [node] } }; } node } ";

    @ParameterizedTest(name = "{0}: {4}")
    @DisplayName("the trap of a secret value keeps its code, its place and its calls and loses every value")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            XINI3001 ~ int    ~ u8       ~ v + 1            ~ let v: u8 = 255; let _ = v + 1; 1
            XINI3002 ~ int    ~ division by zero ~ 1 / v    ~ let v = 0; 1 / v
            XINI3003 ~ int    ~ 77       ~ 1 << v           ~ let v = 77; 1 << v
            XINI3004 ~ int    ~ 4711     ~ [1][v]           ~ let v = 4711; [1][v]
            XINI3004 ~ int    ~ 4711     ~ v                ~ let v = 4711; let mut m = [1]; m[v] += 1; 1
            XINI3005 ~ int    ~ hunter2  ~ ["a": 1][v]      ~ let v = "hunter2"; ["a": 1][v]
            XINI3005 ~ int    ~ hunter2  ~ v                ~ let v = "hunter2"; let mut m = ["a": 1]; m[v] += 1; 1
            XINI3005 ~ int    ~ hunter2  ~ [key]            ~ find("hunter2")
            XINI3005 ~ int    ~ hunter2  ~ ["a": 1][v]      ~ let v = "hunter2"; let f = || ["a": 1][v]; f()
            XINI3006 ~ Node   ~ levels deep ~ grow(600, false) ~ grow(600, false)
            XINI3009 ~ int    ~ hunter2  ~ fail(v)          ~ let v = "hunter2"; fail(v)
            XINI3009 ~ int    ~ hunter2  ~ assert(1 == 2, v) ~ let v = "hunter2"; assert(1 == 2, v); 1
            XINI3006 ~ u8     ~ 4711     ~ v.to<u8>()       ~ let v = 4711; v.to<u8>()
            XINI3009 ~ int    ~ hunter2  ~ fail(e) \
                ~ let v = "hunter2"; match v.parse<int>() { Ok(n) => n, Err(e) => fail(e) }
            XINI3004 ~ int    ~ 4711     ~ [1].slice(0, v)  ~ let v = 4711; [1].slice(0, v).len()
            XINI3007 ~ int    ~ hunter2  ~ [1].get(1).expect(v) \
                ~ let v = "hunter2"; [1].get(1).expect(v)
            XINI3007 ~ int    ~ hunter2  ~ "x".parse<int>().expect(v) \
                ~ let v = "hunter2"; "x".parse<int>().expect(v)
            XINI3007 ~ int    ~ unwrap   ~ [1].get(1).unwrap() ~ [1].get(1).unwrap()
            XINI3009 ~ int    ~ -4711    ~ [1].take(v)      ~ let v = -4711; [1].take(v).len()
            XINI3004 ~ int    ~ 4711     ~ m.insert(v, 2)   ~ let v = 4711; let mut m = [1]; m.insert(v, 2); 1
            XINI3004 ~ int    ~ 4711     ~ m.remove(v)      ~ let v = 4711; let mut m = [1]; m.remove(v); 1
            XINI3005 ~ int    ~ hunter2  ~ v                ~ let v = "hunter2"; let mut m = ["a": [1]]; m[v].push(1); 1
            XINI3013 ~ Node   ~ value nodes ~ grow(40, true)   ~ grow(40, true)
            XINI3009 ~ int    ~ hunter2  ~ fail(v)          ~ let v = "hunter2"; [1].map(|x| fail(v)).len()
            XINI3004 ~ int    ~ 4711     ~ [1][x]           ~ let v = 4711; [v].map(|x| [1][x]).len()
            XINI3007 ~ int    ~ hunter2  ~ [1].get(1).expect(v) \
                ~ let v = "hunter2"; [1].fold(0, |a, x| [1].get(1).expect(v))
            XINI3009 ~ int    ~ hunter2  ~ fail(v)          ~ let v = "hunter2"; [1].sorted_by_key(|x| fail(v)).len()
            XINI3005 ~ int    ~ hunter2  ~ ["a": 1][k]      ~ ["hunter2": 1].filter(|k, w| ["a": 1][k] > 0).len()
            XINI3009 ~ int    ~ -4711    ~ [1].take(x)      ~ [-4711].first().map(|x| [1].take(x)).unwrap().len()
            XINI3001 ~ int    ~ int      ~ a * x            ~ [4711, 4711, 4711].fold(4711, |a, x| a * x)
            XINI3013 ~ string ~ 262144   ~ s += s           ~ let mut s = "ab"; for _ in 0..17 { s += s; } s
            XINI3013 ~ string ~ length limit ~ [s, s, s, s].to_string() \
                ~ let mut s = "a"; for _ in 0..16 { s += s; } [s, s, s, s].to_string()
            XINI3001 ~ int    ~ Health   ~ v + 1hp          ~ let v = Health::MAX; let _ = v + 1hp; 1
            XINI3001 ~ int    ~ Health   ~ v.heart          ~ let v = Health::MAX.count(); let _ = v.heart; 1
            XINI3002 ~ int    ~ division by zero ~ 1t / v   ~ let v = Ticks::ZERO; let _ = 1t / v; 1
            """)
    void hidesValues(@NotNull final String code, @NotNull final String type, @NotNull final String value,
                     @NotNull final String location, @NotNull final String body) {
        final Program program = Program.newer(UNITS, ITEMS + "fn t() -> " + type + " { " + body + " }",
                Map.of());
        final XiniTrap open = trap(program, false);
        final XiniTrap hidden = trap(program, true);

        assertThat(open.code().id()).isEqualTo(code);
        assertThat(open.trapMessage().toPlainString()).contains(value);
        assertThat(program.at(open.location())).contains(location);

        assertThat(hidden.code()).isEqualTo(open.code());
        assertThat(hidden.location()).isEqualTo(open.location());
        assertThat(hidden.guestStack()).isEqualTo(open.guestStack());
        assertThat(hidden.trapMessage().toPlainString()).isEqualTo(open.code().summary());
        assertThat(hidden.getCause()).isNull();
    }

    @Test
    @DisplayName("the calls that lead to the trap of a secret value stay visible")
    void keepsTheCalls() {
        final XiniTrap trap = trap(Program.of(ITEMS + "fn t() -> int { find(\"hunter2\") }"), true);

        assertThat(trap.guestStack().frames().stream().map(GuestFrame::functionName))
                .containsExactly("find", "<main>");
    }

    /**
     * Evaluates the function {@code t} as the body of a computed value that ends with a trap.
     *
     * @param program program
     * @param secret whether the value is secret
     * @return the trap
     */
    @NotNull
    private static XiniTrap trap(@NotNull final Program program, final boolean secret) {
        return assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> ClosureBackend.create(program)
                .compileBody(program.body("t"), "server.port", secret, false)
                .evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT)).actual();
    }
}
