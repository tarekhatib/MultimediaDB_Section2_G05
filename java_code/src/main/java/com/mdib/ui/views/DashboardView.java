package com.mdib.ui.views;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mdib.database.AttackRepository.AttackRecord;
import com.mdib.database.ImageRepository.ImageSummary;
import com.mdib.service.Workbench.Stats;
import com.mdib.ui.AppContext;
import com.mdib.ui.AppContext.Page;
import com.mdib.ui.ImportActions;
import com.mdib.ui.Ui;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;

/** Overview: what is on record, the procedure in order, and the latest items. */
public final class DashboardView implements View {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final AppContext ctx;
    private final VBox page;
    private final HBox ledger = new HBox();
    private final VBox recentBox = new VBox(10);
    private final VBox compareBox = new VBox(10);

    public DashboardView(AppContext ctx) {
        this.ctx = ctx;
        page = Ui.page(null, "Overview",
                "Detect, poison, diagnose and restore images; every version, detection, attack and filter chain is kept in SQLite with its lineage.");
        ledger.getStyleClass().add("ledger");
        HBox actions = Ui.row(10,
                Ui.button("Import images…", "btn-primary", () -> ImportActions.chooseAndImport(ctx)),
                Ui.button("Open the library", "btn-secondary", () -> ctx.navigate(Page.LIBRARY)));
        page.getChildren().addAll(actions, ledger, compareBox, procedure(), recentBox);
    }

    @Override
    public Node root() {
        return Ui.scroll(page);
    }

    @Override
    public void refresh() {
        ctx.load(() -> new Object[] {ctx.wb().stats(), ctx.wb().images.findSummaries(), ctx.wb().attacks.findAll()}, data -> {
            Stats s = (Stats) data[0];
            @SuppressWarnings("unchecked")
            List<ImageSummary> all = (List<ImageSummary>) data[1];
            ledger.getChildren().setAll(
                    figure("Images on record", s.images(), s.originals() + " originals, " + (s.images() - s.originals()) + " derived"),
                    figure("Detections", s.detections(), "YOLOv8n objects stored"),
                    figure("Diagnoses", s.diagnoses(), s.flagged() + " currently flagged poisoned"),
                    figure("Attacks", s.attacks(), "targeted PGD / FGSM runs"),
                    figure("Restorations", s.filterRuns(), s.recovered() + " recovered the original label"),
                    figure("Descriptors", s.descriptors(), "HSV 8×4×4 histograms"));
            renderRecent(all);
            @SuppressWarnings("unchecked")
            List<AttackRecord> attacks = (List<AttackRecord>) data[2];
            renderCompare(attacks.isEmpty() ? null : attacks.get(0));
        });
    }

    private Node figure(String label, int value, String note) {
        Label v = Ui.label(String.valueOf(value), "ledger-value");
        if (label.equals("Attacks") || label.equals("Diagnoses")) {
            v.getStyleClass().add("ledger-value-hot");
        }
        VBox cell = new VBox(v, Ui.label(label, "ledger-label"),
                Ui.label(note, "ledger-note"));
        cell.getStyleClass().add("ledger-cell");
        cell.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(cell, Priority.ALWAYS);
        return cell;
    }

    /** The project's core view: clean vs adversarial vs amplified pixel difference for the latest attack. */
    private void renderCompare(AttackRecord a) {
        compareBox.getChildren().clear();
        compareBox.getStyleClass().setAll("card");
        compareBox.getChildren().add(Ui.label("Latest attack", "section-title"));
        if (a == null) {
            compareBox.getChildren().add(Ui.wrapped("No attack yet. Poison a clean image (step 3b) to see the clean, "
                    + "poisoned and difference images side by side here.", "muted"));
            return;
        }
        JsonNode p;
        try {
            p = JSON.readTree(a.parametersJson());
        } catch (Exception e) {
            return;
        }
        var paths = ctx.wb().paths();
        JsonNode imgs = p.path("images");
        HBox triplet = new HBox(12,
                frame("clean 640²", paths.resolve(imgs.path("clean").asText())),
                frame("poisoned #" + a.outputImageId(), paths.resolve(imgs.path("poisoned").asText())),
                frame("|difference| × 20", paths.resolve(imgs.path("difference").asText())));
        String from = p.path("original_label").asText("?");
        Label headline = Ui.label(from + "  →  " + a.targetLabel(), "metric-chip-value");
        headline.setStyle("-fx-font-size: 18px;");
        VBox facts = new VBox(10, headline,
                Ui.wrapped((p.path("attack_success").asBoolean() ? "Succeeded: " : "Did not reach the target: ")
                        + "the detector's top label on the saved PNG is '" + topAfter(p) + "'.", "muted", "small"),
                Ui.row(8, chip(Ui.fmt(a.epsilon(), 0) + "/255", "ε (L∞)"),
                        chip(p.path("method").asText("pgd").toUpperCase(java.util.Locale.ROOT), "method"),
                        chip(String.valueOf(p.path("steps").asInt()), "steps")),
                Ui.row(8, chip(Ui.fmt(p.path("psnr").asDouble(), 2) + " dB", "PSNR"),
                        chip(Ui.fmt(p.path("ssim").asDouble(), 4), "SSIM"),
                        chip(String.valueOf(p.path("linf").asInt(-1)), "max |Δ|")),
                Ui.button("Open the poisoned image →", "btn-link", () -> ctx.open(a.outputImageId(), Page.LIBRARY)));
        facts.setMinWidth(300);
        compareBox.getChildren().add(Ui.row(22, triplet, facts));
    }

