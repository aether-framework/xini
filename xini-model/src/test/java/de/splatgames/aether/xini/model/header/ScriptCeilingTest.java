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

package de.splatgames.aether.xini.model.header;

import de.splatgames.aether.nodes.source.ResourceId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic directory-based script ceilings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptCeilingTest {

    @Test
    @DisplayName("the longest directory prefix replaces the fallback at segment boundaries")
    void longestPrefixReplacesFallback() {
        final ScriptCeiling ceiling = ScriptCeiling.of(ScriptMode.ALLOW)
                .withBelow(ResourceId.parse("mem:/a"), ScriptMode.TEXT)
                .withBelow(ResourceId.parse("mem:/a/b/"), ScriptMode.DENY);
        final ScriptCeiling fileCeiling = ScriptCeiling.silent()
                .withBelow(ResourceId.file(Path.of("/tmp/conf").toAbsolutePath()), ScriptMode.ALLOW);

        assertAll(
                () -> assertThat(ceiling.fallback()).isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(ceiling.grantCount()).isEqualTo(2),
                () -> assertThat(ceiling.grantFor(ResourceId.parse("mem:/a/x.xini")))
                        .isEqualTo(ScriptMode.TEXT),
                () -> assertThat(ceiling.grantFor(ResourceId.parse("mem:/a/b/x.xini")))
                        .isEqualTo(ScriptMode.DENY),
                () -> assertThat(ceiling.grantFor(ResourceId.parse("mem:/a/bc/x.xini")))
                        .isEqualTo(ScriptMode.TEXT),
                () -> assertThat(ceiling.grantFor(ResourceId.parse("mem:/own/x.xini")))
                        .isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(fileCeiling.grantFor(ResourceId.file(Path.of("/tmp/conf/app.xini").toAbsolutePath())))
                        .isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(fileCeiling.grantFor(ResourceId.file(Path.of("/tmp/confx/app.xini").toAbsolutePath())))
                        .isEqualTo(ScriptMode.DENY),
                () -> assertThat(ceiling)
                        .hasToString("ScriptCeiling[allow, 2 grants]"));
    }

    @Test
    @DisplayName("equal prefixes replace grants and insertion order does not affect equality")
    void replacementAndOrderIndependentEquality() {
        final ResourceId a = ResourceId.parse("mem:/a");
        final ResourceId b = ResourceId.parse("mem:/b/");
        final ScriptCeiling first = ScriptCeiling.of(ScriptMode.DENY)
                .withBelow(a, ScriptMode.TEXT).withBelow(b, ScriptMode.ALLOW)
                .withBelow(ResourceId.parse("mem:/a/"), ScriptMode.ALLOW);
        final ScriptCeiling second = ScriptCeiling.of(ScriptMode.DENY)
                .withBelow(b, ScriptMode.ALLOW).withBelow(a, ScriptMode.ALLOW);

        assertAll(
                () -> assertThat(ScriptCeiling.silent()).isSameAs(ScriptCeiling.of(ScriptMode.DENY)),
                () -> assertThat(first.grantCount()).isEqualTo(2),
                () -> assertThat(first).isEqualTo(second).hasSameHashCodeAs(second),
                () -> assertThat(first)
                        .hasToString("ScriptCeiling[deny, 2 grants]"),
                () -> assertThat(first.hashCode()).isNotEqualTo(
                        first.withBelow(a, ScriptMode.TEXT).hashCode()));
    }

    @Test
    @DisplayName("opaque and unnormalized identities fail in the safe direction")
    void rejectsUnsafeDirectoryIdentities() {
        final ScriptCeiling ceiling = ScriptCeiling.of(ScriptMode.ALLOW)
                .withBelow(ResourceId.parse("mem:/trusted/"), ScriptMode.ALLOW);

        assertAll(
                () -> assertThat(ceiling.grantFor(ResourceId.parse("mem:/trusted/../evil/x.xini")))
                        .isEqualTo(ScriptMode.DENY),
                () -> assertThat(ceiling.grantFor(ResourceId.parse("mem:/a/..b/x.xini")))
                        .isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(ceiling.grantFor(ResourceId.parse("mem:/a/.hidden/x.xini")))
                        .isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(ceiling.grantFor(ResourceId.virtual("x"))).isEqualTo(ScriptMode.ALLOW),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ceiling.withBelow(ResourceId.virtual("x"), ScriptMode.DENY))
                        .withMessage("a directory grant needs a hierarchical identity: virtual"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ceiling.withBelow(
                                ResourceId.parse("mem:/trusted/../evil"), ScriptMode.DENY))
                        .withMessage("a directory grant cannot contain dot segments: mem"));
    }

    @Test
    @DisplayName("the finite directory-grant limit accepts 1024 and rejects 1025")
    void finiteGrantLimit() {
        final ScriptCeiling[] ceilings = {ScriptCeiling.silent()};
        for (int index = 0; index < ScriptCeiling.MAX_GRANTS; index++) {
            ceilings[0] = ceilings[0].withBelow(ResourceId.parse("mem:/" + index), ScriptMode.ALLOW);
        }
        final ScriptCeiling full = ceilings[0];

        assertAll(
                () -> assertThat(full.grantCount()).isEqualTo(1_024),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> full.withBelow(ResourceId.parse("mem:/overflow"), ScriptMode.ALLOW))
                        .withMessage("more than 1024 script grants"),
                () -> assertThat(full.withBelow(ResourceId.parse("mem:/0/"), ScriptMode.TEXT).grantCount())
                        .isEqualTo(1_024));
    }

    @Test
    @DisplayName("module grants only lower the directory answer")
    void moduleGrantIsAResourceCeiling() {
        final ResourceId file = ResourceId.parse("mem:/trusted/app.xini");
        final ModuleName name = ModuleName.of("app.base");
        final ModuleName other = ModuleName.of("app.other");
        final ScriptCeiling textDirectory = ScriptCeiling.of(ScriptMode.DENY)
                .withBelow(ResourceId.parse("mem:/trusted/"), ScriptMode.TEXT)
                .withModule(name, ScriptMode.ALLOW);
        final ScriptCeiling allowDirectory = ScriptCeiling.of(ScriptMode.ALLOW)
                .withModule(name, ScriptMode.DENY);
        final ScriptCeiling denyDirectory = ScriptCeiling.of(ScriptMode.DENY)
                .withModule(name, ScriptMode.ALLOW);

        assertAll(
                () -> assertThat(textDirectory.hasModuleGrant(name)).isTrue(),
                () -> assertThat(textDirectory.hasModuleGrant(other)).isFalse(),
                () -> assertThat(textDirectory.moduleGrantCount()).isEqualTo(1),
                () -> assertThat(textDirectory.grantFor(file)).isEqualTo(ScriptMode.TEXT),
                () -> assertThat(textDirectory.grantFor(file, null)).isEqualTo(ScriptMode.TEXT),
                () -> assertThat(textDirectory.grantFor(file, other)).isEqualTo(ScriptMode.TEXT),
                () -> assertThat(textDirectory.grantFor(file, name)).isEqualTo(ScriptMode.TEXT),
                () -> assertThat(allowDirectory.grantFor(file, name)).isEqualTo(ScriptMode.DENY),
                () -> assertThat(denyDirectory.grantFor(file, name)).isEqualTo(ScriptMode.DENY));
    }

    @Test
    @DisplayName("case-distinct module claims do not receive another name's grant")
    void caseDistinctModuleClaimKeepsDirectoryAnswer() {
        final ResourceId file = ResourceId.parse("mem:/trusted/app.xini");
        final ScriptCeiling ceiling = ScriptCeiling.of(ScriptMode.ALLOW)
                .withModule(ModuleName.of("app.base"), ScriptMode.TEXT);

        assertThat(ceiling.grantFor(file, ModuleName.of("app.Base"))).isEqualTo(ScriptMode.ALLOW);
    }

    @Test
    @DisplayName("dot-segment denial takes precedence over a module grant")
    void unsafeResourceWinsOverModuleGrant() {
        final ModuleName name = ModuleName.of("app.base");
        final ScriptCeiling ceiling = ScriptCeiling.of(ScriptMode.ALLOW)
                .withModule(name, ScriptMode.ALLOW);
        assertThat(ceiling.grantFor(ResourceId.parse("mem:/trusted/../evil.xini"), name))
                .isEqualTo(ScriptMode.DENY);
    }

    @Test
    @DisplayName("module replacements are counted once and affect equality")
    void moduleReplacementAndEquality() {
        final ModuleName name = ModuleName.of("app.base");
        final ScriptCeiling first = ScriptCeiling.of(ScriptMode.ALLOW)
                .withModule(name, ScriptMode.TEXT)
                .withModule(name, ScriptMode.DENY);
        final ScriptCeiling equal = ScriptCeiling.of(ScriptMode.ALLOW)
                .withModule(name, ScriptMode.DENY);
        assertAll(
                () -> assertThat(first.moduleGrantCount()).isEqualTo(1),
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(ScriptCeiling.of(ScriptMode.ALLOW)),
                () -> assertThat(first)
                        .hasToString("ScriptCeiling[allow, 0 grants, 1 module grants]"));
    }

    @Test
    @DisplayName("directory and module grant families have independent finite limits")
    void independentModuleGrantLimit() {
        final ScriptCeiling[] ceilings = {ScriptCeiling.silent()};
        for (int index = 0; index < ScriptCeiling.MAX_GRANTS; index++) {
            ceilings[0] = ceilings[0].withBelow(ResourceId.parse("mem:/d/" + index), ScriptMode.ALLOW);
        }
        for (int index = 0; index < ScriptCeiling.MAX_GRANTS; index++) {
            ceilings[0] = ceilings[0].withModule(ModuleName.of("m.n" + index), ScriptMode.TEXT);
        }
        final ScriptCeiling full = ceilings[0];
        assertAll(
                () -> assertThat(full.grantCount()).isEqualTo(1_024),
                () -> assertThat(full.moduleGrantCount()).isEqualTo(1_024),
                () -> assertThat(full.withModule(ModuleName.of("m.n0"), ScriptMode.DENY).moduleGrantCount())
                        .isEqualTo(1_024),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> full.withModule(ModuleName.of("m.overflow"), ScriptMode.ALLOW))
                        .withMessage("more than 1024 script grants"));
    }

    @Test
    @DisplayName("script ceilings reject every null input by name")
    void rejectsNulls() {
        final ScriptCeiling ceiling = ScriptCeiling.silent();
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ScriptCeiling.of(null))
                        .withMessage("fallback"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> ceiling.withBelow(null, ScriptMode.DENY))
                        .withMessage("directory"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> ceiling.withBelow(ResourceId.parse("mem:/"), null))
                        .withMessage("ceiling"),
                () -> assertThatNullPointerException().isThrownBy(() -> ceiling.grantFor(null))
                        .withMessage("resource"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ceiling.withModule(null, ScriptMode.DENY)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ceiling.withModule(ModuleName.of("app"), null)).withMessage("ceiling"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ceiling.hasModuleGrant(null)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ceiling.grantFor(null, ModuleName.of("app"))).withMessage("resource"));
    }
}
