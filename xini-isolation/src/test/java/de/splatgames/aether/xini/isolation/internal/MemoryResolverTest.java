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

package de.splatgames.aether.xini.isolation.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the resolver over the files a worker received.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MemoryResolverTest {

    /**
     * Root of the received files.
     */
    private static final ResourceId ROOT = ResourceId.parse("file:///srv/app/app.xini");

    /**
     * Included file beside the root.
     */
    private static final ResourceId PART = ResourceId.parse("file:///srv/app/conf/part.xini");

    /**
     * Resolver over both files.
     */
    private final MemoryResolver resolver = new MemoryResolver(Map.of(
            ROOT, SourceText.of("app.xini", "[a]\nx = 1\n"),
            PART, SourceText.of("part.xini", "[b]\ny = 2\n")));

    /**
     * A request relative to a received file resolves beside it.
     */
    @Test
    void resolvesRelativeToTheBase() {
        assertThat(this.resolver.resolve("conf/part.xini", ROOT)).isEqualTo(new ResourceLookup.Found(PART));
    }

    /**
     * An absolute request resolves when the file was received.
     */
    @Test
    void resolvesAnAbsoluteIdentity() {
        assertThat(this.resolver.resolve("file:///srv/app/app.xini", null)).isEqualTo(new ResourceLookup.Found(ROOT));
    }

    /**
     * A file that was not received is not found, wherever it lies.
     */
    @Test
    void doesNotFindWhatWasNotReceived() {
        assertThat(this.resolver.resolve("other.xini", ROOT)).isEqualTo(new ResourceLookup.NotFound(List.of()));
        assertThat(this.resolver.resolve("file:///etc/passwd", null))
                .isEqualTo(new ResourceLookup.NotFound(List.of()));
        assertThat(this.resolver.resolve("../../../etc/passwd", PART))
                .isEqualTo(new ResourceLookup.NotFound(List.of()));
    }

    /**
     * A received file loads with its text; any other fails.
     */
    @Test
    void loadsOnlyReceivedFiles() {
        final LoadResult loaded = this.resolver.load(PART, Cancellation.none());
        assertThat(loaded).isInstanceOf(LoadResult.Loaded.class);
        assertThat(((LoadResult.Loaded) loaded).text().asString()).isEqualTo("[b]\ny = 2\n");
        assertThat(this.resolver.load(ResourceId.parse("file:///etc/passwd"), Cancellation.none()))
                .isInstanceOf(LoadResult.Failed.class);
    }
}
