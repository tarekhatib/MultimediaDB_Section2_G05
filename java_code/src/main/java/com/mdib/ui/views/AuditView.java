package com.mdib.ui.views;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mdib.database.AttackRepository.AttackRecord;
import com.mdib.database.DiagnosisRepository.DiagnosisRecord;
import com.mdib.database.FilterRunRepository.FilterRunRecord;
import com.mdib.database.FilterRunRepository.OperationRecord;
import com.mdib.ui.AppContext;
import com.mdib.ui.AppContext.Page;
import com.mdib.ui.Ui;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToLongFunction;

/** Step 4 (Browse and audit): attack, filter and diagnosis logs. Double-click a row to open its image. */
public final class AuditView implements View {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final AppContext ctx;
    private final VBox page;
    private final TableView<AttackRecord> attacks = new TableView<>();
    private final TableView<FilterRunRecord> runs = new TableView<>();
    private final TableView<DiagnosisRecord> diagnoses = new TableView<>();
    private final Label opsLabel = Ui.wrapped("Select a restoration to see its ordered filter log.", "mono");
    private final Map<Long, List<OperationRecord>> ops = new HashMap<>();

    public AuditView(AppContext ctx) {
        this.ctx = ctx;
        page = Ui.page("Step 4", "Audit log", "Every attack, restoration and diagnosis with its parameters. Double-click a row to open the image.");

        col(attacks, "#", a -> "#" + a.id(), 50);
        col(attacks, "Time (UTC)", AttackRecord::createdAt, 150);
        col(attacks, "Source", a -> "#" + a.sourceImageId(), 70);
        col(attacks, "Output", a -> "#" + a.outputImageId(), 70);
        col(attacks, "Reference", a -> a.referenceImageId() == null ? "—" : "#" + a.referenceImageId(), 80);
        col(attacks, "Type", AttackRecord::attackType, 230);
        col(attacks, "Original → target", a -> p(a.parametersJson()).path("original_label").asText() + " → " + a.targetLabel(), 190);
        col(attacks, "ε", a -> String.format(Locale.ROOT, "%.0f/255", a.epsilon()), 70);
        col(attacks, "Steps", a -> String.valueOf(p(a.parametersJson()).path("steps").asInt()), 60);
        col(attacks, "Seed", a -> String.valueOf(a.seed()), 55);
        col(attacks, "Success", a -> p(a.parametersJson()).path("attack_success").asBoolean() ? "yes" : "no", 70);
        col(attacks, "PSNR", a -> Ui.fmt(p(a.parametersJson()).path("psnr").asDouble(), 2), 70);
        col(attacks, "SSIM", a -> Ui.fmt(p(a.parametersJson()).path("ssim").asDouble(), 4), 70);
        openOnDoubleClick(attacks, AttackRecord::outputImageId);

        col(runs, "#", r -> "#" + r.id(), 50);
        col(runs, "Time (UTC)", FilterRunRecord::createdAt, 150);
        col(runs, "Source", r -> "#" + r.sourceImageId(), 70);
        col(runs, "Output", r -> r.outputImageId() == null ? "—" : "#" + r.outputImageId(), 70);
        col(runs, "Pipeline", r -> p(r.metricsJson()).path("pipeline").asText(), 230);
        col(runs, "Before → after", r -> p(r.metricsJson()).path("label_before").asText() + " → " + r.recoveredLabel(), 190);
        col(runs, "Expected", r -> p(r.metricsJson()).path("expected_label").asText("—"), 90);
        col(runs, "Recovered", r -> r.recoverySuccess() ? "yes" : "no", 80);
        col(runs, "SSIM to clean", r -> p(r.metricsJson()).has("ssim_to_clean")
                ? Ui.fmt(p(r.metricsJson()).path("ssim_to_clean").asDouble(), 4) : "—", 100);
        openOnDoubleClick(runs, r -> r.outputImageId() == null ? r.sourceImageId() : r.outputImageId());
        runs.getSelectionModel().selectedItemProperty().addListener((o, a, r) -> showOps(r));

        col(diagnoses, "#", g -> "#" + g.id(), 50);
        col(diagnoses, "Time (UTC)", DiagnosisRecord::createdAt, 150);
        col(diagnoses, "Image", g -> "#" + g.imageId(), 70);
        col(diagnoses, "Decision", DiagnosisRecord::decision, 90);
        col(diagnoses, "Score", g -> Ui.fmt(g.score(), 2), 60);
        col(diagnoses, "Detector", DiagnosisRecord::detectorLabel, 110);
        col(diagnoses, "Cluster", g -> g.clusterLabel() == null ? "—" : g.clusterLabel(), 110);
        col(diagnoses, "Reason", DiagnosisRecord::reason, 520);
        openOnDoubleClick(diagnoses, DiagnosisRecord::imageId);

        for (TableView<?> t : List.of(attacks, runs, diagnoses)) {
            t.setPlaceholder(Ui.label("Nothing recorded yet.", "muted"));
            t.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
            t.setPrefHeight(420);
        }
        VBox runBox = new VBox(10, runs, Ui.card(Ui.label("Ordered filter log", "section-title"), opsLabel));
        TabPane tabs = new TabPane(new Tab("Attacks", attacks), new Tab("Restorations", runBox), new Tab("Diagnoses", diagnoses));
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(tabs, Priority.ALWAYS);
        page.getChildren().add(tabs);
    }

