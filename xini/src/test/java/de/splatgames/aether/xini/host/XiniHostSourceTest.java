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

package de.splatgames.aether.xini.host;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Tests roots that a host resolver answers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniHostSourceTest {

    /**
     * Identity of the root, a file identity that no file system of the test holds.
     */
    private static final ResourceId ROOT = ResourceId.parse("file:///srv/app/app.xini");

    /**
     * Identity of the included file, reachable only relative to {@link #ROOT}.
     */
    private static final ResourceId PART = ResourceId.parse("file:///srv/app/part.xini");

    /**
     * Loads a root under its own identity and resolves an include relative to it.
     */
    @Test
    @DisplayName("the resolver names the root and answers its includes")
    void loadsUnderTheResolversIdentity() {
        final ResourceResolver resolver = ResourceResolvers.overlay(Map.of(
                ROOT, SourceText.of(ROOT.canonical(), "#xini 1\n#include 'part.xini'\nport = 1\n"),
                PART, SourceText.of(PART.canonical(), "#xini 1\nhost = \"a\"\n")), new NotFound());

        final XiniConfig config = Xini.loader().build().load(XiniHostSource.of(resolver, ROOT.canonical()));

        assertThat(config.getString("host")).isEqualTo("a");
        assertThat(config.getInt("port")).isEqualTo(1);
    }

    /**
     * Shows the request and refuses missing or empty arguments.
     */
    @Test
    @DisplayName("summary and argument checks")
    void checksItsArguments() {
        final XiniHostSource source = XiniHostSource.of(new NotFound(), "file:///srv/app/app.xini");

        assertThat(source).hasToString("XiniSource[host file:///srv/app/app.xini]");
        assertThat(source.name()).isEqualTo("file:///srv/app/app.xini");
        assertThatNullPointerException().isThrownBy(() -> XiniHostSource.of(null, "a"));
        assertThatNullPointerException().isThrownBy(() -> XiniHostSource.of(new NotFound(), null));
        assertThatIllegalArgumentException().isThrownBy(() -> XiniHostSource.of(new NotFound(), ""));
    }

    /**
     * Answers every request with "not found" so that an overlay searches its own identities.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NotFound implements ResourceResolver {

        /**
         * Reports every request as missing.
         *
         * @param request the request
         * @param base the including resource or {@code null}
         * @return a not-found answer
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            return new ResourceLookup.NotFound(List.of(request));
        }

        /**
         * Refuses every read.
         *
         * @param resource the resource
         * @param cancellation the token
         * @return the deny-all answer
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            return ResourceResolvers.denyAll().load(resource, cancellation);
        }
    }
}
