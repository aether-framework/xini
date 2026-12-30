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
package de.splatgames.aether.xini;

import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.call.XiniCallResult;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Tests calls of {@code fn} keys through {@link XiniSection#function(String)}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FunctionCallTest {

    /**
     * A file with plain functions of one and two parameters.
     */
    @NotNull
    private static final String FUNCTIONS = "#xini 1\n#scripts allow\n[s]\nbase: long = 10\n"
            + "fn twice(x: long) -> long = x * 2\n"
            + "fn plus(x: long, y: long) -> long = x + y + self.base\n"
            + "fn narrow(x: int) -> int = x\n"
            + "[r]\n"
            + "fn safe(x: long) -> Result<long, string> = if x < 0 { Err(\"negative\") } else { Ok(x) }\n"
            + "fn verify(x: long) -> Result<(), string> = if x < 0 { Err(\"negative\") } else { Ok(()) }\n"
            + "fn maybe(x: long) -> long? = if x > 0 { Some(x) } else { None }\n"
            + "fn idle(x: long) = ()\n"
            + "fn pick(x: long?) -> long = x ?? 7\n";

    /**
     * Loads the functions with scripts allowed.
     *
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load() {
        return Xini.loader().scripts(ScriptMode.ALLOW).build()
                .load(XiniSource.text("app.xini", FUNCTIONS));
    }

    @Test
    @DisplayName("a plain value is returned by both call forms and by tryCall")
    void plainValue() {
        final XiniFunction twice = load().function("s.twice");

        assertThat(twice.path().toString()).isEqualTo("s.twice");
        assertThat(twice.isWriting()).isFalse();
        assertThat(twice.resultType()).isEqualTo(FunctionResultType.of(
                XiniType.LONG));
        assertThat(twice.parameterTypes()).containsExactly(XiniType.LONG);
        assertThat(twice.call(21L)).isEqualTo(XiniValue.of(42L));
        assertThat(twice.call(Long.class, 21)).isEqualTo(42L);
        final XiniCallResult result = twice.tryCall(4L);
        assertThat(result.hasErrors()).isFalse();
        assertThat(result.hasValue()).isTrue();
        assertThat(result.valueOrThrow()).isEqualTo(XiniValue.of(8L));
        assertThat(result.failure()).isNull();
        assertThat(result.errorOrNull()).isNull();
    }

    @Test
    @DisplayName("Ok gives its value; Err fails every form with XINI3025 and the error value")
    void resultForms() {
        final XiniFunction safe = load().function("r.safe");

        assertThat(safe.call(5L)).isEqualTo(XiniValue.of(5L));
        assertThat(safe.call(Long.class, 5L)).isEqualTo(5L);
        assertThat(safe.tryCall(5L).valueOrThrow()).isEqualTo(XiniValue.of(5L));
        for (final ThrowingCallable call : List.<ThrowingCallable>of(() -> safe.call(-1L),
                () -> safe.call(Long.class, -1L), () -> safe.tryCall(-1L).orThrow(),
                () -> safe.tryCall(-1L).valueOrThrow())) {
            final XiniScriptFailedException failed = assertThatExceptionOfType(XiniScriptFailedException.class)
                    .isThrownBy(call).actual();
            assertThat(failed.code()).isEqualTo("XINI3025");
            assertThat(failed.failure().kind()).isEqualTo(ScriptFailure.Kind.RETURNED_ERROR);
            assertThat(failed.failure().errorValue()).isEqualTo(XiniValue.of("negative"));
        }
        final XiniCallResult err = safe.tryCall(-1L);
        assertThat(err.hasErrors()).isTrue();
        assertThat(err.hasValue()).isFalse();
        assertThat(err.valueOrNull()).isNull();
        assertThat(err.errorOrNull()).isEqualTo(XiniValue.of("negative"));
        assertThat(err.failure()).isNotNull();
        assertThat(err.failure().kind()).isEqualTo(ScriptFailure.Kind.RETURNED_ERROR);
    }

    @Test
    @DisplayName("Ok(()), unit and None deliver nothing; call(Class) is refused for them before anything runs")
    void nothingForms() {
        final XiniConfig config = load();

        for (final String path : List.of("r.verify", "r.idle", "r.maybe")) {
            final XiniFunction function = config.function(path);
            assertThat(function.call(0L)).isNull();
            final XiniCallResult nothing = function.tryCall(0L);
            assertThat(nothing.hasErrors()).isFalse();
            assertThat(nothing.hasValue()).isFalse();
            assertThat(nothing.valueOrNull()).isNull();
            assertThat(nothing.errorOrNull()).isNull();
            assertThatCode(nothing::orThrow).doesNotThrowAnyException();
            assertThatIllegalStateException().isThrownBy(nothing::valueOrThrow);
            assertThat(assertThatExceptionOfType(XiniTypeException.class)
                    .isThrownBy(() -> function.call(Long.class, -1L)).actual().code()).isEqualTo("XINI5001");
        }
        assertThat(config.function("r.maybe").call(3L)).isEqualTo(XiniValue.of(3L));
        assertThat(config.function("r.maybe").tryCall(3L).valueOrThrow()).isEqualTo(XiniValue.of(3L));
        assertThat(assertThatExceptionOfType(XiniScriptFailedException.class)
                .isThrownBy(() -> config.function("r.verify").call(-1L)).actual().failure().errorValue())
                .isEqualTo(XiniValue.of("negative"));
    }

    @Test
    @DisplayName("null is None for an optional parameter and XINI5006 for any other")
    void nullForOptional() {
        final XiniConfig config = load();

        assertThat(config.function("r.pick").call((Object) null)).isEqualTo(XiniValue.of(7L));
        assertThat(config.function("r.pick").call(Long.class, 3L)).isEqualTo(3L);
        assertThat(config.function("r.pick").tryCall((Object) null).valueOrThrow()).isEqualTo(XiniValue.of(7L));
        assertThat(assertThatExceptionOfType(XiniTypeException.class)
                .isThrownBy(() -> config.function("r.safe").call((Object) null)).actual().code()).isEqualTo("XINI5006");
    }

    @Test
    @DisplayName("a function reads the keys of its section; a section view finds it by a relative path")
    void readsItsSection() {
        final XiniConfig config = load();

        assertThat(config.function("s.plus").call(Long.class, 1L, 2L)).isEqualTo(13L);
        assertThat(config.section("s").function("plus").call(Long.class, 1L, 2L)).isEqualTo(13L);
    }

    @Test
    @DisplayName("a wrong number or type of arguments is XINI5006 before anything runs, never naming the value")
    void argumentsAreChecked() {
        final XiniConfig config = load();
        final XiniFunction twice = config.function("s.twice");

        final XiniTypeException arity = assertThatExceptionOfType(XiniTypeException.class)
                .isThrownBy(() -> twice.call(1L, 2L)).actual();
        final XiniTypeException kind = assertThatExceptionOfType(XiniTypeException.class)
                .isThrownBy(() -> twice.call("seventeen")).actual();
        final XiniTypeException range = assertThatExceptionOfType(XiniTypeException.class)
                .isThrownBy(() -> config.function("s.narrow").call(3_000_000_000L)).actual();
        final XiniTypeException none = assertThatExceptionOfType(XiniTypeException.class)
                .isThrownBy(() -> twice.call((Object) null)).actual();

        assertThat(arity.code()).isEqualTo("XINI5006");
        assertThat(arity.getMessage()).contains("`s.twice` expects 1 argument").doesNotContain("found", "1 arguments");
        assertThat(config.function("s.plus").tryCall(1L).render()).contains("`s.plus` expects 2 arguments");
        assertThat(kind.code()).isEqualTo("XINI5006");
        assertThat(kind.getMessage()).contains("argument 1 of `s.twice` must be long, found string")
                .doesNotContain("seventeen");
        assertThat(range.code()).isEqualTo("XINI5006");
        assertThat(range.getMessage()).doesNotContain("3000000000");
        assertThat(none.code()).isEqualTo("XINI5006");
        final XiniCallResult refused = twice.tryCall("five");
        assertThat(refused.hasErrors()).isTrue();
        assertThat(refused.failure()).isNull();
        assertThat(refused.render()).contains("XINI5006");
    }

    @Test
    @DisplayName("a function whose signature holds a type that no key can have cannot be opened from Java: XINI5006")
    void typesWithoutAKeyDoNotCrossToJava() {
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).build().load(XiniSource.text("app.xini",
                "#xini 1\n#scripts allow\n[s]\nfn k(n: int) { }\n"
                        + "fn g(n: int) -> fn(int) { self.k }\n"
                        + "fn h(f: fn(int)) -> int { f(1); 2 }\n"
                        + "fn rl(n: int) -> List<fn(int)> { [self.k] }\n"
                        + "fn t(n: int) -> (int, int) { (n, n) }\n"
                        + "fn m(n: int) -> int { 1 }\n"));

        assertThat(config.function("s.m").call(0L)).isEqualTo(XiniValue.of(1));
        final Map<String, String> types = Map.of("s.g", "fn(int)", "s.h", "fn(int)", "s.rl", "List<fn(int)>",
                "s.t", "(int, int)");
        for (final String path : types.keySet()) {
            for (final ThrowingCallable open : List.<ThrowingCallable>of(() -> config.function(path),
                    () -> config.section("s").function(path.substring(2)))) {
                final XiniTypeException refused = assertThatExceptionOfType(XiniTypeException.class)
                        .isThrownBy(open).actual();
                assertThat(refused.code()).isEqualTo("XINI5006");
                assertThat(refused.getMessage()).contains(path, types.get(path), "Java");
            }
        }
    }

    @Test
    @DisplayName("function(path) refuses data, absent paths and files that do not run scripts")
    void refusals() {
        final XiniConfig config = load();
        final XiniConfig text = Xini.loader().scripts(ScriptMode.TEXT).build()
                .load(XiniSource.text("app.xini", FUNCTIONS));

        assertThatNullPointerException().isThrownBy(() -> config.function(null));
        assertThatExceptionOfType(IllegalArgumentException.class).isThrownBy(() -> config.function("s..x"));
        assertThat(assertThatExceptionOfType(XiniTypeException.class)
                .isThrownBy(() -> config.function("s.base")).actual().code()).isEqualTo("XINI5005");
        assertThatExceptionOfType(XiniMissingKeyException.class).isThrownBy(() -> config.function("s.absent"));
        assertThat(assertThatExceptionOfType(XiniScriptDeniedException.class)
                .isThrownBy(() -> text.function("s.twice")).actual().code()).isEqualTo("XINI5004");
    }

    @Test
    @DisplayName("a typed, codec or key getter on a function key raises XINI5005")
    void getterOnFunction() {
        final XiniConfig config = load();

        assertThat(assertThatExceptionOfType(XiniTypeException.class)
                .isThrownBy(() -> config.getString("s.twice")).actual().code()).isEqualTo("XINI5005");
        assertThat(assertThatExceptionOfType(XiniTypeException.class)
                .isThrownBy(() -> config.getLong("s.twice")).actual().code()).isEqualTo("XINI5005");
        for (final ThrowingCallable read : List.<ThrowingCallable>of(() -> config.get("s.twice", XiniCodecs.INT),
                () -> config.get("s.twice", XiniCodecs.INT, 1), () -> config.find("s.twice", XiniCodecs.INT),
                () -> config.get(XiniKey.ofInt("s.twice")), () -> config.get(XiniKey.ofInt("s.twice"), 1),
                () -> config.find(XiniKey.ofInt("s.twice")), () -> config.section("s").find("twice", XiniCodecs.INT))) {
            assertThat(assertThatExceptionOfType(XiniTypeException.class).isThrownBy(read).actual().code())
                    .isEqualTo("XINI5005");
        }
    }

    @Test
    @DisplayName("a snapshot hands out a working handle")
    void snapshotHandle() {
        final XiniSnapshot snapshot = load().snapshot();

        assertThat(snapshot.function("s.twice").call(Long.class, 3L)).isEqualTo(6L);
    }
}
