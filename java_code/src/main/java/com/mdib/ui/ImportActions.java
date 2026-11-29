package com.mdib.ui;

import com.mdib.service.LibraryService;
import com.mdib.service.LibraryService.ImportResult;
import javafx.stage.FileChooser;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Shared import flow used by the dashboard, library toolbar and drag-and-drop. */
public final class ImportActions {

    private ImportActions() {
    }

    public static void chooseAndImport(AppContext ctx) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Import images");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Images",
                LibraryService.SUPPORTED_EXTENSIONS.stream().map(e -> "*." + e).toList()));
        File images = ctx.wb().paths().root().resolve("images").toFile();
        if (images.isDirectory()) {
            chooser.setInitialDirectory(images);
        }
        List<File> files = chooser.showOpenMultipleDialog(ctx.window());
        if (files != null && !files.isEmpty()) {
            importFiles(ctx, files.stream().map(File::toPath).toList());
        }
    }

    public static void importFiles(AppContext ctx, List<Path> files) {
        ctx.run("Importing " + files.size() + " image" + (files.size() == 1 ? "" : "s") + " (detect + index)", () -> {
            List<ImportResult> results = new ArrayList<>();
            List<String> errors = new ArrayList<>();
            for (Path f : files) {
                try {
                    results.add(ctx.wb().library.importImage(f));
                } catch (Exception e) {
                    errors.add(f.getFileName() + ": " + e.getMessage());
                }
            }
            return new Object[] {results, errors};
        }, out -> {
            @SuppressWarnings("unchecked")
            List<ImportResult> results = (List<ImportResult>) out[0];
            @SuppressWarnings("unchecked")
            List<String> errors = (List<String>) out[1];
            long fresh = results.stream().filter(r -> !r.alreadyPresent()).count();
            ctx.statusProperty().set("Imported " + fresh + " new, " + (results.size() - fresh) + " already present"
                    + (errors.isEmpty() ? "" : ", " + errors.size() + " failed"));
            if (!results.isEmpty()) {
                ctx.select(results.get(results.size() - 1).image().id());
            }
            ctx.dataChanged();
            if (!errors.isEmpty()) {
                ctx.showError("Some files were not imported", new Exception(String.join("\n", errors)));
            }
        });
    }
}
