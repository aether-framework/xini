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

package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.call.XiniCallResult;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.internal.call.ScriptCalls;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.KeyWrite;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Tests a {@code mut fn} called from Java as one transaction of the configuration, and struct arguments.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
final class MutCallTest {

    /**
     * Pool with writing functions and a check over the written key.
     */
    @NotNull
    private static final String POOL = """
            #xini 1
            #scripts allow
            script {
              struct Point { x: long, y: long }
              struct Line { from: Point, to: Point }
            }
            [pool]
            volatile current: int = 0
            volatile label: string = "small"
            max: int = 64
            fixed: int = 1
            mut fn resize(n: int) -> int {
                let old = self.current;
                self.current = n;
                old
            }
            mut fn bounded(n: int) -> Result<int, string> {
                if n > 64 { Err("too big") } else { self.current = n; Ok(n) }
            }
            mut fn crash(n: int) -> int {
                self.current = n;
                self.label = "big";
                n / (self.current - n)
            }
            mut fn fix(n: int) { self.fixed = n; }
            fn norm(p: Point) -> long = p.x + p.y
            fn span(l: Line) -> long = l.to.x - l.from.x
            check bounds = self.current <= self.max
            """;

    /**
     * Java form of the struct {@code Point}.
     *
     * @param x first coordinate
     * @param y second coordinate
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Point(long x, long y) {
    }

    /**
     * Java form of the struct {@code Line}.
     *
     * @param from start
     * @param to end
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Line(@NotNull Point from, @NotNull Point to) {
    }

    /**
     * Java form of the struct {@code Point} whose components may be null.
     *
     * @param x first coordinate
     * @param y second coordinate
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record BoxedPoint(Long x, Long y) {
    }

    /**
     * One link of a chain of nested structs.
     *
     * @param x the value of this link
     * @param c the inner link, empty at the innermost one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Link(long x, Optional<Link> c) {
    }

    /**
     * Loads the pool with the given policy.
     *
     * @param policy the host's policy
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final ScriptPolicy policy) {
        return Xini.loader().scripts(policy).build().load(XiniSource.text("app.xini", POOL));
    }

    /**
     * Loads the pool granting every write.
     *
     * @return the configuration
     */
    @NotNull
    private static XiniConfig granted() {
        return load(ScriptPolicy.allow().allowWrites().build());
    }

    /**
     * Collects the changes a configuration publishes.
     *
     * @param config the configuration
     * @return the live list of changes
     */
    @NotNull
    private static List<XiniChange> changes(@NotNull final XiniConfig config) {
        final List<XiniChange> seen = new CopyOnWriteArrayList<>();
        config.onChange(seen::add);
        return seen;
    }

    @Test
    @DisplayName("a Java record converts to a struct argument through its codec, nested records too")
    void recordArgument() {
        final XiniConfig config = granted();

        assertThat(config.function("pool.norm").call(Long.class, new Point(3L, 4L))).isEqualTo(7L);
        assertThat(config.function("pool.span").call(Long.class, new Line(new Point(1L, 0L), new Point(9L, 0L))))
                .isEqualTo(8L);
    }

    @Test
    @DisplayName("a struct value is passed through unchanged")
    void structValueArgument() {
        final XiniConfig config = granted();
        final XiniType point = XiniType.named("Point");

        final XiniValue argument = new XiniValue.Struct(point, "Point", List.of(XiniValue.of(5L), XiniValue.of(6L)));

        assertThat(config.function("pool.norm").call(Long.class, argument)).isEqualTo(11L);
    }

