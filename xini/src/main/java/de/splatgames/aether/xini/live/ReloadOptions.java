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

package de.splatgames.aether.xini.live;

import de.splatgames.aether.xini.XiniConfig;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Selects what a reload keeps of the changes made by the application.
 *
 * <p>By default a reload keeps nothing: afterwards the configuration holds exactly what the files hold. Kept changes
 * are applied again to the new files, in the order in which they were made. A change that the new files do not accept
 * is dropped and reported; see {@link XiniReloadResult#droppedChanges()}. A value that was set for a {@code secret} key
 * is also dropped when the new files no longer mark the key {@code secret}, because exports, events and reports would
 * show it. The {@code check} items of the new files run once on the result: a kept change in what a failing check
 * reads, directly or through a computed key, is dropped as well, so the configuration never holds a state its files
 * declare invalid.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniConfig#reload(ReloadOptions)
 */
public final class ReloadOptions {

    /**
     * Options that keep nothing.
     */
    @NotNull
    private static final ReloadOptions DEFAULTS = new ReloadOptions(false, false);

    /**
     * Whether unsaved changes are applied again.
     */
    private final boolean pending;

    /**
     * Whether values of volatile keys are applied again.
     */
    private final boolean overlays;

    /**
     * Stores one selection.
     *
     * @param pending whether unsaved changes are kept
     * @param overlays whether volatile changes are kept
     */
    private ReloadOptions(final boolean pending, final boolean overlays) {
        this.pending = pending;
        this.overlays = overlays;
    }

    /**
     * Returns options that keep neither unsaved nor volatile changes.
     *
     * @return the default options
     */
    @NotNull
    @Contract(pure = true)
    public static ReloadOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns options that also keep unsaved changes.
     *
     * <p>A kept change is still unsaved after the reload. Where the file changed the same key, the kept change wins. A
     * change that the file now holds as well is no longer pending.
     *
     * @return a copy that keeps unsaved changes
     */
    @NotNull
    @Contract(pure = true)
    public ReloadOptions keepPending() {
        return new ReloadOptions(true, this.overlays);
    }

    /**
     * Returns options that also keep the changes of volatile keys.
     *
     * <p>The change of a key that is no longer {@code volatile} is dropped. It never becomes an unsaved change.
     *
     * @return a copy that keeps volatile changes
     */
    @NotNull
    @Contract(pure = true)
    public ReloadOptions keepVolatile() {
        return new ReloadOptions(this.pending, true);
    }

    /**
     * Reports whether unsaved changes are kept.
     *
     * @return whether unsaved changes are applied again
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public boolean keepsPending() {
        return this.retainsPending();
    }

    /**
     * Reports whether unsaved changes are kept.
     *
     * @return whether unsaved changes are applied again
     * @since 0.2.0
     */
    boolean retainsPending() {
        return this.pending;
    }

    /**
     * Reports whether volatile changes are kept.
     *
     * @return whether volatile changes are applied again
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public boolean keepsVolatile() {
        return this.retainsVolatile();
    }

    /**
     * Reports whether volatile changes are kept.
     *
     * @return whether volatile changes are applied again
     * @since 0.2.0
     */
    boolean retainsVolatile() {
        return this.overlays;
    }

    /**
     * Compares both selections.
     *
     * @param other object to compare, or {@code null}
     * @return whether the other object selects the same
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return other instanceof final ReloadOptions that && this.pending == that.pending
                && this.overlays == that.overlays;
    }

    /**
     * Returns a hash consistent with {@link #equals(Object)}.
     *
     * @return hash of both selections
     */
    @Override
    public int hashCode() {
        return (this.pending ? 2 : 0) + (this.overlays ? 1 : 0);
    }

    /**
     * Names the kept changes.
     *
     * @return a stable description
     */
    @NotNull
    @Override
    public String toString() {
        return "ReloadOptions[keepPending=" + this.pending + ", keepVolatile=" + this.overlays + ']';
    }
}