    private static String topAfter(JsonNode p) {
        String best = "(none)";
        double conf = -1;
        for (JsonNode d : p.path("detections_after")) {
            if (d.path("confidence").asDouble() > conf) {
                conf = d.path("confidence").asDouble();
                best = d.path("label").asText() + " " + Ui.fmt(conf, 2);
            }
        }
        return best;
    }

    private Node frame(String caption, java.nio.file.Path file) {
        javafx.scene.image.ImageView iv = new javafx.scene.image.ImageView(Ui.thumbnail(file, 240));
        iv.setFitWidth(240);
        iv.setFitHeight(240);
        iv.setPreserveRatio(true);
        javafx.scene.layout.StackPane box = new javafx.scene.layout.StackPane(iv);
        box.getStyleClass().add("preview-frame");
        return new VBox(5, Ui.label(caption, "compare-title"), box);
    }

    private static Node chip(String value, String label) {
        VBox c = new VBox(Ui.label(value, "metric-chip-value"), Ui.label(label, "metric-chip-label"));
        c.getStyleClass().add("metric-chip");
        return c;
    }

    private Node procedure() {
        Object[][] steps = {
                {"1", "Ingest", "Copy images into the library, run the detector and index the colour histogram.", "Open library", Page.LIBRARY},
                {"2", "Diagnose", "Compare the CBIR cluster, blur stability and high-frequency energy; two signals flag poisoning.", "Diagnose", Page.DIAGNOSE},
                {"3a", "Restore", "If poisoned: run a filter chain and check that the original label comes back.", "Restore", Page.RESTORE},
                {"3b", "Poison", "If clean: choose a target label and a reference image, then run a bounded attack.", "Poison", Page.ATTACK},
                {"4", "Audit", "Read every attack, filter chain and diagnosis with its parameters.", "Audit log", Page.AUDIT},
                {"—", "Retrieve", "Query by example image (histogram intersection) or by detected label.", "Visual search", Page.SEARCH},
        };
        VBox list = new VBox();
        list.getStyleClass().add("card");
        list.getChildren().add(Ui.label("Procedure", "section-title"));
        for (Object[] s : steps) {
            Label desc = Ui.wrapped((String) s[2], "muted");
            HBox.setHgrow(desc, Priority.ALWAYS);
            Page target = (Page) s[4];
            HBox row = new HBox(Ui.label((String) s[0], "proc-code"), Ui.label((String) s[1], "proc-name"), desc,
                    Ui.button((String) s[3] + " →", "btn-link", () -> ctx.navigate(target)));
            row.getStyleClass().add("proc-row");
            list.getChildren().add(row);
        }
        return list;
    }

    private void renderRecent(List<ImageSummary> all) {
        recentBox.getChildren().clear();
        recentBox.getStyleClass().setAll("card");
        recentBox.getChildren().add(Ui.label("Latest records", "section-title"));
        if (all.isEmpty()) {
            recentBox.getChildren().add(Ui.emptyState("", "The library is empty",
                    "Import a few photos (car, bus, dog…) to build the CBIR index. The repository's images/ folder has examples.",
                    Ui.button("Import images…", "btn-primary", () -> ImportActions.chooseAndImport(ctx))));
            return;
        }
        FlowPane flow = new FlowPane(10, 10);
        for (ImageSummary s : all.stream().sorted((a, b) -> Long.compare(b.id(), a.id())).limit(12).toList()) {
            VBox card = new VBox(5, Ui.thumbTile(ctx.wb().paths().resolve(s.image().filePath()), 140),
                    Ui.label(Ui.imageTitle(s), "card-label"), Ui.tags(s));
            card.getStyleClass().add("image-card");
            card.setOnMouseClicked(e -> ctx.open(s.id(), Page.LIBRARY));
            flow.getChildren().add(card);
        }
        recentBox.getChildren().add(flow);
    }
}
