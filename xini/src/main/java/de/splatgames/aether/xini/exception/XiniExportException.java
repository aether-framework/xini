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
import de.splatgames.aether.xini.live.XiniSnapshot;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;

/**
 * Reports why the values of a configuration could not be written in another format.
 *
 * <p>The diagnostics name every key that stands in the way, with codes {@code XINI4100} to {@code XINI4106}, or the
 * unsaved change that has no text. No value appears in them. No partial text is returned.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniSnapshot#export(de.splatgames.aether.xini.store.export.XiniExport)
 */
public final class XiniExportException extends XiniException {

    /**
     * Serialization version for the initial exception representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Stores the findings of one refused export.
     *
     * @param failure complete safe failure
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    XiniExportException(@NotNull final Failure failure) {
        super(failure);
    }
}
