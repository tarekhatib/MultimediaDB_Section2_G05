package com.mdib.ui.views;

import com.fasterxml.jackson.databind.JsonNode;
import com.mdib.database.DetectionRepository.DetectionRecord;
import com.mdib.database.ImageRepository.ImageSummary;
import com.mdib.service.AttackService.AttackOutcome;
import com.mdib.ui.AppContext;
import com.mdib.ui.AppContext.Page;
import com.mdib.ui.ImagePicker;
import com.mdib.ui.ImagePreview;
import com.mdib.ui.Ui;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** Step 3.b (Poison): target by text, reference by text search, bounded targeted attack. */
public final class AttackView implements View {

    private final AppContext ctx;
    private final VBox page;
    private final ImagePicker source;
    private final ImagePreview sourcePreview = new ImagePreview(300, 220);
    private final Label sourceNote = Ui.wrapped("", "small");
    private final ComboBox<String> target = new ComboBox<>();
    private final FlowPane references = new FlowPane(10, 10);
    private final Label referenceNote = Ui.wrapped("Type a target and search to list reference images that contain it.", "muted", "small");
    private final RadioButton pgd = new RadioButton("PGD (iterative, recommended)");
    private final RadioButton fgsm = new RadioButton("FGSM (one step)");
    private final Slider epsilon = new Slider(1, 16, 4);
    private final Label epsilonLabel = Ui.label("", "metric-value");
    private final Spinner<Integer> steps = new Spinner<>(1, 500, 50, 10);
    private final Spinner<Integer> seed = new Spinner<>(0, 99999, 0, 1);
    private final Spinner<Double> threshold = new Spinner<>(0.05, 0.95, 0.5, 0.05);
    private final VBox result = new VBox(14);
    private Long referenceId;

    public AttackView(AppContext ctx) {
        this.ctx = ctx;
        page = Ui.page("Step 3b", "Poison",
                "Specify the false label you want, select a reference image of that object, and run a bounded attack.");

        source = new ImagePicker(ctx);
        source.setFilter(s -> !"poisoned".equals(s.image().imageType()));
        source.setOnAction(e -> showSource());

        target.setEditable(true);
        target.setPromptText("Target label, e.g. potted plant");
        target.setPrefWidth(260);
        target.setVisibleRowCount(12);

        ToggleGroup methods = new ToggleGroup();
        pgd.setToggleGroup(methods);
        fgsm.setToggleGroup(methods);
        pgd.setSelected(true);
        fgsm.selectedProperty().addListener((o, a, b) -> steps.setDisable(b));
        epsilon.setMajorTickUnit(1);
        epsilon.setMinorTickCount(0);
        epsilon.setSnapToTicks(true);
        epsilon.setShowTickMarks(true);
        epsilon.setPrefWidth(260);
        epsilon.valueProperty().addListener((o, a, b) -> updateEpsilonLabel());
        updateEpsilonLabel();
        steps.setEditable(true);
        seed.setEditable(true);
        threshold.setEditable(true);
        for (Spinner<?> s : List.of(steps, seed, threshold)) {
            s.setPrefWidth(110);
        }

        VBox sourceCard = Ui.card(Ui.label("1 · Source image", "section-title"), source, sourcePreview, sourceNote);
        sourceCard.setMinWidth(340);
        sourceCard.setMaxWidth(340);

        HBox targetRow = Ui.row(10, target, Ui.button("Search references", "btn-secondary", this::searchReferences));
        VBox targetCard = Ui.card(Ui.label("2 · Target and reference", "section-title"),
                Ui.wrapped("The target must be one of the detector's 80 COCO classes. References are clean library "
                        + "images whose detections contain the target (query-by-text).", "muted", "small"),
                targetRow, referenceNote, references);

        GridPane params = new GridPane();
        params.setHgap(14);
        params.setVgap(10);
        params.addRow(0, Ui.label("Method", "metric-name"), new VBox(6, pgd, fgsm));
        params.addRow(1, Ui.label("ε (L∞ bound)", "metric-name"), new VBox(4, epsilon, epsilonLabel));
        params.addRow(2, Ui.label("PGD steps", "metric-name"), steps);
        params.addRow(3, Ui.label("Seed", "metric-name"), seed);
        params.addRow(4, Ui.label("Success threshold", "metric-name"), threshold);
        VBox paramCard = Ui.card(Ui.label("3 · Attack parameters", "section-title"), params,
                Ui.wrapped("Success = the target is the top detection with confidence ≥ threshold when the saved PNG is "
                        + "re-detected. Pixels stay in [0,255], 8-bit.", "muted", "small"),
                Ui.button("Run attack", "btn-danger", this::runAttack));

        VBox middle = new VBox(14, targetCard, paramCard);
        HBox.setHgrow(middle, Priority.ALWAYS);
        HBox top = new HBox(18, sourceCard, middle);
        page.getChildren().addAll(top, result);
    }

