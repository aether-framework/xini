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

/**
 * Holds the release line of this XINI build.
 *
 * <p>A release line is the first two numbers of a release: releases {@code 0.2.0} and {@code 0.2.3} both belong to
 * line {@code 0.2}. A {@code #feature} line names the line it was written for, and a feature keeps its stage for the
 * whole line. The constant is compiled code, not a resource, so nothing on the class path can change it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class ReleaseLine {

    /**
     * Names the release line of this build, the first two numbers of its version.
     */
    public static final String CURRENT = "0.2";

    /**
     * Prevents instances of the constant holder.
     */
    private ReleaseLine() {
    }
}
