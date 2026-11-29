package com.mdib.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mdib.database.AttackRepository.AttackRecord;
import com.mdib.database.DescriptorRepository.DescriptorRecord;
import com.mdib.database.DetectionRepository.DetectionRecord;
import com.mdib.database.DiagnosisRepository.DiagnosisRecord;
import com.mdib.database.FilterRunRepository.FilterRunRecord;
import com.mdib.database.FilterRunRepository.OperationRecord;
import com.mdib.database.ImageRepository.ImageRecord;
import com.mdib.database.ImageRepository.ImageSummary;
import com.mdib.ui.AppContext.Page;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Everything stored about one image, with the actions that continue the workflow from it. */
public final class ImageDetailPane extends VBox {

    private static final ObjectMapper JSON = new ObjectMapper();

    private record Details(ImageSummary summary, List<DetectionRecord> detections, List<ImageRecord> tree,
                           Map<Long, ImageSummary> summaries, List<AttackRecord> attacks,
                           List<FilterRunRecord> runs, Map<Long, List<OperationRecord>> ops,
                           DiagnosisRecord diagnosis, List<DescriptorRecord> descriptors) {
    }

    private final AppContext ctx;
    private final ImagePreview preview = new ImagePreview(420, 300);

    public ImageDetailPane(AppContext ctx) {
        this.ctx = ctx;
        setSpacing(14);
        setPrefWidth(470);
        setMinWidth(440);
        showEmpty();
    }

    public void showEmpty() {
        getChildren().setAll(Ui.card(Ui.emptyState("◳", "No image selected",
                "Select an image to see its detections, diagnosis, lineage and logs.", null)));
    }

    public void show(long imageId) {
        ctx.load(() -> load(imageId), this::render);
    }

    private Details load(long id) throws Exception {
        var wb = ctx.wb();
        ImageSummary s = wb.images.findSummary(id).orElseThrow();
        List<ImageRecord> tree = wb.images.findDescendants(wb.images.findRootId(id));
        Map<Long, ImageSummary> summaries = new HashMap<>();
        for (ImageRecord r : tree) {
            wb.images.findSummary(r.id()).ifPresent(x -> summaries.put(r.id(), x));
        }
        List<FilterRunRecord> runs = wb.filterRuns.findInvolving(id);
        Map<Long, List<OperationRecord>> ops = new HashMap<>();
        for (FilterRunRecord r : runs) {
            ops.put(r.id(), wb.filterRuns.findOperations(r.id()));
        }
        return new Details(s, wb.detections.findByImage(id), tree, summaries, wb.attacks.findInvolving(id), runs, ops,
                wb.diagnoses.findLatest(id).orElse(null), wb.descriptors.findByImage(id));
    }

