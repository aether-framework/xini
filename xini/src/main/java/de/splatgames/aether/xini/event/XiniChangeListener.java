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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the published changes of one live configuration.
 *
 * <p>A listener is registered with {@link de.splatgames.aether.xini.XiniConfig#onChange(XiniChangeListener)} or, for
 * one part of the configuration, with
 * {@link de.splatgames.aether.xini.XiniConfig#onChange(String, XiniChangeListener)}.
 *
 * <h2>Contract</h2>
 * <ul>
 * <li>Calls for one configuration never overlap and arrive in publication order. The calling thread may differ from
 * call to call; everything one call did is visible to the next.</li>
 * <li>No lock of the configuration is held. A listener may read, write, edit, register and close subscriptions. The
 * notification of its own write is delivered after the current one has gone to all its listeners, so a listener must
 * never wait for a later notification.</li>
 * <li>A listener that writes on every call keeps the delivering thread for as long as it does so.</li>
 * <li>Whatever a listener throws goes to the uncaught-exception handler of the delivering thread. The change stays,
 * the other listeners are still called, and the listener stays registered.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniChange
 * @see XiniSubscription
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface XiniChangeListener {

    /**
     * Handles one published change.
     *
     * <p>The live configuration may already hold a newer state than {@link XiniChange#current()}. A listener that needs
     * the values that belong to this change reads them from the change.
     *
     * @param change immutable change, which may be retained
     */
    void changed(@NotNull final XiniChange change);
}
