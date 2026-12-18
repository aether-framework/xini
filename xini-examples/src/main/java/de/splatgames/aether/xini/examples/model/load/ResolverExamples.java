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

package de.splatgames.aether.xini.examples.model.load;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.load.IncludePathCheck;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import de.splatgames.aether.xini.model.source.ContentHash;
import de.splatgames.aether.xini.model.source.FileRead;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Provides compiled examples for file images and resolver snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ResolverExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private ResolverExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Hashes bytes and parses the canonical hexadecimal form.
     *
     * @return whether the round trip preserves the hash
     */
    public static boolean contentHash() {
        // @formatter:off
        // @start region="contentHash"
        final ContentHash hash = ContentHash.of("configuration".getBytes(StandardCharsets.UTF_8));
        final String hex = hash.hex();
        return ContentHash.parse(hex).equals(hash);
        // @end
        // @formatter:on
    }

    /**
     * Builds an exact UTF-8 image with a mark and CRLF terminator.
     *
     * @return the selected charset, mark length, line ending and reproducibility flag
     */
    @NotNull
    public static List<Object> fileImage() {
        // @formatter:off
        // @start region="fileImage"
        final byte[] bytes = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'a', '\r', '\n'};
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, 64);
        final LoadResult.Loaded decoded = (LoadResult.Loaded) decoder.decode("mem:/a.xini", bytes);
        final XiniFileImage image = XiniFileImage.ofBytes(
                ResourceId.parse("mem:/a.xini"), OriginKind.MEMORY, bytes, decoded);
        return List.of(image.charset().name(), image.bomLength(), image.lineEnding(), image.isReproducible());
        // @end
        // @formatter:on
    }

    /**
     * Checks an include path and consumes both result alternatives.
     *
     * @return the normal request and its portability, or the rejection reason
     */
    @NotNull
    public static String checkIncludePath() {
        // @formatter:off
        // @start region="checkIncludePath"
        final IncludePathCheck check = XiniResolvers.checkIncludePath("conf\\db.xini");
        return switch (check) {
            case IncludePathCheck.Accepted accepted -> accepted.request() + " portable=" + accepted.isPortable();
            case IncludePathCheck.Rejected rejected -> rejected.reason();
        };
        // @end
        // @formatter:on
    }

    /**
     * Looks up the packaged explanation of one include diagnostic.
     *
     * @return whether the explanation starts with its identifier heading
     */
    public static boolean explainIncludeCode() {
        // @formatter:off
        // @start region="explainIncludeCode"
        return XiniCodeSpace.SPACE.explanation(XiniIncludeCodes.INVALID_INCLUDE_PATH)
                .startsWith("# XINI1401");
        // @end
        // @formatter:on
    }

    /**
     * Resolves and reads an in-memory file through one snapshot.
     *
     * @return the content hash, a loading detail, or {@code "not found"}
     */
    @NotNull
    public static String resolveAndRead() {
        // @formatter:off
        // @start region="resolveAndRead"
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, 1_048_576L);
        final ResourceResolver files = XiniResolvers.memory(Map.of(
                "app.xini", "#xini 1\n[server]\nport = 8080\n".getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(XiniResolvers.chain(List.of(files)));
        final ResourceLookup lookup = snapshot.resolve("app.xini", null);
        if (lookup instanceof final ResourceLookup.Found found) {
            final FileRead read = XiniResolvers.read(snapshot, found.resource());
            return switch (read) {
                case FileRead.Loaded loaded -> loaded.image().contentHash().hex();
                case FileRead.Failed failed -> failed.problem().detail();
            };
        }
        return "not found";
        // @end
        // @formatter:on
    }
}
