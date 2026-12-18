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

package de.splatgames.aether.xini.cli.internal;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.testkit.fuzz.FuzzChecks;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.cli.diagnostic.XiniCliCodes;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes {@link Migration}: it never throws, refuses only a marked or broken input, and otherwise keeps the model.
 *
 * <p>The first byte selects the profile, the rest is the UTF-8 text. The model comparison here is independent of the
 * check inside the migration: both texts are loaded through the facade and their section paths and entry string views
 * compared.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MigrationFuzzTest {

    /**
     * Upper bound of the text length.
     */
    private static final int MAX_LENGTH = 4_096;

    @FuzzTest(maxDuration = "30s")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("a migrated text has the model of its input, and only a marked or broken input is refused")
    void migratesToSameModel(@NotNull final byte[] data) {
        if (data.length == 0) {
            return;
        }
        final XiniProfile profile = XiniProfile.values()[Math.floorMod(data[0], XiniProfile.values().length)];
        final String input = FuzzChecks.cap(new String(Arrays.copyOfRange(data, 1, data.length),
                StandardCharsets.UTF_8), MAX_LENGTH);
        final Migration.Migrated result = Migration.migrate(input, profile, Cancellation.NONE);
        if (result instanceof final Migration.Refused refused) {
            assertThat(refused.code()).as(input).isIn(XiniCliCodes.ALREADY_XINI, XiniCliCodes.NOT_INI);
            return;
        }
        final String output = ((Migration.Text) result).xini();
        final XiniLoadResult ini = Xini.loader().level(XiniLevel.INI).profile(profile).scripts(ScriptMode.DENY)
                .tryLoad(XiniSource.text("fuzz.ini", input));
        final XiniLoadResult xini = Xini.loader().scripts(ScriptMode.DENY)
                .tryLoad(XiniSource.text("fuzz.xini", output));
        assertThat(xini.hasErrors()).as(output).isFalse();
        assertThat(sections(xini.config())).as(output).isEqualTo(sections(ini.config()));
        assertThat(entries(xini.config())).as(output).isEqualTo(entries(ini.config()));
    }

    /**
     * Collects every section path of a configuration.
     *
     * @param root the configuration
     * @return the sorted section paths
     */
    @NotNull
    private static Set<String> sections(@NotNull final XiniSection root) {
        final Set<String> paths = new TreeSet<>();
        final Deque<XiniSection> pending = new ArrayDeque<>(root.sections());
        while (!pending.isEmpty()) {
            final XiniSection section = pending.removeFirst();
            paths.add(section.path().toString());
            pending.addAll(section.sections());
        }
        return paths;
    }

    /**
     * Collects every entry path with its string view.
     *
     * @param root the configuration
     * @return the sorted entry paths with their string views
     */
    @NotNull
    private static Map<String, String> entries(@NotNull final XiniSection root) {
        final Map<String, String> entries = new TreeMap<>();
        for (final XiniEntry entry : root.entries()) {
            entries.put(entry.path().toString(), entry.value().text());
        }
        return entries;
    }
}
