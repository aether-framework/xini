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
 * Exports a resolved configuration as JSON or as flattened XINI.
 *
 * <p>{@link de.splatgames.aether.xini.store.export.XiniExport} states what an export contains and is the stable
 * entry of the package; {@link de.splatgames.aether.xini.store.export.XiniExporter} applies the options to a snapshot
 * once and hands the prepared document to an {@link de.splatgames.aether.xini.store.export.ExportSink}. Every other
 * type of the package is experimental.
 *
 * <p>An export never changes a file and never runs a script. Values of {@code secret} keys are masked unless the
 * caller asks for them with {@link de.splatgames.aether.xini.store.export.XiniExport.Secrets#REVEAL}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.xini.store.export;
