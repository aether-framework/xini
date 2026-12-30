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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Holds the release line of this XINI build.
 *
 * <p>A release line is the first two numbers of a release: releases {@code 0.2.0} and {@code 0.2.3} both belong to
 * line {@code 0.2}. A {@code #feature} line names the line it was written for, and a feature keeps its stage for the
 * whole line. The value is compiled code, not a resource, so nothing on the class path can change it.
 *
 * <p>It is returned by a method and not held in a constant: the compiler copies a constant into every class that reads
 * it, and a class path that mixes two release lines could then not be told apart.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class ReleaseLine {

    /**
     * Prevents instances of the holder.
     */
    private ReleaseLine() {
    }

    /**
     * Returns the release line of this build, the first two numbers of its version.
     *
     * @return the release line, for example {@code 0.2}
     */
    @NotNull
    @Contract(pure = true)
    public static String current() {
        return "0.2";
    }
}
