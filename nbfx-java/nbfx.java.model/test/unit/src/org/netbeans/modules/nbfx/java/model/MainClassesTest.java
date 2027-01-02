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

import static org.junit.Assert.assertEquals;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.openide.filesystems.FileObject;

public class MainClassesTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    /** An index that knows the sources, or not, and has these names for them. */
    private static MainClasses.Index index(boolean knows, List<String> asked, String... names) {
        return new MainClasses.Index() {
            @Override
            public boolean knows(FileObject root) {
                return knows;
            }

            @Override
            public Collection<String> mainClasses(FileObject root) {
                asked.add(root.getNameExt());
                return Arrays.asList(names);
            }
        };
    }

    /** Sources that no project has - nothing indexed them - have no answer, and neither has what is no folder. */
    @Test
    public void whereTheIndexCannotTellThereIsNoAnswer() throws Exception {
        Path sources = temp.newFolder("src").toPath();
        Path file = Files.writeString(Files.createDirectories(sources.resolve("org/example")).resolve("Main.java"),
                "package org.example;\npublic class Main {\n    public static void main(String[] args) {\n    }\n}\n");
        // With the index of the IDE: a folder of no open project.
        assertEquals(Optional.empty(), MainClasses.indexed(sources));
        assertEquals(Optional.empty(), MainClasses.indexed(file));
        assertEquals(Optional.empty(), MainClasses.indexed(sources.resolve("gone")));

        // Not indexed, or being scanned: not asked for its classes, which would be none and mean nothing.
        List<String> asked = new ArrayList<>();
        assertEquals(Optional.empty(), MainClasses.indexed(sources, index(false, asked, "org.example.Main")));
        assertEquals(List.of(), asked);
        // What is no folder is not asked of an index that knows everything either.
        assertEquals(Optional.empty(), MainClasses.indexed(file, index(true, asked)));
        assertEquals(List.of(), asked);
        // The Java support failing is no answer, and no failure of who asks.
        assertEquals(Optional.empty(), MainClasses.indexed(sources, new MainClasses.Index() {
            @Override
            public boolean knows(FileObject root) {
                return true;
            }

            @Override
            public Collection<String> mainClasses(FileObject root) {
                throw new IllegalStateException("no class path");
            }
        }));
    }

    /** What the index knows is the answer: none where there is none, and each name once, sorted. */
    @Test
    public void whatTheIndexKnowsIsTheAnswerAlsoWhenItIsNone() throws Exception {
        Path sources = temp.newFolder("src").toPath();
        List<String> asked = new ArrayList<>();
        assertEquals("indexed, and no main class: known, with nothing more to look for",
                Optional.of(List.of()), MainClasses.indexed(sources, index(true, asked)));
        assertEquals(List.of("src"), asked);

        assertEquals(Optional.of(List.of("org.example.App", "org.example.App$Launcher", "org.example.Tool")),
                MainClasses.indexed(sources, index(true, asked, "org.example.Tool", "org.example.App$Launcher",
                        null, "org.example.App", "org.example.Tool", " ")));
    }
}
