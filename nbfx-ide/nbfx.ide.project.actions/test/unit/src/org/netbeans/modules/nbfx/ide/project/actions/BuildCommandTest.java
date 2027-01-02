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
package org.netbeans.modules.nbfx.ide.project.actions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;

/** Which folder a build command of the tool bar and the menu acts on, for what is selected. */
public class BuildCommandTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private Path root;

    @Before
    public void setUp() throws IOException {
        root = temp.getRoot().toPath().toRealPath().resolve("shop");
    }

    private Path file(String path) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, "");
    }

    @Test
    public void aFileOfAModuleIsBuiltAndRunInTheModule() throws IOException {
        file("pom.xml");
        file("app/pom.xml");
        Path source = file("app/src/main/java/shop/Main.java");
        Path app = root.resolve("app");
        assertEquals(app, BuildCommand.module(root, source));
        assertEquals("a folder of it", app, BuildCommand.module(root, source.getParent()));
        assertEquals("the module itself", app, BuildCommand.module(root, app));
        assertEquals("its build file", app, BuildCommand.module(root, app.resolve("pom.xml")));
    }

    @Test
    public void theNearestModuleIsTheOne() throws IOException {
        file("pom.xml");
        file("services/pom.xml");
        file("services/orders/pom.xml");
        Path source = file("services/orders/src/main/java/shop/Orders.java");
        assertEquals(root.resolve("services/orders"), BuildCommand.module(root, source));
        assertEquals(root.resolve("services"), BuildCommand.module(root, file("services/notes.txt")));
    }

    @Test
    public void whatIsInNoModuleIsTheProjects() throws IOException {
        file("pom.xml");
        file("app/pom.xml");
        assertEquals(root, BuildCommand.module(root, root));
        assertEquals(root, BuildCommand.module(root, root.resolve("pom.xml")));
        assertEquals(root, BuildCommand.module(root, file("docs/guide/intro.md")));
        // A project of one module is itself.
        assertEquals(root, BuildCommand.module(root, file("src/main/java/shop/Main.java")));
    }

    @Test
    public void aFolderOfAnotherBuildToolIsNoModuleOfTheProject() throws IOException {
        file("pom.xml");
        // Scripts of Ant kept in a project of Maven: its Run is not theirs.
        Path script = file("tools/release/build.xml");
        assertEquals(root, BuildCommand.module(root, script));
        assertEquals(root, BuildCommand.module(root, file("tools/release/notes.txt")));
    }

    @Test
    public void aFolderThatIsNoProjectHasTheProjectsInIt() throws IOException {
        // A folder opened as it is, with projects of any tool below it.
        Path gradle = file("mobile/build.gradle.kts");
        Path ant = file("legacy/build.xml");
        assertEquals(root.resolve("mobile"), BuildCommand.module(root, gradle));
        assertEquals(root.resolve("legacy"), BuildCommand.module(root, file("legacy/src/Old.java")));
        assertEquals(ant.getParent(), BuildCommand.module(root, ant));
        assertEquals(root, BuildCommand.module(root, file("README.md")));
    }

    @Test
    public void aSubprojectOfGradleIsAModule() throws IOException {
        file("settings.gradle");
        file("build.gradle");
        file("app/build.gradle");
        assertEquals(root.resolve("app"), BuildCommand.module(root, file("app/src/main/java/shop/Main.java")));
        // One configured from the root alone has no build file: it is built from the root.
        assertEquals(root, BuildCommand.module(root, file("lib/src/main/java/shop/Lib.java")));
    }

    @Test
    public void whatIsOutsideTheProjectIsNotLookedInto() throws IOException {
        file("pom.xml");
        Path other = temp.getRoot().toPath().toRealPath().resolve("other");
        Files.createDirectories(other);
        Files.writeString(other.resolve("pom.xml"), "");
        assertEquals(root, BuildCommand.module(root, other.resolve("pom.xml")));
    }
}
