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
import de.splatgames.aether.xini.call.XiniFunction;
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
     * Returns a handle that calls a function against this transaction's candidate state.
     *
     * <p>A pure {@code fn} reads the candidate state, the transaction's earlier writes included. A {@code mut fn}
     * writes into the transaction: its writes are visible to later reads of the callback and are published with the
     * edit as one change of cause {@link de.splatgames.aether.xini.event.XiniChange.Cause#EDIT}, or not at all. The
     * call takes no lock of its own, keeps its own step budget and deadline, and is refused with {@code XINI5009}
     * before anything runs when the host did not grant the keys it writes. Checks run once, when the edit commits,
     * over the result of every write of the callback, so a call may leave a state that a later write repairs. A call
     * that fails leaves the transaction as it was before the call; the callback may catch the failure and continue.
     * {@link #rollback()} drops the writes of calls with the others. The handle is confined to the callback's
     * thread and lifetime, like the transaction; a handle of the configuration itself refuses a {@code mut fn}
     * inside the edit. While a call of a transaction's handle runs, a function of the host can neither change the
     * transaction, {@link #rollback()} included, nor call through it; each is {@link IllegalStateException} to it.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=scriptHostEdit :
     * final ScriptPolicy policy = ScriptPolicy.allow().allowWritesBelow("pool").build();
     * final XiniConfig config = Xini.loader().scripts(policy).build().load(XiniSource.text("app.xini",
     *         "#xini 1\n#scripts allow\n[pool]\nsize: int = 8\nmax: int = 64\n"
     *                 + "mut fn resize(n: int) -> int {\n  let old = self.size;\n  self.size = n;\n  old\n}\n"
     *                 + "check bounds = self.size <= self.max\n"));
     * final List<Object> seen = new ArrayList<>();
     * config.edit(tx -> {
     *     tx.set("pool.max", 100);
     *     seen.add(tx.function("pool.resize").call(Integer.class, 90));
     * });
     * seen.add(config.getInt("pool.size"));
     * return seen;
     * }
     * <!-- @formatter:on -->
     *
     * @param path dotted path relative to this view
     * @return a handle bound to this transaction
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path is malformed
     * @throws IllegalStateException if called from another thread or after the callback
     * @throws de.splatgames.aether.xini.exception.XiniMissingKeyException if nothing is defined at the path
     * @throws de.splatgames.aether.xini.exception.XiniTypeException {@code XINI5005} if the path defines no function
     * @throws de.splatgames.aether.xini.exception.XiniScriptDeniedException {@code XINI5004} if the defining file
     *         does not run its scripts
     * @since 0.2.0
     */
    @Override
    @NotNull
    @ApiStatus.Experimental
    XiniFunction function(@NotNull final String path);

    /**
     * Marks this transaction so its callback publishes no changes.
     *
     * <p>Repeated rollback is harmless. Candidate reads remain available until the callback returns, but every later
     * write through this transaction or its views fails.
     *
     * @throws IllegalStateException if called from another thread, after the callback, or by a function of the host
     *                               while a function called through the transaction runs
     */
    void rollback();
}
