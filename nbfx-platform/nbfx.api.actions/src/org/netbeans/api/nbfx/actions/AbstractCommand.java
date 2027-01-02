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

import java.util.Objects;

import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.input.KeyCombination;

/**
 * Base class for {@link Command} implementations that manages the id, display text, accelerator
 * and the observable {@code disabled} state, so concrete commands only have to supply their
 * enablement logic and their {@link #run()} behavior.
 */
public abstract class AbstractCommand implements Command {

    private final String id;
    private final String text;
    private final KeyCombination accelerator;
    private final ReadOnlyBooleanWrapper disabled;
    private String category;

    /**
     * Creates a command that starts disabled ({@code disabled == true}). Suitable for
     * context-dependent commands that remain disabled until their context is evaluated.
     *
     * @param id          the stable command id, never {@code null}
     * @param text        the display text, never {@code null}
     * @param accelerator the preferred keyboard accelerator, or {@code null} if none
     */
    protected AbstractCommand(String id, String text, KeyCombination accelerator) {
        this(id, text, accelerator, true);
    }

    /**
     * Creates a command with an explicit initial {@code disabled} state.
     *
     * @param id                the stable command id, never {@code null}
     * @param text              the display text, never {@code null}
     * @param accelerator       the preferred keyboard accelerator, or {@code null} if none
     * @param initiallyDisabled the initial value of the {@code disabled} property
     */
    protected AbstractCommand(String id, String text, KeyCombination accelerator, boolean initiallyDisabled) {
        this.id = Objects.requireNonNull(id);
        this.text = Objects.requireNonNull(text);
        this.accelerator = accelerator;
        this.disabled = new ReadOnlyBooleanWrapper(this, "disabled", initiallyDisabled);
    }

    /**
     * The group this command is listed in, as it was {@linkplain #setCategory set}.
     *
     * @return the display name of the group, or {@code null} for one that is listed under its menu or tool bar
     * @since 2.12
     */
    @Override
    public String getCategory() {
        return category;
    }

    /**
     * Sets the group this command is listed in where the user chooses among all of them: for
     * one that is in no menu and no tool bar, which would else be listed with no group.
     *
     * @param category the display name of the group, or {@code null}
     * @since 2.12
     */
    public final void setCategory(String category) {
        this.category = category;
    }

    @Override
    public final String getId() {
        return id;
    }

    @Override
    public final String getText() {
        return text;
    }

    @Override
    public final KeyCombination getAccelerator() {
        return accelerator;
    }

    @Override
    public final boolean isDisabled() {
        return disabled.get();
    }

    @Override
    public final ReadOnlyBooleanProperty disabledProperty() {
        return disabled.getReadOnlyProperty();
    }

    /**
     * Sets the {@code disabled} state imperatively. Must not be used together with
     * {@link #bindDisabled(ObservableValue)} on the same command.
     *
     * @param value the new disabled state
     */
    protected void setDisabled(boolean value) {
        disabled.set(value);
    }

    /**
     * Binds the {@code disabled} state to the given observable enablement source. Must not be
     * used together with {@link #setDisabled(boolean)} on the same command.
     *
     * @param source the observable that drives the disabled state
     */
    protected final void bindDisabled(ObservableValue<Boolean> source) {
        disabled.bind(source);
    }
}
