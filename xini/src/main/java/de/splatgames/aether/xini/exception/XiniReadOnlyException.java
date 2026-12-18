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

package de.splatgames.aether.xini.exception;

import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.store.XiniWritability;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;

/**
 * Reports that a {@code read-only} key or enclosing section refused a live change.
 *
 * <p>The exception always carries {@code XINI4000}, and {@link #reason()} always returns
 * {@link XiniWritability#READ_ONLY}. No state is published when it is raised, and its diagnostics preserve secret
 * masking.
 *
 * <p>A change of a {@code read-only} key is refused at the call, while other changes of the same configuration go on:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=scenarioMutation :
 * final XiniConfig config = Xini.load(file);
 * final List<Object> output = new ArrayList<>();
 *
 * config.set("server.port", 9090);                        // checked against the declared type int
 * config.set("server.motd", "Maintenance at 22:00");      // volatile: visible now, never saved
 * try {
 *     config.set("server.max_players", 500);
 * } catch (final XiniReadOnlyException exception) {
 *     output.add(exception.code());                       // XINI4000: the key is read-only
 * }
 *
 * output.add(config.getString("server.motd"));            // Maintenance at 22:00
 * output.add(config.isModified("server.motd"));           // true
 * output.add(config.hasUnsavedChanges());                 // true: the port; the motd does not count
 *
 * final XiniSaveResult saved = config.trySave();
 * output.add(saved.writtenFiles().stream().map(Path::getFileName).toList());   // [server.xini]
 *
 * config.reload();
 * output.add(config.getString("server.motd"));            // Welcome
 * output.add(config.getInt("server.port"));               // 9090
 * return output;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Exception state is immutable after construction. As with other exceptions, applications should not share a mutable
 * stack trace between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniWriteException
 */
public final class XiniReadOnlyException extends XiniWriteException {

    /**
     * Serialization version for the initial representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Stores one read-only refusal.
     *
     * @param failure complete safe failure headed by {@code XINI4000}
     * @param path requested absolute path
     * @throws NullPointerException if an argument is {@code null}
     */
    XiniReadOnlyException(@NotNull final Failure failure, @NotNull final XiniPath path) {
        super(failure, path, XiniWritability.READ_ONLY);
    }
}
