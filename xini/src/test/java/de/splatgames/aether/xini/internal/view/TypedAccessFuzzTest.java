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

package de.splatgames.aether.xini.internal.view;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniAccessException;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;

import java.math.BigInteger;
import java.net.URI;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Fuzzes strict and lenient typed reads over every path of successfully loaded bounded input.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypedAccessFuzzTest {

    /**
     * Maximum source bytes admitted by this test.
     */
    private static final int MAX_BYTES = 65_536;

    @FuzzTest
    void typedReadsReturnValuesOrDocumentedAccessFailures(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_BYTES ? data : Arrays.copyOf(data, MAX_BYTES);
        check("typed.ini", bounded);
        check("typed.xini", bounded);
    }

    /**
     * Loads and exercises one level-detecting source.
     * @param name source name
     * @param data bounded bytes
     */
    private static void check(@NotNull final String name, @NotNull final byte[] data) {
        final XiniConfig config;
        try {
            config = Xini.load(XiniSource.bytes(name, data));
        } catch (final XiniLoadException expected) {
            assertThat(expected.code()).startsWith("XINI");
            return;
        }
        final ReadView view = (ReadView) config;
        for (final XiniPath path : view.state().snapshot().paths()) {
            exercise(config, path.toString());
            if (name.endsWith(".ini")) {
                assertsIniStringViews(config, view.state().snapshot().find(path), path.toString());
            }
        }
    }

    /**
     * Pins the INI-level string and untyped views to the stored text.
     *
     * @param config loaded INI configuration
     * @param entry resolved entry for the accessed path
     * @param path existing path
     */
    private static void assertsIniStringViews(@NotNull final XiniConfig config,
                                              @NotNull final ResolvedEntry entry, @NotNull final String path) {
        final XiniValue value = entry.value();
        if (value instanceof XiniValue.Secret secret) {
            // The declared type answers first; the payload is revealed only for the two shapes it cannot tell.
            final XiniValueKind typeKind = secret.type().kind();
            if (typeKind == XiniValueKind.LIST || typeKind == XiniValueKind.MAP) {
                assertThrows(XiniTypeException.class, () -> config.getString(path));
                return;
            }
        }
        final XiniValue payload = SecretPayloads.unmask(value);
        if (payload instanceof XiniValue.Script) {
            return;
        }
        if (payload instanceof XiniValue.ListValue || payload instanceof XiniValue.MapValue
                || payload instanceof XiniValue.Struct) {
            assertThrows(XiniTypeException.class, () -> config.getString(path));
            return;
        }
        final String expected = value == null ? "" : value.text();
        assertAll(
                () -> assertThat(config.getString(path)).isEqualTo(expected),
                () -> assertThat(config.getValue(path).text()).isEqualTo(expected));
    }

    /**
     * Calls representative getters and verifies strict-to-lenient compatibility.
     * @param config loaded configuration
     * @param path existing path
     */
    private static void exercise(@NotNull final XiniConfig config, @NotNull final String path) {
        compare(config, path);
        expected(() -> config.getBoolean(path));
        expected(() -> config.getLong(path));
        expected(() -> config.getFloat(path));
        expected(() -> config.getDouble(path));
        expected(() -> config.getDecimal(path));
        expected(() -> config.getDuration(path));
        expected(() -> config.getSize(path));
        expected(() -> config.getDate(path));
        expected(() -> config.getTime(path));
        expected(() -> config.getDateTime(path));
        expected(() -> config.getOffsetDateTime(path));
        expected(() -> config.getEnum(path, Mode.class));
        expected(() -> config.lenient().getEnum(path, Mode.class));
        expected(() -> config.getList(path, String.class));
        expected(() -> config.getMap(path, String.class));
        expected(() -> config.get(path, Byte.class));
        expected(() -> config.get(path, Short.class));
        expected(() -> config.get(path, Instant.class));
        expected(() -> config.get(path, Path.class));
        expected(() -> config.get(path, URI.class));
        expected(() -> config.get(path, UUID.class));
        expected(() -> config.getInt(path, 1));
        expected(() -> config.findInt(path));
        expected(() -> config.lenient().getInt(path, 1));
        expected(() -> config.lenient().findInt(path));
        expected(() -> config.getValue(path));
        expected(() -> config.entry(path).value());
    }

    /**
     * Checks shared getter equality whenever strict conversion succeeds.
     * @param config loaded configuration
     * @param path existing path
     */
    private static void compare(@NotNull final XiniConfig config, @NotNull final String path) {
        stringResultIsNeverATypeFailure(config, path);
        strictImpliesLenient(() -> config.getBoolean(path), () -> config.lenient().getBoolean(path));
        strictImpliesLenient(() -> config.getInt(path), () -> config.lenient().getInt(path));
        strictImpliesLenient(() -> config.getLong(path), () -> config.lenient().getLong(path));
        strictImpliesLenient(() -> config.getFloat(path), () -> config.lenient().getFloat(path));
        strictImpliesLenient(() -> config.getDouble(path), () -> config.lenient().getDouble(path));
        strictImpliesLenient(() -> config.getBigInt(path), () -> config.lenient().getBigInt(path));
        strictImpliesLenient(() -> config.getDecimal(path), () -> config.lenient().getDecimal(path));
        strictImpliesLenient(() -> config.getDuration(path), () -> config.lenient().getDuration(path));
        strictImpliesLenient(() -> config.getSize(path), () -> config.lenient().getSize(path));
        strictImpliesLenient(() -> config.getList(path, String.class),
                () -> config.lenient().getList(path, String.class));
        try {
            final int strict = config.getInt(path);
            assertThat(config.getLong(path)).isEqualTo((long) strict);
            assertThat(config.getBigInt(path)).isEqualTo(BigInteger.valueOf(strict));
        } catch (final XiniAccessException expected) {
            assertExpected(expected);
        }
    }

    /**
     * Ensures that the string view either succeeds or fails only for absence, a computed value or a composite value.
     * @param config loaded configuration
     * @param path existing path
     */
    private static void stringResultIsNeverATypeFailure(@NotNull final XiniConfig config, @NotNull final String path) {
        try {
            config.getString(path);
        } catch (final XiniTypeException failure) {
            final XiniValue value = config.getValue(path);
            if (!(value instanceof XiniValue.ListValue || value instanceof XiniValue.MapValue
                    || value instanceof XiniValue.Struct)) {
                throw new AssertionError("getString must refuse only a list, a map or a structure", failure);
            }
        } catch (final XiniAccessException expected) {
            assertExpected(expected);
        }
    }

    /**
     * Requires a lenient getter to reproduce every successful strict result.
     * @param <T> result type
     * @param strict strict getter
     * @param lenient corresponding lenient getter
     */
    private static <T> void strictImpliesLenient(@NotNull final Supplier<T> strict,
                                                 @NotNull final Supplier<T> lenient) {
        final T strictResult;
        try {
            strictResult = strict.get();
        } catch (final XiniAccessException expected) {
            assertExpected(expected);
            return;
        }
        assertThat(lenient.get()).isEqualTo(strictResult);
    }

    /**
     * Runs one getter and accepts only documented facade access failures.
     * @param action getter invocation
     */
    private static void expected(@NotNull final Runnable action) {
        try {
            action.run();
        } catch (final XiniAccessException expected) {
            assertExpected(expected);
        }
    }

    /**
     * Verifies the closed access-exception set.
     * @param exception access failure
     */
    private static void assertExpected(@NotNull final XiniAccessException exception) {
        assertThat(exception).isInstanceOfAny(
                XiniMissingKeyException.class, XiniTypeException.class, XiniScriptDeniedException.class);
        assertThat(exception.code()).startsWith("XINI");
        assertThat(exception.getMessage()).hasSizeLessThanOrEqualTo(8_192);
    }

    /**
     * Supplies values for enum accessor fuzzing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Mode {
        /**
         * Supplies the fast mode.
         */
        FAST,
        /**
         * Supplies the read-only mode.
         */
        READ_ONLY
    }
}
