package com.lanchess.client.ui;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.TranslateTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.kordamp.ikonli.Ikon;

/** Short-lived notifications stacked in the top-right corner, above every screen. */
public final class Toast {
    private final VBox stack = new VBox(8);

    public Toast() {
        stack.setAlignment(Pos.TOP_RIGHT);
        stack.setPadding(new Insets(72, 16, 16, 16)); // below the top bar
        stack.setPickOnBounds(false);
        stack.setMouseTransparent(false);
    }

    public VBox layer() {
        return stack;
    }

    public void show(Ikon ikon, String text) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.setMaxWidth(320);
        HBox card = new HBox(10, Ui.icon(ikon, 18), l);
        card.setAlignment(Pos.CENTER_LEFT);
        card.getStyleClass().add("toast");
        card.setMaxWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        card.setOpacity(0);
        card.setOnMouseClicked(e -> stack.getChildren().remove(card));
        stack.getChildren().add(card);
        if (stack.getChildren().size() > 4) stack.getChildren().remove(0); // oldest on top

        FadeTransition in = new FadeTransition(Duration.millis(180), card);
        in.setToValue(1);
        TranslateTransition slide = new TranslateTransition(Duration.millis(180), card);
        slide.setFromX(30);
        slide.setToX(0);
        FadeTransition out = new FadeTransition(Duration.millis(300), card);
        out.setToValue(0);
        SequentialTransition t = new SequentialTransition(in, new PauseTransition(Duration.seconds(4)), out);
        t.setOnFinished(e -> stack.getChildren().remove(card));
        slide.play();
        t.play();
    }
}
