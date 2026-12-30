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
 * Connects XINI files to the IntelliJ Platform's Language Server Protocol client.
 *
 * <p>{@code XiniIdentity} holds the plugin's identity values.
 * {@link de.splatgames.aether.xini.intellij.XiniFileType} gives {@code .xini} files the language whose tree the
 * package {@code lang} builds, and {@link de.splatgames.aether.xini.intellij.XiniHighlighterFactory} splits them for
 * the editor. Their meaning, that is colours, declarations and problems, comes from the server.
 *
 * <p>{@code XiniFiles} decides which files are served, {@code XiniServerLocation} selects the process inputs,
 * {@code XiniClientDescriptor} describes the project-wide client, and
 * {@link de.splatgames.aether.xini.intellij.XiniLspIntegrationProvider} starts it when a served file opens. The
 * language server runs as a separate Java process from the jar bundled below the plugin's {@code server} directory.
 *
 * <p>A project in a dev container, a WSL distribution or on an SSH host runs the server inside that environment.
 * {@code XiniTargetEnvironment} is the view of such an environment that {@code XiniServerLocation} decides from,
 * {@code XiniEelEnvironment} implements it with the platform's environment API, and {@code XiniServerCopy} copies the
 * bundled jar into the environment once per server build.
 *
 * <p>{@code XiniLspCustomization} replaces one platform default: {@code XiniSemanticTokensSupport} asks for semantic
 * tokens in XINI files, advertises the server's token type {@code unit} and colours every token through
 * {@code XiniColors}, whose entries inherit the colours of the matching Java elements. {@code XiniColorSettingsPage}
 * lists those entries in the colour settings.
 */
package de.splatgames.aether.xini.intellij;
