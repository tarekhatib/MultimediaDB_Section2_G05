package com.mdib.ui.views;

import com.mdib.database.ImageRepository;
import com.mdib.database.ImageRepository.ImageSummary;
import com.mdib.ui.AppContext;
import com.mdib.ui.ImageDetailPane;
import com.mdib.ui.ImportActions;
import com.mdib.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Browse and audit: every stored version as a card, filterable by status, type and label. */
public final class LibraryView implements View {

    private final AppContext ctx;
    private final VBox page;
    private final FlowPane grid = new FlowPane(12, 12);
    private final ChoiceBox<String> status = new ChoiceBox<>();
    private final ChoiceBox<String> type = new ChoiceBox<>();
    private final TextField label = new TextField();
    private final ImageDetailPane detail;
    private final javafx.scene.control.Label count = Ui.label("", "muted");
    private List<ImageSummary> all = List.of();

    public LibraryView(AppContext ctx) {
        this.ctx = ctx;
        this.detail = new ImageDetailPane(ctx);
        page = Ui.page("Step 1", "Library", "Every version is a separate record linked to its parent. Drop image files here to import them.");

        status.getItems().add("All statuses");
        status.getItems().addAll(ImageRepository.STATUSES);
        status.setValue("All statuses");
        type.getItems().add("All types");
        type.getItems().addAll(ImageRepository.IMAGE_TYPES);
        type.setValue("All types");
        label.setPromptText("Filter by detected label (e.g. car)");
        label.setPrefWidth(240);
        status.setOnAction(e -> render());
        type.setOnAction(e -> render());
        label.textProperty().addListener((o, a, b) -> render());

        HBox toolbar = new HBox(10, Ui.button("Import images", "btn-primary", () -> ImportActions.chooseAndImport(ctx)),
                status, type, label, Ui.spacer(), count);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        ScrollPane gridScroll = Ui.scroll(grid);
        grid.setPrefWrapLength(600);
        gridScroll.viewportBoundsProperty().addListener((o, a, b) -> grid.setPrefWrapLength(Math.max(200, b.getWidth() - 6)));
        grid.setStyle("-fx-padding: 2;");
        ScrollPane detailScroll = Ui.scroll(detail);
        detailScroll.setMinWidth(500);
        detailScroll.setPrefWidth(500);
        HBox body = new HBox(18, gridScroll, detailScroll);
        HBox.setHgrow(gridScroll, Priority.ALWAYS);
        VBox.setVgrow(body, Priority.ALWAYS);
        page.getChildren().addAll(toolbar, body);

        page.setOnDragOver(e -> {
            if (e.getDragboard().hasFiles()) {
                e.acceptTransferModes(TransferMode.COPY);
                page.getStyleClass().add("drop-target");
            }
            e.consume();
        });
        page.setOnDragExited(e -> page.getStyleClass().remove("drop-target"));
        page.setOnDragDropped(e -> {
            List<File> files = e.getDragboard().getFiles();
            ImportActions.importFiles(ctx, files.stream().map(File::toPath).toList());
            e.setDropCompleted(true);
            e.consume();
        });

        ctx.selectedImageProperty().addListener((o, a, id) -> {
            if (ctx.pageProperty().get() == AppContext.Page.LIBRARY) {
                highlight();
                if (id != null) {
                    detail.show(id);
                }
            }
        });
    }

    @Override
    public Node root() {
        return page;
    }

    @Override
    public void refresh() {
        ctx.load(() -> ctx.wb().images.findSummaries(), rows -> {
            all = rows;
            render();
            Long sel = ctx.selectedImage();
            if (sel != null && rows.stream().anyMatch(r -> r.id() == sel)) {
                detail.show(sel);
            } else {
                detail.showEmpty();
            }
        });
    }

    private void render() {
        String st = status.getValue();
        String ty = type.getValue();
        String lb = label.getText() == null ? "" : label.getText().trim().toLowerCase(Locale.ROOT);
        List<ImageSummary> rows = new ArrayList<>();
        for (ImageSummary s : all) {
            if (!"All statuses".equals(st) && !st.equals(s.status())) {
                continue;
            }
            if (!"All types".equals(ty) && !ty.equals(s.image().imageType())) {
                continue;
            }
            if (!lb.isEmpty() && (s.topLabel() == null || !s.topLabel().toLowerCase(Locale.ROOT).contains(lb))) {
                continue;
            }
            rows.add(s);
        }
        count.setText(rows.size() + " of " + all.size() + " images");
        grid.getChildren().clear();
        if (all.isEmpty()) {
            grid.getChildren().add(Ui.emptyState("▦", "No images yet",
                    "Import photos with the button above or drop files onto this window.",
                    Ui.button("Import images…", "btn-primary", () -> ImportActions.chooseAndImport(ctx))));
            return;
        }
        if (rows.isEmpty()) {
            grid.getChildren().add(Ui.emptyState("⌕", "Nothing matches", "Change the status, type or label filter.", null));
            return;
        }
        for (ImageSummary s : rows) {
            grid.getChildren().add(card(s));
        }
        highlight();
    }

    private Node card(ImageSummary s) {
        String conf = s.topConfidence() == null ? "" : String.format(Locale.ROOT, "%.2f", s.topConfidence());
        VBox card = new VBox(6, Ui.thumbTile(ctx.wb().paths().resolve(s.image().filePath()), 168),
                Ui.row(6, Ui.label("#" + s.id(), "muted", "small"),
                        Ui.label(s.topLabel() == null ? "not analysed" : s.topLabel(), "card-label"), Ui.spacer(),
                        Ui.label(conf, "muted", "mono")),
                Ui.tags(s),
                Ui.label(s.image().parentId() == null ? "root original" : "parent #" + s.image().parentId(), "muted", "small"));
        card.getStyleClass().add("image-card");
        card.setUserData(s.id());
        card.setOnMouseClicked(e -> {
            ctx.select(s.id());
            highlight();
            detail.show(s.id());
        });
        card.setFocusTraversable(true);
        card.setOnKeyPressed(e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ENTER || e.getCode() == javafx.scene.input.KeyCode.SPACE) {
                ctx.select(s.id());
                detail.show(s.id());
            }
        });
        Ui.tooltip(card, s.image().filePath());
        return card;
    }

    private void highlight() {
        Long sel = ctx.selectedImage();
        for (Node n : grid.getChildren()) {
            n.getStyleClass().remove("selected");
            if (sel != null && sel.equals(n.getUserData())) {
                n.getStyleClass().add("selected");
            }
        }
    }
}
