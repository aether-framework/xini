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
package de.splatgames.aether.xini.isolation;

import de.splatgames.aether.xini.live.ReloadOptions;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.exception.XiniCheckFailedException;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.live.XiniReloadResult;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Runs written steps against a configuration and records what each of them gave, change events included, so that the
 * same steps can be compared between a worker and the process of the host.
 *
 * <p>A step is one of these, words separated by one space:
 * <ul>
 *   <li>{@code get PATH}, {@code text PATH} and {@code list PATH} read a key as a number, a text and a list of
 *   texts;</li>
 *   <li>{@code value PATH} reads a key of any type;</li>
 *   <li>{@code set PATH INT} and {@code sets PATH TEXT} set a key;</li>
 *   <li>{@code remove PATH} and {@code reset PATH} remove a key and take its changes back;</li>
 *   <li>{@code edit PATH=INT PATH=INT -PATH} sets and removes keys in one change;</li>
 *   <li>{@code discard}, {@code save} and {@code reload} do that with the whole configuration; {@code reload} keeps
 *   the live changes and names those it dropped;</li>
 *   <li>{@code limit INT} writes another limit of the check {@code ok} into the root file, and {@code limit PATH} the
 *   present value of a key, which the check then refuses; the configuration learns of it by a reload.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TierTranscript {

    /**
     * Header of a file whose scripts run.
     */
    static final String HEAD = "#xini 1\n#scripts allow\n";

    /**
     * Name of the root file.
     */
    static final String ROOT = "input.xini";

    /**
     * No instances.
     */
    private TierTranscript() {
    }

    /**
     * Loads the files and runs the steps.
     *
     * @param factory the factory of the executor
     * @param files the files, the root is {@link #ROOT}
     * @param steps the steps
     * @return one line per step, with the change events the step caused
     */
    @NotNull
    static List<String> of(@NotNull final ScriptExecutorFactory factory, @NotNull final Map<String, String> files,
                           @NotNull final List<String> steps) {
        final XiniMemoryFiles memory = XiniMemoryFiles.of(files);
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().build()).executor(factory).build()
                .load(XiniSource.memory(memory, ROOT));
        final List<String> events = new ArrayList<>();
        config.onChange(change -> events.add(" {" + change.cause() + " " + change.changedPaths() + "}"));
        final List<String> lines = new ArrayList<>();
        for (final String step : steps) {
            String result;
            try {
                result = run(config, memory, step.split(" "));
            } catch (final XiniCheckFailedException refused) {
                result = "refused " + refused.failedChecks();
            } catch (final XiniScriptFailedException failed) {
                result = "script " + failed.failure().code().id();
            } catch (final XiniException failed) {
                result = failed.getClass().getSimpleName();
            }
            lines.add(step + " -> " + result + String.join("", events));
            events.clear();
        }
        return lines;
    }

    /**
     * Runs one step.
     *
     * @param config the configuration
     * @param memory its files
     * @param words the words of the step
     * @return the value read, or {@code ok}
     */
    @NotNull
    private static String run(@NotNull final XiniConfig config, @NotNull final XiniMemoryFiles memory,
                              @NotNull final String... words) {
        switch (words[0]) {
            case "get" -> {
                return String.valueOf(config.getLong(words[1]));
            }
            case "text" -> {
                return config.getString(words[1]);
            }
            case "list" -> {
                return String.valueOf(config.getList(words[1], String.class));
            }
            case "value" -> {
                return String.valueOf(config.getValue(words[1]));
            }
            case "set" -> config.set(words[1], Integer.parseInt(words[2]));
            case "sets" -> config.set(words[1], words[2]);
            case "remove" -> config.remove(words[1]);
            case "reset" -> config.reset(words[1]);
            case "discard" -> config.discardChanges();
            case "save" -> config.save();
            case "reload" -> {
                final XiniReloadResult result = config.tryReload(
                        ReloadOptions.defaults().keepPending().keepVolatile());
                return (result.hasErrors() ? "failed " : "ok dropped ") + result.droppedChanges();
            }
            case "limit" -> {
                final String limit = Character.isDigit(words[1].charAt(0)) ? words[1]
                        : String.valueOf(config.getLong(words[1]));
                memory.put(ROOT, memory.text(ROOT).replaceAll("(check ok = .* < )\\d+", "$1" + limit));
            }
            case "edit" -> config.edit(edit -> {
                for (int index = 1; index < words.length; index++) {
                    final int equals = words[index].indexOf('=');
                    if (equals < 0) {
                        edit.remove(words[index].substring(1));
                    } else {
                        edit.set(words[index].substring(0, equals),
                                Integer.parseInt(words[index].substring(equals + 1)));
                    }
                }
            });
            default -> throw new IllegalArgumentException("unknown step " + words[0]);
        }
        return "ok";
    }
}
