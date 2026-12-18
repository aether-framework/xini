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

package de.splatgames.aether.xini.runtime.backend;

import org.jetbrains.annotations.NotNull;

/**
 * Identifies one checked-script execution backend.
 *
 * <p>The stable backend name selects conformance suites, caches and host policy. It consists of lower-case ASCII,
 * starts with {@code a-z}, continues with at most 31 characters from {@code a-z}, {@code 0-9} or {@code -}, and is
 * unique among backends visible to one host. The in-process closure backend uses {@code closure}.
 *
 * <p>Compilation operations are introduced with their checked input types. Implementations are immutable and safe for
 * concurrent compilation and execution unless a later operation states a narrower rule.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface ScriptBackend {

    /**
     * Returns the stable unique lower-case backend name.
     *
     * @return a name matching {@code [a-z][a-z0-9-]{0,31}}
     */
    @NotNull
    String name();
}
