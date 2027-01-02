/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.netbeans.modules.nbfx.java.model;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.lang.model.element.TypeElement;
import org.netbeans.api.java.classpath.ClassPath;
import org.netbeans.api.java.classpath.GlobalPathRegistry;
import org.netbeans.api.java.source.ElementHandle;
import org.netbeans.api.java.source.SourceUtils;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/**
 * The classes of a source root that an application starts with - those with a {@code main}
 * method -, as the Java support of the IDE knows them: for what offers them, a build tool among
 * them, and is not to read the Java sources itself. The classes are found with the index of the
 * sources and then looked at, each one, for its {@code main}
 * ({@link SourceUtils#getMainClasses(FileObject[])}): it reads no source as text, and it is not
 * instant either - not for the JavaFX thread, and better not in the way of a dialog.
 *
 * @since 1.1
 */
public final class MainClasses {

    private static final Logger LOG = Logger.getLogger(MainClasses.class.getName());

    private MainClasses() {
    }

    /** What is asked of the Java support; another one in tests. */
    interface Index {

        /** Whether the sources under {@code root} are indexed, and so what is known of them is all there is. */
        boolean knows(FileObject root);

        /** The binary names of the classes with a {@code main} method under {@code root}. */
        Collection<String> mainClasses(FileObject root);
    }

    /** The index of the IDE: it knows the source roots of the open projects, while none is being scanned. */
    private static final Index IDE = new Index() {

        @Override
        public boolean knows(FileObject root) {
            if (SourceUtils.isScanInProgress()) {
                return false;
            }
            for (ClassPath path : GlobalPathRegistry.getDefault().getPaths(ClassPath.SOURCE)) {
                for (FileObject registered : path.getRoots()) {
                    if (registered.equals(root)) {
                        return true;
                    }
                }
            }
            return false;
        }

        @Override
        public Collection<String> mainClasses(FileObject root) {
            Collection<String> names = new TreeSet<>();
            for (ElementHandle<TypeElement> type : SourceUtils.getMainClasses(new FileObject[] {root})) {
                names.add(type.getBinaryName());
            }
            return names;
        }
    };

    /**
     * The classes with a {@code main} method of the sources in {@code sources}, by their binary
     * names - {@code org.example.Outer$Inner} -, each once and sorted; or nothing where that
     * cannot be told. A list, an empty one too, is what is known: sources that are indexed and
     * have no such class give an empty list, and there is nothing more to look for. No list is
     * the answer where the index cannot tell - the sources are being scanned, or are not
     * indexed: their project is not open, the folder is not a source root - and what asks may
     * look for itself.
     *
     * @param sources a source root, as {@code src/main/java}
     * @return the names known, or empty where they are not known
     */
    public static Optional<List<String>> indexed(Path sources) {
        return indexed(sources, IDE);
    }

    static Optional<List<String>> indexed(Path sources, Index index) {
        try {
            FileObject root = FileUtil.toFileObject(FileUtil.normalizeFile(sources.toFile()));
            if (root == null || !root.isFolder() || !index.knows(root)) {
                return Optional.empty();
            }
            Collection<String> names = new TreeSet<>();
            for (String name : index.mainClasses(root)) {
                if (name != null && !name.isBlank()) {
                    names.add(name);
                }
            }
            return Optional.of(List.copyOf(names));
        } catch (RuntimeException | LinkageError ex) {
            // No class path for the folder, no Java support: nothing is known of it.
            LOG.log(Level.FINE, "No index of " + sources, ex);
            return Optional.empty();
        }
    }
}
