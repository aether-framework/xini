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
 * Serves XINI and INI editor features over the Language Server Protocol.
 *
 * <p>{@code xini-lsp} is a server, not a Java library. Its contract is the protocol it speaks and the command that
 * starts it, {@code java -jar xini-lsp-<version>-all.jar}, with the options that {@link
 * de.splatgames.aether.xini.lsp.XiniServer#main(String[])} documents. Its Java types are internal to the server: apart
 * from the two entry points below, every type and member is marked {@code ApiStatus.Internal} or lies in a package with
 * that mark, may change in any release, and is left out of the compatibility comparison between releases. Code that
 * needs XINI in Java depends on the library artifact {@code xini} instead.
 *
 * <p>Two main methods are the supported entry points: {@link de.splatgames.aether.xini.lsp.XiniServer#main(String[])},
 * the main class of the jar, and {@link de.splatgames.aether.xini.lsp.LibraryExport#main(String[])}, which an editor
 * build starts to write the texts of the standard library for an editor that shows them without a running server.
 * Both are experimental, like the protocol extensions of the server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
package de.splatgames.aether.xini.lsp;

import org.jetbrains.annotations.ApiStatus;
