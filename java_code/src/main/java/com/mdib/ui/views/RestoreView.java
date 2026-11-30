package com.mdib.ui.views;

import com.fasterxml.jackson.databind.JsonNode;
import com.mdib.database.DetectionRepository.DetectionRecord;
import com.mdib.database.ImageRepository.ImageSummary;
import com.mdib.restoration.FilterStep;
import com.mdib.service.RestorationService;
import com.mdib.service.RestorationService.RestorationOutcome;
import com.mdib.ui.AppContext;
import com.mdib.ui.AppContext.Page;
import com.mdib.ui.ImagePicker;
import com.mdib.ui.ImagePreview;
import com.mdib.ui.Ui;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Step 3.a (De-poison): ordered filter pipeline, re-detection, before/after and filter log. */
public final class RestoreView implements View {

    private static final String CUSTOM = "Custom pipeline";

    private final AppContext ctx;
    private final VBox page;
    private final ImagePicker source;
    private final ImagePreview sourcePreview = new ImagePreview(300, 240);
    private final Label sourceNote = Ui.wrapped("", "small");
    private final ComboBox<String> preset = new ComboBox<>();
    private final ObservableList<FilterStep> steps = FXCollections.observableArrayList();
    private final ListView<FilterStep> stepList = new ListView<>(steps);
    private final ChoiceBox<String> newOp = new ChoiceBox<>();
    private final TextField p1 = new TextField();
    private final TextField p2 = new TextField();
    private final TextField p3 = new TextField();
    private final Label paramHint = Ui.label("", "muted", "small");
    private final VBox result = new VBox(14);

