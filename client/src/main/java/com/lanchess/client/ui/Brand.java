package com.lanchess.client.ui;

import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.transform.Scale;

import java.util.ArrayList;
import java.util.List;

/** App name and the original Chess 2.0 logo: a white king on a green tile with a "2.0" badge. */
public final class Brand {
    private Brand() {}

    public static final String NAME = "Chess 2.0";
    public static final String TAGLINE = "Yerel ağda arkadaşlarınla satranç";

    private static List<Image> icons;

    /** The logo drawn in a 64 x 64 box, scaled to size. */
    public static Node logo(double size) {
        Group g = new Group(tile(), king(), badge());
        g.getTransforms().add(new Scale(size / 64, size / 64));
        return new Group(g);
    }

    /** Logo next to the name, for top bars. */
    public static Node wordmark(double logoSize) {
        Label name = new Label(NAME);
        name.getStyleClass().add("wordmark");
        HBox box = new HBox(10, logo(logoSize), name);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    /** Big logo, name and tagline for the welcome and login screens. */
    public static Node hero(double logoSize) {
        Label name = new Label(NAME);
        name.getStyleClass().add("hero-title");
        Label tag = new Label(TAGLINE);
        tag.getStyleClass().add("muted");
        VBox box = new VBox(8, logo(logoSize), name, tag);
        box.setAlignment(Pos.CENTER);
        return box;
    }

    /** Window icons in the sizes Windows and Linux desktops ask for. */
    public static synchronized List<Image> stageIcons() {
        if (icons == null) {
            icons = new ArrayList<>();
            for (int s : new int[]{16, 24, 32, 48, 64, 128, 256}) icons.add(snapshot(s));
        }
        return icons;
    }

    private static Image snapshot(int size) {
        Group g = new Group(tile(), king(), badge());
        SnapshotParameters sp = new SnapshotParameters();
        sp.setFill(Color.TRANSPARENT);
        sp.setTransform(new Scale(size / 64.0, size / 64.0));
        sp.setViewport(new javafx.geometry.Rectangle2D(0, 0, size, size));
        return g.snapshot(sp, null);
    }

    private static Node tile() {
        Rectangle r = new Rectangle(0, 0, 64, 64);
        r.setArcWidth(18);
        r.setArcHeight(18);
        r.setFill(new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#5cbf60")), new Stop(1, Color.web("#2e7d32"))));
        return r;
    }

    /** A simple king silhouette: cross, crown head, flared body and a base. */
    private static Node king() {
        SVGPath k = new SVGPath();
        k.setContent(
                // cross
                "M26 7h4v4h4v4h-4v4h-4v-4h-4v-4h4z"
                        // head
                        + "M28 19c6 0 10 3 10 7.5c0 2.5-1.2 4.2-2.6 5.5H20.6C19.2 30.7 18 29 18 26.5C18 22 22 19 28 19z"
                        // collar
                        + "M19 33h18a1.5 1.5 0 0 1 0 3H19a1.5 1.5 0 0 1 0-3z"
                        // body
                        + "M21 37h14l3 11H18z"
                        // base
                        + "M14 49h28a3 3 0 0 1 3 3v2a2 2 0 0 1-2 2H13a2 2 0 0 1-2-2v-2a3 3 0 0 1 3-3z");
        k.setFill(Color.WHITE);
        k.setStroke(Color.web("#1b5e20"));
        k.setStrokeWidth(0.8);
        return k;
    }

    private static Node badge() {
        Circle c = new Circle(50, 47, 12);
        c.setFill(Color.web("#1e2124"));
        c.setStroke(Color.WHITE);
        c.setStrokeWidth(2);
        Text t = new Text("2.0");
        t.setFont(Font.font("Segoe UI", FontWeight.BOLD, 10.5));
        t.setFill(Color.WHITE);
        double w = t.getLayoutBounds().getWidth();
        t.setX(50 - w / 2);
        t.setY(50.8);
        return new Group(c, t);
    }
}
