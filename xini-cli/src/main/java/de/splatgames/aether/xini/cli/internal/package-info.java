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
 * Implements the dispatcher text, the check and export drivers, the format command and the conversion of facade
 * diagnostics into driver diagnostics.
 *
 * <p>Diagnostics about a file's content reach a report only through the facade's already safe projection, positioned
 * in synthetic source units that hold no file content, or through the formatter's diagnostics rendered without their
 * source line. The text of a file reaches only the file itself or an export output, never a report.
 */
@ApiStatus.Internal
package de.splatgames.aether.xini.cli.internal;

import org.jetbrains.annotations.ApiStatus;