    public RestoreView(AppContext ctx) {
        this.ctx = ctx;
        page = Ui.page("Step 3a", "Restore",
                "Sanitise a poisoned image with classical filters, re-run the same detector and check the original label returns.");

        source = new ImagePicker(ctx);
        source.setOnAction(e -> showSource());

        preset.getItems().addAll(RestorationService.PRESETS.keySet());
        preset.getItems().add(CUSTOM);
        preset.setPrefWidth(320);
        preset.setOnAction(e -> {
            List<FilterStep> p = RestorationService.PRESETS.get(preset.getValue());
            if (p != null) {
                steps.setAll(p);
            }
        });
        preset.getSelectionModel().selectFirst();
        steps.setAll(RestorationService.PRESETS.values().iterator().next());

        stepList.setPrefHeight(170);
        stepList.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(FilterStep s, boolean empty) {
                super.updateItem(s, empty);
                setText(empty || s == null ? null : (getIndex() + 1) + ".  " + s.operation() + "  " + s.parametersJson());
                getStyleClass().add("mono");
            }
        });

        newOp.getItems().addAll("GAUSSIAN", "MEDIAN", "BILATERAL", "JPEG", "SOBEL", "LAPLACIAN", "OTSU_THRESHOLD", "OPEN", "CLOSE");
        newOp.setOnAction(e -> updateParamFields());
        newOp.setValue("MEDIAN");
        for (TextField f : List.of(p1, p2, p3)) {
            f.setPrefWidth(70);
        }
        updateParamFields();

        HBox addRow = Ui.row(8, newOp, p1, p2, p3, Ui.button("Add step", "btn-secondary", this::addStep));
        HBox editRow = Ui.row(8, Ui.button("Move up", "btn-secondary", () -> move(-1)),
                Ui.button("Move down", "btn-secondary", () -> move(1)),
                Ui.button("Remove", "btn-secondary", this::removeStep),
                Ui.button("Clear", "btn-secondary", () -> {
                    steps.clear();
                    preset.setValue(CUSTOM);
                }));

        VBox sourceCard = Ui.card(Ui.label("1 · Image to restore", "section-title"), source, sourcePreview, sourceNote);
        sourceCard.setMinWidth(340);
        sourceCard.setMaxWidth(340);
        VBox pipelineCard = Ui.card(Ui.label("2 · Filter pipeline (applied in order)", "section-title"),
                Ui.wrapped("Bilateral d9 is the default: on the group's five attacked images it recovered 5/5, kept 5/5 "
                        + "clean images and stayed closest to the clean image (SSIM 0.84, median 5×5: 0.68). Median 5×5 "
                        + "is the conservative choice: it never flipped a clean image in either study. Contour pipelines (Sobel/Laplacian → Otsu → closing → opening) output "
                        + "the object silhouette mask.", "muted", "small"),
                preset, stepList, editRow, Ui.label("Add a step", "metric-name"), addRow, paramHint,
                Ui.button("Run restoration", "btn-success", this::runRestore));
        HBox.setHgrow(pipelineCard, Priority.ALWAYS);
        page.getChildren().addAll(new HBox(18, sourceCard, pipelineCard), result);
    }

    @Override
    public Node root() {
        return Ui.scroll(page);
    }

    @Override
    public void refresh() {
        ctx.load(() -> ctx.wb().images.findSummaries(), rows -> {
            Long pref = ctx.selectedImage();
            source.setImages(rows, pref);
            if (source.getValue() == null) {
                rows.stream().filter(r -> "poisoned".equals(r.status()) || "flagged".equals(r.status())).findFirst()
                        .ifPresentOrElse(r -> source.getSelectionModel().select(r), () -> {
                            if (!rows.isEmpty()) {
                                source.getSelectionModel().selectFirst();
                            }
                        });
            }
            showSource();
        });
    }

    private void showSource() {
        ImageSummary s = source.getValue();
        if (s == null) {
            sourcePreview.clear();
            sourceNote.setText("Nothing to restore yet: poison an image first, or import a poisoned file.");
            return;
        }
        ctx.load(() -> new Object[] {ctx.wb().detections.findByImage(s.id()), ctx.wb().restoration.cleanAncestor(s.id())},
                data -> {
                    @SuppressWarnings("unchecked")
                    List<DetectionRecord> dets = (List<DetectionRecord>) data[0];
                    sourcePreview.show(ctx.wb().paths().resolve(s.image().filePath()), dets);
                    @SuppressWarnings("unchecked")
                    var anc = (java.util.Optional<com.mdib.database.ImageRepository.ImageRecord>) data[1];
                    String expect = anc.map(a -> "Clean reference: #" + a.id() + " (" + a.imageType() + ").")
                            .orElse("No clean ancestor: the expected label comes from the latest diagnosis' CBIR cluster.");
                    sourceNote.setText("Status " + s.status() + " · detector says '" + s.topLabel() + "'. " + expect);
                });
    }

    private void updateParamFields() {
        String op = newOp.getValue();
        String[][] spec = switch (op) {
            case "GAUSSIAN" -> new String[][] {{"ksize", "5"}, {"sigma", "0"}};
            case "MEDIAN" -> new String[][] {{"ksize", "5"}};
            case "BILATERAL" -> new String[][] {{"diameter", "9"}, {"sigmaColor", "75"}, {"sigmaSpace", "75"}};
            case "JPEG" -> new String[][] {{"quality", "75"}};
            case "SOBEL" -> new String[][] {{"ksize", "5"}};
            case "LAPLACIAN" -> new String[][] {{"ksize", "3"}};
            case "OPEN", "CLOSE" -> new String[][] {{"ksize", "5"}};
            default -> new String[0][];
        };
        List<TextField> fields = List.of(p1, p2, p3);
        List<String> names = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            TextField f = fields.get(i);
            boolean used = i < spec.length;
            f.setVisible(used);
            f.setManaged(used);
            if (used) {
                f.setPromptText(spec[i][0]);
                f.setText(spec[i][1]);
                names.add(spec[i][0]);
            }
        }
        paramHint.setText(names.isEmpty() ? "No parameters." : "Parameters: " + String.join(", ", names));
    }

    private void addStep() {
        try {
            FilterStep s = switch (newOp.getValue()) {
                case "GAUSSIAN" -> FilterStep.gaussian(Integer.parseInt(p1.getText().trim()), Double.parseDouble(p2.getText().trim()));
                case "MEDIAN" -> FilterStep.median(Integer.parseInt(p1.getText().trim()));
                case "BILATERAL" -> FilterStep.bilateral(Integer.parseInt(p1.getText().trim()),
                        Double.parseDouble(p2.getText().trim()), Double.parseDouble(p3.getText().trim()));
                case "JPEG" -> FilterStep.jpeg(Integer.parseInt(p1.getText().trim()));
                case "SOBEL" -> FilterStep.sobel(Integer.parseInt(p1.getText().trim()));
                case "LAPLACIAN" -> FilterStep.laplacian(Integer.parseInt(p1.getText().trim()));
                case "OTSU_THRESHOLD" -> FilterStep.otsuThreshold();
                case "OPEN" -> FilterStep.open(Integer.parseInt(p1.getText().trim()));
                case "CLOSE" -> FilterStep.close(Integer.parseInt(p1.getText().trim()));
                default -> throw new IllegalArgumentException("Unknown operation");
            };
            steps.add(s);
            preset.setValue(CUSTOM);
        } catch (NumberFormatException e) {
            ctx.showError("Invalid parameter", new Exception("Parameters must be numbers."));
        }
    }

    private void removeStep() {
        int i = stepList.getSelectionModel().getSelectedIndex();
        if (i >= 0) {
            steps.remove(i);
            preset.setValue(CUSTOM);
        }
    }

    private void move(int delta) {
        int i = stepList.getSelectionModel().getSelectedIndex();
        int j = i + delta;
        if (i < 0 || j < 0 || j >= steps.size()) {
            return;
        }
        FilterStep s = steps.remove(i);
        steps.add(j, s);
        stepList.getSelectionModel().select(j);
        preset.setValue(CUSTOM);
    }

    private void runRestore() {
        Long src = source.selectedId();
        if (src == null || steps.isEmpty()) {
            ctx.showError("Missing input", new Exception("Choose an image and at least one filter step."));
            return;
        }
        List<FilterStep> pipeline = List.copyOf(steps);
        String name = preset.getValue() == null ? CUSTOM : preset.getValue();
        ctx.run("Restoring #" + src + " with " + name + " and re-detecting",
                () -> ctx.wb().restoration.restore(src, name, pipeline), o -> render(o, pipeline));
    }

    private void render(RestorationOutcome o, List<FilterStep> pipeline) {
        ctx.dataChanged();
        ctx.load(() -> new Object[] {ctx.wb().images.findById(o.sourceImageId()).orElseThrow(),
                ctx.wb().images.findById(o.restoredImageId()).orElseThrow(),
                ctx.wb().detections.findByImage(o.sourceImageId()), ctx.wb().detections.findByImage(o.restoredImageId())}, d -> {
            var srcImg = (com.mdib.database.ImageRepository.ImageRecord) d[0];
            var outImg = (com.mdib.database.ImageRepository.ImageRecord) d[1];
            @SuppressWarnings("unchecked")
            List<DetectionRecord> before = (List<DetectionRecord>) d[2];
            @SuppressWarnings("unchecked")
            List<DetectionRecord> after = (List<DetectionRecord>) d[3];
            JsonNode m = o.metrics();

            VBox banner = new VBox(4, Ui.label(o.recovered() ? "Recovered — the original label is back" : "Not recovered", "banner-title"),
                    Ui.wrapped(String.format(Locale.ROOT, "Before: '%s' %.3f   →   After: '%s' %.3f   ·   Expected '%s' with confidence ≥ %.2f",
                            o.labelBefore(), o.confidenceBefore(), o.labelAfter(), o.confidenceAfter(),
                            o.expectedLabel() == null ? "unknown" : o.expectedLabel(), RestorationService.RECOVERY_THRESHOLD),
                            "hero-text"),
                    Ui.label("Restored image stored as #" + o.restoredImageId() + " (child of #" + o.sourceImageId()
                            + "), filter run #" + o.filterRunId(), "small"));
            banner.getStyleClass().addAll("banner", o.recovered() ? "banner-clean" : "banner-suspicious");

            ImagePreview b = new ImagePreview(380, 320);
            b.setCaption("Before (#" + o.sourceImageId() + ")");
            b.show(ctx.wb().paths().resolve(srcImg.filePath()), before);
            ImagePreview a = new ImagePreview(380, 320);
            a.setCaption("After (#" + o.restoredImageId() + ")");
            a.show(ctx.wb().paths().resolve(outImg.filePath()), after);

            List<String[]> rows = new ArrayList<>();
            rows.add(new String[] {"Pipeline", m.path("pipeline").asText()});
            rows.add(new String[] {"SSIM / PSNR restored vs clean", m.has("ssim_to_clean")
                    ? String.format(Locale.ROOT, "%.4f · %.2f dB", m.path("ssim_to_clean").asDouble(), m.path("psnr_to_clean").asDouble())
                    : "no clean reference"});
            if (m.has("ssim_input_to_clean")) {
                rows.add(new String[] {"SSIM / PSNR poisoned vs clean", String.format(Locale.ROOT, "%.4f · %.2f dB",
                        m.path("ssim_input_to_clean").asDouble(), m.path("psnr_input_to_clean").asDouble())});
            }
            if (m.has("ssim_to_input")) {
                rows.add(new String[] {"SSIM restored vs input", Ui.fmt(m.path("ssim_to_input").asDouble(), 4)});
            }
            rows.add(new String[] {"Clean reference", m.path("reference_image_id").isNull() ? "none" : "#" + m.path("reference_image_id").asInt()});
            StringBuilder log = new StringBuilder();
            for (int i = 0; i < pipeline.size(); i++) {
                log.append(i + 1).append(". ").append(pipeline.get(i).operation()).append(' ')
                        .append(pipeline.get(i).parametersJson()).append('\n');
            }
            VBox metrics = Ui.card(Ui.label("Quality and filter log", "section-title"), Ui.metrics(rows.toArray(new String[0][])),
                    Ui.label("Filter log (stored in filter_operations)", "metric-name"), Ui.wrapped(log.toString().trim(), "mono"),
                    Ui.row(10, Ui.button("Diagnose restored image", "btn-primary", () -> ctx.open(o.restoredImageId(), Page.DIAGNOSE)),
                            Ui.button("Open in library", "btn-secondary", () -> ctx.open(o.restoredImageId(), Page.LIBRARY))));
            result.getChildren().setAll(banner, Ui.card(new HBox(16, b, a)), metrics);
        });
    }
}
