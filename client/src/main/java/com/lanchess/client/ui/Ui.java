package com.lanchess.client.ui;

import com.lanchess.client.net.ServerError;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/** Small UI helpers shared by all screens. */
public final class Ui {
    private Ui() {}

    public static final String STYLESHEET = Ui.class.getResource("/com/lanchess/client/app.css").toExternalForm();

    /** Runs onOk or shows the error in errorLabel, both on the FX thread. */
    public static <T> void handle(CompletableFuture<T> future, Label errorLabel, Consumer<T> onOk) {
        future.whenComplete((value, err) -> Platform.runLater(() -> {
            if (err == null) {
                errorLabel.setText("");
                onOk.accept(value);
            } else {
                error(errorLabel, describe(err));
            }
        }));
    }

    public static String describe(Throwable err) {
        Throwable e = err instanceof CompletionException && err.getCause() != null ? err.getCause() : err;
        if (e instanceof ServerError se) return se.getMessage();
        if (e instanceof TimeoutException) return "Sunucu cevap vermedi.";
        return e.getMessage() == null ? e.toString() : e.getMessage();
    }

    /** Shows a neutral status text in a label made by errorLabel(). */
    public static void info(Label l, String text) {
        l.getStyleClass().remove("error");
        if (!l.getStyleClass().contains("info")) l.getStyleClass().add("info");
        l.setText(text);
    }

    /** Shows an error text in a label made by errorLabel(). */
    public static void error(Label l, String text) {
        l.getStyleClass().remove("info");
        if (!l.getStyleClass().contains("error")) l.getStyleClass().add("error");
        l.setText(text);
    }

    public static Label errorLabel() {
        Label l = new Label();
        l.getStyleClass().add("error");
        l.setWrapText(true);
        // takes no room while empty
        l.managedProperty().bind(l.textProperty().isNotEmpty());
        l.visibleProperty().bind(l.textProperty().isNotEmpty());
        return l;
    }

    // ------------------------------------------------------------------ building blocks

    public static FontIcon icon(Ikon ikon, int size) {
        FontIcon i = new FontIcon(ikon);
        i.setIconSize(size);
        i.getStyleClass().add("ikon");
        return i;
    }

    /** A button with an icon in front of its text. */
    public static Button button(String text, Ikon ikon, String... styleClasses) {
        Button b = new Button(text, icon(ikon, 16));
        b.getStyleClass().addAll(styleClasses);
        return b;
    }

    /** A square, borderless icon-only button with a tooltip. */
    public static Button iconButton(Ikon ikon, String tooltip) {
        Button b = new Button(null, icon(ikon, 18));
        b.getStyleClass().add("icon-button");
        tip(b, tooltip);
        return b;
    }

    public static void tip(javafx.scene.control.Control c, String text) {
        Tooltip t = new Tooltip(text);
        t.setShowDelay(Duration.millis(300));
        c.setTooltip(t);
    }

    public static Label badge(String text, String kind) {
        Label l = new Label(text);
        l.getStyleClass().addAll("badge", "badge-" + kind);
        return l;
    }

    public static Label section(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("section");
        return l;
    }

    /** Round avatar with the first letter of the name, coloured by the name. */
    public static Node avatar(String name, double size) {
        Circle c = new Circle(size / 2, avatarColor(name));
        Label l = new Label(name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase());
        l.setTextFill(Color.WHITE);
        l.setStyle("-fx-font-weight: bold; -fx-font-size: " + Math.round(size * 0.45) + "px;");
        StackPane p = new StackPane(c, l);
        p.setMinSize(size, size);
        p.setMaxSize(size, size);
        return p;
    }

    private static Color avatarColor(String name) {
        String[] palette = {"#e57373", "#f06292", "#ba68c8", "#7986cb", "#4fc3f7", "#4db6ac", "#81c784", "#ffb74d", "#a1887f", "#90a4ae"};
        int sum = 0;
        for (char ch : name.toLowerCase(Locale.ROOT).toCharArray()) sum += ch;
        return Color.web(palette[sum % palette.length]);
    }

    /** Placeholder for empty lists: an icon and a short sentence. */
    public static Node emptyState(Ikon ikon, String text) {
        FontIcon i = icon(ikon, 34);
        i.getStyleClass().add("empty-icon");
        Label l = new Label(text);
        l.setWrapText(true);
        l.getStyleClass().add("muted");
        VBox box = new VBox(8, i, l);
        box.setAlignment(Pos.CENTER);
        box.getStyleClass().add("empty-state");
        return box;
    }

    /** Gives a dialog the app theme, the logo icon, a Turkish title and an owner window. */
    public static <D extends Dialog<?>> D style(D d, Window owner, String title) {
        if (owner != null && d.getOwner() == null) d.initOwner(owner);
        d.setTitle(title);
        d.getDialogPane().getStylesheets().add(STYLESHEET);
        d.getDialogPane().getStyleClass().add("app-dialog");
        if (d.getDialogPane().getScene().getWindow() instanceof Stage s) s.getIcons().setAll(Brand.stageIcons());
        return d;
    }
}
