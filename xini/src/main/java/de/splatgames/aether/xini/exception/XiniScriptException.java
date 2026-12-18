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
import org.jetbrains.annotations.NotNull;

/**
 * Base class for a computed configuration value that cannot be delivered by a typed getter.
 *
 * <p>The exception message never contains script source. The requested path and stable diagnostic code identify the
 * failed read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public abstract class XiniScriptException extends XiniAccessException {

    /**
     * Serialization version for the initial exception representation.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates one script access exception.
     *
     * @param failure complete safe failure
     * @param path requested path
     */
    XiniScriptException(@NotNull final Failure failure, @NotNull final XiniPath path) {
        super(failure, path);
    }
}
