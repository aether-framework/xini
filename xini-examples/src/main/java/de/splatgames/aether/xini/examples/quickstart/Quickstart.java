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

// @formatter:off
// @start region="quickstart"
package de.splatgames.aether.xini.examples.quickstart;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.read.XiniRender;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;

/**
 * The smallest program that reads the configuration of the game server {@code harbor}.
 *
 * <p>{@link #main(String[])} prints where the server listens; with the second argument {@code check} it
 * prints what is wrong with the file instead of throwing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Quickstart {

    /**
     * Not instantiated: the program runs from {@link #main}.
     */
    private Quickstart() {
    }

    /**
     * Prints the line of {@link #read(Path)}, or the report of {@link #check(Path)} for the argument {@code check}.
     *
     * @param args the directory that holds {@code server.xini}, then optionally {@code check}
     */
    public static void main(@NotNull final String[] args) {
        final Path configDir = Path.of(args[0]);
        if (args.length > 1 && args[1].equals("check")) {
            System.out.print(check(configDir));
        } else {
            System.out.println(read(configDir));
        }
    }

    /**
     * Loads {@code server.xini} and says where the server listens.
     *
     * @param configDir the directory that holds {@code server.xini}
     * @return the line {@code harbor listens on <host>:<port>}
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded
     */
    @NotNull
    public static String read(@NotNull final Path configDir) {
        final XiniConfig config = Xini.load(configDir.resolve("server.xini"));
        final String host = config.getString("server.host");
        final int port = config.getInt("server.port");
        return "harbor listens on " + host + ":" + port;
    }

    /**
     * Loads {@code server.xini} without throwing and renders what is wrong with it.
     *
     * @param configDir the directory that holds {@code server.xini}
     * @return the rendered diagnostics, or an empty string when the file is correct
     */
    @NotNull
    public static String check(@NotNull final Path configDir) {
        return Xini.tryLoad(configDir.resolve("server.xini")).render(XiniRender.plain());
    }
}
// @end
// @formatter:on