    @Override
    public Node root() {
        return Ui.scroll(page);
    }

    @Override
    public void refresh() {
        ctx.load(() -> ctx.wb().images.findSummaries(), rows -> {
            source.setImages(rows, ctx.selectedImage());
            if (source.getValue() == null && !source.getItems().isEmpty()) {
                source.getSelectionModel().selectFirst();
            }
            showSource();
        });
        if (target.getItems().isEmpty() && ctx.wb().workerAvailable()) {
            ctx.load(() -> ctx.wb().labels(), labels -> target.setItems(FXCollections.observableArrayList(labels)));
        }
    }

    private void updateEpsilonLabel() {
        int e = (int) Math.round(epsilon.getValue());
        epsilonLabel.setText(String.format(Locale.ROOT, "ε = %d/255 = %.4f%s", e, e / 255.0,
                e >= 2 && e <= 8 ? "  (recommended range 2–8)" : "  (outside the recommended 2–8)"));
    }

    private void showSource() {
        ImageSummary s = source.getValue();
        if (s == null) {
            sourcePreview.clear();
            sourceNote.setText("Import a clean image first.");
            return;
        }
        if (!Long.valueOf(s.id()).equals(ctx.selectedImage())) {
            ctx.select(s.id());
        }
        ctx.load(() -> ctx.wb().detections.findByImage(s.id()), dets -> {
            sourcePreview.show(ctx.wb().paths().resolve(s.image().filePath()), dets);
            String decision = s.lastDecision();
            sourceNote.setText(decision == null
                    ? "Not diagnosed yet. The workflow attacks images diagnosed clean; diagnose first if unsure."
                    : "Latest diagnosis: " + decision + ". Detector label: " + s.topLabel() + ".");
        });
    }

    private void searchReferences() {
        String t = target.getEditor().getText() == null ? "" : target.getEditor().getText().trim();
        if (t.isEmpty()) {
            referenceNote.setText("Type a target label first.");
            return;
        }
        target.setValue(t);
        ctx.load(() -> ctx.wb().retrieval.queryByLabel(t, true), rows -> {
            references.getChildren().clear();
            referenceId = null;
            Long src = source.selectedId();
            List<ImageSummary> candidates = rows.stream().filter(r -> src == null || r.id() != src).toList();
            if (candidates.isEmpty()) {
                referenceNote.setText("No clean image in the library contains '" + t + "'. Import a photo of a " + t
                        + " to use as reference, or attack without one (label-only attack).");
                return;
            }
            referenceNote.setText(candidates.size() + " candidate reference" + (candidates.size() == 1 ? "" : "s")
                    + " for '" + t + "'. Click one to select it.");
            for (ImageSummary r : candidates) {
                VBox card = new VBox(4, Ui.thumbTile(ctx.wb().paths().resolve(r.image().filePath()), 92),
                        Ui.label("#" + r.id() + " " + r.topLabel(), "small", "card-label"));
                card.getStyleClass().add("image-card");
                card.setOnMouseClicked(e -> {
                    references.getChildren().forEach(n -> n.getStyleClass().remove("selected"));
                    card.getStyleClass().add("selected");
                    referenceId = r.id();
                    referenceNote.setText("Reference #" + r.id() + " selected; it guides the attack and is stored with the attack record.");
                });
                references.getChildren().add(card);
            }
        });
    }

