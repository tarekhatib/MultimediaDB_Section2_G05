package com.mdib.ui.views;

import com.mdib.database.DatabaseInitializer;
import com.mdib.service.Workbench.EnvironmentCheck;
import com.mdib.ui.AppContext;
import com.mdib.ui.Ui;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;

/** Environment status, storage locations and a short usage guide. */
public final class SettingsView implements View {

    private final AppContext ctx;
    private final VBox page;
    private final GridPane checks = new GridPane();
    private final GridPane storage = new GridPane();

    public SettingsView(AppContext ctx) {
        this.ctx = ctx;
        page = Ui.page(null, "Settings and help", "Environment status, where data is stored, and how to use the tool.");
        checks.setHgap(14);
        checks.setVgap(8);
        storage.setHgap(14);
        storage.setVgap(6);

        VBox env = Ui.card(Ui.label("Environment", "section-title"), checks,
                Ui.button("Re-check", "btn-secondary", this::refresh));
        VBox store = Ui.card(Ui.label("Storage", "section-title"), storage,
                Ui.wrapped("Image files live on disk; SQLite stores relative paths with forward slashes plus all metadata. "
                        + "Originals are copied into data/library and never modified; every attack or restoration output is "
                        + "a new file and a new record linked to its parent.", "muted", "small"));
        VBox help = Ui.card(Ui.label("How to use", "section-title"), Ui.wrapped(String.join("\n",
                "1. Image library → Import: images are copied, YOLOv8n runs and the HSV histogram is indexed.",
                "2. Diagnose: three signals (CBIR cluster vs detector, blur stability, high-frequency energy). Two or more "
                        + "fired signals flag the image as poisoned.",
                "3a. If poisoned → Restore: choose a pipeline (bilateral d9 is the default; median 5×5 is the conservative option), compare "
                        + "labels and SSIM before/after; the restored image and filter log are stored.",
                "3b. If clean → Poison: type a target label, search reference images by text, pick one as the target guide, run PGD "
                        + "(or FGSM) with ε in 2–8/255.",
                "4. Audit log and Library: filter by status (clean / poisoned / restored / flagged), follow lineage, read "
                        + "attack and filter logs.",
                "Visual search: query by image (histogram intersection) or by detected label.",
                "",
                "Command line: java_code/mvnw -f java_code/pom.xml compile exec:java -Dexec.mainClass=com.mdib.app.Cli"),
                "small"));
        VBox about = Ui.card(Ui.label("About", "section-title"), Ui.wrapped(
                "MDIB Sentinel · MultimediaDB_Section2_G05 · Multimedia Database & Image Processing 2026/2027.\n"
                        + "Java core, SQLite, JavaFX and integration: Tarek. Python worker, YOLOv8n and attacks: Ayoub. "
                        + "OpenCV CBIR and restoration: Shokor.\n"
                        + "For controlled academic research on the team's own images only.", "small"));
        HBox top = new HBox(18, env, store);
        HBox.setHgrow(env, Priority.ALWAYS);
        HBox.setHgrow(store, Priority.ALWAYS);
        page.getChildren().addAll(top, help, about);
    }

    @Override
    public Node root() {
        return Ui.scroll(page);
    }

    @Override
    public void refresh() {
        ctx.load(() -> ctx.wb().environment(), list -> render(list));
    }

    private void render(List<EnvironmentCheck> list) {
        checks.getChildren().clear();
        int row = 0;
        for (EnvironmentCheck c : list) {
            Label mark = Ui.label(c.ok() ? "✓" : "✗", c.ok() ? "check-ok" : "check-bad");
            String text = c.detail() == null ? "" : c.detail();
            var paths = ctx.wb().paths();
            String full = text;
            if (text.equals(paths.root().toString())) {
                java.nio.file.Path name = paths.root().getFileName();
                text = "…/" + (name == null ? text : name.toString()) + "  (full path under Storage)";
            } else if (text.startsWith(paths.root().toString())) {
                text = paths.relativize(java.nio.file.Path.of(text));
            }
            Label detail = Ui.wrapped(text, "muted", "small");
            Ui.tooltip(detail, full);
            detail.setMinWidth(230);
            detail.setMaxWidth(420);
            Label name = Ui.label(c.name(), "metric-value");
            name.setMinWidth(Label.USE_PREF_SIZE);
            checks.addRow(row++, mark, name, detail);
        }
        var p = ctx.wb().paths();
        storage.getChildren().clear();
        String[][] rows = {
                {"Project root", p.root().toString()},
                {"Database", p.relativize(p.database())},
                {"Schema version", String.valueOf(DatabaseInitializer.SCHEMA_VERSION)},
                {"Imported originals", p.relativize(p.libraryDir()) + "/"},
                {"Attack outputs", p.relativize(p.attacksDir()) + "/"},
                {"Restored images", p.relativize(p.restoredDir()) + "/"},
                {"Diagnosis scratch", p.relativize(p.workDir()) + "/"},
        };
        for (int i = 0; i < rows.length; i++) {
            Label v = Ui.wrapped(rows[i][1], "mono");
            v.setMaxWidth(380);
            storage.addRow(i, Ui.label(rows[i][0], "metric-name"), v);
        }
    }
}
