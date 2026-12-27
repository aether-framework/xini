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

package de.splatgames.aether.xini.syntax.internal;

import org.jetbrains.annotations.ApiStatus;

/**
 * Holds the newest language version that the frontend knows.
 *
 * <p>The packages below the syntax root cannot see {@code XiniLanguage}, so the numbers live here and
 * {@code XiniLanguage} publishes them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class LanguageVersion {

    /**
     * Newest supported marker major version.
     */
    public static final int MAJOR = 1;

    /**
     * Newest supported marker minor version.
     */
    public static final int MINOR = 1;

    /**
     * Prevents instantiation of the constant holder.
     */
    private LanguageVersion() {
    }
}
