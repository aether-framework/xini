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
package de.splatgames.aether.xini.model.load.internal;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.library.LibraryModules;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that only the standard library itself is read as a module of the standard library.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
class LibraryGateTest {

    @Test
    @DisplayName("a host resolver cannot answer a request with the identity of a library module")
    void hostResolverCannotNameALibraryModule() {
        final ResourceResolver host = new ResourceResolver() {
            @NotNull
            @Override
            public ResourceLookup resolve(@NotNull final String request,
                                          @org.jetbrains.annotations.Nullable final ResourceId base) {
                return new ResourceLookup.Found(ResourceId.parse("xini:units"));
            }

            @NotNull
            @Override
            public LoadResult load(@NotNull final ResourceId resource,
                                   @NotNull final de.splatgames.aether.nodes.control.Cancellation cancellation) {
                throw new AssertionError("never loaded");
            }
        };
        final LoadGate gate = new LoadGate(XiniResolvers.snapshot(host), LoadLimits.defaults(), 0L, resource -> null);

        assertThat(gate.resolve("x.xini", null)).isNotInstanceOf(ResourceLookup.Found.class);
    }

    @Test
    @DisplayName("an image that claims to be of the library but is not one of its texts keeps the name reserved")
    void foreignTextOfLibraryOriginKeepsTheNameReserved() {
        for (final String identity : new String[] {"mem:/app.xini", "xini:units"}) {
            final XiniFileImage image = XiniFileImage.ofText(ResourceId.parse(identity), OriginKind.LIBRARY,
                    new LoadResult.Loaded(SourceText.of(identity, "#xini 1.1\n#module xini.units\n"),
                            StandardCharsets.UTF_8, false));
            final ModelLoads.Load load = ModelLoads.seeded("app.xini", image, UnaryOperator.identity());

            assertThat(load.evaluator().get(XiniModelQueries.HEADER, new FileKey(load.key(), load.key().root()))
                    .moduleName()).as(identity).isNull();
        }
    }

    @Test
    @DisplayName("a damaged module fails an include, an optional one too")
    void damagedModuleFailsAnOptionalInclude() throws ReflectiveOperationException {
        final Field field = LibraryModules.class.getDeclaredField("INTACT");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        final Map<String, Boolean> intact = (Map<String, Boolean>) field.get(null);
        final Boolean previous = intact.put("units", Boolean.FALSE);
        try {
            final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1.1\n#include? 'xini:units'\n");

            assertThat(load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key()).edges())
                    .extracting(IncludeEdgeInfo::failure)
                    .containsExactly(IncludeEdgeInfo.Failure.LIBRARY_DAMAGED);
        } finally {
            if (previous == null) {
                intact.remove("units");
            } else {
                intact.put("units", previous);
            }
        }
    }
}
