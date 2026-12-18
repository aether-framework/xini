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

/**
 * Declares typed configuration keys, immutable schemas and unknown-key policy.
 *
 * <p>A {@link de.splatgames.aether.xini.schema.XiniKey} combines a relative path, codec, optional application default
 * and ordered constraints. A {@link de.splatgames.aether.xini.schema.XiniSchema} validates those declarations either
 * explicitly against a section or automatically during a loader operation. Undeclared keys are accepted, warned about
 * or rejected according to {@link de.splatgames.aether.xini.schema.UnknownKeys}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=schemaKeys :
 * enum Level { DEBUG, INFO, WARN }
 * final XiniKey<Integer> port = XiniKey.ofInt("server.port")
 *         .withDefault(8080)
 *         .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535");
 * final XiniKey<String> host = XiniKey.ofString("server.host").withDefault("0.0.0.0");
 * final XiniKey<Level> logLevel = XiniKey.ofEnum("log.level", Level.class).withDefault(Level.INFO);
 * return XiniSchema.of(port, host, logLevel);
 * }
 * <!-- @formatter:on -->
 *
 * @since 0.1.0
 */
package de.splatgames.aether.xini.schema;
