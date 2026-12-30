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

package de.splatgames.aether.xini.examples;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.schema.UnknownKeys;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Provides compiled examples of typed keys, schema validation and templates.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SchemaExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private SchemaExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Declares typed keys, ordered constraints and an enum-backed setting.
     *
     * @return immutable application schema
     */
    @NotNull
    public static XiniSchema declareSchema() {
        // @formatter:off
        // @start region="schemaKeys"
        enum Level { DEBUG, INFO, WARN }
        final XiniKey<Integer> port = XiniKey.ofInt("server.port")
                .withDefault(8080)
                .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535");
        final XiniKey<String> host = XiniKey.ofString("server.host").withDefault("0.0.0.0");
        final XiniKey<Level> logLevel = XiniKey.ofEnum("log.level", Level.class).withDefault(Level.INFO);
        return XiniSchema.of(port, host, logLevel);
        // @end
        // @formatter:on
    }

    /**
     * Applies a schema during loading and then reads through the same typed key.
     *
     * @return validated listener port
     */
    public static int loadWithSchema() {
        // @formatter:off
        // @start region="schemaLoader"
        final XiniKey<Integer> port = XiniKey.ofInt("server.port")
                .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535");
        final XiniSchema schema = XiniSchema.of(port, XiniKey.ofString("server.host"));
        final XiniLoadResult result = Xini.loader()
                .schema(schema)
                .unknownKeys(UnknownKeys.ERROR)
                .tryLoad(XiniSource.text("server.xini",
                        "#xini 1\n[server]\nhost = localhost\nport = 8080\n"));
        return result.config().get(port);
        // @end
        // @formatter:on
    }

    /**
     * Validates an already loaded section and inspects warning diagnostics without throwing.
     *
     * @return ordered diagnostic identifiers
     */
    @NotNull
    public static List<String> validateExistingConfig() {
        // @formatter:off
        // @start region="schemaValidateSection"
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\nextra = true\n");
        final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("port"));
        final XiniResult<XiniSection> result = schema.validate(config.section("server"), UnknownKeys.WARN);
        return result.codes();
        // @end
        // @formatter:on
    }

    /**
     * Validates only the section an application owns in a shared file.
     *
     * @return ordered diagnostic identifiers
     * @since 0.2.0
     */
    @NotNull
    public static List<String> validateScope() {
        // @formatter:off
        // @start region="schemaScope"
        final XiniConfig config = Xini.parse("#xini 1\n[app]\nport = 8080\nextra = 1\n[plugin]\nx = 1\n");
        final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("app.port")).scope("app");
        return schema.validate(config, UnknownKeys.WARN).codes(); // only app.extra: XINI5063
        // @end
        // @formatter:on
    }

    /**
     * Generates a deterministic starter document from declarations and defaults.
     *
     * @return generated XINI template
     */
    @NotNull
    public static String generateTemplate() {
        // @formatter:off
        // @start region="schemaTemplate"
        final XiniSchema schema = XiniSchema.of(
                XiniKey.ofString("server.host"),
                XiniKey.ofInt("server.port").withDefault(8080)
                        .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535"));
        return schema.toTemplate();
        // @end
        // @formatter:on
    }
}
