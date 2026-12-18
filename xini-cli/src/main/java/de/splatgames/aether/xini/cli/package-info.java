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
 * Provides the {@code xini} command line: {@code xini check} and {@code xini explain}.
 *
 * <p>{@link de.splatgames.aether.xini.cli.XiniMain} is the program entry point and the embedding entry point. The
 * checks run on the Aether Nodes compiler driver, so every output format, lint option, argument file and exit status
 * of the driver applies; no secret value reaches any output.
 *
 * <p>The Java API of the command line is experimental and can change in any release. The codes in
 * {@link de.splatgames.aether.xini.cli.diagnostic.XiniCliCodes} are stable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
package de.splatgames.aether.xini.cli;

import org.jetbrains.annotations.ApiStatus;
