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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.xini.model.load.IncludePathCheck;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies include request routing and resolver call suppression.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludeRoutingTest {

    /**
     * Common non-file including identity.
     */
    private static final ResourceId MEMORY_BASE = ResourceId.parse("mem:/dir/app.xini");

    /**
     * Existing directory that can be granted to a file-system source.
     */
    @NotNull
    @TempDir
    private Path temporaryDirectory;

    @Test
    @DisplayName("rejected and non-normal requests never reach a resolver")
    void invalidRequestsDoNotReachResolver() {
        final RecordingResolver resolver = new RecordingResolver(new ResourceLookup.NotFound(List.of()));
        assertAll(
                () -> assertThat(IncludeRouting.resolve(resolver, "http://h/x", MEMORY_BASE, false))
                        .isEqualTo(new ResourceLookup.Invalid(
                                "\":\" is allowed only in a drive prefix such as 'C:\\'; "
                                        + "include paths are file paths, not URLs")),
                () -> assertThat(IncludeRouting.resolve(resolver, "./a.xini", MEMORY_BASE, false))
                        .isEqualTo(new ResourceLookup.Invalid(IncludeRouting.NOT_NORMAL)),
                () -> assertThat(resolver.calls()).isEmpty());
    }

    @Test
    @DisplayName("a request with the reserved xini: prefix never reaches a resolver, in any case")
    void reservedPrefixIsStoppedBeforeResolverAccess() {
        final RecordingResolver resolver = new RecordingResolver(new ResourceLookup.NotFound(List.of()));
        assertAll(
                () -> assertThat(IncludeRouting.resolve(resolver, "xini:x", MEMORY_BASE, false))
                        .isEqualTo(new ResourceLookup.Invalid(IncludeRouting.RESERVED_SCHEME)),
                () -> assertThat(IncludeRouting.resolve(resolver, "XiNi:x", MEMORY_BASE, false))
                        .isEqualTo(new ResourceLookup.Invalid(IncludeRouting.RESERVED_SCHEME)),
                () -> assertThat(resolver.calls()).isEmpty());
    }

    @Test
    @DisplayName("platform routing denials occur before resolver access")
    void platformDenialsDoNotReachResolver() {
        final RecordingResolver resolver = new RecordingResolver(new ResourceLookup.NotFound(List.of()));
        assertAll(
                () -> assertThat(IncludeRouting.resolve(resolver, "c:/conf/base.xini", MEMORY_BASE, false))
                        .isEqualTo(new ResourceLookup.Denied(IncludeRouting.NO_DRIVES)),
                () -> assertThat(IncludeRouting.resolve(resolver, "/conf/base.xini", MEMORY_BASE, true))
                        .isEqualTo(new ResourceLookup.Denied(IncludeRouting.NO_DRIVE)),
                () -> assertThat(IncludeRouting.resolve(resolver, "/conf/base.xini",
                        ResourceId.parse("classpath:/dir/app.xini"), true))
                        .isEqualTo(new ResourceLookup.Denied(IncludeRouting.NO_DRIVE)),
                () -> assertThat(resolver.calls()).isEmpty());
    }

    @Test
    @DisplayName("every rejected and non-normal request is stopped before resolver access")
    void allUnsafeSpellingsAreStoppedBeforeResolverAccess() {
        final RecordingResolver resolver = new RecordingResolver(new ResourceLookup.NotFound(List.of()));
        assertAll(
                () -> assertThat(IncludeRouting.resolve(resolver, "nul", MEMORY_BASE, false))
                        .isEqualTo(new ResourceLookup.Invalid("\"nul\" is a reserved device name on Windows")),
                () -> assertThat(IncludeRouting.resolve(resolver, "a//b", MEMORY_BASE, false))
                        .isEqualTo(new ResourceLookup.Invalid("empty path segment")),
                () -> assertThat(IncludeRouting.resolve(resolver, "conf\\db.xini", MEMORY_BASE, false))
                        .isEqualTo(new ResourceLookup.Invalid(IncludeRouting.NOT_NORMAL)),
                () -> assertThat(IncludeRouting.resolve(resolver, "C:/x", MEMORY_BASE, false))
                        .isEqualTo(new ResourceLookup.Invalid(IncludeRouting.NOT_NORMAL)),
                () -> assertThat(IncludeRouting.resolve(resolver, "/a/./b", MEMORY_BASE, false))
                        .isEqualTo(new ResourceLookup.Invalid(IncludeRouting.NOT_NORMAL)),
                () -> assertThat(resolver.calls()).isEmpty());
    }

    @Test
    @DisplayName("a relative normal form delegates unchanged")
    void relativeRequestDelegatesUnchanged() {
        final ResourceLookup.Found found = new ResourceLookup.Found(ResourceId.parse("mem:/dir/base.xini"));
        final RecordingResolver resolver = new RecordingResolver(found);
        assertAll(
                () -> assertThat(IncludeRouting.resolve(resolver, "base.xini", MEMORY_BASE, false)).isSameAs(found),
                () -> assertThat(resolver.calls()).containsExactly("base.xini|mem:/dir/app.xini"));
    }

    @Test
    @DisplayName("absolute routing skips memory members but retains host order")
    void absoluteRoutingSkipsMemoryMembers() {
        final SourceResolver memory = new SourceResolver(new MemorySource(name -> null, SourceLoader.strict()));
        final ResourceLookup.Found found = new ResourceLookup.Found(ResourceId.parse("file:///root/base.xini"));
        final RecordingResolver host = new RecordingResolver(found);
        final ChainResolver chain = new ChainResolver(List.of(memory, host));
        assertAll(
                () -> assertThat(IncludeRouting.resolve(chain, "/root/base.xini", MEMORY_BASE, false)).isSameAs(found),
                () -> assertThat(host.calls()).containsExactly("/root/base.xini|mem:/dir/app.xini"));
    }

    @Test
    @DisplayName("absolute routing asks a file-system member before hosts and skips memory")
    void absoluteRoutingUsesFileSystemBeforeHostAndSkipsMemory() throws IOException {
        final Path root = this.temporaryDirectory.toRealPath();
        final String request = ((IncludePathCheck.Accepted) IncludePathScanner.scan(
                root.resolve("missing.xini").toString())).request();
        final boolean drives = "\\".equals(root.getFileSystem().getSeparator());
        final SourceResolver files = new SourceResolver(new FileSystemSource(
                ResourcePolicy.builder().allowRoot(root).build()));
        final AtomicInteger memoryLookups = new AtomicInteger();
        final SourceResolver memory = new SourceResolver(new MemorySource(name -> {
            memoryLookups.incrementAndGet();
            return null;
        }, SourceLoader.strict()));
        final ResourceLookup.Found found = new ResourceLookup.Found(ResourceId.parse("mem:/found"));
        final RecordingResolver host = new RecordingResolver(found);
        final ChainResolver chain = new ChainResolver(List.of(files, memory, host));
        assertAll(
                () -> assertThat(IncludeRouting.resolve(chain, request, MEMORY_BASE, drives)).isSameAs(found),
                () -> assertThat(memoryLookups).hasValue(0),
                () -> assertThat(host.calls()).containsExactly(request + "|mem:/dir/app.xini"));
    }

    @Test
    @DisplayName("an absolute request with no root and no host is denied")
    void absoluteRequestWithoutRootIsDenied() {
        final SourceResolver memory = new SourceResolver(new MemorySource(name -> null, SourceLoader.strict()));
        final SourceResolver files = new SourceResolver(new FileSystemSource(ResourcePolicy.denyAll()));
        final ChainResolver chain = new ChainResolver(List.of(memory, files));
        assertAll(
                () -> assertThat(IncludeRouting.resolve(chain, "/root/base.xini", MEMORY_BASE, false))
                        .isEqualTo(new ResourceLookup.Denied(IncludeRouting.NO_ROOT)),
                () -> assertThat(IncludeRouting.resolve(memory, "/root/base.xini", MEMORY_BASE, false))
                        .isEqualTo(new ResourceLookup.Denied(IncludeRouting.NO_ROOT)),
                () -> assertThat(IncludeRouting.resolve(files, "/root/base.xini", MEMORY_BASE, false))
                        .isEqualTo(new ResourceLookup.Denied(IncludeRouting.NO_ROOT)));
    }

    @Test
    @DisplayName("only a file-system source with a granted root answers absolute paths")
    void fileSystemSourceAnswersAbsoluteOnlyWithRoots() {
        final FileSystemSource rooted = new FileSystemSource(
                ResourcePolicy.builder().allowRoot(this.temporaryDirectory).build());
        assertAll(
                () -> assertThat(new FileSystemSource(ResourcePolicy.denyAll()).answersAbsolute()).isFalse(),
                () -> assertThat(rooted.answersAbsolute()).isTrue(),
                () -> assertThat(new MemorySource(name -> null, SourceLoader.strict()).answersAbsolute()).isFalse(),
                () -> assertThat(new ClasspathSource(IncludeRoutingTest.class, SourceLoader.strict()).answersAbsolute())
                        .isFalse());
    }

    @Test
    @DisplayName("absolute chains retain eligible member order and stop at denial")
    void absoluteChainsRetainOrderAndStopAtDenial() {
        final RecordingResolver first = new RecordingResolver(new ResourceLookup.NotFound(List.of("first")));
        final SourceResolver memory = new SourceResolver(new MemorySource(name -> null, SourceLoader.strict()));
        final RecordingResolver host = new RecordingResolver(new ResourceLookup.Found(ResourceId.parse("mem:/found")));
        final ChainResolver foundChain = new ChainResolver(List.of(first, memory, host));
        final RecordingResolver denied = new RecordingResolver(new ResourceLookup.Denied("denied by first"));
        final RecordingResolver neverCalled = new RecordingResolver(
                new ResourceLookup.Found(ResourceId.parse("mem:/x")));
        final ChainResolver deniedChain = new ChainResolver(List.of(denied, memory, neverCalled));
        assertAll(
                () -> assertThat(IncludeRouting.resolve(foundChain, "/conf/base.xini", MEMORY_BASE, false))
                        .isEqualTo(new ResourceLookup.Found(ResourceId.parse("mem:/found"))),
                () -> assertThat(first.calls()).containsExactly("/conf/base.xini|mem:/dir/app.xini"),
                () -> assertThat(host.calls()).containsExactly("/conf/base.xini|mem:/dir/app.xini"),
                () -> assertThat(IncludeRouting.resolve(deniedChain, "/conf/base.xini", MEMORY_BASE, false))
                        .isEqualTo(new ResourceLookup.Denied("denied by first")),
                () -> assertThat(denied.calls()).containsExactly("/conf/base.xini|mem:/dir/app.xini"),
                () -> assertThat(neverCalled.calls()).isEmpty());
    }

    @Test
    @DisplayName("absolute paths skip class-path members and retain the supplied file base")
    void absolutePathsSkipClasspathMembersAndKeepFileBase() {
        final SourceResolver classpath = new SourceResolver(
                new ClasspathSource(IncludeRoutingTest.class, SourceLoader.strict()));
        final RecordingResolver host = new RecordingResolver(new ResourceLookup.Found(ResourceId.parse("mem:/found")));
        final ResourceId fileBase = ResourceId.parse("file:///c:/conf/app.xini");
        final ChainResolver chain = new ChainResolver(List.of(classpath, host));
        assertAll(
                () -> assertThat(IncludeRouting.resolve(chain, "/conf/base.xini", fileBase, true))
                        .isEqualTo(new ResourceLookup.Found(ResourceId.parse("mem:/found"))),
                () -> assertThat(host.calls()).containsExactly("/conf/base.xini|file:///c:/conf/app.xini"));
    }

    @Test
    @DisplayName("a drive request remains eligible from a memory base when drives exist")
    void driveRequestsReachEligibleMembersWhenDrivesExist() {
        final RecordingResolver resolver = new RecordingResolver(new ResourceLookup.NotFound(List.of()));
        assertAll(
                () -> assertThat(IncludeRouting.resolve(resolver, "c:/conf/base.xini", MEMORY_BASE, true))
                        .isEqualTo(new ResourceLookup.NotFound(List.of())),
                () -> assertThat(resolver.calls()).containsExactly("c:/conf/base.xini|mem:/dir/app.xini"),
                () -> assertThat(IncludeRouting.resolve(ResourceResolvers.denyAll(), "/conf/base.xini", MEMORY_BASE,
                        false)).isEqualTo(new ResourceLookup.Denied("resource access is not permitted")));
    }

    @Test
    @DisplayName("a resolver answer must not be null")
    void nullMemberAnswerFailsFast() {
        final ResourceResolver resolver = new ResourceResolver() {
            @NotNull
            @Override
            public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
                return null;
            }

            @NotNull
            @Override
            public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
                throw new AssertionError("unexpected load");
            }
        };
        assertThatNullPointerException()
                .isThrownBy(() -> IncludeRouting.resolve(resolver, "base.xini", MEMORY_BASE, false))
                .withMessage("resolver returned null from resolve(...)");
    }

    @Test
    @DisplayName("routing rejects null arguments")
    void rejectsNullArguments() {
        final RecordingResolver resolver = new RecordingResolver(new ResourceLookup.NotFound(List.of()));
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() ->
                        IncludeRouting.resolve(null, "a", MEMORY_BASE, false)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        IncludeRouting.resolve(resolver, null, MEMORY_BASE, false)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        IncludeRouting.resolve(resolver, "a", null, false)));
    }

    /**
     * Records resolution calls and returns one scripted answer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingResolver implements ResourceResolver {

        /**
         * Calls in encounter order.
         */
        @NotNull
        private final List<String> calls = new ArrayList<>();

        /**
         * Scripted resolution result.
         */
        @NotNull
        private final ResourceLookup answer;

        /**
         * Stores the scripted answer.
         *
         * @param answer result returned from every resolution
         */
        private RecordingResolver(@NotNull final ResourceLookup answer) {
            this.answer = answer;
        }

        /**
         * Records one request and base.
         *
         * @param request request text
         * @param base including identity, or {@code null}
         * @return the scripted answer
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            this.calls.add(request + "|" + (base == null ? "null" : base.canonical()));
            return this.answer;
        }

        /**
         * Fails because routing tests never load resources.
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
         * Returns recorded calls.
         *
         * @return mutable calls owned by the test
         */
        @NotNull
        private List<String> calls() {
            return this.calls;
        }
    }
}
