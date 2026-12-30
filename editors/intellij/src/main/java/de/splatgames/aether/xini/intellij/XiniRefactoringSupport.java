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

package de.splatgames.aether.xini.intellij;

import com.intellij.lang.refactoring.RefactoringSupportProvider;

/**
 * Says that XINI takes part in the refactorings of the platform.
 *
 * <p>The platform enables <em>Refactor | Inline</em> as soon as {@link XiniInlineHandler} accepts the name at the
 * caret, but it runs that handler only for a language with such a provider. Without one the entry can be chosen and
 * does nothing. All other refactorings keep the answers of the platform, which offer none.</p>
 *
 * @author Erik Pförtner
 * @see XiniInlineHandler
 * @since 0.2.0
 */
public final class XiniRefactoringSupport extends RefactoringSupportProvider {

    /**
     * Creates the extension-point implementation.
     */
    public XiniRefactoringSupport() {
    }
}
