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

package de.splatgames.aether.xini.internal.script;

import org.jetbrains.annotations.NotNull;

import java.io.Serial;

/**
 * Reports that the executor factory of the host threw or returned no executor while a load started its scripts.
 *
 * <p>The load turns it into its failure. The message of the cause is never rendered, since it is text of the host
 * that can name anything.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExecutorUnavailableException extends RuntimeException {

    /**
     * Version of the serialized form.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param cause what the factory threw, or what reported that it returned no executor
     */
    ExecutorUnavailableException(@NotNull final RuntimeException cause) {
        super("the executor factory of the host failed", cause);
    }
}
