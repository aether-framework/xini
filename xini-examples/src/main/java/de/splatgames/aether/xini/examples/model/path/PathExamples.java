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

package de.splatgames.aether.xini.examples.model.path;

import de.splatgames.aether.xini.model.diagnostic.XiniPathCodes;
import de.splatgames.aether.xini.model.path.PathSegment;
import de.splatgames.aether.xini.model.path.SectionPath;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies the compiled regions embedded in the path API documentation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PathExamples {

    /**
     * Prevents construction of the examples holder.
     */
    private PathExamples() {
    }

    /**
     * Demonstrates path construction and navigation.
     *
     * @return canonical path strings for the example values
     */
    @NotNull
    public static List<String> pathBasics() {
        // @formatter:off
        // @start region="pathBasics"
        final XiniPath port = XiniPath.parse("server.http.port");
        final XiniPath file = XiniPath.of("logging", "file.name");
        final XiniPath parent = port.parent();
        final XiniPath tls = parent.child("tls");
        return List.of(port.toString(), file.toString(), parent.toString(), tls.toString());
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates malformed and quoted path strings.
     *
     * @return whether each expected condition holds
     */
    @NotNull
    public static List<Boolean> pathStrings() {
        // @formatter:off
        // @start region="pathStrings"
        final XiniPath malformed = XiniPath.tryParse("a..b");
        final boolean same = XiniPath.parse("logging.\"file.name\"")
                .equals(XiniPath.of("logging", "file.name"));
        return List.of(malformed == null, same);
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates source rendering and confusable comparison keys.
     *
     * @return the source form, bare-name status and comparison key
     */
    @NotNull
    public static List<Object> segmentSource() {
        // @formatter:off
        // @start region="segmentSource"
        final String source = PathSegment.of("file.name").toString();
        final boolean bare = PathSegment.of("server").isBare();
        final String comparisonKey = PathSegment.of("max-threads").confusableKey();
        return List.of(source, bare, comparisonKey);
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates resolving a relative key beneath a section.
     *
     * @return admission, containment and ancestor observations
     */
    @NotNull
    public static List<Object> sectionKeys() {
        // @formatter:off
        // @start region="sectionKeys"
        final SectionPath section = SectionPath.of(XiniPath.parse("server"));
        final XiniPath relative = XiniPath.parse("http.port");
        final boolean admitted = section.admits(relative, 32);
        final XiniPath absolute = section.key(relative);
        return List.of(admitted, section.contains(absolute), section.ancestors());
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates looking up a bundled diagnostic explanation.
     *
     * @return whether the explanation starts with the expected heading
     */
    public static boolean explainPathCode() {
        // @formatter:off
        // @start region="explainPathCode"
        final String explanation = XiniCodeSpace.SPACE.explanation(XiniPathCodes.KEY_DEFINED_TWICE);
        return explanation.startsWith("# XINI1201");
        // @end
        // @formatter:on
    }
}
