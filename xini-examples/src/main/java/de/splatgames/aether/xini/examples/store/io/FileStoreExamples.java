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

package de.splatgames.aether.xini.examples.store.io;

import de.splatgames.aether.xini.store.diagnostic.XiniSaveCodes;
import de.splatgames.aether.xini.store.io.AtomicFileWriter;
import de.splatgames.aether.xini.store.io.ChangeProbe;
import de.splatgames.aether.xini.store.io.FileFingerprint;
import de.splatgames.aether.xini.store.io.WriteOutcome;
import de.splatgames.aether.xini.store.io.XiniFileStore;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

/**
 * Supplies the compiled regions embedded in the file-store API documentation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FileStoreExamples {

    /**
     * Prevents construction of the examples holder.
     */
    private FileStoreExamples() {
    }

    /**
     * Demonstrates an atomic raw-byte replacement.
     *
     * @param directory existing writable directory
     * @return whether replacement completed atomically
     * @throws IOException if preparing the example file fails
     */
    public static boolean atomicWrite(@NotNull final Path directory) throws IOException {
        // @formatter:off
        // @start region="atomicWrite"
        final Path file = directory.resolve("server.ini");
        Files.writeString(file, "[server]\nport = 8080\n", StandardCharsets.UTF_8);
        final WriteOutcome outcome = AtomicFileWriter.of(XiniFileStore.disk())
                .write(file, "[server]\nport = 9090\n".getBytes(StandardCharsets.UTF_8));
        return outcome.status() == WriteOutcome.Status.WRITTEN;
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates unchanged, changed and missing probe states.
     *
     * @param directory existing writable directory
     * @return the three observed states
     * @throws IOException if preparing or changing the example file fails
     */
    @NotNull
    public static List<ChangeProbe.State> changeProbe(@NotNull final Path directory) throws IOException {
        // @formatter:off
        // @start region="changeProbe"
        final byte[] bytes = "port = 8080\n".getBytes(StandardCharsets.UTF_8);
        final Path file = directory.resolve("server.ini");
        final FileFingerprint expected = FileFingerprint.of(bytes);
        Files.write(file, bytes);
        final ChangeProbe probe = ChangeProbe.of(XiniFileStore.disk());
        final ChangeProbe.State first = probe.check(file, expected).state();
        Files.write(file, new byte[]{'x'}, StandardOpenOption.APPEND);
        final ChangeProbe.State second = probe.check(file, expected).state();
        Files.delete(file);
        final ChangeProbe.State third = probe.check(file, expected).state();
        return List.of(first, second, third);
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates copying writer policy.
     *
     * @return the copied retry and fallback values
     */
    @NotNull
    public static List<Object> retryPolicy() {
        // @formatter:off
        // @start region="retryPolicy"
        final AtomicFileWriter writer = AtomicFileWriter.of(XiniFileStore.disk())
                .withRetries(8)
                .withInPlaceFallback(true);
        return List.of(writer.retries(), writer.inPlaceFallback());
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates looking up a bundled save diagnostic explanation.
     *
     * @return whether the explanation starts with its code heading
     */
    public static boolean explainSaveCode() {
        // @formatter:off
        // @start region="explainSaveCode"
        final String explanation = XiniCodeSpace.SPACE.explanation(XiniSaveCodes.FILE_CHANGED_ON_DISK);
        return explanation.startsWith("# XINI4031");
        // @end
        // @formatter:on
    }
}
