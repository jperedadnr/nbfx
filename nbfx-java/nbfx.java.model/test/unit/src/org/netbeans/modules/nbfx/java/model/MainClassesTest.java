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
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class MainClassesTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    /** Sources that no project has - nothing indexed them - have no main class known, and neither has what is no folder. */
    @Test
    public void whereTheIndexCannotTellThereIsNone() throws Exception {
        Path sources = temp.newFolder("src").toPath();
        Path file = Files.writeString(Files.createDirectories(sources.resolve("org/example")).resolve("Main.java"),
                "package org.example;\npublic class Main {\n    public static void main(String[] args) {\n    }\n}\n");
        assertEquals(List.of(), MainClasses.indexed(sources));
        assertEquals(List.of(), MainClasses.indexed(file));
        assertEquals(List.of(), MainClasses.indexed(sources.resolve("gone")));
    }
}
