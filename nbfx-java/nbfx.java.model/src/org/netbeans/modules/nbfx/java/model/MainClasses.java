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
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.lang.model.element.TypeElement;
import org.netbeans.api.java.source.ElementHandle;
import org.netbeans.api.java.source.SourceUtils;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/**
 * The classes of a source root that an application starts with - those with a {@code main}
 * method -, as the index of the Java sources knows them: for what offers them, a build tool
 * among them, and is not to read the Java sources itself.
 *
 * @since 1.1
 */
public final class MainClasses {

    private static final Logger LOG = Logger.getLogger(MainClasses.class.getName());

    private MainClasses() {
    }

    /**
     * The classes with a {@code main} method of the sources in {@code sources}, by their binary
     * names - {@code org.example.Outer$Inner} -, sorted. None is also the answer where the index
     * cannot tell: the sources are being scanned, or are not indexed - their project is not
     * open, the folder is not a source root. It reads the index: not for the JavaFX thread.
     *
     * @param sources a source root, as {@code src/main/java}
     */
    public static List<String> indexed(Path sources) {
        List<String> names = new ArrayList<>();
        try {
            FileObject root = FileUtil.toFileObject(FileUtil.normalizeFile(sources.toFile()));
            if (root == null || !root.isFolder() || SourceUtils.isScanInProgress()) {
                return List.of();
            }
            for (ElementHandle<TypeElement> type : SourceUtils.getMainClasses(new FileObject[] {root})) {
                names.add(type.getBinaryName());
            }
        } catch (RuntimeException | LinkageError ex) {
            // No class path for the folder, no Java support: nothing is known of it.
            LOG.log(Level.FINE, "No index of " + sources, ex);
            return List.of();
        }
        names.sort(null);
        return List.copyOf(names);
    }
}
