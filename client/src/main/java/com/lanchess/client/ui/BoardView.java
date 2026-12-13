package com.lanchess.client.ui;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import com.github.bhlangonijr.chesslib.move.Move;
import com.lanchess.common.model.PieceColor;
import javafx.animation.Interpolator;
import javafx.animation.TranslateTransition;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;
import javafx.util.Duration;
import org.kordamp.ikonli.materialdesign2.MaterialDesignC;

import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Chess board. Click a piece then a target, or drag it. Legal targets are highlighted using a local
 * chesslib board, but the server decides: a move is only sent, never applied locally.
 */
public final class BoardView extends Region {
    private static final Color LIGHT = Color.web("#eeeed2");
    private static final Color DARK = Color.web("#769656");
    private static final Color LAST = Color.web("#f6f669", 0.5);
    private static final Color SELECTED = Color.web("#14551e", 0.5);
    private static final Color HINT = Color.rgb(20, 85, 30, 0.45);
    private static final Color HOVER = Color.rgb(255, 255, 255, 0.28);
    private static final Duration SLIDE = Duration.millis(160);

    private final Board board = new Board();
    private final Canvas squares = new Canvas();
    private final Pane pieces = new Pane();
    private final Canvas hints = new Canvas();
    private final Pane overlay = new Pane();
    private final ImageView ghost = new ImageView();

    private boolean whiteBottom = true;
    private boolean flipped;
    private PieceColor myColor; // null = read-only
    private boolean enabled = true;
    private Square selected;
    private Square hover;
    private Square dragFrom;
    private boolean dragging;
    private String lastUci;
    /** a move the user dropped by hand: shown in place, no slide */
    private String droppedUci;
    /** origin of a pawn whose promotion choice is open */
    private Square promoFrom;
    private Consumer<String> onMove = uci -> {};

    // geometry of the last layout
    private double ox, oy, cell;
    private double lastOx = -1, lastOy = -1;

    public BoardView() {
        hints.setMouseTransparent(true);
        pieces.setMouseTransparent(true);
        ghost.setMouseTransparent(true);
        ghost.setVisible(false);
        overlay.setPickOnBounds(false);
        getChildren().addAll(squares, pieces, hints, ghost, overlay);
        setMinSize(320, 320);
        setPrefSize(640, 640);
        addEventHandler(MouseEvent.MOUSE_PRESSED, this::onPress);
        addEventHandler(MouseEvent.MOUSE_DRAGGED, this::onDrag);
        addEventHandler(MouseEvent.MOUSE_RELEASED, this::onRelease);
        setOnMouseExited(e -> {
            if (!dragging && hover != null) {
                hover = null;
                drawHints();
            }
        });
    }

    public void setOnMove(Consumer<String> onMove) {
        this.onMove = onMove;
    }

    /** @param color the colour the user plays, or null to only watch */
    public void setPlayer(PieceColor color) {
        this.myColor = color;
        orient();
        redraw();
    }

    /** Turns the board around for the viewer. */
    public void flip() {
        flipped = !flipped;
        orient();
        closePromotion();
        redraw();
    }

    private void orient() {
        boolean base = myColor != PieceColor.BLACK;
        whiteBottom = flipped != base;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        selected = null;
        closePromotion();
        redraw();
    }

    /** Shows a position; the last move slides into place when animate is true. */
    public void setPosition(String fen, String lastUci, boolean animate) {
        board.loadFromFen(fen);
        boolean slide = animate && lastUci != null && !lastUci.equals(droppedUci);
        droppedUci = null;
        this.lastUci = lastUci;
        selected = null;
        closePromotion();
        redraw();
        if (slide) slide(lastUci);
    }

    public void setPosition(String fen, String lastUci) {
        setPosition(fen, lastUci, false);
    }

    public PieceColor sideToMove() {
        return board.getSideToMove() == Side.WHITE ? PieceColor.WHITE : PieceColor.BLACK;
    }

    // ------------------------------------------------------------------ input

    private boolean myTurn() {
        return enabled && myColor != null && sideToMove() == myColor;
    }

