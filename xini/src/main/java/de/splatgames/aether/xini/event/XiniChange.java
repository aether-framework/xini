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

package de.splatgames.aether.xini.event;

import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Describes one published state that differs from the state before it in at least one key.
 *
 * <p>A change spans one publication: one direct write, or everything one edit callback changed. The two snapshots stay
 * as they are, whatever is written afterwards, and the live configuration may already be newer than
 * {@link #current()}. {@link #previous()} is the state published directly before. A publication that changes no key is
 * not reported, so the revisions a listener sees increase but may have gaps.
 *
 * <h2>What counts as changed</h2>
 * A key changed when a reader can observe a difference: it appeared or disappeared; its value or the text returned by
 * {@code getString} differs; or its declared type, its modifiers with their arguments, or the source of its script
 * differs. Its position in the file is no difference. Another spelling of the same value, such as {@code 16} for
 * {@code 0x10}, is one, because {@code getString} returns the new text. A key whose script stayed the same is not
 * listed when a value that the script reads changed, and where the script mode withholds script sources, another source
 * is no difference.
 *
 * <p>A key declared without a value, such as {@code port: int?}, counts as absent: declaring, removing or redeclaring
 * it is no change, and giving it a value is one. The same text in an INI file and in a XINI file is a difference where
 * it reads as another value: {@code 5} is a number in an INI file, {@code "5"} is a string in a XINI file. A changed
 * unit declaration changes every key of that quantity type.
 *
 * <h2>Secrets</h2>
 * The path of a changed secret key is listed. Neither this object nor its text form carries a value; the snapshots
 * mask secrets as they always do.
 *
 * <h2>Thread safety</h2>
 * Changes are immutable and thread-safe, and may be retained. A retained change keeps both snapshots in memory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniChangeListener
 */
@ApiStatus.NonExtendable
public interface XiniChange {

    /**
     * Names the operation that published a change.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Cause {
        /**
         * A direct write outside an edit: {@code set}, {@code trySet}, {@code remove} or {@code replaceScript}.
         */
        SET,
        /**
         * One {@code edit} or {@code tryEdit} callback, whatever operations it contained.
         */
        EDIT,
        /**
         * A {@code reset} or {@code discardChanges} outside an edit.
         */
        RESET,
        /**
         * The files were read again. Writes from Java do not produce this cause.
         */
        RELOAD,
        /**
         * A script of the configuration wrote the value. Writes from Java do not produce this cause.
         */
        SCRIPT,
        /**
         * Reserved for a change made outside this process. No operation produces this cause.
         */
        EXTERNAL
    }

    /**
     * Returns the state that {@link #current()} replaced.
     *
     * @return immutable earlier snapshot
     */
    @NotNull
    XiniSnapshot previous();

    /**
     * Returns the state this change published.
     *
     * @return immutable later snapshot, possibly older than the live configuration
     */
    @NotNull
    XiniSnapshot current();

    /**
     * Returns the operation that published this change.
     *
     * @return cause of the publication
     */
    @NotNull
    Cause cause();

    /**
     * Returns every changed key in file order.
     *
     * <p>Keys that are present in {@link #current()} follow its listing order. A removed key follows the nearest key
     * before it that still exists, or comes first when there is none. The list is complete even when the listener was
     * registered for a prefix.
     *
     * @return immutable list of absolute key paths, never empty
     */
    @NotNull
    @Unmodifiable
    List<XiniPath> changedPaths();

    /**
     * Reports whether a key at or below a path changed.
     *
     * <p>The prefix is compared by whole segments: {@code server} matches {@code server} and {@code server.port} but
     * not {@code server2.port}. It need not name an existing key or section. The empty string names the root and always
     * matches. A change of the key {@code a} does not affect {@code a.b}. The cost is linear in the number of changed
     * paths.
     *
     * @param pathPrefix absolute dotted path
     * @return whether at least one changed path starts with the prefix
     * @throws NullPointerException if {@code pathPrefix} is {@code null}
     * @throws IllegalArgumentException if {@code pathPrefix} is malformed
     */
    boolean affects(@NotNull final String pathPrefix);
}
