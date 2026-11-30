package com.mdib.ui;

import com.mdib.database.ImageRepository.ImageSummary;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListCell;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/** Combo box listing library images with a thumbnail, label, type and status. */
public final class ImagePicker extends ComboBox<ImageSummary> {

    private final AppContext ctx;
    private Predicate<ImageSummary> filter = s -> true;

    public ImagePicker(AppContext ctx) {
        this.ctx = ctx;
        setPrefWidth(340);
        setPromptText("Choose an image…");
        setCellFactory(lv -> new Cell(false));
        setButtonCell(new Cell(true));
        setConverter(new StringConverter<>() {
            @Override
            public String toString(ImageSummary s) {
                return s == null ? "" : Ui.imageTitle(s);
            }

            @Override
            public ImageSummary fromString(String string) {
                return null;
            }
        });
        setVisibleRowCount(8);
    }

    public void setFilter(Predicate<ImageSummary> filter) {
        this.filter = filter;
    }

    /** Replaces the items and selects {@code preferredId} if it is among them. */
    public void setImages(List<ImageSummary> all, Long preferredId) {
        List<ImageSummary> items = all.stream().filter(filter).toList();
        getItems().setAll(items);
        if (preferredId != null) {
            items.stream().filter(s -> s.id() == preferredId).findFirst().ifPresent(s -> getSelectionModel().select(s));
        }
    }

    public Long selectedId() {
        ImageSummary s = getValue();
        return s == null ? null : s.id();
    }

    private final class Cell extends ListCell<ImageSummary> {
        private final boolean compact;

        Cell(boolean compact) {
            this.compact = compact;
        }

        @Override
        protected void updateItem(ImageSummary s, boolean empty) {
            super.updateItem(s, empty);
            if (empty || s == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            var thumb = Ui.thumbTile(ctx.wb().paths().resolve(s.image().filePath()), 34);
            String conf = s.topConfidence() == null ? "" : String.format(Locale.ROOT, " %.2f", s.topConfidence());
            VBox text = new VBox(1, Ui.label("#" + s.id() + "  " + (s.topLabel() == null ? "not analysed" : s.topLabel()) + conf,
                    "card-label"), Ui.label(s.image().sourceName() == null ? s.image().filePath() : s.image().sourceName(),
                    "muted", "small"));
            text.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            HBox tags = Ui.tags(s);
            if (compact && tags.getChildren().size() > 1) {
                tags.getChildren().remove(0);   // the closed box keeps only the status tag, so the title is never cut
            }
            HBox box = new HBox(10, thumb, text, Ui.spacer(), tags);
            box.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            setGraphic(box);
            setText(null);
        }
    }
}
