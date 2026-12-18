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

package de.splatgames.aether.xini.runtime.internal;

/**
 * Remembers whether the calling thread was interrupted, so that its status can be set again.
 *
 * <p>Work done on the calling thread may clear the interrupt status. An instance belongs to one call and is confined to
 * the thread of that call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CallerInterrupt {

    /**
     * Whether an interrupt has been seen.
     */
    private boolean seen;

    /**
     * Creates a memory without an interrupt.
     */
    public CallerInterrupt() {
        this.seen = false;
    }

    /**
     * Looks at the interrupt status of the calling thread without clearing it.
     *
     * @return {@code true} if the thread is interrupted or was so at an earlier look
     */
    public boolean observe() {
        if (Thread.currentThread().isInterrupted()) {
            this.seen = true;
        }
        return this.seen;
    }

    /**
     * Remembers an interrupt that a blocking call reported by an exception and cleared from the thread.
     */
    public void remember() {
        this.seen = true;
    }

    /**
     * Sets the interrupt status of the calling thread again if an interrupt has been seen.
     */
    public void restore() {
        if (this.seen) {
            Thread.currentThread().interrupt();
        }
    }
}
