package com.mdib.ui.views;

import javafx.scene.Node;

/** One screen of the application. */
public interface View {

    Node root();

    /** Reloads data from the database; called when the screen is shown or data changes. */
    void refresh();
}
