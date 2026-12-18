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

package de.splatgames.aether.xini.examples.scenario;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

/**
 * Reads typed values with and without fallbacks.
 *
 * <p>A fallback applies only when a key is absent; a present value of the wrong type throws a
 * {@link de.splatgames.aether.xini.exception.XiniTypeException} with or without one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TypedAccessScenario {

    /**
     * Prevents construction of the scenario container.
     *
     * @throws AssertionError always
     */
    private TypedAccessScenario() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads host, port, timeout, upload size, mode and administrators of {@code server.xini}.
     *
     * @param file the server file to load
     * @return host, port, port as {@code long}, backlog or {@code null}, timeout, upload size in bytes, mode and
     *     administrators
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded
     * @throws de.splatgames.aether.xini.exception.XiniMissingKeyException if a required key is absent
     * @throws de.splatgames.aether.xini.exception.XiniTypeException if a value has the wrong type
     */
    @NotNull
    public static List<Object> typedAccess(@NotNull final Path file) {
        // @formatter:off
        // @start region="scenarioTypedAccess"
        final XiniConfig config = Xini.load(file);

        final String host = config.getString("server.host");                 // required: throws when missing
        final int port = config.getInt("server.port", 8080);                 // fallback only when missing
        final long widened = config.getLong("server.port");                  // 8080 adapts to long
        final @Nullable Integer backlog = config.findInt("server.backlog");  // null: the key is not in the file
        final Duration timeout = config.getDuration("server.timeout");
        final long maxUpload = config.getSize("server.max_upload");          // 10485760 bytes
        final Mode mode = config.getEnum("server.mode", Mode.class, Mode.SAFE);
        final List<String> admins = config.getList("server.admins", String.class);

        // Arrays.asList keeps the null backlog; List.of would refuse it
        return Arrays.asList(host, port, widened, backlog, timeout, maxUpload, mode, admins);
        // @end
        // @formatter:on
    }

    // @formatter:off
    // @start region="scenarioTypedAccessTypes"
    /**
     * How the server trades speed against safety.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Mode {
        /**
         * Favours speed.
         */
        FAST,
        /**
         * Favours safety.
         */
        SAFE
    }
    // @end
    // @formatter:on
}
