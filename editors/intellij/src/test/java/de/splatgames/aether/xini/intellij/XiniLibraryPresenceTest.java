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

import com.intellij.openapi.project.Project;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies that a lookup that fails does not hide the library for the rest of the session.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class XiniLibraryPresenceTest {

    /**
     * Returns a project that answers nothing; the lookup under test never asks it.
     *
     * @return a stand-in project
     */
    private static Project project() {
        return (Project) Proxy.newProxyInstance(XiniLibraryPresenceTest.class.getClassLoader(),
                new Class<?>[]{Project.class}, (proxy, method, arguments) -> {
                    if ("isDisposed".equals(method.getName())) {
                        return Boolean.FALSE;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    @Test
    @DisplayName("looks again at the next request when the library was not found")
    void triesAgainAfterAnEmptyLookup() {
        final AtomicInteger lookups = new AtomicInteger();
        final XiniLibraryPresence presence = new XiniLibraryPresence(project(), Runnable::run, () -> {
            lookups.incrementAndGet();
            return List.of();
        });

        presence.show();
        assertFalse(presence.requested());
        presence.show();

        assertEquals(2, lookups.get());
        assertFalse(presence.requested());
    }

    @Test
    @DisplayName("looks again at the next request when the lookup threw")
    void triesAgainAfterAFailure() {
        final AtomicInteger lookups = new AtomicInteger();
        final XiniLibraryPresence presence = new XiniLibraryPresence(project(), Runnable::run, () -> {
            lookups.incrementAndGet();
            throw new IllegalStateException("jar not readable");
        });

        assertThrows(IllegalStateException.class, presence::show);
        assertFalse(presence.requested());
        assertThrows(IllegalStateException.class, presence::show);

        assertEquals(2, lookups.get());
    }
}
