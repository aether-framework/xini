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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.KeyWrite;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Collects the key writes of one mutating function call.
 *
 * <p>A key keeps the position of its first write and the value of its last one, so the host later sees one change per
 * key. Nested mutating calls share the log of the outermost call; nothing is committed before that call ends.
 *
 * <p>Instances are not thread-safe. The evaluating thread writes and reads; the executor asks for the list only after
 * the run has ended, through the hand-over that publishes the run's result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WriteLog {

    /**
     * Writes by path, in first-write order.
     */
    @NotNull
    private final Map<XiniPath, KeyWrite> writes = new LinkedHashMap<>();

    /**
     * Creates an empty log.
     */
    WriteLog() {
    }

    /**
     * Records one write; a key written before keeps its position and takes the new value.
     *
     * @param write write to record
     * @throws NullPointerException if {@code write} is {@code null}
     */
    void put(@NotNull final KeyWrite write) {
        Objects.requireNonNull(write, "write");
        this.writes.put(write.path(), write);
    }

    /**
     * Returns the last write of one key.
     *
     * @param path absolute key
     * @return the write, or {@code null} when the call has not written the key
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    KeyWrite find(@NotNull final XiniPath path) {
        return this.writes.get(Objects.requireNonNull(path, "path"));
    }

    /**
     * Reports whether the call has written nothing yet.
     *
     * @return {@code true} if no key was written
     */
    boolean isEmpty() {
        return this.writes.isEmpty();
    }

    /**
     * Returns a snapshot of the writes in first-write order.
     *
     * @return an immutable list with one write per key
     */
    @NotNull
    @Unmodifiable
    List<KeyWrite> writes() {
        return List.copyOf(this.writes.values());
    }
}
