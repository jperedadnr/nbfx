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
package org.netbeans.api.nbfx.actions;

import java.io.IOException;
import java.util.List;
import org.junit.Test;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** What a command is listed under: what it says, or the menu it is in, or its tool bar. */
public class CommandCategoriesTest {

    private static void ref(FileObject folder, String id, String profiles) throws IOException {
        FileObject ref = folder.createData(id, "ref");
        ref.setAttribute("actionId", id);
        ref.setAttribute("position", 10);
        if (profiles != null) {
            ref.setAttribute("profiles", profiles);
        }
    }

    private static Command command(String id, String category) {
        RunnableCommand command = new RunnableCommand(id, id, null, () -> { });
        command.setCategory(category);
        return command;
    }

    @Test
    public void aCommandIsOfWhatItSaysOrElseOfItsMenuOrElseOfItsToolBar() throws IOException {
        FileObject root = FileUtil.createMemoryFileSystem().getRoot();
        FileObject menus = FileUtil.createFolder(root, "Menus");
        FileObject edit = FileUtil.createFolder(menus, "Edit");
        edit.setAttribute("position", 20);
        ref(edit, "copy", null);
        ref(edit, "compactOnly", "compact");
        FileObject file = FileUtil.createFolder(menus, "File");
        file.setAttribute("position", 10);
        file.setAttribute("displayName", "The File");
        ref(FileUtil.createFolder(file, "Open Recent"), "reopen", null);
        FileObject toolbars = FileUtil.createFolder(root, "Toolbars");
        FileObject build = FileUtil.createFolder(toolbars, "Build");
        ref(build, "run", null);
        ref(build, "copy", null);

        CommandCategories all = CommandCategories.read(null, menus, toolbars);

        assertEquals("in a menu", "Edit", all.of(command("copy", null)));
        assertEquals("in a submenu: of the menu, by the name it shows", "The File", all.of(command("reopen", null)));
        assertEquals("in a tool bar alone", "Build", all.of(command("run", null)));
        assertEquals("what it says, before where it is", "Mine", all.of(command("copy", "Mine")));
        assertEquals("a blank one says none", "Edit", all.of(command("copy", " ")));
        assertNull("nowhere", all.of(command("unplaced", null)));
        assertEquals("the menus first, as they are", List.of("reopen", "compactOnly", "copy", "run"), all.placed());

        CommandCategories main = CommandCategories.read("main", menus, toolbars);
        assertNull("of another profile", main.of(command("compactOnly", null)));
        assertEquals("Edit", CommandCategories.read("compact", menus, toolbars).of(command("compactOnly", null)));
        assertNull("no menus at all", CommandCategories.read(null, (FileObject) null).of(command("copy", null)));
    }
}
