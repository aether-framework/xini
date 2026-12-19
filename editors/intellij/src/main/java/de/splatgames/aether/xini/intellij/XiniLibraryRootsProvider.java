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

import com.intellij.navigation.ItemPresentation;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.AdditionalLibraryRootsProvider;
import com.intellij.openapi.roots.SyntheticLibrary;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Lists the modules of the XINI library below the external libraries of a project that uses XINI.
 *
 * <p>The platform asks often and while it holds locks, so the provider only passes on what {@link XiniLibraryPresence}
 * has found. Nothing is written to the project.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniLibraryPresence
 */
public final class XiniLibraryRootsProvider extends AdditionalLibraryRootsProvider {

    /**
     * Creates the extension-point implementation.
     */
    public XiniLibraryRootsProvider() {
    }

    /**
     * Returns the modules of the XINI library once the project is known to use XINI.
     *
     * @param project project the platform collects libraries for
     * @return one library for each module, or an empty collection
     */
    @Override
    @NotNull
    public Collection<SyntheticLibrary> getAdditionalProjectLibraries(@NotNull final Project project) {
        return List.copyOf(XiniLibraryPresence.of(project).entries());
    }

    /**
     * Shows one module of the XINI library as an external library.
     *
     * <p>Two entries are equal when they show the same module of the same version at the same place, so the platform
     * recognizes an entry it already knows.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    static final class Entry extends SyntheticLibrary implements ItemPresentation {

        /**
         * Description of the module.
         */
        @NotNull
        private final XiniLibrary.Module module;

        /**
         * Directory or text of the module.
         */
        @NotNull
        private final VirtualFile root;

        /**
         * Creates the entry of one module.
         *
         * @param module description of the module
         * @param root directory or text of the module
         * @throws NullPointerException if an argument is {@code null}
         */
        Entry(@NotNull final XiniLibrary.Module module, @NotNull final VirtualFile root) {
            super(Objects.requireNonNull(module, "module").name(), null);
            this.module = module;
            this.root = Objects.requireNonNull(root, "root");
        }

        /**
         * Returns the directory or the text of the module.
         *
         * @return the root, or an empty list after the IDE has dropped the file
         */
        @Override
        @NotNull
        public Collection<VirtualFile> getSourceRoots() {
            return this.root.isValid() ? List.of(this.root) : List.of();
        }

        /**
         * Returns the name of the module.
         *
         * @return the name, such as {@code xini:prelude}
         */
        @Override
        @NotNull
        public String getPresentableText() {
            return this.module.name();
        }

        /**
         * Returns the version of XINI the module belongs to.
         *
         * @return the version, shown beside the name
         */
        @Override
        @NotNull
        public String getLocationString() {
            return this.module.version();
        }

        /**
         * Returns the icon of XINI files.
         *
         * @param unused platform flag without a meaning for a library
         * @return the icon
         */
        @Override
        @NotNull
        public Icon getIcon(final boolean unused) {
            return XiniFileType.INSTANCE.getIcon();
        }

        /**
         * Tests whether another object shows the same module at the same place.
         *
         * @param other object to compare, or {@code null}
         * @return {@code true} when module and root are equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final Entry entry && entry.module.equals(this.module)
                    && entry.root.equals(this.root);
        }

        /**
         * Returns a hash of the module and the root.
         *
         * @return the hash
         */
        @Override
        public int hashCode() {
            return Objects.hash(this.module, this.root);
        }
    }
}