    @Override
    public Node root() {
        return page;
    }

    @Override
    public void refresh() {
        ctx.load(() -> {
            var wb = ctx.wb();
            List<FilterRunRecord> r = wb.filterRuns.findAll();
            Map<Long, List<OperationRecord>> o = new HashMap<>();
            for (FilterRunRecord x : r) {
                o.put(x.id(), wb.filterRuns.findOperations(x.id()));
            }
            return new Object[] {wb.attacks.findAll(), r, wb.diagnoses.findAll(), o};
        }, d -> {
            @SuppressWarnings("unchecked") List<AttackRecord> a = (List<AttackRecord>) d[0];
            @SuppressWarnings("unchecked") List<FilterRunRecord> r = (List<FilterRunRecord>) d[1];
            @SuppressWarnings("unchecked") List<DiagnosisRecord> g = (List<DiagnosisRecord>) d[2];
            @SuppressWarnings("unchecked") Map<Long, List<OperationRecord>> o = (Map<Long, List<OperationRecord>>) d[3];
            ops.clear();
            ops.putAll(o);
            attacks.getItems().setAll(a);
            runs.getItems().setAll(r);
            diagnoses.getItems().setAll(g);
        });
    }

    private void showOps(FilterRunRecord r) {
        if (r == null) {
            return;
        }
        StringBuilder sb = new StringBuilder("filter_run #" + r.id() + "\n");
        for (OperationRecord o : ops.getOrDefault(r.id(), List.of())) {
            sb.append(String.format(Locale.ROOT, "%d. %-15s %s%n", o.sequenceNumber(), o.name(), o.parametersJson()));
        }
        opsLabel.setText(sb.toString().trim());
    }

    private static JsonNode p(String json) {
        try {
            return json == null ? JSON.createObjectNode() : JSON.readTree(json);
        } catch (Exception e) {
            return JSON.createObjectNode();
        }
    }

    private static <T> void col(TableView<T> table, String title, Function<T, String> value, double width) {
        TableColumn<T, String> c = new TableColumn<>(title);
        c.setCellValueFactory(cd -> new SimpleStringProperty(value.apply(cd.getValue())));
        c.setPrefWidth(width);
        table.getColumns().add(c);
    }

    private <T> void openOnDoubleClick(TableView<T> table, ToLongFunction<T> imageId) {
        table.setRowFactory(tv -> {
            TableRow<T> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) {
                    ctx.open(imageId.applyAsLong(row.getItem()), Page.LIBRARY);
                }
            });
            return row;
        });
    }
}
