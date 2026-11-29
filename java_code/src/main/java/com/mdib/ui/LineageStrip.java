package com.mdib.ui;

import com.mdib.database.ImageRepository.ImageRecord;
import com.mdib.database.ImageRepository.ImageSummary;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Persistent strip along the bottom of the window: the selected image's whole family, from the
 * imported original through the 640x640 working copy to every poisoned and restored version.
 * Each frame is underlined in its evidence colour; click one to select it.
 */
public final class LineageStrip extends HBox {

    private final AppContext ctx;
    private final HBox frames = new HBox(6);

    public LineageStrip(AppContext ctx) {
        this.ctx = ctx;
        getStyleClass().add("filmstrip");
        frames.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        ScrollPane sp = new ScrollPane(frames);
        sp.setFitToHeight(true);
        sp.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sp.setStyle("-fx-background: #0e0e10; -fx-background-color: #0e0e10;");
        HBox.setHgrow(sp, javafx.scene.layout.Priority.ALWAYS);
        Label title = Ui.wrapped("lineage of\nselected image", "filmstrip-title");
        getChildren().addAll(title, sp);
        ctx.selectedImageProperty().addListener((o, a, b) -> reload());
        ctx.dataVersionProperty().addListener((o, a, b) -> reload());
        reload();
    }

    private void reload() {
        Long id = ctx.selectedImage();
        if (id == null) {
            frames.getChildren().setAll(Ui.label("Select an image to see its chain: original → 640² copy → poisoned → restored.",
                    "muted", "small"));
            return;
        }
        ctx.load(() -> {
            var images = ctx.wb().images;
            long root = images.findRootId(id);
            List<ImageRecord> family = images.findDescendants(root);
            Map<Long, ImageSummary> summaries = new HashMap<>();
            for (ImageRecord r : family) {
                images.findSummary(r.id()).ifPresent(s -> summaries.put(r.id(), s));
            }
            return new Object[] {family, summaries};
        }, d -> {
            @SuppressWarnings("unchecked") List<ImageRecord> family = (List<ImageRecord>) d[0];
            @SuppressWarnings("unchecked") Map<Long, ImageSummary> sums = (Map<Long, ImageSummary>) d[1];
            render(family, sums, id);
        });
    }

    private void render(List<ImageRecord> family, Map<Long, ImageSummary> sums, long current) {
        frames.getChildren().clear();
        boolean first = true;
        for (ImageRecord r : family.stream().sorted((a, b) -> Long.compare(a.id(), b.id())).toList()) {
            if (!first) {
                frames.getChildren().add(Ui.label("→", "frame-arrow"));
            }
            first = false;
            ImageSummary s = sums.get(r.id());
            String label = s == null || s.topLabel() == null ? "—" : s.topLabel();
            String parent = r.parentId() == null ? "" : " ←#" + r.parentId();
            VBox f = new VBox(Ui.thumbTile(ctx.wb().paths().resolve(r.filePath()), 52),
                    Ui.label("#" + r.id() + " " + r.imageType() + parent, "frame-caption"),
                    Ui.label(label, "frame-caption"));
            f.getStyleClass().addAll("frame", "frame-" + r.imageType());
            if (r.id() == current) {
                f.getStyleClass().add("current");
            }
            Ui.tooltip(f, "#" + r.id() + " · " + r.imageType() + " · " + r.filePath());
            f.setOnMouseClicked(e -> {
                ctx.select(r.id());
                ctx.dataChanged();
            });
            frames.getChildren().add(f);
        }
    }
}