    private void render(Details d) {
        ImageSummary s = d.summary();
        ImageRecord img = s.image();
        preview.show(ctx.wb().paths().resolve(img.filePath()), d.detections());

        Label title = Ui.label(Ui.imageTitle(s), "section-title");
        HBox badges = Ui.row(6, Ui.tags(s), Ui.decisionBadge(s.lastDecision()));

        FlowPane actions = new FlowPane(8, 8,
                Ui.button("Diagnose", "btn-primary", () -> ctx.open(img.id(), Page.DIAGNOSE)),
                Ui.button("Poison…", "btn-secondary", () -> ctx.open(img.id(), Page.ATTACK)),
                Ui.button("Restore…", "btn-secondary", () -> ctx.open(img.id(), Page.RESTORE)),
                Ui.button("Find similar", "btn-secondary", () -> ctx.open(img.id(), Page.SEARCH)),
                Ui.button("Re-run detection", "btn-secondary", () -> ctx.run("Running YOLOv8n on #" + img.id(),
                        () -> ctx.wb().library.detect(img.id()), n -> ctx.dataChanged())));

        VBox head = Ui.card(title, badges, preview, actions);

        VBox meta = Ui.card(Ui.label("Record", "section-title"), Ui.metrics(new String[][] {
                {"Image id", "#" + img.id()},
                {"Type", img.imageType()},
                {"Parent", img.parentId() == null ? "— (root original)" : "#" + img.parentId()},
                {"Source name", nz(img.sourceName())},
                {"Stored file", img.filePath()},
                {"SHA-256", img.checksum() == null ? "—" : img.checksum().substring(0, 16) + "…"},
                {"Created", img.createdAt() + " UTC"},
        }));

        VBox dets = Ui.card(Ui.label("Detections (YOLOv8n)", "section-title"));
        if (d.detections().isEmpty()) {
            dets.getChildren().add(Ui.label("Detector has not run on this image.", "muted"));
        } else {
            for (DetectionRecord r : d.detections()) {
                if (r.isEmptyRun()) {
                    dets.getChildren().add(Ui.label("The detector found no object above 0.25 confidence.", "muted"));
                    continue;
                }
                dets.getChildren().add(Ui.row(10, Ui.label(r.label(), "metric-value"), Ui.spacer(),
                        Ui.label(String.format(Locale.ROOT, "%.4f", r.confidence()), "mono"),
                        Ui.label(r.bboxJson() == null ? "" : r.bboxJson(), "muted", "mono")));
            }
        }

        VBox diag = Ui.card(Ui.label("Latest diagnosis", "section-title"));
        if (d.diagnosis() == null) {
            diag.getChildren().addAll(Ui.label("Not diagnosed yet.", "muted"),
                    Ui.button("Run diagnosis", "btn-link", () -> ctx.open(img.id(), Page.DIAGNOSE)));
        } else {
            DiagnosisRecord g = d.diagnosis();
            diag.getChildren().addAll(Ui.row(8, Ui.decisionBadge(g.decision()),
                            Ui.label("score " + Ui.fmt(g.score(), 2), "muted"), Ui.label(g.createdAt(), "muted", "small")),
                    Ui.wrapped(g.reason(), "small"));
        }

        VBox lineage = Ui.card(Ui.label("Lineage", "section-title"),
                Ui.wrapped("original → 640×640 clean copy → poisoned → restored. Double-click a version to open it.",
                        "muted", "small"), lineageTree(d, img.id()));

        VBox logs = Ui.card(Ui.label("Attack & filter logs", "section-title"));
        if (d.attacks().isEmpty() && d.runs().isEmpty()) {
            logs.getChildren().add(Ui.label("No attack or restoration involves this image.", "muted"));
        }
        for (AttackRecord a : d.attacks()) {
            logs.getChildren().add(attackLog(a, img.id()));
        }
        for (FilterRunRecord r : d.runs()) {
            logs.getChildren().add(filterLog(r, d.ops().get(r.id()), img.id()));
        }

        VBox desc = Ui.card(Ui.label("CBIR descriptor", "section-title"));
        if (d.descriptors().isEmpty()) {
            desc.getChildren().add(Ui.label("Not indexed.", "muted"));
        }
        for (DescriptorRecord r : d.descriptors()) {
            int n = r.featureVector().split(",").length;
            desc.getChildren().addAll(Ui.label(r.descriptorType() + " · " + n + " bins · L1-normalised", "metric-value"),
                    Ui.wrapped(r.configurationJson(), "muted", "mono"));
        }

        getChildren().setAll(head, diag, dets, lineage, logs, meta, desc);
    }

