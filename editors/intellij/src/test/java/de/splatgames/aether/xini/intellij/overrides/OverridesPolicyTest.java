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

package de.splatgames.aether.xini.intellij.overrides;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static de.splatgames.aether.xini.intellij.overrides.OverridesPolicy.Next.ASK_AGAIN;
import static de.splatgames.aether.xini.intellij.overrides.OverridesPolicy.Next.DONE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Tests when the server is asked again and which answer counts.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The rules for asking again")
class OverridesPolicyTest {

    @Test
    @DisplayName("end with a complete answer")
    void endWithACompleteAnswer() {
        final OverridesPolicy policy = new OverridesPolicy(null);
        final KeyOverrides whole = answer(true, 2);

        assertEquals(DONE, policy.answered(whole));
        assertSame(whole, policy.best());
    }

    @Test
    @DisplayName("end after three failures in a row, and nothing is shown")
    void endAfterThreeFailures() {
        final OverridesPolicy policy = new OverridesPolicy(null);

        assertEquals(ASK_AGAIN, policy.answered(null));
        assertEquals(ASK_AGAIN, policy.answered(null));
        assertEquals(DONE, policy.answered(null));
        assertNull(policy.best());
    }

    @Test
    @DisplayName("count failures anew after an answer")
    void countFailuresAnew() {
        final OverridesPolicy policy = new OverridesPolicy(null);
        final KeyOverrides part = answer(false, 1);

        assertEquals(ASK_AGAIN, policy.answered(null));
        assertEquals(ASK_AGAIN, policy.answered(null));
        assertEquals(ASK_AGAIN, policy.answered(part));
        assertEquals(ASK_AGAIN, policy.answered(null));
        assertEquals(ASK_AGAIN, policy.answered(null));
        assertEquals(DONE, policy.answered(null));
        assertSame(part, policy.best());
    }

    @Test
    @DisplayName("end after six incomplete answers, although each is fuller")
    void endAfterSixIncompleteAnswers() {
        final OverridesPolicy policy = new OverridesPolicy(null);
        for (int places = 1; places <= 5; places++) {
            assertEquals(ASK_AGAIN, policy.answered(answer(false, places)), "answer " + places);
        }
        final KeyOverrides last = answer(false, 6);

        assertEquals(DONE, policy.answered(last));
        assertSame(last, policy.best());
    }

    @Test
    @DisplayName("end after two answers in a row that are no fuller")
    void endAfterTwoStaleAnswers() {
        final OverridesPolicy policy = new OverridesPolicy(null);
        final KeyOverrides fullest = answer(false, 3);

        assertEquals(ASK_AGAIN, policy.answered(fullest));
        assertEquals(ASK_AGAIN, policy.answered(answer(false, 3)));
        assertEquals(DONE, policy.answered(answer(false, 1)));
        assertSame(fullest, policy.best());
    }

    @Test
    @DisplayName("go on when a fuller answer follows one that was not")
    void goOnAfterAFullerAnswer() {
        final OverridesPolicy policy = new OverridesPolicy(null);
        final KeyOverrides fullest = answer(false, 4);

        assertEquals(ASK_AGAIN, policy.answered(answer(false, 3)));
        assertEquals(ASK_AGAIN, policy.answered(answer(false, 3)));
        assertEquals(ASK_AGAIN, policy.answered(fullest));
        assertEquals(ASK_AGAIN, policy.answered(answer(false, 4)));
        assertEquals(DONE, policy.answered(answer(false, 4)));
        assertSame(fullest, policy.best());
    }

    @Test
    @DisplayName("keep what is shown when every request fails")
    void keepWhatIsShown() {
        final KeyOverrides shown = answer(true, 2);
        final OverridesPolicy policy = new OverridesPolicy(shown);

        policy.answered(null);
        policy.answered(null);

        assertEquals(DONE, policy.answered(null));
        assertSame(shown, policy.best());
    }

    @Test
    @DisplayName("replace what is shown by an incomplete answer of the round, also by a smaller one")
    void replaceWhatIsShown() {
        final OverridesPolicy policy = new OverridesPolicy(answer(true, 5));
        final KeyOverrides part = answer(false, 1);

        assertEquals(ASK_AGAIN, policy.answered(part));
        assertSame(part, policy.best());
    }

    @Test
    @DisplayName("clear what is shown with a complete and empty answer")
    void clearWithAnEmptyAnswer() {
        final OverridesPolicy policy = new OverridesPolicy(answer(true, 2));

        assertEquals(DONE, policy.answered(answer(true, 0)));
        assertEquals(new KeyOverrides(true, List.of()), policy.best());
    }

    /**
     * Returns an answer.
     *
     * @param complete whether it is complete
     * @param places number of places the one key of the answer leads to, or 0 for no key
     * @return the answer
     */
    @NotNull
    private static KeyOverrides answer(final boolean complete, final int places) {
        return new KeyOverrides(complete, places == 0 ? List.of() : List.of(new KeyOverrides.Key("db.port",
                new KeyOverrides.Place(1, 0, 1, 4), List.of(),
                Collections.nCopies(places, new KeyOverrides.Target("file:///app.xini", 3, 0)))));
    }
}
