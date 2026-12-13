package com.lanchess.client.ui;

import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.Side;
import javafx.geometry.Rectangle2D;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.SnapshotParameters;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.scene.shape.Circle;
import javafx.scene.shape.FillRule;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.Shape;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.transform.Scale;
import javafx.stage.Screen;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.util.Locale;
import java.util.HashMap;
import java.util.Map;

/**
 * The cburnett piece set (CC BY-SA 3.0, see pieces/LICENSE.txt), loaded from its SVG files.
 * The files only use svg/g/path/circle with presentation attributes, so a tiny reader turns
 * them into JavaFX shapes; pictures are rendered once per size and cached.
 */
public final class PieceArt {
    private PieceArt() {}

    private static final double VIEWBOX = 45;
    private static final Map<String, Group> SHAPES = new HashMap<>();
    private static final Map<String, Image> IMAGES = new HashMap<>();

    /** "wK", "bP", ... */
    public static String code(Piece p) {
        return (p.getPieceSide() == Side.WHITE ? "w" : "b") + letter(p.getPieceType());
    }

    public static String code(boolean white, PieceType t) {
        return (white ? "w" : "b") + letter(t);
    }

    private static String letter(PieceType t) {
        return switch (t) {
            case KING -> "K";
            case QUEEN -> "Q";
            case ROOK -> "R";
            case BISHOP -> "B";
            case KNIGHT -> "N";
            default -> "P";
        };
    }

    /** The piece rendered at size x size logical pixels (sharp on HiDPI screens). */
    public static Image image(String code, double size) {
        int px = (int) Math.max(8, Math.round(size));
        double scale = Math.max(1, Screen.getPrimary().getOutputScaleX());
        String key = code + "@" + px + "x" + scale;
        return IMAGES.computeIfAbsent(key, k -> render(code, px * scale));
    }

    public static ImageView view(String code, double size) {
        ImageView v = new ImageView(image(code, size));
        v.setFitWidth(size);
        v.setFitHeight(size);
        v.setSmooth(true);
        return v;
    }

    /** Drops cached bitmaps, e.g. after the board was resized a lot. */
    public static void trimCache() {
        if (IMAGES.size() > 200) IMAGES.clear();
    }

    private static Image render(String code, double px) {
        Group g = shapes(code);
        SnapshotParameters sp = new SnapshotParameters();
        sp.setFill(Color.TRANSPARENT);
        double k = px / VIEWBOX;
        sp.setTransform(new Scale(k, k));
        sp.setViewport(new Rectangle2D(0, 0, px, px));
        WritableImage out = new WritableImage((int) Math.ceil(px), (int) Math.ceil(px));
        return g.snapshot(sp, out);
    }

    private static Group shapes(String code) {
        return SHAPES.computeIfAbsent(code, PieceArt::load);
    }

    private static Group load(String code) {
        try (InputStream in = PieceArt.class.getResourceAsStream("/com/lanchess/client/pieces/" + code + ".svg")) {
            if (in == null) throw new IllegalStateException("missing piece " + code);
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Document doc = f.newDocumentBuilder().parse(in);
            Group root = new Group();
            walk(doc.getDocumentElement(), new Style(), root);
            return root;
        } catch (Exception e) {
            throw new IllegalStateException("cannot load piece " + code, e);
        }
    }

    private static void walk(Element el, Style inherited, Group out) {
        Style st = inherited.with(el);
        switch (el.getTagName()) {
            case "path" -> {
                SVGPath p = new SVGPath();
                p.setContent(el.getAttribute("d"));
                p.setFillRule(st.evenOdd ? FillRule.EVEN_ODD : FillRule.NON_ZERO);
                out.getChildren().add(st.apply(p));
            }
            case "circle" -> {
                Circle c = new Circle(num(el, "cx"), num(el, "cy"), num(el, "r"));
                out.getChildren().add(st.apply(c));
            }
            default -> { /* svg, g: containers */ }
        }
        NodeList kids = el.getChildNodes();
        for (int i = 0; i < kids.getLength(); i++) {
            if (kids.item(i) instanceof Element child) walk(child, st, out);
        }
    }

    private static double num(Element el, String attr) {
        String v = el.getAttribute(attr);
        return v.isEmpty() ? 0 : Double.parseDouble(v);
    }

    /** Inherited SVG presentation attributes. */
    private static final class Style {
        Paint fill = Color.BLACK;
        Paint stroke = null;
        double width = 1;
        StrokeLineCap cap = StrokeLineCap.BUTT;
        StrokeLineJoin join = StrokeLineJoin.MITER;
        boolean evenOdd;

        Style with(Element el) {
            Style s = new Style();
            s.fill = fill;
            s.stroke = stroke;
            s.width = width;
            s.cap = cap;
            s.join = join;
            s.evenOdd = evenOdd;
            if (el.hasAttribute("fill")) s.fill = paint(el.getAttribute("fill"));
            if (el.hasAttribute("stroke")) s.stroke = paint(el.getAttribute("stroke"));
            if (el.hasAttribute("stroke-width")) s.width = Double.parseDouble(el.getAttribute("stroke-width"));
            if (el.hasAttribute("stroke-linecap")) s.cap = StrokeLineCap.valueOf(el.getAttribute("stroke-linecap").toUpperCase(Locale.ROOT));
            if (el.hasAttribute("stroke-linejoin")) s.join = StrokeLineJoin.valueOf(el.getAttribute("stroke-linejoin").toUpperCase(Locale.ROOT));
            if (el.hasAttribute("fill-rule")) s.evenOdd = "evenodd".equals(el.getAttribute("fill-rule"));
            return s;
        }

        Node apply(Shape shape) {
            shape.setFill(fill);
            shape.setStroke(stroke);
            shape.setStrokeWidth(width);
            shape.setStrokeLineCap(cap);
            shape.setStrokeLineJoin(join);
            return shape;
        }

        private static Paint paint(String v) {
            return "none".equals(v) ? null : Color.web(v);
        }
    }
}
