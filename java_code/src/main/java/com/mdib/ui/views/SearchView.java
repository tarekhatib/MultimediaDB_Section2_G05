package com.mdib.ui.views;

import com.mdib.database.ImageRepository.ImageSummary;
import com.mdib.service.LibraryService;
import com.mdib.service.RetrievalService.Hit;
import com.mdib.ui.AppContext;
import com.mdib.ui.AppContext.Page;
import com.mdib.ui.ImagePicker;
import com.mdib.ui.ImagePreview;
import com.mdib.ui.Ui;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** CBIR: query-by-image (histogram intersection) and query-by-text label. */
public final class SearchView implements View {

    private final AppContext ctx;
    private final VBox page;
    private final ImagePicker query;
    private final ImagePreview queryPreview = new ImagePreview(260, 200);
    private final Spinner<Integer> k = new Spinner<>(1, 50, 8);
    private final FlowPane imageResults = new FlowPane(12, 12);
    private final Label imageInfo = Ui.wrapped("", "muted", "small");
    private final ComboBox<String> label = new ComboBox<>();
    private final CheckBox cleanOnly = new CheckBox("Clean images only");
    private final FlowPane textResults = new FlowPane(12, 12);
    private final Label textInfo = Ui.wrapped("", "muted", "small");

    public SearchView(AppContext ctx) {
        this.ctx = ctx;
        page = Ui.page("Retrieval", "Visual search",
                "Global HSV colour histograms (8×4×4 = 128 bins, L1-normalised) ranked by histogram intersection; "
                        + "text search over stored detection labels.");
        query = new ImagePicker(ctx);
        query.setOnAction(e -> {
            if (query.getValue() != null) {
                queryPreview.show(ctx.wb().paths().resolve(query.getValue().image().filePath()), List.of());
            }
        });
        k.setPrefWidth(80);

        VBox byImage = new VBox(14,
                Ui.card(Ui.row(10, Ui.label("Query image", "metric-name"), query, Ui.label("Top k", "metric-name"), k,
                                Ui.button("Search", "btn-primary", this::searchByImage),
                                Ui.button("Query with a file…", "btn-secondary", this::searchByFile)),
                        Ui.row(16, queryPreview, Ui.wrapped("Histogram intersection S(a,b) = Σ min(aᵢ, bᵢ) ∈ [0, 1]; 1 means the "
                                + "same colour distribution. It needs no tuning and ignores colour mass the images do not share, "
                                + "which makes it robust to background clutter (Swain & Ballard 1991). Chi-square distance is "
                                + "shown for comparison (lower = more similar).", "muted", "small"))));

        label.setEditable(true);
        label.setPromptText("Label, e.g. car");
        label.setPrefWidth(240);
        cleanOnly.setSelected(false);
        VBox byText = new VBox(14,
                Ui.card(Ui.row(10, Ui.label("Detected label", "metric-name"), label, cleanOnly,
                        Ui.button("Search", "btn-primary", this::searchByText)),
                        Ui.wrapped("Returns images with at least one detection of that label (exact, case-insensitive), "
                                + "highest confidence first. This is the same query the attack screen uses to find reference "
                                + "images.", "muted", "small")));

        TabPane tabs = new TabPane(new Tab("Query by image", byImage), new Tab("Query by text label", byText));
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        // Results live outside the TabPane so the page grows with them instead of being clipped.
        VBox imageOut = new VBox(10, imageInfo, imageResults);
        VBox textOut = new VBox(10, textInfo, textResults);
        textOut.visibleProperty().bind(tabs.getSelectionModel().selectedIndexProperty().isEqualTo(1));
        textOut.managedProperty().bind(textOut.visibleProperty());
        imageOut.visibleProperty().bind(textOut.visibleProperty().not());
        imageOut.managedProperty().bind(imageOut.visibleProperty());
        page.getChildren().addAll(tabs, imageOut, textOut);
    }

    @Override
    public Node root() {
        return Ui.scroll(page);
    }

