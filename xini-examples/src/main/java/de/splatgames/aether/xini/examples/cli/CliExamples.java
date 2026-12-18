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
package de.splatgames.aether.xini.examples.cli;

import de.splatgames.aether.xini.cli.XiniMain;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;

/**
 * Contains compiled examples for the XINI command line.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CliExamples {

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private CliExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Runs {@code xini explain XINI0001} without ending the process.
     *
     * @return the exit status, a space and the first line of standard output
     */
    @NotNull
    public static String xiniCliRun() {
        // @formatter:off
        // @start region="xiniCliRun"
        final StringBuilder out = new StringBuilder();
        final StringBuilder err = new StringBuilder();
        final int status = XiniMain.run(List.of("explain", "XINI0001"), out, err, Path.of("."));
        return status + " " + out.toString().lines().findFirst().orElse("");
        // @end
        // @formatter:on
    }
}
