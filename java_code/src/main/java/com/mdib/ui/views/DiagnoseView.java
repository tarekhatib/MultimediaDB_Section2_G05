package com.mdib.ui.views;

import com.mdib.database.DiagnosisRepository.DiagnosisRecord;
import com.mdib.diagnosis.DiagnosisRule.Thresholds;
import com.mdib.diagnosis.DiagnosisService.Diagnosis;
import com.mdib.diagnosis.Signal;
import com.mdib.service.RetrievalService.Hit;
import com.mdib.ui.AppContext;
import com.mdib.ui.AppContext.Page;
import com.mdib.ui.ImagePicker;
import com.mdib.ui.ImagePreview;
import com.mdib.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.Locale;

/** Step 2 (Diagnose): runs the three-signal rule and explains the decision. */
public final class DiagnoseView implements View {

    private final AppContext ctx;
    private final VBox page;
    private final ImagePicker picker;
    private final ImagePreview preview = new ImagePreview(360, 280);
    private final VBox result = new VBox(14);

    public DiagnoseView(AppContext ctx) {
        this.ctx = ctx;
        page = Ui.page("Step 2", "Diagnose", "Decide whether an image is adversarially poisoned by combining three documented signals.");
        picker = new ImagePicker(ctx);
        picker.setOnAction(e -> {
            Long id = picker.selectedId();
            if (id != null && !id.equals(ctx.selectedImage())) {
                ctx.select(id);
            }
            showSelected();
        });

        HBox toolbar = Ui.row(10, Ui.label("Image", "metric-name"), picker,
                Ui.button("Run diagnosis", "btn-primary", this::runDiagnosis));

        VBox left = new VBox(14, Ui.card(preview), ruleCard());
        left.setMinWidth(400);
        left.setMaxWidth(400);
        HBox body = new HBox(18, left, result);
        HBox.setHgrow(result, Priority.ALWAYS);
        page.getChildren().addAll(toolbar, body);
    }

    @Override
    public Node root() {
        return Ui.scroll(page);
    }

    @Override
    public void refresh() {
        ctx.load(() -> ctx.wb().images.findSummaries(), rows -> {
            picker.setImages(rows, ctx.selectedImage());
            if (picker.getValue() == null && !rows.isEmpty()) {
                picker.getSelectionModel().selectFirst();
            }
            showSelected();
        });
    }

    private void showSelected() {
        Long id = picker.selectedId();
        if (id == null) {
            preview.clear();
            result.getChildren().setAll(Ui.card(Ui.emptyState("◉", "No image to diagnose",
                    "Import images in the library first.", null)));
            return;
        }
        ctx.load(() -> new Object[] {ctx.wb().detections.findByImage(id), ctx.wb().diagnosis.latest(id).orElse(null)},
                data -> {
                    @SuppressWarnings("unchecked")
                    var dets = (java.util.List<com.mdib.database.DetectionRepository.DetectionRecord>) data[0];
                    preview.show(ctx.wb().paths().resolve(picker.getValue().image().filePath()), dets);
                    preview.setCaption("#" + id + " · " + picker.getValue().image().imageType());
                    if (data[1] == null) {
                        result.getChildren().setAll(Ui.card(Ui.emptyState("◉", "Not diagnosed yet",
                                "Run the diagnosis to measure the three signals for this image.",
                                Ui.button("Run diagnosis", "btn-primary", this::runDiagnosis))));
                    } else {
                        render((Diagnosis) data[1]);
                    }
                });
    }

    private void runDiagnosis() {
        Long id = picker.selectedId();
        if (id == null) {
            return;
        }
        ctx.run("Diagnosing #" + id + " (CBIR neighbours, blur re-detection, HF energy)",
                () -> ctx.wb().diagnosis.diagnose(id), d -> {
                    ctx.dataChanged();
                    render(d);
                });
    }

