package com.mdib.app;

import com.mdib.service.Workbench;
import com.mdib.ui.AppContext;
import com.mdib.ui.AppContext.Page;
import com.mdib.ui.MainWindow;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Desktop entry point. Opens the workbench (database, migrations, Python worker), then the
 * main window. F12 saves a PNG of the window to docs/screenshots/.
 */
public class Main extends Application {

    private AppContext ctx;
    private boolean tour;

    @Override
    public void start(Stage stage) {
        Workbench wb;
        try {
            wb = Workbench.open();
        } catch (Exception e) {
            e.printStackTrace();
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("MDIB Sentinel");
            alert.setHeaderText("Could not open the database");
            alert.setContentText(e.getMessage());
            alert.showAndWait();
            Platform.exit();
            return;
        }
        ctx = new AppContext(wb);
        MainWindow window = new MainWindow(ctx);
        Scene scene = new Scene(window.root(), 1440, 900);
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.F12) {
                snapshot(scene, ctx.pageProperty().get().name().toLowerCase() + "_"
                        + LocalDateTime.now().format(DateTimeFormatter.ofPattern("HHmmss")));
            }
        });
        stage.setTitle("MDIB Sentinel — Adversarial Poisoning, Restoration & Multimedia Indexing");
        stage.setMinWidth(1100);
        stage.setMinHeight(700);
        stage.setScene(scene);
        ctx.setWindow(stage);
        stage.show();

        tour = Boolean.getBoolean("mdib.tour") || "1".equals(System.getenv("MDIB_TOUR"));
        if (tour) {
            // Fixed geometry so every documentation frame has the same size, whatever display it is on.
            stage.setResizable(false);
            stage.setX(40);
            stage.setY(40);
            stage.widthProperty().addListener((o, a, b) -> {
                if (Math.abs(scene.getWidth() - 1440) > 1) {
                    stage.setWidth(stage.getWidth() - scene.getWidth() + 1440);
                }
            });
            stage.heightProperty().addListener((o, a, b) -> {
                if (Math.abs(scene.getHeight() - 900) > 1) {
                    stage.setHeight(stage.getHeight() - scene.getHeight() + 900);
                }
            });
            new Tour(ctx, scene, n -> snapshot(scene, n)).start(Long.getLong("mdib.tour.poisoned", 7),
                    Long.getLong("mdib.tour.clean", 1), Long.getLong("mdib.tour.source", 4),
                    System.getProperty("mdib.tour.target", "teddy bear"));
        }
        String page = System.getProperty("mdib.page");
        if (page != null) {
            ctx.navigate(Page.valueOf(page.toUpperCase()));
        }
    }

    private void snapshot(Scene scene, String name) {
        try {
            WritableImage img = scene.snapshot(null);
            Path dir = ctx.wb().paths().root().resolve("docs/screenshots");
            Files.createDirectories(dir);
            Path out = dir.resolve(name + ".png");
            ImageIO.write(toBuffered(img), "png", out.toFile());
            if (!tour) {
                ctx.statusProperty().set("Saved screenshot " + ctx.wb().paths().relativize(out));
            }
        } catch (Exception ex) {
            ctx.showError("Screenshot failed", ex);
        }
    }

    private static BufferedImage toBuffered(WritableImage img) {
        int w = (int) img.getWidth();
        int h = (int) img.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        PixelReader r = img.getPixelReader();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                out.setRGB(x, y, r.getArgb(x, y));
            }
        }
        return out;
    }

    @Override
    public void stop() {
        if (ctx != null) {
            ctx.shutdown();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
