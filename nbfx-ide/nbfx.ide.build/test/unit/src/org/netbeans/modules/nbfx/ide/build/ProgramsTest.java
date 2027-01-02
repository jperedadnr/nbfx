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
package org.netbeans.modules.nbfx.ide.build;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;

public class ProgramsTest {

    private static final List<String> EXTENSIONS = List.of(".COM", ".EXE", ".BAT", ".CMD");

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void aBareNameIsTheFileFoundForItInTheFoldersOfThePath() throws Exception {
        Path project = temp.newFolder("project").toPath();
        Path empty = temp.newFolder("empty").toPath();
        Path tools = temp.newFolder("tools").toPath();
        Path later = temp.newFolder("later").toPath();
        // As a tool is installed: the script of a Unix shell, and the one of Windows beside it.
        Files.writeString(tools.resolve("ant"), "#!/bin/sh\n");
        Path ant = Files.writeString(tools.resolve("ant.bat"), "@echo off\n");
        Files.writeString(later.resolve("ant.cmd"), "@echo off\n");
        Path mvn = Files.writeString(later.resolve("mvn.cmd"), "@echo off\n");

        List<Path> folders = List.of(empty, tools, later);
        assertEquals(List.of(ant.toString(), "clean", "jar"),
                Programs.resolve(List.of("ant", "clean", "jar"), project, folders, EXTENSIONS));
        assertEquals(List.of(mvn.toString(), "package"),
                Programs.resolve(List.of("mvn", "package"), project, folders, EXTENSIONS));
        // Nothing found: as it is, for the system to say so.
        assertEquals(List.of("gradle", "build"),
                Programs.resolve(List.of("gradle", "build"), project, folders, EXTENSIONS));
        assertEquals(List.of(), Programs.resolve(List.of(), project, folders, EXTENSIONS));
    }

    @Test
    public void inAFolderTheFirstOfTheExtensionsWithAFileIsTheOne() throws Exception {
        Path project = temp.newFolder("project").toPath();
        Path tools = temp.newFolder("tools").toPath();
        Files.writeString(tools.resolve("tool.cmd"), "@echo off\n");
        Path exe = Files.writeString(tools.resolve("tool.exe"), "");

        assertEquals(List.of(exe.toString()), Programs.resolve(List.of("tool"), project, List.of(tools), EXTENSIONS));
    }

    @Test
    public void aProgramNamedWithItsExtensionIsAsItIs() throws Exception {
        Path project = temp.newFolder("project").toPath();
        Path tools = temp.newFolder("tools").toPath();
        Files.writeString(tools.resolve("java.exe.cmd"), "@echo off\n");

        assertEquals(List.of("java.exe", "-version"),
                Programs.resolve(List.of("java.exe", "-version"), project, List.of(tools), EXTENSIONS));
        assertEquals(List.of("C:\\tools\\MVN.CMD"),
                Programs.resolve(List.of("C:\\tools\\MVN.CMD"), project, List.of(tools), EXTENSIONS));
    }

    @Test
    public void theWrapperOfAProjectIsTheOneOfWindowsBesideIt() throws Exception {
        Path project = temp.newFolder("project").toPath();
        Files.writeString(project.resolve("mvnw"), "#!/bin/sh\n");
        Path mvnw = Files.writeString(project.resolve("mvnw.cmd"), "@echo off\n");
        Files.writeString(project.resolve("gradlew"), "#!/bin/sh\n");
        Path gradlew = Files.writeString(project.resolve("gradlew.bat"), "@echo off\n");
        Files.createDirectory(project.resolve("bin"));
        Path relative = Files.writeString(project.resolve("bin").resolve("run.cmd"), "@echo off\n");

        assertEquals(List.of(mvnw.toString(), "package"), Programs.resolve(
                List.of(project.resolve("mvnw").toString(), "package"), project, List.of(), EXTENSIONS));
        assertEquals(List.of(gradlew.toString(), "build"), Programs.resolve(
                List.of(project.resolve("gradlew").toString(), "build"), project, List.of(), EXTENSIONS));
        // A path from the folder the process runs in.
        assertEquals(List.of(relative.toString()), Programs.resolve(
                List.of(Path.of("bin", "run").toString()), project, List.of(), EXTENSIONS));
        // With no file of Windows beside it, it is as it is.
        Files.delete(mvnw);
        assertEquals(List.of(project.resolve("mvnw").toString()), Programs.resolve(
                List.of(project.resolve("mvnw").toString()), project, List.of(), EXTENSIONS));
    }

    @Test
    public void aBareNameIsNotLookedForInTheProject() throws Exception {
        Path project = temp.newFolder("project").toPath();
        Files.writeString(project.resolve("ant.bat"), "@echo off\n");

        assertEquals(List.of("ant", "jar"), Programs.resolve(List.of("ant", "jar"), project, List.of(), EXTENSIONS));
    }

    /** An entry of the path may be in quotes, as those with a space or a separator in them are written. */
    @Test
    public void theQuotesOfAnEntryOfThePathAreNoPartOfItsName() throws Exception {
        Path tools = Files.createDirectories(temp.newFolder("program files").toPath().resolve("ant;1.10"));
        Path plain = temp.newFolder("plain").toPath();
        Path ant = Files.writeString(tools.resolve("ant.bat"), "@echo off\n");

        List<Path> folders = Programs.folders(" ;\"" + tools + "\";; " + plain + " ;\"" + plain.getParent() + "\"" + "/plain", ';');
        assertEquals(List.of(tools, plain, plain), folders);
        assertEquals(List.of(ant.toString()), Programs.resolve(List.of("ant"), plain, folders, EXTENSIONS));
        assertEquals("quotes never closed take the rest", List.of(tools), Programs.folders("\"" + tools, ';'));
        assertEquals(List.of(), Programs.folders(null, ';'));
        assertEquals(List.of(), Programs.folders("\"\";;", ';'));
    }
}
