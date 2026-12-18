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
import org.jetbrains.annotations.NonBlocking;

/**
 * Represents one registration of a change listener.
 *
 * <p>The configuration holds the listener strongly until this subscription is closed or the configuration itself is no
 * longer referenced. Registering the same listener twice creates two independent subscriptions. A subscription is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniChangeListener
 */
@ApiStatus.NonExtendable
public interface XiniSubscription extends AutoCloseable {

    /**
     * Ends the registration without waiting for a delivery.
     *
     * <p>Changes that were published but have not reached the listener yet are not delivered to it. Only a call that
     * another thread is making, or is just about to make, during the close may still take place; no other call
     * follows. Closing inside the listener lets the running call complete. A second call does nothing.
     */
    @Override
    @NonBlocking
    void close();
}
