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

package de.splatgames.aether.xini.runtime.compile;

/**
 * Leaves the value expressions around a {@code return} that stands inside one.
 *
 * <p>In statement position {@code return} is an ordinary completion. In {@code 1 + if c { return 2; } else { 3 }} the
 * code in between computes values and has no way to complete, so the statement fills the return register of its frame
 * and the value expression around it throws this jump. Only a {@link Unit} whose body needs the jump catches it, inside
 * its own call; it never reaches another unit or the caller of the compiled script.
 *
 * <p>There is one preallocated instance without stack trace, cause or suppressed exceptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReturnJump extends RuntimeException {

    /**
     * The only instance.
     */
    static final ReturnJump INSTANCE = new ReturnJump();

    /**
     * Serialization version of the stable throwable representation.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the shared instance.
     */
    private ReturnJump() {
        super("a script return left its unit", null, false, false);
    }
}
