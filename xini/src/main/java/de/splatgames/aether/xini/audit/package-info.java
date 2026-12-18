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
 * Declares the audit of a configuration: what its files contain and would do, found without running anything.
 *
 * <p>{@link de.splatgames.aether.xini.Xini#audit(de.splatgames.aether.xini.load.XiniSource)} and
 * {@link de.splatgames.aether.xini.load.XiniLoader#audit(de.splatgames.aether.xini.load.XiniSource)} return one
 * {@link de.splatgames.aether.xini.audit.XiniAudit}: the files with their script modes and content hashes, the
 * includes with their outcomes, the symbols the files read and the secret paths. Bad input never throws; it is
 * reported in {@link de.splatgames.aether.xini.audit.XiniAudit#diagnostics()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
package de.splatgames.aether.xini.audit;

import org.jetbrains.annotations.ApiStatus;
