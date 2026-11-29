package com.mdib.ui;

import com.mdib.service.Workbench;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.LongProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleLongProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.concurrent.Task;
import javafx.scene.control.Alert;
import javafx.scene.control.TextArea;
import javafx.stage.Window;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * State shared by all screens: the workbench, the currently selected image, a change counter
 * that tells screens to reload, navigation, and a single background executor so that worker
 * calls never run on the JavaFX thread and never overlap.
 */
public final class AppContext {

    public enum Page { DASHBOARD, LIBRARY, DIAGNOSE, ATTACK, RESTORE, SEARCH, AUDIT, SETTINGS }

    private final Workbench workbench;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "mdib-worker");
        t.setDaemon(true);
        return t;
    });

    private final ObjectProperty<Long> selectedImage = new SimpleObjectProperty<>();
    private final LongProperty dataVersion = new SimpleLongProperty();
    private final BooleanProperty busy = new SimpleBooleanProperty(false);
    private final StringProperty busyMessage = new SimpleStringProperty("");
    private final StringProperty status = new SimpleStringProperty("Ready");
    private final ObjectProperty<Page> page = new SimpleObjectProperty<>(Page.DASHBOARD);
    private Window window;

    public AppContext(Workbench workbench) {
        this.workbench = workbench;
    }

    public Workbench wb() {
        return workbench;
    }

    public ObjectProperty<Long> selectedImageProperty() {
        return selectedImage;
    }

    public Long selectedImage() {
        return selectedImage.get();
    }

    public void select(Long imageId) {
        selectedImage.set(imageId);
    }

    public LongProperty dataVersionProperty() {
        return dataVersion;
    }

    /** Tells every screen that the database changed. */
    public void dataChanged() {
        dataVersion.set(dataVersion.get() + 1);
    }

    public BooleanProperty busyProperty() {
        return busy;
    }

    public StringProperty busyMessageProperty() {
        return busyMessage;
    }

    public StringProperty statusProperty() {
        return status;
    }

    public ObjectProperty<Page> pageProperty() {
        return page;
    }

    public void navigate(Page target) {
        page.set(target);
    }

    /** Selects an image and opens a page about it. */
    public void open(long imageId, Page target) {
        select(imageId);
        navigate(target);
    }

    public void setWindow(Window window) {
        this.window = window;
    }

    public Window window() {
        return window;
    }

    /**
     * Runs {@code work} on the background thread behind the busy overlay, then hands the
     * result to {@code onSuccess} on the JavaFX thread. Failures are shown in an error dialog.
     */
    public <T> void run(String message, Callable<T> work, Consumer<T> onSuccess) {
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return work.call();
            }
        };
        busy.set(true);
        busyMessage.set(message);
        status.set(message + "…");
        task.setOnSucceeded(e -> {
            busy.set(false);
            status.set("Done: " + message);
            onSuccess.accept(task.getValue());
        });
        task.setOnFailed(e -> {
            busy.set(false);
            Throwable t = task.getException();
            status.set("Failed: " + message);
            showError(message + " failed", t);
        });
        executor.submit(task);
    }

    /** Background work without the blocking overlay (e.g. loading lists). */
    public <T> void load(Callable<T> work, Consumer<T> onSuccess) {
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return work.call();
            }
        };
        task.setOnSucceeded(e -> onSuccess.accept(task.getValue()));
        task.setOnFailed(e -> showError("Could not load data", task.getException()));
        Thread t = new Thread(task, "mdib-load");
        t.setDaemon(true);
        t.start();
    }

    public void showError(String title, Throwable t) {
        Runnable show = () -> {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.initOwner(window);
            alert.setTitle("MDIB Sentinel");
            alert.setHeaderText(title);
            String msg = t == null ? "Unknown error" : (t.getMessage() == null ? t.toString() : t.getMessage());
            alert.setContentText(msg.length() > 400 ? msg.substring(0, 400) + "…" : msg);
            if (msg.length() > 400) {
                TextArea area = new TextArea(msg);
                area.setEditable(false);
                area.setWrapText(true);
                alert.getDialogPane().setExpandableContent(area);
            }
            alert.showAndWait();
        };
        if (Platform.isFxApplicationThread()) {
            show.run();
        } else {
            Platform.runLater(show);
        }
    }

    public void info(String title, String text) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.initOwner(window);
        alert.setTitle("MDIB Sentinel");
        alert.setHeaderText(title);
        alert.setContentText(text);
        alert.showAndWait();
    }

    public void shutdown() {
        executor.shutdownNow();
    }
}
