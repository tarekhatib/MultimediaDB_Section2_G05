package com.mdib.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mdib.database.DetectionRepository.DetectionRecord;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Image preview with the detector's bounding boxes drawn on top. Boxes are stored in pixel
 * coordinates of the image file, so they are scaled by displayed width / file width.
 */
public final class ImagePreview extends VBox {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Color[] COLORS = {Color.web("#f2c230"), Color.web("#f3f0e8"), Color.web("#ff8a65"),
            Color.web("#8fc1a9"), Color.web("#cdbb94")};

    private final ImageView view = new ImageView();
    private final Pane overlay = new Pane();
    private final StackPane frame;
    private final Label caption = new Label();
    private final double maxW;
    private final double maxH;
    private List<DetectionRecord> boxes = List.of();
    private Image image;

    public ImagePreview(double maxW, double maxH) {
        this.maxW = maxW;
        this.maxH = maxH;
        view.setPreserveRatio(true);
        view.setSmooth(true);
        overlay.setMouseTransparent(true);
        StackPane stack = new StackPane(view, overlay);
        stack.setAlignment(Pos.CENTER);
        frame = new StackPane(stack);
        frame.getStyleClass().add("preview-frame");
        frame.setMinSize(maxW + 12, maxH + 12);
        frame.setPrefSize(maxW + 12, maxH + 12);
        frame.setMaxSize(maxW + 12, maxH + 12);
        caption.getStyleClass().add("preview-caption");
        caption.setWrapText(true);
        caption.setMaxWidth(maxW + 12);
        setSpacing(6);
        getChildren().addAll(caption, frame);
        setCaption(null);
    }

    public void setCaption(String text) {
        caption.setText(text == null ? "" : text);
        caption.setVisible(text != null);
        caption.setManaged(text != null);
    }

    public void show(Path file, List<DetectionRecord> detections) {
        boxes = detections == null ? List.of() : detections;
        if (file == null) {
            image = null;
            view.setImage(null);
            overlay.getChildren().clear();
            return;
        }
        image = Ui.fullImage(file);
        view.setImage(image);
        view.setFitWidth(maxW);
        view.setFitHeight(maxH);
        if (image.getProgress() >= 1.0) {
            drawBoxes();
        } else {
            image.progressProperty().addListener((obs, o, n) -> {
                if (n.doubleValue() >= 1.0) {
                    drawBoxes();
                }
            });
        }
    }

    public void clear() {
        show(null, List.of());
    }

    private void drawBoxes() {
        overlay.getChildren().clear();
        if (image == null || image.getWidth() <= 0) {
            return;
        }
        double scale = Math.min(maxW / image.getWidth(), maxH / image.getHeight());
        double dispW = image.getWidth() * scale;
        double dispH = image.getHeight() * scale;
        overlay.setMaxSize(dispW, dispH);
        overlay.setPrefSize(dispW, dispH);
        List<javafx.scene.Node> nodes = new ArrayList<>();
        int i = 0;
        for (DetectionRecord d : boxes) {
            if (d.bboxJson() == null || d.isEmptyRun()) {
                continue;
            }
            try {
                JsonNode b = JSON.readTree(d.bboxJson());
                double x1 = b.get(0).asDouble() * scale;
                double y1 = b.get(1).asDouble() * scale;
                double x2 = b.get(2).asDouble() * scale;
                double y2 = b.get(3).asDouble() * scale;
                Color c = COLORS[i++ % COLORS.length];
                Rectangle r = new Rectangle(x1, y1, Math.max(1, x2 - x1), Math.max(1, y2 - y1));
                r.setFill(Color.TRANSPARENT);
                r.setStroke(c);
                r.setStrokeWidth(i == 1 ? 2.5 : 1.5);
                Label tag = new Label(String.format(Locale.ROOT, "%s %.2f", d.label(), d.confidence()));
                tag.setStyle("-fx-background-color: " + toHex(c) + "; -fx-text-fill: #0f172a; -fx-font-size: 11px;"
                        + "-fx-font-weight: bold; -fx-padding: 1 5 1 5; -fx-background-radius: 3;");
                tag.setLayoutX(x1);
                tag.setLayoutY(Math.max(0, y1 - 18));
                nodes.add(r);
                nodes.add(tag);
            } catch (Exception ignored) {
                // malformed box: skip it, the table still lists the detection
            }
        }
        overlay.getChildren().setAll(nodes);
    }

    private static String toHex(Color c) {
        return String.format("#%02x%02x%02x", (int) (c.getRed() * 255), (int) (c.getGreen() * 255),
                (int) (c.getBlue() * 255));
    }
}