    private void runAttack() {
        Long src = source.selectedId();
        String t = target.getEditor().getText() == null ? "" : target.getEditor().getText().trim();
        if (src == null || t.isEmpty()) {
            ctx.showError("Missing input", new Exception("Choose a source image and type a target label."));
            return;
        }
        if (!target.getItems().isEmpty() && target.getItems().stream().noneMatch(l -> l.equalsIgnoreCase(t))) {
            ctx.showError("Unknown target", new Exception("'" + t + "' is not one of the detector's labels."));
            return;
        }
        String method = fgsm.isSelected() ? "fgsm" : "pgd";
        int eps = (int) Math.round(epsilon.getValue());
        int st = fgsm.isSelected() ? 1 : steps.getValue();
        int sd = seed.getValue();
        double th = threshold.getValue();
        Long ref = referenceId;
        ctx.run(String.format(Locale.ROOT, "Running %s attack on #%d → '%s' (ε=%d/255)", method.toUpperCase(Locale.ROOT),
                src, t, eps), () -> ctx.wb().attack.attack(src, t, method, eps, st, sd, th, ref), o -> render(o, ref));
    }

    private void render(AttackOutcome o, Long ref) {
        ctx.dataChanged();
        ctx.load(() -> new Object[] {ctx.wb().detections.findByImage(o.cleanImageId()),
                ctx.wb().detections.findByImage(o.poisonedImageId()),
                ctx.wb().images.findById(o.cleanImageId()).orElseThrow(),
                ctx.wb().images.findById(o.poisonedImageId()).orElseThrow()}, data -> {
            @SuppressWarnings("unchecked")
            List<DetectionRecord> cleanDets = (List<DetectionRecord>) data[0];
            @SuppressWarnings("unchecked")
            List<DetectionRecord> poisDets = (List<DetectionRecord>) data[1];
            var cleanImg = (com.mdib.database.ImageRepository.ImageRecord) data[2];
            var poisImg = (com.mdib.database.ImageRepository.ImageRecord) data[3];
            JsonNode r = o.result();
            boolean ok = o.attackSucceeded();

            VBox banner = new VBox(4, Ui.label(ok ? "Attack succeeded" : "Attack did not reach the target", "banner-title"),
                    Ui.wrapped(ok ? String.format(Locale.ROOT, "The detector now reports '%s' as its top label. The poisoned "
                                    + "image is stored as #%d (child of the 640×640 clean copy #%d).", r.path("target_label").asText(),
                            o.poisonedImageId(), o.cleanImageId())
                            : "The poisoned image was still stored (#" + o.poisonedImageId() + ") so the failed run is auditable. "
                            + "Try PGD, a larger ε or more steps.", "hero-text"));
            banner.getStyleClass().addAll("banner", ok ? "banner-poisoned" : "banner-info");

            ImagePreview clean = new ImagePreview(300, 300);
            clean.setCaption("Clean 640×640 (#" + o.cleanImageId() + ")");
            clean.show(ctx.wb().paths().resolve(cleanImg.filePath()), cleanDets);
            ImagePreview pois = new ImagePreview(300, 300);
            pois.setCaption("Poisoned (#" + o.poisonedImageId() + ")");
            pois.show(ctx.wb().paths().resolve(poisImg.filePath()), poisDets);
            ImagePreview diff = new ImagePreview(300, 300);
            diff.setCaption("Difference × 20");
            diff.show(o.differenceImage(), List.of());
            HBox images = new HBox(16, clean, pois, diff);

            JsonNode top = topOf(r.path("detections_after"));
            JsonNode targetDet = labelOf(r.path("detections_after"), r.path("target_label").asText());
            JsonNode origDet = labelOf(r.path("detections_after"), r.path("original_label").asText());
            var table = Ui.metrics(new String[][] {
                    {"Original label (clean 640²)", r.path("original_label").asText() + "  "
                            + (cleanDets.isEmpty() ? "" : String.format(Locale.ROOT, "%.4f", cleanDets.get(0).confidence()))},
                    {"Target label after attack", r.path("target_label").asText() + "  "
                            + (targetDet == null ? "not detected" : String.format(Locale.ROOT, "%.4f", targetDet.path("confidence").asDouble()))},
                    {"Original label after attack", origDet == null ? "not detected"
                            : String.format(Locale.ROOT, "%.4f", origDet.path("confidence").asDouble())},
                    {"Top detection after", top == null ? "none" : top.path("label").asText() + " "
                            + String.format(Locale.ROOT, "%.4f", top.path("confidence").asDouble())},
                    {"Method · steps · seed", r.path("method").asText().toUpperCase(Locale.ROOT) + " · " + r.path("steps").asInt()
                            + " · " + r.path("seed").asInt()},
                    {"ε (L∞ bound) / measured L∞", r.path("eps").asInt() + "/255 · " + r.path("linf").asInt() + "/255"},
                    {"PSNR / SSIM (clean vs poisoned)", String.format(Locale.ROOT, "%.2f dB · %.4f", r.path("psnr").asDouble(),
                            r.path("ssim").asDouble())},
                    {"Success threshold", Ui.fmt(r.path("success_threshold").asDouble(), 2)},
                    {"Reference guide", r.path("guide").isObject()
                            ? String.format(Locale.ROOT, "#%d · feature cosine %.4f → %.4f (λ = %s, %s)", ref,
                                    r.path("guide").path("cos_to_reference_before").asDouble(),
                                    r.path("guide").path("cos_to_reference_after").asDouble(),
                                    r.path("guide").path("ref_weight").asText(), r.path("guide").path("feature_layer").asText())
                            : (ref != null ? "#" + ref + " (not used by the worker)" : "none: label-only attack")},
                    {"Versions", versions(r.path("versions"))},
                    {"Timestamp (UTC)", r.path("timestamp").asText().replace("T", " ").replaceFirst("\\+00:00$", "")},
            });
            VBox metrics = Ui.card(Ui.label("Results (attack #" + o.attackId() + ")", "section-title"), table,
                    Ui.row(10, Ui.button("Diagnose the poisoned image", "btn-primary",
                                    () -> ctx.open(o.poisonedImageId(), Page.DIAGNOSE)),
                            Ui.button("Open in library", "btn-secondary", () -> ctx.open(o.poisonedImageId(), Page.LIBRARY))));
            result.getChildren().setAll(banner, Ui.card(images), metrics);
        });
    }

    private static JsonNode topOf(JsonNode dets) {
        JsonNode best = null;
        for (JsonNode d : dets) {
            if (best == null || d.path("confidence").asDouble() > best.path("confidence").asDouble()) {
                best = d;
            }
        }
        return best;
    }

    private static JsonNode labelOf(JsonNode dets, String label) {
        JsonNode best = null;
        for (JsonNode d : dets) {
            if (d.path("label").asText().equals(label)
                    && (best == null || d.path("confidence").asDouble() > best.path("confidence").asDouble())) {
                best = d;
            }
        }
        return best;
    }

    private static String versions(com.fasterxml.jackson.databind.JsonNode v) {
        if (v == null || !v.isObject() || v.isEmpty()) {
            return "—";
        }
        StringBuilder sb = new StringBuilder();
        v.fields().forEachRemaining(e -> sb.append(sb.length() == 0 ? "" : " · ").append(e.getKey()).append(' ').append(e.getValue().asText()));
        return sb.toString();
    }
}
