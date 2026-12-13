package com.lanchess.client.ui;

import com.lanchess.client.ClientApp;
import com.lanchess.common.protocol.MsgType;
import com.lanchess.common.protocol.ProfileMessages.GameRef;
import com.lanchess.common.protocol.ProfileMessages.Replay;
import com.lanchess.common.protocol.ProfileMessages.ReplayMove;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.materialdesign2.MaterialDesignA;
import org.kordamp.ikonli.materialdesign2.MaterialDesignC;
import org.kordamp.ikonli.materialdesign2.MaterialDesignP;
import org.kordamp.ikonli.materialdesign2.MaterialDesignS;

import java.util.ArrayList;
import java.util.List;

/** Steps through a finished game move by move, with the clocks as they were. */
public final class ReplayView {
    private static final String START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";

    private final BorderPane root = new BorderPane();
    private final BoardView board = new BoardView();
    private final GridPane moveGrid = new GridPane();
    private final ScrollPane moveScroll = new ScrollPane(moveGrid);
    private final List<Label> moveLabels = new ArrayList<>();
    private final Label clocks = new Label();
    private final Label error = Ui.errorLabel();
    private Replay replay;
    /** number of plies shown, 0 = start position */
    private int ply;

    public ReplayView(ClientApp app, long gameId, Runnable back) {
        app.useBackgroundPushes();
        board.setPlayer(null);
        board.setPosition(START_FEN, null);
        Button backBtn = Ui.button("Geri", MaterialDesignA.ARROW_LEFT, "ghost");
        backBtn.setOnAction(e -> back.run());
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox top = new HBox(12, backBtn, grow, Brand.wordmark(26));
        top.setAlignment(Pos.CENTER_LEFT);
        top.getStyleClass().add("top-bar");
        root.setTop(top);
        BorderPane.setMargin(board, new Insets(18));
        root.setCenter(board);
        root.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.RIGHT) go(ply + 1);
            if (e.getCode() == KeyCode.LEFT) go(ply - 1);
            if (e.getCode() == KeyCode.HOME) go(0);
            if (e.getCode() == KeyCode.END && replay != null) go(replay.moves().size());
        });
        Ui.handle(app.net().request(MsgType.REPLAY_GET, new GameRef(gameId)).thenApply(m -> m.payloadAs(Replay.class)),
                error, this::show);
        root.setRight(new VBox(error));
    }

    private void show(Replay r) {
        this.replay = r;
        Label players = new Label(r.white() + "  vs  " + r.black());
        players.getStyleClass().add("wordmark");
        Label result = Ui.badge(r.result() + " · " + r.termination().turkish(), "speed");
        Label info = new Label(GameSettingsDialog.describe(r.settings()));
        info.getStyleClass().add("muted");
        info.setWrapText(true);

        moveGrid.setHgap(4);
        moveGrid.setVgap(2);
        moveGrid.setPadding(new Insets(8));
        ColumnConstraints no = new ColumnConstraints(38);
        ColumnConstraints w = new ColumnConstraints();
        w.setPercentWidth(42);
        ColumnConstraints b = new ColumnConstraints();
        b.setPercentWidth(42);
        moveGrid.getColumnConstraints().addAll(no, w, b);
        for (int i = 0; i < r.moves().size(); i++) {
            if (i % 2 == 0) {
                Label n = new Label((i / 2 + 1) + ".");
                n.getStyleClass().add("move-no");
                moveGrid.add(n, 0, i / 2);
            }
            Label mv = new Label(r.moves().get(i).san());
            mv.getStyleClass().add("move");
            mv.setStyle("-fx-cursor: hand;");
            int target = i + 1;
            mv.setOnMouseClicked(e -> go(target));
            moveLabels.add(mv);
            moveGrid.add(mv, 1 + i % 2, i / 2);
        }
        moveScroll.setFitToWidth(true);
        moveScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        moveScroll.getStyleClass().add("moves-box");
        VBox.setVgrow(moveScroll, Priority.ALWAYS);

        Button first = Ui.iconButton(MaterialDesignP.PAGE_FIRST, "Başa (Home)");
        first.setOnAction(e -> go(0));
        Button prev = Ui.iconButton(MaterialDesignC.CHEVRON_LEFT, "Önceki (←)");
        prev.setOnAction(e -> go(ply - 1));
        Button next = Ui.iconButton(MaterialDesignC.CHEVRON_RIGHT, "Sonraki (→)");
        next.setOnAction(e -> go(ply + 1));
        Button last = Ui.iconButton(MaterialDesignP.PAGE_LAST, "Sona (End)");
        last.setOnAction(e -> go(r.moves().size()));
        Button flip = Ui.iconButton(MaterialDesignS.SWAP_VERTICAL, "Tahtayı çevir");
        flip.setOnAction(e -> board.flip());
        HBox nav = new HBox(4, first, prev, next, last, flip);
        nav.setAlignment(Pos.CENTER);
        nav.getStyleClass().add("card-flat");

        Button copy = Ui.button("PGN kopyala", MaterialDesignC.CONTENT_COPY);
        copy.setMaxWidth(Double.MAX_VALUE);
        copy.setOnAction(e -> {
            ClipboardContent c = new ClipboardContent();
            c.putString(r.pgn());
            Clipboard.getSystemClipboard().setContent(c);
            Ui.info(error, "PGN panoya kopyalandı.");
        });
        clocks.getStyleClass().add("muted");

        VBox side = new VBox(12, players, result, info, moveScroll, nav, clocks, copy, error);
        side.setPadding(new Insets(16));
        side.setPrefWidth(340);
        side.getStyleClass().add("side-panel");
        root.setRight(side);
        go(0);
        root.requestFocus();
    }

    private void go(int target) {
        if (replay == null) return;
        boolean stepForward = target == ply + 1;
        ply = Math.max(0, Math.min(target, replay.moves().size()));
        for (int i = 0; i < moveLabels.size(); i++) {
            moveLabels.get(i).getStyleClass().remove("move-current");
            if (i == ply - 1) moveLabels.get(i).getStyleClass().add("move-current");
        }
        if (ply == 0) {
            board.setPosition(START_FEN, null);
            long base = replay.settings().baseSec() * 1000L;
            clocks.setText("Beyaz " + GameView.format(base) + "  ·  Siyah " + GameView.format(base));
        } else {
            ReplayMove m = replay.moves().get(ply - 1);
            board.setPosition(m.fenAfter(), m.uci(), stepForward);
            clocks.setText("Beyaz " + GameView.format(m.whiteMs()) + "  ·  Siyah " + GameView.format(m.blackMs()));
            double rows = Math.max(1, (moveLabels.size() + 1) / 2);
            moveScroll.setVvalue(Math.min(1, ((ply - 1) / 2) / rows));
        }
        root.requestFocus();
    }

    public Parent root() {
        return root;
    }
}
