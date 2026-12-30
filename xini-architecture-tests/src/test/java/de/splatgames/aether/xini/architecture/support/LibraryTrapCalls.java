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
package de.splatgames.aether.xini.architecture.support;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;

/**
 * Runs the call of a trap row against the real runtime and says how it ended.
 *
 * <p>A row is an expression for {@code v = ${ ... }}, or a whole file that begins with {@code #xini} and has {@code \n}
 * for each line break. The loader grants every capability: a random source with a fixed seed and a clock that throws,
 * which is how a host clock fails.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class LibraryTrapCalls {

    /**
     * Name of the root file.
     */
    private static final String ROOT = "root.xini";

    /**
     * Loader with every capability.
     */
    private static final XiniLoader LOADER = Xini.loader().scripts(ScriptPolicy.allow().random(1L)
            .clock(new FailingClock()).build()).build();

    /**
     * Keeps the class from being instantiated.
     */
    private LibraryTrapCalls() {
    }

    /**
     * Loads a file made of a call, evaluates every computed key and reports the end.
     *
     * @param call expression, or a whole file as described in the class text
     * @param extra further files as {@code name=text}, with {@code \n} for each line break
     * @return the code that stopped the call, {@code load XINI....} when the file does not load, or {@code value}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String end(@NotNull final String call, @NotNull final String... extra) {
        Objects.requireNonNull(call, "call");
        Objects.requireNonNull(extra, "extra");
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        files.put(ROOT, call.startsWith("#xini") ? unescape(call)
                : "#xini 1\n#scripts allow\n\n[a]\nv = ${ " + call + " }\n");
        for (final String file : extra) {
            final int equals = file.indexOf('=');
            files.put(file.substring(0, equals), unescape(file.substring(equals + 1)));
        }
        final XiniLoadResult result = LOADER.tryLoad(XiniSource.memory(files, ROOT));
        if (result.configOrNull() == null || result.hasErrors()) {
            return "load " + result.codes();
        }
        try {
            result.configOrNull().snapshot().export(XiniExport.flatXini().withComputed(XiniExport.Computed.EVALUATE));
            return "value";
        } catch (final XiniException exception) {
            return exception.code();
        }
    }

    /**
     * Turns the escaped line breaks of a table into line breaks.
     *
     * @param text text of a table
     * @return the text of a file
     */
    @NotNull
    private static String unescape(@NotNull final String text) {
        return text.replace("\\n", "\n") + "\n";
    }

    /**
     * Clock of a host whose time source is gone.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class FailingClock extends Clock {

        /**
         * Returns UTC.
         *
         * @return the zone
         */
        @NotNull
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        /**
         * Returns this clock, which has no zone to change.
         *
         * @param zone ignored
         * @return this clock
         */
        @NotNull
        @Override
        public Clock withZone(@NotNull final ZoneId zone) {
            return this;
        }

        /**
         * Fails like a clock of a host that has lost its time source.
         *
         * @return never
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public Instant instant() {
            throw new IllegalStateException("the clock of the host is gone");
        }
    }
}
