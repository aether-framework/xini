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

import de.splatgames.aether.xini.call.XiniCallResult;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Tests how a function handle behaves after the function at its path changed.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
final class ScriptHostHandleTest {

    /**
     * File with one function.
     */
    @NotNull
    private static final String FILE = "#xini 1\n#scripts allow\n[s]\nfn twice(x: long) -> long = x * 2\n";

    /**
     * Loads the file from memory so that a test can change and reload it.
     *
     * @param files the memory files holding {@code app.xini}
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final XiniMemoryFiles files) {
        return Xini.loader().scripts(ScriptPolicy.allow().build()).build()
                .load(XiniSource.memory(files, "app.xini"));
    }

    @Test
    @DisplayName("after a reload with other parameter types a call is XINI5013, isCurrent() is false, renew() works")
    void signatureChanged() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", FILE));
        final XiniConfig config = load(files);
        final XiniFunction twice = config.function("s.twice");
        assertThat(twice.isCurrent()).isTrue();

        files.put("app.xini", FILE.replace("fn twice(x: long)", "fn twice(x: long, y: string)"));
        config.reload();

        final XiniTypeException changed = assertThatExceptionOfType(XiniTypeException.class)
                .isThrownBy(() -> twice.call(Long.class, 3L)).actual();
        assertThat(changed.code()).isEqualTo("XINI5013");
        assertThat(changed.getMessage()).contains("s.twice", "fn(long) -> long", "fn(long, string) -> long");
        final XiniCallResult tried = twice.tryCall(3L);
        assertThat(tried.diagnostics().getFirst().code()).isEqualTo("XINI5013");
        assertThat(twice.isCurrent()).isFalse();

        final XiniFunction renewed = twice.renew();
        assertThat(renewed.parameterTypes()).isEqualTo(List.of(XiniType.LONG, XiniType.STRING));
        assertThat(renewed.isCurrent()).isTrue();
        assertThat(renewed.call(Long.class, 3L, "y")).isEqualTo(6L);
    }

    @Test
    @DisplayName("a changed body keeps the handle current and the call sees the new body")
    void bodyChanged() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", FILE));
        final XiniConfig config = load(files);
        final XiniFunction twice = config.function("s.twice");

        files.put("app.xini", FILE.replace("x * 2", "x * 3"));
        config.reload();

        assertThat(twice.isCurrent()).isTrue();
        assertThat(twice.call(Long.class, 3L)).isEqualTo(9L);
    }

    @Test
    @DisplayName("a renamed parameter is no change of the signature")
    void parameterRenamed() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", FILE));
        final XiniConfig config = load(files);
        final XiniFunction twice = config.function("s.twice");

        files.put("app.xini", FILE.replace("twice(x: long) -> long = x * 2", "twice(n: long) -> long = n * 2"));
        config.reload();

        assertThat(twice.isCurrent()).isTrue();
        assertThat(twice.call(Long.class, 4L)).isEqualTo(8L);
    }

    @Test
    @DisplayName("a function that is gone or became a value is not current, and renew() reports XINI5000 or XINI5005")
    void goneOrValue() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", FILE));
        final XiniConfig config = load(files);
        final XiniFunction twice = config.function("s.twice");

        files.put("app.xini", "#xini 1\n#scripts allow\n[s]\nother: int = 1\n");
        config.reload();
        assertThat(twice.isCurrent()).isFalse();
        assertThat(assertThatExceptionOfType(XiniMissingKeyException.class).isThrownBy(twice::renew).actual().code())
                .isEqualTo("XINI5000");

        files.put("app.xini", "#xini 1\n#scripts allow\n[s]\ntwice: long = 1\n");
        config.reload();
        assertThat(twice.isCurrent()).isFalse();
        assertThat(assertThatExceptionOfType(XiniTypeException.class).isThrownBy(twice::renew).actual().code())
                .isEqualTo("XINI5005");
        assertThat(assertThatExceptionOfType(XiniTypeException.class)
                .isThrownBy(() -> twice.call(Long.class, 1L)).actual().code()).isEqualTo("XINI5005");
    }
}
