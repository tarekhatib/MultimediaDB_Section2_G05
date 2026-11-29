package com.mdib.ui;

import com.mdib.ui.AppContext.Page;
import com.mdib.ui.views.AttackView;
import com.mdib.ui.views.AuditView;
import com.mdib.ui.views.DashboardView;
import com.mdib.ui.views.DiagnoseView;
import com.mdib.ui.views.LibraryView;
import com.mdib.ui.views.RestoreView;
import com.mdib.ui.views.SearchView;
import com.mdib.ui.views.SettingsView;
import com.mdib.ui.views.View;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.EnumMap;
import java.util.Map;

/** Application shell: top processing-chain navigation, page area, lineage filmstrip, status bar and the busy overlay. */
public final class MainWindow {

    private final AppContext ctx;
    private final Map<Page, View> views = new EnumMap<>(Page.class);
    private final Map<Page, Button> navButtons = new EnumMap<>(Page.class);
    private final StackPane content = new StackPane();
    private final StackPane root;

    public MainWindow(AppContext ctx) {
        this.ctx = ctx;
        views.put(Page.DASHBOARD, new DashboardView(ctx));
        views.put(Page.LIBRARY, new LibraryView(ctx));
        views.put(Page.DIAGNOSE, new DiagnoseView(ctx));
        views.put(Page.ATTACK, new AttackView(ctx));
        views.put(Page.RESTORE, new RestoreView(ctx));
        views.put(Page.SEARCH, new SearchView(ctx));
        views.put(Page.AUDIT, new AuditView(ctx));
        views.put(Page.SETTINGS, new SettingsView(ctx));

        BorderPane shell = new BorderPane();
        shell.setTop(topbar());
        shell.setCenter(content);
        shell.setBottom(new VBox(new LineageStrip(ctx), statusBar()));

        root = new StackPane(shell, busyOverlay());
        root.getStylesheets().add(MainWindow.class.getResource("theme.css").toExternalForm());

        ctx.pageProperty().addListener((obs, o, n) -> show(n));
        ctx.dataVersionProperty().addListener((obs, o, n) -> views.get(ctx.pageProperty().get()).refresh());
        show(Page.DASHBOARD);
    }

    public StackPane root() {
        return root;
    }

    private void show(Page page) {
        View v = views.get(page);
        content.getChildren().setAll(v.root());
        navButtons.forEach((p, b) -> b.getStyleClass().remove("active"));
        navButtons.get(page).getStyleClass().add("active");
        v.refresh();
    }

    private Node topbar() {
        javafx.scene.layout.StackPane mark = new javafx.scene.layout.StackPane(Ui.label("⌖", "brand-reticle"));
        mark.getStyleClass().add("brand-mark");
        HBox brand = new HBox(9, mark, new VBox(1, Ui.label("MDIB", "brand-name"), Ui.label("group 05 · lab console", "brand-sub")));
        brand.getStyleClass().add("brand-box");
        brand.setAlignment(Pos.CENTER_LEFT);
        ((VBox) brand.getChildren().get(1)).setAlignment(Pos.CENTER_LEFT);

        HBox chain = new HBox(tab(Page.DASHBOARD, null, "Overview"), arrow(" "),
                tab(Page.LIBRARY, "1", "Ingest"), arrow("→"),
                tab(Page.DIAGNOSE, "2", "Diagnose"), arrow("→"),
                tab(Page.RESTORE, "3a", "Restore"), Ui.label("or", "chain-or"),
                tab(Page.ATTACK, "3b", "Poison"), arrow("→"),
                tab(Page.AUDIT, "4", "Audit"), sep(),
                tab(Page.SEARCH, null, "Visual search"));
        chain.getStyleClass().add("chain");

        boolean ok = ctx.wb().workerAvailable();
        javafx.scene.layout.Region dot = new javafx.scene.layout.Region();
        dot.getStyleClass().addAll("worker-dot", ok ? "worker-ok" : "worker-bad");
        Label worker = Ui.label(ok ? "yolov8n · worker ready" : "worker missing", "worker-state");
        Ui.tooltip(worker, ok ? "python_code/.venv found; detection and attacks run through worker.py"
                : "Python environment not found: see Settings");
        HBox bar = new HBox(brand, chain, Ui.spacer(), Ui.row(7, dot, worker), sep(), tab(Page.SETTINGS, null, "Settings"));
        bar.getStyleClass().add("topbar");
        bar.setAlignment(Pos.CENTER_LEFT);
        return bar;
    }

    private Node arrow(String glyph) {
        return Ui.label(glyph, "chain-arrow");
    }

    private Node sep() {
        javafx.scene.layout.Region r = new javafx.scene.layout.Region();
        r.getStyleClass().add("step-sep");
        HBox.setMargin(r, new javafx.geometry.Insets(14, 10, 14, 10));
        return r;
    }

    private Button tab(Page page, String code, String text) {
        Button b = new Button(text);
        if (code != null) {
            b.setGraphic(Ui.label(code, "step-code"));
        }
        b.getStyleClass().setAll("step-tab");
        b.setMnemonicParsing(false);
        b.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        b.setOnAction(e -> ctx.navigate(page));
        navButtons.put(page, b);
        return b;
    }

    private Node statusBar() {
        Label status = new Label();
        status.textProperty().bind(ctx.statusProperty());
        Label db = new Label("db " + ctx.wb().paths().root().relativize(ctx.wb().paths().database()).toString()
                .replace('\\', '/'));
        HBox bar = new HBox(status, Ui.spacer(), db);
        bar.getStyleClass().add("statusbar");
        return bar;
    }

    private Node busyOverlay() {
        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setPrefSize(44, 44);
        Label title = Ui.label("", "busy-title");
        title.textProperty().bind(ctx.busyMessageProperty());
        title.setWrapText(true);
        VBox card = new VBox(spinner, title, Ui.wrapped(
                "Running locally. Detection takes a few seconds; an attack can take up to a minute.", "muted", "small"));
        card.getStyleClass().add("busy-card");
        card.setAlignment(Pos.CENTER);
        card.setMaxHeight(VBox.USE_PREF_SIZE);
        StackPane overlay = new StackPane(card);
        overlay.getStyleClass().add("busy-overlay");
        overlay.visibleProperty().bind(ctx.busyProperty());
        return overlay;
    }
}
