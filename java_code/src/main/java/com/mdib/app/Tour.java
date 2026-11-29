package com.mdib.app;

import com.mdib.ui.AppContext;
import com.mdib.ui.AppContext.Page;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Scripted walkthrough for documentation ({@code -Dmdib.tour=true}): drives the running window
 * through the main workflows by firing the views' own buttons, and saves a snapshot of the
 * real scene after each step. Nothing is mocked; every action hits the database and worker.
 */
final class Tour {

    private final AppContext ctx;
    private final Scene scene;
    private final Consumer<String> snap;

    Tour(AppContext ctx, Scene scene, Consumer<String> snap) {
        this.ctx = ctx;
        this.scene = scene;
        this.snap = snap;
    }

    void start(long poisonedId, long cleanId, long attackSourceId, String attackTarget) {
        Thread t = new Thread(() -> {
            try {
                step(() -> ctx.open(poisonedId, Page.DASHBOARD), 3000, "01_dashboard");
                step(() -> ctx.open(poisonedId, Page.LIBRARY), 2500, "02_library_detail");
                step(() -> ctx.open(poisonedId, Page.DIAGNOSE), 1500, null);
                step(() -> click("Run diagnosis"), 2000, "03_diagnosis_poisoned");
                step(() -> {
                    ctx.select(cleanId);
                    ctx.dataChanged();
                }, 2000, null);
                step(() -> click("Run diagnosis"), 2000, "04_diagnosis_clean");
                step(() -> ctx.open(attackSourceId, Page.ATTACK), 2000, null);
                step(() -> {
                    ComboBox<?> c = find(ComboBox.class, b -> b.isEditable() && b.getPromptText() != null
                            && b.getPromptText().startsWith("Target label"));
                    c.getEditor().setText(attackTarget);
                    click("Search references");
                }, 2000, "05_attack_config");
                step(() -> click("Run attack"), 3000, null);
                step(this::scrollEnd, 1200, "06_attack_result");
                step(() -> ctx.open(poisonedId, Page.RESTORE), 2000, null);
                step(() -> click("Run restoration"), 2500, null);
                step(this::scrollEnd, 1200, "07_restoration");
                step(() -> ctx.open(cleanId, Page.SEARCH), 1500, null);
                step(() -> click("Search"), 2000, "08_search_by_image");
                step(() -> ctx.navigate(Page.AUDIT), 2000, "09_audit_log");
                step(() -> ctx.navigate(Page.DASHBOARD), 2500, null);
                step(this::scrollEnd, 1200, "12_overview_latest_attack");
                step(() -> ctx.navigate(Page.SETTINGS), 2500, "10_settings");
                step(() -> ctx.open(attackSourceId, Page.LIBRARY), 2500, "11_library_lineage");
                System.out.println("TOUR DONE");
            } catch (Exception e) {
                System.out.println("TOUR FAILED: " + e);
                e.printStackTrace();
            } finally {
                Platform.runLater(() -> {
                    scene.getWindow().hide();
                    Platform.exit();
                });
            }
        }, "tour");
        t.setDaemon(true);
        t.start();
    }

    private void step(Runnable action, long settleMs, String name) throws Exception {
        fx(action);
        Thread.sleep(400);
        while (Boolean.TRUE.equals(fxGet(() -> ctx.busyProperty().get()))) {
            Thread.sleep(250);
        }
        Thread.sleep(settleMs);
        if (name != null) {
            fx(() -> snap.accept(name));
            System.out.println("TOUR snapshot " + name);
        }
    }

    private void scrollEnd() {
        List<Node> all = new ArrayList<>();
        collect(scene.getRoot(), all);
        for (Node n : all) {
            if (n instanceof ScrollPane sp && sp.getVbarPolicy() != ScrollPane.ScrollBarPolicy.NEVER) {
                sp.setVvalue(sp.getVmax());
            }
        }
    }

    private void click(String text) {
        Button b = find(Button.class, x -> text.equals(x.getText()) && x.isVisible() && !x.isDisabled()
                && x.getScene() != null && showing(x));
        b.fire();
    }

    private static boolean showing(Node n) {
        for (Node p = n; p != null; p = p.getParent()) {
            if (!p.isVisible()) {
                return false;
            }
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private <T extends Node> T find(Class<T> type, java.util.function.Predicate<T> test) {
        List<Node> all = new ArrayList<>();
        collect(scene.getRoot(), all);
        for (Node n : all) {
            if (type.isInstance(n) && test.test((T) n)) {
                return (T) n;
            }
        }
        throw new IllegalStateException("No " + type.getSimpleName() + " matching on " + ctx.pageProperty().get());
    }

    private static void collect(Node n, List<Node> out) {
        out.add(n);
        if (n instanceof ScrollPane sp && sp.getContent() != null) {
            collect(sp.getContent(), out);
        }
        if (n instanceof javafx.scene.control.TabPane tp) {
            tp.getSelectionModel().getSelectedItem();
            if (tp.getSelectionModel().getSelectedItem() != null && tp.getSelectionModel().getSelectedItem().getContent() != null) {
                collect(tp.getSelectionModel().getSelectedItem().getContent(), out);
            }
        }
        if (n instanceof Parent p) {
            for (Node c : p.getChildrenUnmodifiable()) {
                collect(c, out);
            }
        }
    }

    private static void fx(Runnable r) throws Exception {
        CompletableFuture<Void> f = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                r.run();
                f.complete(null);
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        f.get(30, TimeUnit.SECONDS);
    }

    private static <T> T fxGet(java.util.concurrent.Callable<T> c) throws Exception {
        CompletableFuture<T> f = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                f.complete(c.call());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        return f.get(30, TimeUnit.SECONDS);
    }
}
