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

package de.splatgames.aether.xini.model.load;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the resolver-side gate through the public snapshot factory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniResolversSnapshotGateTest {

    @Test
    @DisplayName("root requests bypass include validation unchanged")
    void rootRequestsBypassValidation() {
        final RecordingResolver resolver = new RecordingResolver();
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(resolver);
        final List<String> requests = List.of("file://x", "nul", "a\\b", "C:\\conf\\app.xini",
                "\\\\server\\share\\app.xini");
        for (final String request : requests) {
            final ResourceLookup _ = snapshot.resolve(request, null);
        }
        assertAll(
                () -> assertThat(resolver.calls()).containsExactlyElementsOf(requests),
                () -> assertThat(resolver.bases()).containsExactly(null, null, null, null, null));
    }

    @Test
    @DisplayName("malformed and non-normal includes never reach the delegate")
    void includeGateRefusesUnsafeRequests() {
        final RecordingResolver resolver = new RecordingResolver();
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(resolver);
        final ResourceId base = ResourceId.parse("mem:/dir/app.xini");
        assertAll(
                () -> assertThat(snapshot.resolve("*.xini", base))
                        .isEqualTo(new ResourceLookup.Invalid("glob includes are reserved")),
                () -> assertThat(snapshot.resolve("http://h/x", base)).isEqualTo(
                        new ResourceLookup.Invalid("\":\" is allowed only in a drive prefix such as 'C:\\'; "
                                + "include paths are file paths, not URLs")),
                () -> assertThat(snapshot.resolve("nul", base))
                        .isEqualTo(new ResourceLookup.Invalid("\"nul\" is a reserved device name on Windows")),
                () -> assertThat(snapshot.resolve("a//b", base))
                        .isEqualTo(new ResourceLookup.Invalid("empty path segment")),
                () -> assertThat(snapshot.resolve("a/../b.xini", base))
                        .isEqualTo(new ResourceLookup.Invalid("include request is not in normal form")),
                () -> assertThat(snapshot.resolve("./a.xini", base))
                        .isEqualTo(new ResourceLookup.Invalid("include request is not in normal form")),
                () -> assertThat(snapshot.resolve("conf\\db.xini", base))
                        .isEqualTo(new ResourceLookup.Invalid("include request is not in normal form")),
                () -> assertThat(snapshot.resolve("C:/x", base))
                        .isEqualTo(new ResourceLookup.Invalid("include request is not in normal form")),
                () -> assertThat(snapshot.resolve("/a/./b", base))
                        .isEqualTo(new ResourceLookup.Invalid("include request is not in normal form")),
                () -> assertThat(resolver.calls()).isEmpty());
    }

    @Test
    @DisplayName("the snapshot derives the Linux no-drive setting from its host file system")
    void snapshotUsesHostDriveSetting() {
        Assumptions.assumeFalse(File.separatorChar == '\\', "Linux has no drive letters");
        final RecordingResolver resolver = new RecordingResolver();
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(resolver);
        final ResourceId base = ResourceId.parse("mem:/dir/app.xini");
        assertAll(
                () -> assertThat(snapshot.resolve("c:/x", base))
                        .isEqualTo(new ResourceLookup.Denied("drive letters exist only on Windows file systems")),
                () -> assertThat(resolver.calls()).isEmpty());
    }

    @Test
    @DisplayName("a repeated identical resolution uses the snapshot memo")
    void repeatedResolutionUsesMemo() {
        final RecordingResolver resolver = new RecordingResolver();
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(resolver);
        final ResourceId base = ResourceId.parse("mem:/dir/app.xini");
        final ResourceLookup _ = snapshot.resolve("base.xini", base);
        final ResourceLookup _ = snapshot.resolve("base.xini", base);
        assertThat(resolver.calls()).containsExactly("base.xini");
    }

    /**
     * Records request text and always reports absence.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingResolver implements ResourceResolver {

        /**
         * Requests in encounter order.
         */
        @NotNull
        private final List<String> calls = new ArrayList<>();

        /**
         * Bases received with the corresponding requests.
         */
        @NotNull
        private final List<@Nullable ResourceId> bases = new ArrayList<>();

        /**
         * Records one request.
         *
         * @param request request text
         * @param base including identity, or {@code null}
         * @return an empty absence result
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            this.calls.add(request);
            this.bases.add(base);
            return new ResourceLookup.NotFound(List.of());
        }

        /**
         * Fails because the scenario never loads.
         *
         * @param resource identity that would be loaded
         * @param cancellation cancellation token
         * @return never returns
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            throw new AssertionError("unexpected load");
        }

        /**
         * Returns recorded requests.
         *
         * @return test-owned mutable list
         */
        @NotNull
        private List<String> calls() {
            return this.calls;
        }

        /**
         * Returns bases in the same order as {@link #calls()}.
         *
         * @return test-owned base list
         */
        @NotNull
        private List<@Nullable ResourceId> bases() {
            return this.bases;
        }
    }
}
