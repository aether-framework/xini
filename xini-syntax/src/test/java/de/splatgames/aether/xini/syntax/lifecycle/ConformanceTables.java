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
package de.splatgames.aether.xini.syntax.lifecycle;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Gives the tests of other packages the feature table of XINI's own conformance tests, which is not public.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class ConformanceTables {

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private ConformanceTables() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the fixed table of XINI's own conformance tests.
     *
     * @return the test table; the same instance on every call
     */
    @NotNull
    @Contract(pure = true)
    public static FeatureTable conformance() {
        return FeatureTable.conformance();
    }
}