    private void onPress(MouseEvent e) {
        if (e.getButton() != MouseButton.PRIMARY || overlayOpen()) return;
        Square sq = squareAt(e.getX(), e.getY());
        if (sq == null || !myTurn()) return;
        if (selected != null && targetsOf(selected).contains(sq)) {
            tryMove(selected, sq, false);
            return;
        }
        Piece p = board.getPiece(sq);
        boolean own = p != Piece.NONE && p.getPieceSide() == board.getSideToMove();
        selected = own ? sq : null;
        dragFrom = own ? sq : null;
        dragging = false;
        redraw();
    }

    private void onDrag(MouseEvent e) {
        if (dragFrom == null || overlayOpen()) return;
        if (!dragging) {
            dragging = true;
            ghost.setImage(PieceArt.image(PieceArt.code(board.getPiece(dragFrom)), cell));
            ghost.setFitWidth(cell * 1.08);
            ghost.setFitHeight(cell * 1.08);
            ghost.setVisible(true);
            ImageView original = pieceViewAt(dragFrom);
            if (original != null) original.setOpacity(0.35);
        }
        ghost.relocate(e.getX() - ghost.getFitWidth() / 2, e.getY() - ghost.getFitHeight() / 2);
        Square over = squareAt(e.getX(), e.getY());
        if (over != hover) {
            hover = over;
            drawHints();
        }
    }

    private void onRelease(MouseEvent e) {
        if (dragFrom == null) return;
        Square from = dragFrom;
        boolean wasDragging = dragging;
        dragFrom = null;
        dragging = false;
        ghost.setVisible(false);
        hover = null;
        if (!wasDragging) return; // a plain click: selection stays
        Square to = squareAt(e.getX(), e.getY());
        if (to != null && to != from && myTurn() && targetsOf(from).contains(to)) {
            tryMove(from, to, true);
        } else {
            redraw();
        }
    }

    private void tryMove(Square from, Square to, boolean dropped) {
        String uci = from.toString().toLowerCase(Locale.ROOT) + to.toString().toLowerCase(Locale.ROOT);
        Piece p = board.getPiece(from);
        if (p.getPieceType() == PieceType.PAWN && (to.getRank().ordinal() == 7 || to.getRank().ordinal() == 0)) {
            showPromotion(from, to, p.getPieceSide() == Side.WHITE);
            return;
        }
        send(uci, dropped);
    }

    private void send(String uci, boolean dropped) {
        selected = null;
        if (dropped) droppedUci = uci;
        redraw();
        // until the server answers, show the piece where it was put instead of snapping back
        Square from = square(uci.substring(0, 2));
        Square to = square(uci.substring(2, 4));
        ImageView moved = pieceViewAt(from);
        ImageView taken = pieceViewAt(to);
        if (taken != null) pieces.getChildren().remove(taken);
        if (moved != null) {
            moved.setOpacity(1);
            moved.relocate(ox + screenCol(to) * cell, oy + screenRow(to) * cell);
            moved.setUserData(to);
            if (!dropped) {
                moved.setTranslateX((screenCol(from) - screenCol(to)) * cell);
                moved.setTranslateY((screenRow(from) - screenRow(to)) * cell);
                animateHome(moved);
                droppedUci = uci; // already slid
            }
        }
        onMove.accept(uci);
    }

    private List<Square> targetsOf(Square from) {
        List<Square> out = new ArrayList<>();
        for (Move m : board.legalMoves()) if (m.getFrom() == from && !out.contains(m.getTo())) out.add(m.getTo());
        return out;
    }

    // ------------------------------------------------------------------ promotion picker

    private boolean overlayOpen() {
        return !overlay.getChildren().isEmpty();
    }

    private void closePromotion() {
        promoFrom = null;
        overlay.getChildren().clear();
        overlay.setPickOnBounds(false);
    }

