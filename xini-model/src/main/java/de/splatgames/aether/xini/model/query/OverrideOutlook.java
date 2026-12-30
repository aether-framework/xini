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


package de.splatgames.aether.xini.model.query;

import org.jetbrains.annotations.ApiStatus;

/**
 * The answer of {@link XiniModelQueries#OVERRIDE_OUTLOOK}.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public enum OverrideOutlook {

    /**
     * The definition would be accepted as it is.
     */
    ACCEPTED,

    /**
     * The definition would be accepted once it writes {@code override}.
     */
    NEEDS_OVERRIDE,

    /**
     * The definition would be refused.
     */
    REFUSED
}