    private Node lineageTree(Details d, long current) {
        Map<Long, TreeItem<ImageRecord>> items = new HashMap<>();
        TreeItem<ImageRecord> root = null;
        for (ImageRecord r : d.tree()) {
            TreeItem<ImageRecord> item = new TreeItem<>(r);
            item.setExpanded(true);
            items.put(r.id(), item);
            if (r.parentId() == null || !items.containsKey(r.parentId())) {
                root = item;
            } else {
                items.get(r.parentId()).getChildren().add(item);
            }
        }
        TreeView<ImageRecord> tree = new TreeView<>(root);
        tree.setPrefHeight(Math.min(220, 38 + d.tree().size() * 34));
        tree.setCellFactory(tv -> new javafx.scene.control.TreeCell<>() {
            @Override
            protected void updateItem(ImageRecord r, boolean empty) {
                super.updateItem(r, empty);
                if (empty || r == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                ImageSummary s = d.summaries().get(r.id());
                String lbl = s == null || s.topLabel() == null ? "?" : s.topLabel();
                HBox box = Ui.row(6, Ui.typeBadge(r.imageType()),
                        Ui.label("#" + r.id() + " " + lbl, r.id() == current ? "metric-value" : "card-label"));
                if (s != null && !"clean".equals(s.status()) && !r.imageType().equals(s.status())) {
                    box.getChildren().add(Ui.statusBadge(s.status()));
                }
                setGraphic(box);
                setText(null);
                setOnMouseClicked(e -> {
                    if (e.getClickCount() == 2) {
                        ctx.select(r.id());
                    }
                });
            }
        });
        if (items.containsKey(current)) {
            tree.getSelectionModel().select(items.get(current));
        }
        return tree;
    }

    private Node attackLog(AttackRecord a, long current) {
        JsonNode p = parse(a.parametersJson());
        String role = a.outputImageId() == current ? "produced this image"
                : a.sourceImageId() == current ? "used this image as source" : "used this image as reference";
        VBox box = new VBox(4,
                Ui.row(8, Ui.badge("attack #" + a.id(), "poisoned"), Ui.label(role, "muted", "small"), Ui.spacer(),
                        Ui.label(a.createdAt(), "muted", "small")),
                Ui.label(String.format(Locale.ROOT, "%s · %s → '%s' · ε=%.0f/255 · steps %d · seed %s",
                        a.attackType(), p.path("original_label").asText("?"), a.targetLabel(), a.epsilon(),
                        p.path("steps").asInt(), a.seed()), "card-label"),
                Ui.label(String.format(Locale.ROOT, "success %s · PSNR %.2f dB · SSIM %.4f · L∞ %d · source #%d → output #%d%s",
                        p.path("attack_success").asBoolean() ? "yes" : "NO", p.path("psnr").asDouble(),
                        p.path("ssim").asDouble(), p.path("linf").asInt(), a.sourceImageId(), a.outputImageId(),
                        a.referenceImageId() == null ? "" : " · reference #" + a.referenceImageId()), "muted", "small"));
        box.setStyle("-fx-padding: 6 0 6 0; -fx-border-color: transparent transparent #f1f5f9 transparent;");
        return box;
    }

    private Node filterLog(FilterRunRecord r, List<OperationRecord> ops, long current) {
        JsonNode m = parse(r.metricsJson());
        String role = r.outputImageId() != null && r.outputImageId() == current ? "produced this image" : "restored this image";
        VBox box = new VBox(4,
                Ui.row(8, Ui.badge("filter run #" + r.id(), "restored"), Ui.label(role, "muted", "small"), Ui.spacer(),
                        Ui.label(r.createdAt(), "muted", "small")),
                Ui.label(String.format(Locale.ROOT, "%s: '%s' → '%s' (%.3f) · %s", m.path("pipeline").asText(),
                        m.path("label_before").asText(), r.recoveredLabel(), m.path("confidence_after").asDouble(),
                        r.recoverySuccess() ? "RECOVERED" : "not recovered"), "card-label"),
                Ui.label(m.has("ssim_to_clean") ? String.format(Locale.ROOT, "SSIM to clean %.4f · PSNR %.2f dB",
                        m.path("ssim_to_clean").asDouble(), m.path("psnr_to_clean").asDouble()) : "no clean reference",
                        "muted", "small"));
        List<String> steps = new ArrayList<>();
        for (OperationRecord o : ops) {
            steps.add(o.sequenceNumber() + ". " + o.name() + " " + o.parametersJson());
        }
        box.getChildren().add(Ui.wrapped(String.join("   ", steps), "mono"));
        box.setStyle("-fx-padding: 6 0 6 0; -fx-border-color: transparent transparent #f1f5f9 transparent;");
        return box;
    }

    static JsonNode parse(String json) {
        try {
            return json == null ? JSON.createObjectNode() : JSON.readTree(json);
        } catch (Exception e) {
            return JSON.createObjectNode();
        }
    }

    private static String nz(String s) {
        return s == null ? "—" : s;
    }
}
