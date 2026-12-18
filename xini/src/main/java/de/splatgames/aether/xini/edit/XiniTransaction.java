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

package de.splatgames.aether.xini.edit;

import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.live.XiniLiveSection;
import de.splatgames.aether.xini.model.XiniFile;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Exposes candidate reads and writes inside one {@link XiniConfig#edit} callback.
 *
 * <p>All views returned from a transaction are confined to the callback's thread and lifetime. They read preceding
 * changes in the same callback, while reads through the original configuration continue to observe its published state.
 * A normal callback return atomically publishes all net changes as one revision. Calling {@link #rollback()} publishes
 * none. The transaction object must not be retained, handed to another thread, or used from a nested asynchronous task.
 *
 * <h2>Insertion target</h2>
 * {@link #into(XiniFile)} creates another transaction view whose new keys target that loaded file. Updates to existing
 * keys still follow the configured write policy. File membership is checked immediately and writability when an
 * insertion is planned.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface XiniTransaction extends XiniLiveSection {

    /**
     * Returns a transaction view directing later insertions into one loaded file.
     *
     * @param file file from this configuration's loaded graph
     * @return a confined view sharing this transaction's candidate state
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalStateException if called from another thread or after the callback
     * @throws XiniWriteException with {@code XINI4008} if the file does not belong to the loaded graph
     */
    @NotNull
    XiniTransaction into(@NotNull final XiniFile file);

    /**
     * Marks this transaction so its callback publishes no changes.
     *
     * <p>Repeated rollback is harmless. Candidate reads remain available until the callback returns, but every later
     * write through this transaction or its views fails.
     *
     * @throws IllegalStateException if called from another thread or after the callback
     */
    void rollback();
}
