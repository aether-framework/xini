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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves that the facade error limit caps the report rather than model work.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MaxErrorsLimitTest {

    @Test
    void twoErrorsAreRetainedAndFurtherErrorsAreSummarized() {
        final XiniLoadResult result = Xini.loader().limits(XiniLimits.defaults().withMaxErrors(2)).tryLoad(
                XiniSource.text("a.xini", "[s]\n = one\n = two\n = three\n = four\n"));
        assertThat(result.diagnostics()).filteredOn(diagnostic -> diagnostic.severity()
                == XiniDiagnostic.Severity.ERROR).hasSize(2);
        assertThat(result.diagnostics()).filteredOn(diagnostic -> diagnostic.code().equals("XINI5010"))
                .singleElement().satisfies(diagnostic -> assertThat(diagnostic.message()).contains("at most 2"));
    }
}
