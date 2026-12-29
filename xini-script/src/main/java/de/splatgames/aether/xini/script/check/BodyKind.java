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

package de.splatgames.aether.xini.script.check;

import org.jetbrains.annotations.ApiStatus;

/**
 * Names what a body that is not a function computes.
 *
 * <p>The kind decides what {@code ?} does at the top level of the body when its operand has no value, and how the
 * result and the effects of the body are checked.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TypeChecker
 */
@ApiStatus.Experimental
public enum BodyKind {
    /**
     * The value of a key. A {@code ?} on a result ends the evaluation with a run-time error, and a {@code ?} on an
     * optional makes the value {@code None}, which needs a value of optional type.
     */
    VALUE,
    /**
     * A check, whose value is {@code Result<(), string>}. A {@code ?} on a result with the error type {@code string}
     * makes the check fail with that text. A body that gives a {@code boolean} instead is complete as well.
     */
    CHECK,
    /**
     * The value of a constant in a {@code script} block. It calls no function and no method of the file. A {@code ?}
     * behaves as in {@link #VALUE}.
     */
    CONSTANT
}