    @Test
    @DisplayName("a record of another shape is refused as XINI5006")
    void foreignRecordRefused() {
        final XiniConfig config = granted();

        final XiniCallResult result = config.function("pool.norm").tryCall(new Line(new Point(1L, 2L),
                new Point(3L, 4L)));

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.diagnostics().getFirst().code()).isEqualTo("XINI5006");
    }

    @Test
    @DisplayName("function() on a writing mut fn works and names it writing")
    void writingFunctionOpens() {
        final XiniConfig config = granted();

        final XiniFunction resize = config.function("pool.resize");

        assertThat(resize.isWriting()).isTrue();
        assertThat(config.snapshot().function("pool.resize").isWriting()).isTrue();
    }

    @Test
    @DisplayName("resize(32) returns 0, publishes one SCRIPT change of pool.current and names it written")
    void resizes() {
        final XiniConfig config = granted();
        final List<XiniChange> seen = changes(config);

        final XiniCallResult result = config.function("pool.resize").tryCall(32);

        assertThat(result.hasErrors()).as(result.render()).isFalse();
        assertThat(result.valueOrThrow()).isEqualTo(XiniValue.of(0));
        assertThat(result.writtenPaths()).containsExactly(XiniPath.parse("pool.current"));
        assertThat(config.getInt("pool.current")).isEqualTo(32);
        assertThat(seen).hasSize(1);
        assertThat(seen.getFirst().cause()).isEqualTo(XiniChange.Cause.SCRIPT);
        assertThat(seen.getFirst().changedPaths()).containsExactly(XiniPath.parse("pool.current"));
        assertThat(config.function("pool.resize").call(Integer.class, 8)).isEqualTo(32);
        assertThat(config.getInt("pool.current")).isEqualTo(8);
    }

    @Test
    @DisplayName("a returned Err, a trap after two writes and a failed check change nothing")
    void failuresChangeNothing() {
        final XiniConfig config = granted();
        final List<XiniChange> seen = changes(config);

        final XiniCallResult error = config.function("pool.bounded").tryCall(99);
        final XiniScriptFailedException trapped = assertThatExceptionOfType(XiniScriptFailedException.class)
                .isThrownBy(() -> config.function("pool.crash").call(5)).actual();
        final XiniScriptFailedException check = assertThatExceptionOfType(XiniScriptFailedException.class)
                .isThrownBy(() -> config.function("pool.resize").call(65)).actual();

        assertThat(error.hasErrors()).isTrue();
        assertThat(error.writtenPaths()).isEmpty();
        assertThat(trapped.failure().kind()).isEqualTo(ScriptFailure.Kind.TRAP);
        assertThat(check.failure().kind()).isEqualTo(ScriptFailure.Kind.CHECK_FAILED);
        assertThat(check.code()).isEqualTo("XINI3022");
        assertThat(check.render()).doesNotContain("XINI4010").contains("bounds");
        assertThat(config.getInt("pool.current")).isZero();
        assertThat(config.getString("pool.label")).isEqualTo("small");
        assertThat(seen).isEmpty();
        assertThat(config.function("pool.bounded").call(Integer.class, 10)).isEqualTo(10);
        assertThat(config.getInt("pool.current")).isEqualTo(10);
    }

    @Test
    @DisplayName("a target outside the grant is XINI5009 WRITE_NOT_GRANTED and nothing runs")
    void ungrantedTarget() {
        final XiniConfig config = load(ScriptPolicy.allow().allowWritesBelow("other").build());

        final XiniScriptDeniedException denied = assertThatExceptionOfType(XiniScriptDeniedException.class)
                .isThrownBy(() -> config.function("pool.resize").call(32)).actual();

        assertThat(denied.code()).isEqualTo("XINI5009");
        assertThat(denied.reason()).isEqualTo(XiniScriptDeniedException.Reason.WRITE_NOT_GRANTED);
        assertThat(config.getInt("pool.current")).isZero();
    }

    @Test
    @DisplayName("a mut fn writing a key the host removed after the load is WRITE_REFUSED XINI3021 and changes nothing")
    void removedTargetIsRefused() {
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().allowWrites().build()).build().load(
                XiniSource.text("app.xini", "#xini 1\n#scripts allow\n[a]\nx: int = 1\ny: int = 2\n"
                        + "mut fn w() { self.x = 9; self.y = 7; }\n"));
        config.remove("a.y");

        final XiniCallResult result = config.function("a.w").tryCall();

        assertThat(result.hasErrors()).as(result.render()).isTrue();
        assertThat(result.render()).contains("XINI3021").doesNotContain("XINI3026");
        assertThat(config.getInt("a.x")).isEqualTo(1);
        assertThat(config.hasUnsavedChanges()).isTrue();
    }

    @Test
    @DisplayName("a lasting key of a file that cannot be written is WRITE_REFUSED XINI3021 with the refusal noted")
    void lastingKeyOfReadOnlyFile() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", POOL).writable("app.xini", false);
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().allowWrites().build()).build()
                .load(XiniSource.memory(files, "app.xini"));

        final XiniScriptFailedException refused = assertThatExceptionOfType(XiniScriptFailedException.class)
                .isThrownBy(() -> config.function("pool.fix").call(2)).actual();

        assertThat(refused.failure().kind()).isEqualTo(ScriptFailure.Kind.WRITE_REFUSED);
        assertThat(refused.code()).isEqualTo("XINI3021");
        assertThat(refused.render()).contains("refused with XINI");
        assertThat(config.getInt("pool.fixed")).isEqualTo(1);
        assertThat(config.hasUnsavedChanges()).isFalse();
    }

    @Test
    @DisplayName("a call that writes a volatile key and then a key of a file that cannot be written rolls both back")
    void refusedLastingWriteRollsBackTheVolatileOne() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", POOL
                + "[mixed]\nvolatile v: int = 0\nlasting: int = 1\n"
                + "mut fn both(n: int) { self.v = n; self.lasting = n; }\n"
                + "mut fn onlyVolatile(n: int) { self.v = n; }\n").writable("app.xini", false);
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().allowWrites().build()).build()
                .load(XiniSource.memory(files, "app.xini"));
        final List<XiniChange> seen = changes(config);

        final XiniCallResult refused = config.function("mixed.both").tryCall(7);
        final XiniCallResult committed = config.function("mixed.onlyVolatile").tryCall(4);

        assertThat(refused.hasErrors()).as(refused.render()).isTrue();
        assertThat(refused.render()).contains("XINI3021");
        assertThat(committed.hasErrors()).as(committed.render()).isFalse();
        assertThat(committed.writtenPaths()).containsExactly(XiniPath.parse("mixed.v"));
        assertThat(config.getInt("mixed.v")).isEqualTo(4);
        assertThat(config.getInt("mixed.lasting")).isEqualTo(1);
        assertThat(seen).hasSize(1);
        assertThat(config.hasUnsavedChanges()).isFalse();
    }

    @Test
    @DisplayName("a lasting key of a file on disk stays pending and the next save writes it")
    void lastingKeyPending(@NotNull @TempDir final Path directory) throws IOException {
        final Path file = directory.resolve("app.xini");
        Files.writeString(file, POOL, StandardCharsets.UTF_8);
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().allowWrites().build()).build()
                .load(XiniSource.file(file));

        final XiniCallResult result = config.function("pool.fix").tryCall(2);

        assertThat(result.hasErrors()).as(result.render()).isFalse();
        assertThat(result.writtenPaths()).containsExactly(XiniPath.parse("pool.fixed"));
        assertThat(config.unsavedChanges()).containsExactly(XiniPath.parse("pool.fixed"));
        config.save();
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).contains("fixed: int = 2");
    }

    @Test
    @DisplayName("a mut fn called inside edit() is refused with IllegalStateException")
    void insideEdit() {
        final XiniConfig config = granted();

        assertThatExceptionOfType(IllegalStateException.class)
                .isThrownBy(() -> config.edit(transaction -> config.function("pool.resize").call(1)));
        assertThat(config.getInt("pool.current")).isZero();
    }

    @Test
    @DisplayName("a secret written by a mut fn is masked in the change, the result and a refusal")
    void secretTargetMasked() {
        final String file = """
                #xini 1
                #scripts allow
                [vault]
                secret volatile token: string = "old-token-1"
                secret fixed: string = "old-token-2"
                mut fn rotate(t: string) -> int { self.token = t; 1 }
                mut fn pin(t: string) -> int { self.fixed = t; 1 / 0 }
                """;
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().allowWrites().build()).build()
                .load(XiniSource.text("app.xini", file));
        final List<XiniChange> seen = changes(config);

        final XiniCallResult rotated = config.function("vault.rotate").tryCall("new-token-1");
        final XiniCallResult pinned = config.function("vault.pin").tryCall("new-token-2");

        assertThat(rotated.hasErrors()).as(rotated.render()).isFalse();
        assertThat(rotated.writtenPaths()).containsExactly(XiniPath.parse("vault.token"));
        assertThat(seen).hasSize(1);
        assertThat(seen.getFirst().toString()).doesNotContain("new-token-1").doesNotContain("old-token-1");
        assertThat(rotated.toString()).doesNotContain("new-token-1");
        assertThat(pinned.hasErrors()).isTrue();
        assertThat(pinned.failure()).isNotNull();
        assertThat(pinned.render()).doesNotContain("new-token-2").doesNotContain("old-token-2");
        assertThat(config.getString("vault.token")).isEqualTo("new-token-1");
    }

    @Test
    @DisplayName("a refused write to a secret key is masked in the message, the exception, the result and toString")
    void refusedSecretWriteMasked() {
        final String file = """
                #xini 1
                #scripts allow
                [vault]
                secret fixed: string = "old-token-3"
                secret code: string = "old-code-4"
                open: string = "plain-old-5"
                mut fn pin(t: string) -> int { self.fixed = t; 1 }
                mut fn lock(t: string) -> int { self.code = t; 1 }
                mut fn put(t: string) -> int { self.open = t; 1 }
                """;
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", file).writable("app.xini", false);
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().allowWrites().build()).build()
                .load(XiniSource.memory(files, "app.xini"));
        final List<XiniChange> seen = changes(config);

        final XiniCallResult pinned = config.function("vault.pin").tryCall("new-token-3");
        final XiniScriptFailedException locked = assertThatExceptionOfType(XiniScriptFailedException.class)
                .isThrownBy(() -> config.function("vault.lock").call("new-code-4")).actual();
        final XiniCallResult put = config.function("vault.put").tryCall("plain-new-5");

        assertThat(pinned.hasErrors()).isTrue();
        assertThat(pinned.failure()).isNotNull();
        assertThat(pinned.failure().kind()).isEqualTo(ScriptFailure.Kind.WRITE_REFUSED);
        assertThat(locked.code()).isEqualTo("XINI3021");
        final String pinnedViews = pinned.render() + pinned + pinned.failure() + pinned.diagnostics()
                + pinned.diagnostics().stream().map(XiniDiagnostic::message).toList();
        final String lockedViews = locked.render() + locked + locked.getMessage() + locked.failure()
                + locked.diagnostics() + locked.diagnostics().stream().map(XiniDiagnostic::message).toList();
        assertThat(pinnedViews).doesNotContain("new-token-3").doesNotContain("old-token-3");
        assertThat(lockedViews).doesNotContain("new-code-4").doesNotContain("old-code-4");
        assertThat(pinned.render()).contains("refused with XINI4003").doesNotContain("the file or its directory");
        assertThat(lockedViews).contains("refused with XINI4003").doesNotContain("the file or its directory");
        assertThat(put.render()).contains("XINI3021").contains("refused with XINI4003: `vault.open` cannot be written");
        assertThat(seen).isEmpty();
        assertThat(config.getString("vault.fixed")).isEqualTo("old-token-3");
        assertThat(config.getString("vault.code")).isEqualTo("old-code-4");
    }

    @Test
    @DisplayName("the failure of a call is the first failed check in load order, a trapped check included")
    void firstFailedCheckIsTheFailure() {
        final String file = """
                #xini 1
                #scripts allow
                [pool]
                volatile current: int = 0
                mut fn shift(n: int) -> int { self.current = n; n }
                check first = self.current == 0 || 10 / (self.current - 5) > 0
                check second = self.current != 5
                """;
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().allowWrites().build()).build()
                .load(XiniSource.text("app.xini", file));

        final XiniScriptFailedException failed = assertThatExceptionOfType(XiniScriptFailedException.class)
                .isThrownBy(() -> config.function("pool.shift").call(5)).actual();

        assertThat(failed.failure().kind()).isEqualTo(ScriptFailure.Kind.CHECK_FAILED);
        assertThat(failed.failure().keyChain()).first().isEqualTo(XiniPath.parse("pool.first"));
        final String message = failed.failure().diagnostic().message().toPlainString();
        assertThat(message).contains("pool.first").doesNotContain("pool.second");
        assertThat(config.getInt("pool.current")).isZero();
    }

    @Test
    @DisplayName("a write the configuration refuses by a bound ends the call as XINI3021, never as an exception")
    void boundRefusalIsAWriteRefused() {
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().allowWrites().build())
                .limits(XiniLimits.defaults().withMaxKeys(4)).build().load(XiniSource.text("app.xini", POOL));
        final LiveConfig live = (LiveConfig) config;
        final XiniPath fresh = XiniPath.parse("pool.fresh");
        final List<XiniChange> seen = changes(config);

        final ScriptCalls.Written written = live.callWriting(XiniPath.parse("pool.resize"),
                Duration.ofSeconds(5L), state -> ScriptOutcome.nothing(ScriptStats.none())
                        .withWrites(List.of(new KeyWrite(fresh, XiniValue.of(1L), false))));

        assertThat(written.refusal()).isNotNull();
        assertThat(written.refusal().kind()).isEqualTo(ScriptFailure.Kind.WRITE_REFUSED);
        assertThat(written.written()).isEmpty();
        assertThat(seen).isEmpty();
        assertThat(config.has("pool.fresh")).isFalse();
    }

    @Test
    @DisplayName("a record with a null component is refused as XINI5006, never as a NullPointerException")
    void nullComponentRefused() {
        final XiniConfig config = granted();

        final XiniCallResult result = config.function("pool.norm").tryCall(new BoxedPoint(1L, null));

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.diagnostics().getFirst().code()).isEqualTo("XINI5006");
        assertThat(config.function("pool.norm").call(Long.class, new BoxedPoint(1L, 2L))).isEqualTo(3L);
    }

    @Test
    @DisplayName("a record nested deeper than 64 levels is refused as XINI5006")
    void deepRecordRefused() {
        final StringBuilder file = new StringBuilder(
                "#xini 1\n#scripts allow\nscript {\n  struct S0 { x: long }\n");
        for (int level = 1; level <= 70; level++) {
            file.append("  struct S").append(level).append(" { x: long, c: S").append(level - 1).append(" }\n");
        }
        file.append("}\n[deep]\nfn top(s: S70) -> long = s.x\nfn low(s: S3) -> long = s.x\n");
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().allowWrites().build()).build()
                .load(XiniSource.text("app.xini", file.toString()));
        Link deep = new Link(0L, Optional.empty());
        for (int level = 1; level < 70; level++) {
            deep = new Link(level, Optional.of(deep));
        }
        final Link top = new Link(70L, Optional.of(deep));
        final Link low = new Link(3L, Optional.of(new Link(2L, Optional.of(new Link(1L, Optional.of(
                new Link(0L, Optional.empty())))))));

        final XiniCallResult result = config.function("deep.top").tryCall(top);

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.diagnostics().getFirst().code()).isEqualTo("XINI5006");
        assertThat(config.function("deep.low").call(Long.class, low)).isEqualTo(3L);
    }
}