    @Override
    public void refresh() {
        ctx.load(() -> new Object[] {ctx.wb().images.findSummaries(), ctx.wb().detections.findDistinctLabels()}, d -> {
            @SuppressWarnings("unchecked")
            List<ImageSummary> rows = (List<ImageSummary>) d[0];
            @SuppressWarnings("unchecked")
            List<String> labels = (List<String>) d[1];
            query.setImages(rows, ctx.selectedImage());
            if (query.getValue() == null && !rows.isEmpty()) {
                query.getSelectionModel().selectFirst();
            }
            if (query.getValue() != null) {
                queryPreview.show(ctx.wb().paths().resolve(query.getValue().image().filePath()), List.of());
            }
            String typed = label.getEditor().getText();
            label.setItems(FXCollections.observableArrayList(labels));
            label.getEditor().setText(typed);
        });
    }

    private void searchByImage() {
        Long id = query.selectedId();
        if (id == null) {
            return;
        }
        int n = k.getValue();
        ctx.load(() -> ctx.wb().retrieval.queryByImage(id, n), hits -> {
            imageInfo.setText(hits.size() + " most similar images to #" + id + " (the query itself is excluded).");
            renderHits(hits);
        });
    }

    private void searchByFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Query image (not imported)");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Images",
                LibraryService.SUPPORTED_EXTENSIONS.stream().map(e -> "*." + e).toList()));
        File f = chooser.showOpenDialog(ctx.window());
        if (f == null) {
            return;
        }
        int n = k.getValue();
        Path p = f.toPath();
        queryPreview.show(p, List.of());
        ctx.load(() -> ctx.wb().retrieval.queryByFile(p, n), hits -> {
            imageInfo.setText(hits.size() + " most similar images to " + f.getName() + " (file not imported).");
            renderHits(hits);
        });
    }

    private void renderHits(List<Hit> hits) {
        imageResults.getChildren().clear();
        if (hits.isEmpty()) {
            imageResults.getChildren().add(Ui.emptyState("⌕", "No indexed images", "Import images to build the index.", null));
            return;
        }
        int rank = 1;
        for (Hit h : hits) {
            ProgressBar bar = new ProgressBar(h.similarity());
            bar.setPrefWidth(160);
            VBox card = new VBox(5, Ui.thumbTile(ctx.wb().paths().resolve(h.image().image().filePath()), 160),
                    Ui.row(6, Ui.label("#" + rank++, "step-number"), Ui.label(Ui.imageTitle(h.image()), "card-label")),
                    bar,
                    Ui.label(String.format(Locale.ROOT, "∩ %.4f   χ² %.4f", h.similarity(), h.chiSquare()), "mono"),
                    Ui.tags(h.image()));
            card.getStyleClass().add("image-card");
            card.setOnMouseClicked(e -> ctx.open(h.image().id(), Page.LIBRARY));
            Ui.tooltip(card, "Open #" + h.image().id() + " in the library");
            imageResults.getChildren().add(card);
        }
    }

    private void searchByText() {
        String t = label.getEditor().getText() == null ? "" : label.getEditor().getText().trim();
        if (t.isEmpty()) {
            textInfo.setText("Type a label.");
            return;
        }
        boolean clean = cleanOnly.isSelected();
        ctx.load(() -> ctx.wb().retrieval.queryByLabel(t, clean), rows -> {
            textInfo.setText(rows.size() + " image" + (rows.size() == 1 ? "" : "s") + " with a '" + t + "' detection"
                    + (clean ? " (clean only)." : "."));
            textResults.getChildren().clear();
            if (rows.isEmpty()) {
                textResults.getChildren().add(Ui.emptyState("⌕", "No match", "No stored detection has this label.", null));
            }
            for (ImageSummary s : rows) {
                VBox card = new VBox(5, Ui.thumbTile(ctx.wb().paths().resolve(s.image().filePath()), 160),
                        Ui.label(Ui.imageTitle(s), "card-label"),
                        Ui.tags(s));
                card.getStyleClass().add("image-card");
                card.setOnMouseClicked(e -> ctx.open(s.id(), Page.LIBRARY));
                textResults.getChildren().add(card);
            }
        });
    }
}
