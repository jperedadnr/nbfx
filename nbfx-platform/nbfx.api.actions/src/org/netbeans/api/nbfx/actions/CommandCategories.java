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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.netbeans.api.nbfx.layer.LayerPaths;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/**
 * What a command is listed under where the user chooses among all of them, as to give one to a
 * tool bar or a key: the category it says, or else the menu it is in, or else its tool bar.
 * A snapshot of the menus and tool bars as they are registered when it is made.
 *
 * @since 2.12
 */
public final class CommandCategories {

    private final Map<String, String> places;

    private CommandCategories(Map<String, String> places) {
        this.places = places;
    }

    /**
     * Reads where the commands are, in the menus and then in the tool bars, a submenu counting
     * as the menu it is in.
     *
     * @param profileId the shell profile whose menus and tool bars are read; {@code null} for those of all
     * @return the categories
     */
    public static CommandCategories read(String profileId) {
        return read(profileId, FileUtil.getConfigFile(LayerPaths.MENUS), FileUtil.getConfigFile(LayerPaths.TOOLBARS));
    }

    /** As {@link #read(String)}, of the folders given: the first a command is in is its place. */
    static CommandCategories read(String profileId, FileObject... surfaces) {
        Map<String, String> places = new LinkedHashMap<>();
        for (FileObject surface : surfaces) {
            for (ActionLayerReader.Submenu folder : ActionLayerReader.readSubmenus(surface)) {
                addFolder(folder.folder(), folder.displayName(), profileId, places);
            }
        }
        return new CommandCategories(places);
    }

    private static void addFolder(FileObject folder, String name, String profileId, Map<String, String> places) {
        for (ActionRef ref : ActionLayerReader.readForProfile(folder, profileId)) {
            places.putIfAbsent(ref.actionId(), name);
        }
        for (ActionLayerReader.Submenu submenu : ActionLayerReader.readSubmenus(folder)) {
            addFolder(submenu.folder(), name, profileId, places);
        }
    }

    /**
     * The ids of the commands that are in a menu or a tool bar, in the order they are there.
     *
     * @return the ids
     */
    public List<String> placed() {
        return List.copyOf(places.keySet());
    }

    /**
     * The category of a command.
     *
     * @param command the command
     * @return the name it is listed under, or {@code null} for one that says none and is in no menu or tool bar
     */
    public String of(Command command) {
        String own = command.getCategory();
        return own != null && !own.isBlank() ? own : places.get(command.getId());
    }
}
