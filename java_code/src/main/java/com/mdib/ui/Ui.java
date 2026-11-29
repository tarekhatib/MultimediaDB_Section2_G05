package com.mdib.ui;

import com.mdib.database.ImageRepository.ImageSummary;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Small factory methods so every screen uses the same components and styles. */
public final class Ui {

    private static final Map<String, Image> THUMBS = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Image> eldest) {
            return size() > 300;
        }
    };

    private Ui() {
    }

    public static Label label(String text, String... styles) {
        Label l = new Label(text);
        l.getStyleClass().addAll(styles);
        return l;
    }

    public static Label wrapped(String text, String... styles) {
        Label l = label(text, styles);
        l.setWrapText(true);
        l.setMinHeight(Region.USE_PREF_SIZE);
        return l;
    }

    public static Button button(String text, String style, Runnable action) {
        Button b = new Button(text.replace("…", "").stripTrailing());
        b.getStyleClass().add(style);
        b.setOnAction(e -> action.run());
        b.setMnemonicParsing(false);
        b.setMinWidth(Region.USE_PREF_SIZE);
        return b;
    }

    public static VBox card(Node... children) {
        VBox box = new VBox(children);
        box.getStyleClass().add("card");
        return box;
    }

    public static VBox page(String title, String subtitle) {
        return page(null, title, subtitle);
    }

    /** Page with a header: workflow step code (e.g. "Step 2"), serif title, one-line description. */
    public static VBox page(String code, String title, String subtitle) {
        VBox page = new VBox();
        page.getStyleClass().add("page");
        VBox head = new VBox(2);
        if (code != null) {
            head.getChildren().add(label(code, "page-code"));
        }
        head.getChildren().addAll(label(title, "page-title"), wrapped(subtitle, "page-subtitle"));
        head.getStyleClass().add("page-head");
        page.getChildren().add(head);
        return page;
    }

    public static ScrollPane scroll(Node content) {
        ScrollPane sp = new ScrollPane(content);
        sp.setFitToWidth(true);
        sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        return sp;
    }

    public static Region spacer() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        VBox.setVgrow(r, Priority.ALWAYS);
        return r;
    }

    public static Label badge(String text, String kind) {
        Label l = label(text, "badge", "badge-" + kind);
        l.setMinWidth(Region.USE_PREF_SIZE);
        return l;
    }

    public static Label statusBadge(String status) {
        return badge(status, status);
    }

    public static Label typeBadge(String type) {
        return switch (type) {
            case "poisoned" -> badge("poisoned", "poisoned");
            case "restored" -> badge("restored", "restored");
            case "resized" -> badge("resized 640²", "resized");
            default -> badge("original", "original");
        };
    }

    /** Type and status tags for an image, without repeating the same word twice. */
    public static HBox tags(ImageSummary s) {
        HBox h = new HBox(4, typeBadge(s.image().imageType()));
        if (!s.status().equals(s.image().imageType())) {
            h.getChildren().add(statusBadge(s.status()));
        }
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    public static Label decisionBadge(String decision) {
        if (decision == null) {
            return badge("not diagnosed", "neutral");
        }
        return switch (decision) {
            case "poisoned" -> badge("diagnosis: poisoned", "poisoned");
            case "suspicious" -> badge("diagnosis: suspicious", "suspicious");
            default -> badge("diagnosis: clean", "clean");
        };
    }

    /** Thumbnail loaded in the background and cached by path and size. */
    public static Image thumbnail(Path file, double size) {
        String key = file + "@" + size;
        synchronized (THUMBS) {
            return THUMBS.computeIfAbsent(key, k -> new Image(file.toUri().toString(), size, size, true, true, true));
        }
    }

    public static Image fullImage(Path file) {
        return new Image(file.toUri().toString(), true);
    }

    /** Square, centred thumbnail tile. */
    public static StackPane thumbTile(Path file, double size) {
        ImageView iv = new ImageView(thumbnail(file, size));
        iv.setFitWidth(size);
        iv.setFitHeight(size);
        iv.setPreserveRatio(true);
        iv.setSmooth(true);
        StackPane frame = new StackPane(iv);
        frame.getStyleClass().add("thumb-frame");
        frame.setMinSize(size, size);
        frame.setPrefSize(size, size);
        frame.setMaxSize(size, size);
        return frame;
    }

    public static String percent(Double v) {
        return v == null ? "—" : String.format(Locale.ROOT, "%.1f%%", v * 100);
    }

    public static String fmt(double v, int decimals) {
        return Double.isNaN(v) ? "—" : String.format(Locale.ROOT, "%." + decimals + "f", v);
    }

    public static String imageTitle(ImageSummary s) {
        String label = s.topLabel() == null ? "not analysed" : s.topLabel();
        return "#" + s.id() + " · " + label;
    }

    /** Two-column key/value grid. */
    public static GridPane metrics(String[][] rows) {
        GridPane g = new GridPane();
        g.setHgap(14);
        g.setVgap(6);
        for (int i = 0; i < rows.length; i++) {
            Label k = label(rows[i][0], "metric-name");
            Label v = label(rows[i][1], "metric-value");
            v.setWrapText(true);
            g.add(k, 0, i);
            g.add(v, 1, i);
        }
        return g;
    }

    public static VBox emptyState(String icon, String title, String text, Node action) {
        VBox box = new VBox(label(icon, "empty-icon"), label(title, "empty-title"), wrapped(text, "muted"));
        box.getStyleClass().add("empty-state");
        box.setAlignment(Pos.CENTER);
        if (action != null) {
            box.getChildren().add(action);
        }
        return box;
    }

    public static HBox row(double spacing, Node... nodes) {
        HBox h = new HBox(spacing, nodes);
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    public static void tooltip(Node node, String text) {
        Tooltip.install(node, new Tooltip(text));
    }

    public static Insets pad(double v) {
        return new Insets(v);
    }
}
