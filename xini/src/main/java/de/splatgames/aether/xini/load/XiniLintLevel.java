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

package de.splatgames.aether.xini.load;

/**
 * Selects how a load reports one lint, as the options {@code -A}, {@code -W}, {@code -D} and {@code -F} of
 * {@code xini check} do.
 *
 * <p>A lint is a warning that its code declares with a name, such as {@code missing-docs} for {@code XINI0128}. Each
 * lint has a default level; a level given to the loader replaces it.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public enum XiniLintLevel {

    /**
     * Reports nothing for the lint.
     */
    ALLOW,

    /**
     * Reports the lint as a warning.
     */
    WARN,

    /**
     * Reports the lint as an error, which fails the load. A later level for the same lint replaces it.
     */
    DENY,

    /**
     * Reports the lint as an error, which fails the load, and keeps it there: a later level for the same lint is
     * ignored.
     */
    FORBID
}