    private void render(Diagnosis d) {
        DiagnosisRecord r = d.record();
        String kind = r.decision();
        String headline = switch (kind) {
            case "poisoned" -> "Poisoned — adversarial anomaly";
            case "suspicious" -> "Suspicious — one signal fired";
            default -> "Clean — no evidence of poisoning";
        };
        VBox banner = new VBox(4, Ui.label(headline, "banner-title"),
                Ui.wrapped(r.reason(), "hero-text"),
                Ui.label(String.format(Locale.ROOT, "Detector label: %s · Visual cluster label: %s · %s",
                        r.detectorLabel(), r.clusterLabel() == null ? "none (no similar clean image)" : r.clusterLabel(),
                        r.createdAt()), "small"));
        banner.getStyleClass().addAll("banner", "banner-" + kind);

        ProgressBar score = new ProgressBar(r.score());
        score.setMaxWidth(Double.MAX_VALUE);
        score.getStyleClass().add("score-bar-" + kind);
        HBox.setHgrow(score, Priority.ALWAYS);
        HBox scoreRow = Ui.row(12, Ui.label("Evidence score", "metric-name"), score,
                Ui.label(Ui.fmt(r.score(), 2), "metric-value"));

        VBox signals = new VBox(10, Ui.label("Signals", "section-title"));
        for (Signal s : d.signals()) {
            signals.getChildren().add(signalCard(s));
        }

        Node next;
        if ("poisoned".equals(kind) || "suspicious".equals(kind)) {
            next = Ui.card(Ui.label("Next step", "section-title"),
                    Ui.wrapped("The image looks poisoned. Run the Part 2 pipeline to de-poison it; the restored image is "
                            + "stored as a child of this one and the filter log is saved.", "muted"),
                    Ui.button("Restore this image →", "btn-danger", () -> ctx.open(r.imageId(), Page.RESTORE)));
        } else {
            next = Ui.card(Ui.label("Next step", "section-title"),
                    Ui.wrapped("The image looks clean. You can poison it with a targeted attack: type a target label, "
                            + "pick a reference image found by text search, then run the attack.", "muted"),
                    Ui.button("Poison this image →", "btn-primary", () -> ctx.open(r.imageId(), Page.ATTACK)));
        }

        VBox out = new VBox(14, banner, Ui.card(scoreRow), signals);
        if (!d.neighbours().isEmpty()) {
            out.getChildren().add(neighbours(d));
        }
        out.getChildren().add(next);
        result.getChildren().setAll(out);
    }

    private Node signalCard(Signal s) {
        String cls = s.fired() == null ? "signal-na" : s.fired() ? "signal-fired" : "signal-ok";
        Label state = s.fired() == null ? Ui.badge("not measurable", "neutral")
                : s.fired() ? Ui.badge("fired", "poisoned") : Ui.badge("consistent with clean", "clean");
        String value = Double.isNaN(s.value()) ? "" : "value " + Ui.fmt(s.value(), 3)
                + (Double.isNaN(s.threshold()) ? "" : " · threshold " + Ui.fmt(s.threshold(), 3));
        VBox card = new VBox(5, Ui.row(8, Ui.label(s.title(), "metric-value"), state, Ui.spacer(),
                Ui.label("weight " + Ui.fmt(s.weight(), 2), "muted", "small")),
                Ui.wrapped(s.detail().replaceAll(" \\[after_label=.*]$", ""), "small"),
                Ui.label(value, "muted", "mono"));
        card.getStyleClass().addAll("signal-card", cls);
        return card;
    }

    private Node neighbours(Diagnosis d) {
        FlowPane flow = new FlowPane(10, 10);
        for (Hit h : d.neighbours().stream().limit(6).toList()) {
            VBox c = new VBox(4, Ui.thumbTile(ctx.wb().paths().resolve(h.image().image().filePath()), 96),
                    Ui.label("#" + h.image().id() + " " + (h.image().topLabel() == null ? "?" : h.image().topLabel()), "small", "card-label"),
                    Ui.label(String.format(Locale.ROOT, "∩ %.3f", h.similarity()), "mono"),
                    Ui.statusBadge(h.image().status()));
            c.getStyleClass().add("image-card");
            c.setOnMouseClicked(e -> ctx.open(h.image().id(), Page.LIBRARY));
            flow.getChildren().add(c);
        }
        return Ui.card(Ui.label("Nearest images in the CBIR index", "section-title"),
                Ui.wrapped("HSV 8×4×4 histogram intersection. Only clean neighbours with intersection ≥ "
                        + Ui.fmt(ctx.wb().diagnosis.thresholds().clusterMinSimilarity(), 2) + " vote for the cluster label.",
                        "muted", "small"), flow);
    }

    private Node ruleCard() {
        Thresholds t = ctx.wb().diagnosis.thresholds();
        VBox box = new VBox(6, Ui.label("Decision rule", "section-title"),
                Ui.wrapped(String.format(Locale.ROOT,
                        "S1 · CBIR cluster vs detector: clean neighbours with intersection ≥ %.2f vote (similarity-"
                                + "weighted) for a label; fires if it differs from YOLO's top label.%n%n"
                                + "S2 · Blur stability: resize to 640×640, %d×%d Gaussian blur, re-detect; fires if the "
                                + "top label changes.%n%n"
                                + "S3 · High-frequency energy: median-residual energy ÷ that of a clean near-duplicate "
                                + "(∩ ≥ %.2f); fires at ≥ %.3f.%n%n"
                                + "Poisoned if ≥ 2 signals fire, suspicious if 1, clean if 0. Score = sum of weights of "
                                + "fired signals (%.2f / %.2f / %.2f).",
                        t.clusterMinSimilarity(), t.blurKernel(), t.blurKernel(), t.nearDuplicateSimilarity(), t.hfRatio(),
                        t.weightCluster(), t.weightBlur(), t.weightHf()), "small"));
        box.getStyleClass().add("rule-box");
        return box;
    }
}
