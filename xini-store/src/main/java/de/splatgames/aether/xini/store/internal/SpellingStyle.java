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

package de.splatgames.aether.xini.store.internal;

import org.jetbrains.annotations.ApiStatus;

/**
 * Names how a value spelling was selected.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Spelling
 */
@ApiStatus.Internal
@SuppressWarnings("ImmutableEnumChecker")
public enum SpellingStyle {

    /**
     * The spelling follows the prior literal's form or a documented widening of it.
     */
    KEPT,

    /**
     * The prior form could not represent the value and a canonical form was selected.
     */
    CANONICAL,

    /**
     * No literal at the selected language level reads back as the requested value.
     */
    UNREPRESENTABLE
}
