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

package de.splatgames.aether.xini.schema;

/**
 * Selects how schema validation treats keys that no declaration claims.
 *
 * <p>The selection affects only unknown keys. Declared key types, required keys and constraints are always checked.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum UnknownKeys {

    /**
     * Accepts undeclared keys without a diagnostic.
     */
    ALLOW,

    /**
     * Reports each undeclared key as a warning while allowing validation to succeed.
     */
    WARN,

    /**
     * Reports each undeclared key as an error.
     */
    ERROR
}