    /**
     * Opens a strip of the four promotion pieces over the target file, starting at the promotion
     * square and running towards the middle of the board. Clicking elsewhere or Esc cancels.
     */
    private void showPromotion(Square from, Square to, boolean white) {
        selected = null;
        promoFrom = from; // the moving pawn is faded while the choice is open
        redraw();

        Region dim = new Region();
        dim.getStyleClass().add("board-overlay");
        dim.setStyle("-fx-background-color: #00000066;");
        dim.setManaged(false);
        dim.resizeRelocate(ox, oy, cell * 8, cell * 8);
        dim.setOnMousePressed(e -> {
            e.consume();
            closePromotion();
            redraw();
        });

        String base = from.toString().toLowerCase(Locale.ROOT) + to.toString().toLowerCase(Locale.ROOT);
        VBox strip = new VBox();
        strip.getStyleClass().add("promo-strip");
        PieceType[] order = {PieceType.QUEEN, PieceType.KNIGHT, PieceType.ROOK, PieceType.BISHOP};
        String[] letters = {"q", "n", "r", "b"};
        String[] names = {"Vezir", "At", "Kale", "Fil"};
        for (int i = 0; i < order.length; i++) {
            StackPane c = new StackPane(PieceArt.view(PieceArt.code(white, order[i]), cell * 0.9));
            c.setPrefSize(cell, cell);
            c.getStyleClass().add("promo-cell");
            javafx.scene.control.Tooltip.install(c, new javafx.scene.control.Tooltip(names[i]));
            String uci = base + letters[i];
            c.setOnMousePressed(e -> {
                e.consume();
                closePromotion();
                send(uci, false);
            });
            strip.getChildren().add(c);
        }
        StackPane cancel = new StackPane(Ui.icon(MaterialDesignC.CLOSE, (int) Math.max(14, cell * 0.28)));
        cancel.getStyleClass().add("promo-cancel");
        cancel.setPrefSize(cell, cell * 0.45);
        cancel.setOnMousePressed(e -> {
            e.consume();
            closePromotion();
            redraw();
        });

        // the strip grows from the promotion square towards the centre
        boolean atTop = screenRow(to) == 0;
        if (atTop) strip.getChildren().add(cancel);
        else {
            java.util.Collections.reverse(strip.getChildren());
            strip.getChildren().add(0, cancel);
        }
        double height = cell * 4 + cell * 0.45;
        double x = ox + screenCol(to) * cell;
        double y = atTop ? oy : oy + cell * 8 - height;
        strip.setManaged(false);
        strip.setPrefSize(cell, height);
        strip.resizeRelocate(x, y, cell, height);
        strip.setAlignment(Pos.TOP_CENTER);

        overlay.setPickOnBounds(true);
        overlay.getChildren().setAll(dim, strip);
        overlay.setFocusTraversable(true);
        overlay.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                closePromotion();
                redraw();
            }
        });
        overlay.requestFocus();
    }

    // ------------------------------------------------------------------ geometry

    private int screenCol(Square sq) {
        int file = sq.getFile().ordinal();
        return whiteBottom ? file : 7 - file;
    }

    private int screenRow(Square sq) {
        int rank = sq.getRank().ordinal();
        return whiteBottom ? 7 - rank : rank;
    }

    private Square squareAt(double x, double y) {
        if (cell <= 0) return null;
        int col = (int) Math.floor((x - ox) / cell);
        int row = (int) Math.floor((y - oy) / cell);
        if (col < 0 || col > 7 || row < 0 || row > 7) return null;
        int file = whiteBottom ? col : 7 - col;
        int rank = whiteBottom ? 7 - row : row;
        return Square.squareAt(rank * 8 + file);
    }

    private Square square(String uci2) {
        return Square.valueOf(uci2.toUpperCase(Locale.ROOT));
    }

    @Override
    protected void layoutChildren() {
        double size = Math.floor(Math.min(getWidth(), getHeight()) / 8) * 8;
        double newCell = size / 8;
        ox = Math.floor((getWidth() - size) / 2);
        oy = Math.floor((getHeight() - size) / 2);
        for (Canvas c : new Canvas[]{squares, hints}) {
            c.setLayoutX(ox);
            c.setLayoutY(oy);
            c.setWidth(size);
            c.setHeight(size);
        }
        overlay.resizeRelocate(0, 0, getWidth(), getHeight());
        if (newCell != cell || ox != lastOx || oy != lastOy) {
            cell = newCell;
            lastOx = ox;
            lastOy = oy;
            closePromotion();
            PieceArt.trimCache();
            redraw();
        }
    }

    // ------------------------------------------------------------------ drawing

    private void redraw() {
        if (cell <= 0) return;
        drawSquares();
        drawPieces();
        drawHints();
    }

    private void drawSquares() {
        GraphicsContext g = squares.getGraphicsContext2D();
        g.clearRect(0, 0, squares.getWidth(), squares.getHeight());
        Square checkSq = board.isKingAttacked() ? board.getKingSquare(board.getSideToMove()) : null;
        Font coordFont = Font.font("Segoe UI", FontWeight.BOLD, Math.max(9, cell * 0.17));
        g.setFont(coordFont);
        for (int row = 0; row < 8; row++) {
            for (int col = 0; col < 8; col++) {
                int file = whiteBottom ? col : 7 - col;
                int rank = whiteBottom ? 7 - row : row;
                Square sq = Square.squareAt(rank * 8 + file);
                boolean dark = (file + rank) % 2 == 0;
                double x = col * cell, y = row * cell;
                g.setFill(dark ? DARK : LIGHT);
                g.fillRect(x, y, cell, cell);
                if (lastUci != null && (sq == square(lastUci.substring(0, 2)) || sq == square(lastUci.substring(2, 4)))) {
                    g.setFill(LAST);
                    g.fillRect(x, y, cell, cell);
                }
                if (sq == selected) {
                    g.setFill(SELECTED);
                    g.fillRect(x, y, cell, cell);
                }
                if (sq == checkSq) {
                    g.setFill(new RadialGradient(0, 0, x + cell / 2, y + cell / 2, cell * 0.62, false, CycleMethod.NO_CYCLE,
                            new Stop(0, Color.web("#ff0000")), new Stop(0.35, Color.web("#e70000")),
                            new Stop(1, Color.web("#a9000000"))));
                    g.fillRect(x, y, cell, cell);
                }
                g.setFill(dark ? LIGHT : DARK);
                if (col == 0) {
                    g.setTextAlign(TextAlignment.LEFT);
                    g.setTextBaseline(VPos.TOP);
                    g.fillText(String.valueOf(rank + 1), x + cell * 0.05, y + cell * 0.03);
                }
                if (row == 7) {
                    g.setTextAlign(TextAlignment.RIGHT);
                    g.setTextBaseline(VPos.BOTTOM);
                    g.fillText(String.valueOf((char) ('a' + file)), x + cell * 0.95, y + cell * 0.98);
                }
            }
        }
    }

    private void drawPieces() {
        pieces.getChildren().clear();
        for (Square sq : Square.values()) {
            if (sq == Square.NONE) continue;
            Piece p = board.getPiece(sq);
            if (p == Piece.NONE) continue;
            ImageView v = PieceArt.view(PieceArt.code(p), cell);
            v.relocate(ox + screenCol(sq) * cell, oy + screenRow(sq) * cell);
            v.setUserData(sq);
            if (dragging && sq == dragFrom) v.setOpacity(0.35);
            if (sq == promoFrom) v.setOpacity(0.25);
            pieces.getChildren().add(v);
        }
    }

    private void drawHints() {
        GraphicsContext g = hints.getGraphicsContext2D();
        g.clearRect(0, 0, hints.getWidth(), hints.getHeight());
        if (selected == null) return;
        for (Square t : targetsOf(selected)) {
            double x = screenCol(t) * cell, y = screenRow(t) * cell;
            if (t == hover) {
                g.setFill(HOVER);
                g.fillRect(x, y, cell, cell);
            }
            if (board.getPiece(t) == Piece.NONE) {
                double r = cell * 0.16;
                g.setFill(HINT);
                g.fillOval(x + cell / 2 - r, y + cell / 2 - r, 2 * r, 2 * r);
            } else {
                // capture: a ring hugging the square's corners
                g.setStroke(HINT);
                double w = cell * 0.08;
                g.setLineWidth(w);
                g.strokeOval(x + w / 2, y + w / 2, cell - w, cell - w);
            }
        }
    }

    private ImageView pieceViewAt(Square sq) {
        for (var n : pieces.getChildren()) if (n.getUserData() == sq) return (ImageView) n;
        return null;
    }

    /** Slides the piece now on the move's target square in from its origin. */
    private void slide(String uci) {
        Square from = square(uci.substring(0, 2));
        Square to = square(uci.substring(2, 4));
        ImageView v = pieceViewAt(to);
        if (v == null) return;
        v.setTranslateX((screenCol(from) - screenCol(to)) * cell);
        v.setTranslateY((screenRow(from) - screenRow(to)) * cell);
        animateHome(v);
    }

    private void animateHome(ImageView v) {
        TranslateTransition t = new TranslateTransition(SLIDE, v);
        t.setToX(0);
        t.setToY(0);
        t.setInterpolator(Interpolator.EASE_OUT);
        v.toFront();
        t.play();
    }
}
