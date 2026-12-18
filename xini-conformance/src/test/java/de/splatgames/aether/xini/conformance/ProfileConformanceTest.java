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

import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the tree, mapping and diagnostic corpora of the Windows and configparser loader profiles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProfileConformanceTest {

    @TestFactory
    @DisplayName("configparser inputs without errors match their trees, mappings and diagnostics")
    @NotNull
    Stream<DynamicNode> configparserOk() {
        final Path directory = ConformanceLayout.group("profile-configparser").resolve("ok");
        return AetherDynamicTests.golden(GoldenGroups.ini(
                directory, directory, XiniProfile.CONFIGPARSER, false)
                .check(ModelChecks.profiled(directory, XiniProfile.CONFIGPARSER, false)));
    }

    @TestFactory
    @DisplayName("configparser error inputs match their trees and diagnostics")
    @NotNull
    Stream<DynamicNode> configparserErr() {
        final Path directory = ConformanceLayout.group("profile-configparser").resolve("err");
        return AetherDynamicTests.golden(GoldenGroups.ini(
                directory, directory, XiniProfile.CONFIGPARSER, true)
                .check(ModelChecks.profiled(directory, XiniProfile.CONFIGPARSER, true)));
    }

    @TestFactory
    @DisplayName("Windows inputs without errors match their trees, mappings and diagnostics")
    @NotNull
    Stream<DynamicNode> windowsOk() {
        final Path directory = ConformanceLayout.group("profile-windows").resolve("ok");
        return AetherDynamicTests.golden(GoldenGroups.ini(
                directory, directory, XiniProfile.WINDOWS, false)
                .check(ModelChecks.profiled(directory, XiniProfile.WINDOWS, false)));
    }

    @TestFactory
    @DisplayName("Windows error inputs match their trees and diagnostics")
    @NotNull
    Stream<DynamicNode> windowsErr() {
        final Path directory = ConformanceLayout.group("profile-windows").resolve("err");
        return AetherDynamicTests.golden(GoldenGroups.ini(
                directory, directory, XiniProfile.WINDOWS, true)
                .check(ModelChecks.profiled(directory, XiniProfile.WINDOWS, true)));
    }

    @TestFactory
    @DisplayName("Windows exact-byte cases match their mappings and diagnostics")
    @NotNull
    Stream<DynamicNode> windowsBytes() {
        final Path directory = ConformanceLayout.resolved().resolve("profile-windows/bytes");
        return AetherDynamicTests.toDynamicNodes(CaseDirectories.of(
                directory, IniModelSubject.frozen(directory, XiniProfile.WINDOWS)));
    }

    @Test
    @DisplayName("a key without a value gives way to the first later occurrence with one under the Windows profile")
    void windowsScalarValueIsTheFirstOneWritten() throws IOException {
        final String text = Files.readString(ConformanceLayout.resolved()
                .resolve("profile-windows/ok/keyless/with-value-later.ini"), StandardCharsets.UTF_8);
        final XiniConfig config = Xini.loader().profile(XiniProfile.WINDOWS)
                .load(XiniSource.text("with-value-later.ini", text));

        assertThat(text).isEqualTo("[s]\nflag\nflag = 1\n");
        assertThat(config.getString("s.flag")).isEqualTo("1");
        assertThat(config.getInt("s.flag")).isEqualTo(1);
    }

    @Test
    @DisplayName("every input of both profile groups has its expectations and no expectation is orphaned")
    void groupsAreComplete() {
        assertThat(ProfileMatrix.groupViolations(
                ConformanceLayout.resolved().resolve("profile-configparser"))).isEmpty();
        assertThat(ProfileMatrix.groupViolations(
                ConformanceLayout.resolved().resolve("profile-windows"))).isEmpty();
    }
}
