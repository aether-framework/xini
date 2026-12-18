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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ReadSet;
import de.splatgames.aether.xini.script.type.KeyFacts;
import de.splatgames.aether.xini.script.type.WriteFacts;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Answers what the paths of one body refer to and what is known about the keys.
 *
 * <p>The paths are resolved before the checker runs; the checker looks them up by their span and knows no rule about
 * paths itself. No answer contains a value of the configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CheckEnvironment#withConfiguration(ConfigurationFacts)
 */
@ApiStatus.Experimental
public interface ConfigurationFacts {

    /**
     * Facts of a body that refers to no configuration.
     */
    @NotNull
    ConfigurationFacts NONE = new ConfigurationFacts() {
        @NotNull
        @Override
        public ReadSet reads() {
            return ReadSet.of(List.of(), List.of(), List.of());
        }

        @Nullable
        @Override
        public KeyFacts facts(@NotNull final ConfigurationTarget.Key target) {
            return null;
        }

        @Nullable
        @Override
        public EffectiveScriptMode.Reason refusal(@NotNull final ConfigurationTarget.Key target) {
            return null;
        }

        @Nullable
        @Override
        public WriteFacts writeFacts(@NotNull final ConfigurationTarget.Key target) {
            return null;
        }
    };

    /**
     * Returns the resolved paths of the body.
     *
     * @return the read set; its spans are those of the checked syntax
     */
    @NotNull
    ReadSet reads();

    /**
     * Returns what is known about a key.
     *
     * @param target a key of {@link #reads()}
     * @return the facts of the definition that the target selects, or {@code null} if there are none, which makes the
     *         read poison without a diagnostic
     * @throws NullPointerException if {@code target} is {@code null}
     */
    @Nullable
    KeyFacts facts(@NotNull final ConfigurationTarget.Key target);

    /**
     * Explains why the scripts of the file that defines a key do not run.
     *
     * @param target a key whose facts do not {@linkplain KeyFacts#runs() run}
     * @return the reason, or {@code null} if it is unknown
     * @throws NullPointerException if {@code target} is {@code null}
     */
    @Nullable
    EffectiveScriptMode.Reason refusal(@NotNull final ConfigurationTarget.Key target);

    /**
     * Returns the marks of an assigned key that restrict who may write it.
     *
     * @param target a key among the {@linkplain ReadSet#writes() writes} of {@link #reads()}
     * @return the marks, or {@code null} if nothing is known about the key
     * @throws NullPointerException if {@code target} is {@code null}
     */
    @Nullable
    WriteFacts writeFacts(@NotNull final ConfigurationTarget.Key target);

    /**
     * Returns the name that a file declares for itself.
     *
     * @param file a file named by {@link WriteFacts#finalIn()}
     * @return the {@code #module} name, or {@code null} if the file has none or it is unknown
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Nullable
    default String moduleOf(@NotNull final ResourceId file) {
        Objects.requireNonNull(file, "file");
        return null;
    }

}
