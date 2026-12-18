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
package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * What an {@link ExecutionTier} receives to create the executor of one state of a case.
 *
 * <p>An in-process tier runs the runtime program it is given. A tier that runs scripts elsewhere cannot ship that
 * program, so it loads the same files again through the facade, with the root, the profile and the host of the case,
 * and runs the program of that load instead.
 *
 * @param program runtime program of the state, prepared on the cells of the harness
 * @param policy grants of the host, or {@code null} when the case grants nothing
 * @param files UTF-8 file bytes of the state keyed by relative name, the root among them
 * @param root name of the root file
 * @param profile INI loader profile
 * @param host host of the case
 * @author Erik Pförtner
 * @since 0.1.0
 */
record TierInput(@NotNull ScriptProgram program,
                 @Nullable ScriptPolicy policy,
                 @NotNull @Unmodifiable Map<String, byte[]> files,
                 @NotNull String root,
                 @NotNull XiniProfile profile,
                 @NotNull CaseHost host) {

    /**
     * Rejects missing components and freezes the file map in its order.
     *
     * @throws NullPointerException if a component other than the policy is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    TierInput {
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(host, "host");
        files = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(files, "files")));
    }
}
