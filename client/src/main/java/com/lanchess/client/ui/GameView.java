package com.lanchess.client.ui;

import com.github.bhlangonijr.chesslib.PieceType;
import com.lanchess.client.ClientApp;
import com.lanchess.common.model.PieceColor;
import com.lanchess.common.model.UserInfo;
import com.lanchess.common.protocol.GameMessages.ChatSend;
import com.lanchess.common.protocol.GameMessages.ConnectionNotice;
import com.lanchess.common.protocol.GameMessages.EloChange;
import com.lanchess.common.protocol.GameMessages.GameChat;
import com.lanchess.common.protocol.GameMessages.GameEnd;
import com.lanchess.common.protocol.GameMessages.GameRef;
import com.lanchess.common.protocol.GameMessages.GameStart;
import com.lanchess.common.protocol.GameMessages.MovePlayed;
import com.lanchess.common.protocol.GameMessages.MoveRequest;
import com.lanchess.common.protocol.GameMessages.Offer;
import com.lanchess.common.protocol.GameMessages.OfferAnswer;
import com.lanchess.common.protocol.GameMessages.OfferKind;
import com.lanchess.common.protocol.GameMessages.OfferNotice;
import com.lanchess.common.protocol.Message;
import com.lanchess.common.protocol.MsgType;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.materialdesign2.MaterialDesignA;
import org.kordamp.ikonli.materialdesign2.MaterialDesignC;
import org.kordamp.ikonli.materialdesign2.MaterialDesignE;
import org.kordamp.ikonli.materialdesign2.MaterialDesignF;
import org.kordamp.ikonli.materialdesign2.MaterialDesignH;
import org.kordamp.ikonli.materialdesign2.MaterialDesignL;
import org.kordamp.ikonli.materialdesign2.MaterialDesignM;
import org.kordamp.ikonli.materialdesign2.MaterialDesignR;
import org.kordamp.ikonli.materialdesign2.MaterialDesignS;
import org.kordamp.ikonli.materialdesign2.MaterialDesignT;
import org.kordamp.ikonli.materialdesign2.MaterialDesignU;
import org.kordamp.ikonli.materialdesign2.MaterialDesignV;

import java.util.ArrayList;
import java.util.List;

/** A running game, seen by one of its players or by a spectator. */
public final class GameView {
    private static final PieceType[] MATERIAL_ORDER = {PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT, PieceType.PAWN};

    private final ClientApp app;
    private final UserInfo me;
    private final long gameId;
    /** null when spectating */
    private final PieceColor myColor;
    private final boolean spectator;
    private final GameStart start;

    private final BorderPane root = new BorderPane();
    private final StackPane boardArea = new StackPane();
    private final BoardView board = new BoardView();
    private final PlayerCard whiteCard;
    private final PlayerCard blackCard;
    private final VBox topSlot = new VBox();
    private final VBox bottomSlot = new VBox();
    private final GridPane moveGrid = new GridPane();
    private final ScrollPane moveScroll = new ScrollPane(moveGrid);
    private final ObservableList<String> chatLines = FXCollections.observableArrayList();
    private final Label status = new Label();
    private final Label error = Ui.errorLabel();
    private final HBox offerBar = new HBox(10);
    private final VBox actions = new VBox(8);
    private final HBox endActions = new HBox(8);
    private final Timeline ticker;

    private List<String> sans = new ArrayList<>();
    private String fen;
    private String lastMove;
    private long whiteMs;
    private long blackMs;
    private long syncedAt;
    private boolean over;
    private boolean flipped;
    private long lastWarnSecond = -1;
    private Button rematchButton;

    public GameView(ClientApp app, UserInfo me, GameStart gs) {
        this.app = app;
        this.me = me;
        this.start = gs;
        this.gameId = gs.gameId();
        this.spectator = gs.spectator();
        this.myColor = spectator ? null : gs.white().id() == me.id() ? PieceColor.WHITE : PieceColor.BLACK;

        whiteCard = new PlayerCard(gs.white(), PieceColor.WHITE, myColor == PieceColor.WHITE);
        blackCard = new PlayerCard(gs.black(), PieceColor.BLACK, myColor == PieceColor.BLACK);

        board.setPlayer(myColor);
        board.setOnMove(this::sendMove);
        fen = gs.fen();
        lastMove = gs.lastMoveUci();
        board.setPosition(fen, gs.lastMoveUci());
        sans = new ArrayList<>(gs.sanMoves());
        whiteMs = gs.whiteMs();
        blackMs = gs.blackMs();
        syncedAt = System.nanoTime();

        boardArea.getChildren().add(board);
        boardArea.setPadding(new Insets(18));
        root.setCenter(boardArea);
        root.setRight(sidePanel());
        root.getStyleClass().add("game");

        placeCards();
        rebuildMoves();
        updateMaterial();

        ticker = new Timeline(new KeyFrame(Duration.millis(100), e -> renderClocks()));
        ticker.setCycleCount(Timeline.INDEFINITE);
        ticker.play();
        renderClocks();
        updateStatus();
        if (gs.resumed()) status.setText("Oyuna geri döndün. " + status.getText());
        else if (!spectator) Sounds.play(Sounds.Effect.GAME_START);

        app.net().onPush(this::onPush);
    }

    // ------------------------------------------------------------------ layout

    private Parent sidePanel() {
        moveGrid.getStyleClass().add("moves-grid");
        moveGrid.setHgap(4);
        moveGrid.setVgap(2);
        moveGrid.setPadding(new Insets(8));
        ColumnConstraints no = new ColumnConstraints(38);
        ColumnConstraints w = new ColumnConstraints();
        w.setPercentWidth(42);
        ColumnConstraints b = new ColumnConstraints();
        b.setPercentWidth(42);
        moveGrid.getColumnConstraints().addAll(no, w, b);
        moveScroll.setFitToWidth(true);
        moveScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        moveScroll.getStyleClass().add("moves-box");
        moveScroll.setMinHeight(90);
        VBox.setVgrow(moveScroll, Priority.ALWAYS);

        Label info = new Label(start.settings().timeLabel() + " " + start.settings().speed());
        info.getStyleClass().addAll("badge", "badge-speed");
        Label rated = start.settings().rated() ? Ui.badge("Rated", "rated") : Ui.badge("Casual", "casual");
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        Button flip = Ui.iconButton(MaterialDesignS.SWAP_VERTICAL, "Tahtayı çevir");
        flip.setOnAction(e -> {
            flipped = !flipped;
            board.flip();
            placeCards();
            renderClocks();
        });
        Button sound = soundToggle();
        HBox header = new HBox(8, info, rated, grow, flip, sound);
        header.setAlignment(Pos.CENTER_LEFT);

        if (spectator) {
            Label watching = new Label("İzleyici olarak izliyorsun", Ui.icon(MaterialDesignE.EYE_OUTLINE, 16));
            watching.getStyleClass().add("muted");
            Button leave = Ui.button("İzlemeyi bırak", MaterialDesignA.ARROW_LEFT);
            leave.setOnAction(e -> {
                ticker.stop();
                app.net().request(MsgType.SPECTATE_STOP, null);
                app.showLobby(me);
            });
            actions.getChildren().addAll(watching, leave);
        } else {
            Button draw = Ui.button("Beraberlik", MaterialDesignH.HANDSHAKE_OUTLINE);
            draw.setDisable(!start.settings().allowDrawOffers());
            Ui.tip(draw, start.settings().allowDrawOffers() ? "Beraberlik teklif et" : "Bu oyunda beraberlik teklifi kapalı");
            draw.setOnAction(e -> call(MsgType.GAME_OFFER, new Offer(gameId, OfferKind.DRAW))
                    .thenRun(() -> Platform.runLater(() -> status.setText("Beraberlik teklifin gönderildi."))));
            Button takeback = Ui.button("Geri al", MaterialDesignU.UNDO_VARIANT);
            takeback.setDisable(!start.settings().allowTakeback());
            Ui.tip(takeback, start.settings().allowTakeback() ? "Son hamleni geri almak iste" : "Bu oyunda geri alma kapalı");
            takeback.setOnAction(e -> call(MsgType.GAME_OFFER, new Offer(gameId, OfferKind.TAKEBACK))
                    .thenRun(() -> Platform.runLater(() -> status.setText("Geri alma isteğin gönderildi."))));
            Button resign = Ui.button("Pes et", MaterialDesignF.FLAG_OUTLINE, "danger");
            resign.setOnAction(e -> confirmResign());
            for (Button bt : List.of(draw, takeback, resign)) {
                bt.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(bt, Priority.ALWAYS);
            }
            actions.getChildren().add(new HBox(8, draw, takeback, resign));
        }

        offerBar.setAlignment(Pos.CENTER_LEFT);
        offerBar.getStyleClass().add("offer-bar");
        hide(offerBar);
        hide(endActions);

        status.setWrapText(true);
        status.getStyleClass().add("status-line");

        VBox box = new VBox(10, header, topSlot, moveScroll, offerBar, actions, endActions, status, error, bottomSlot);
        if (spectator || start.settings().allowChat()) box.getChildren().add(chatPanel());
        box.setPadding(new Insets(14));
        box.setPrefWidth(370);
        box.setMinWidth(330);
        box.getStyleClass().add("side-panel");
        return box;
    }

    private static Button soundToggle() {
        Button b = Ui.iconButton(Sounds.enabled() ? MaterialDesignV.VOLUME_HIGH : MaterialDesignV.VOLUME_OFF, "Sesi aç/kapat");
        b.setOnAction(e -> {
            Sounds.setEnabled(!Sounds.enabled());
            ((org.kordamp.ikonli.javafx.FontIcon) b.getGraphic())
                    .setIconCode(Sounds.enabled() ? MaterialDesignV.VOLUME_HIGH : MaterialDesignV.VOLUME_OFF);
        });
        return b;
    }

    /** The viewer's side sits at the bottom, unless the board was flipped. */
    private void placeCards() {
        PieceColor bottom = bottomColor();
        topSlot.getChildren().setAll((bottom == PieceColor.WHITE ? blackCard : whiteCard).root);
        bottomSlot.getChildren().setAll((bottom == PieceColor.WHITE ? whiteCard : blackCard).root);
    }

    private PieceColor bottomColor() {
        PieceColor base = myColor == null ? PieceColor.WHITE : myColor;
        return flipped ? (base == PieceColor.WHITE ? PieceColor.BLACK : PieceColor.WHITE) : base;
    }

    private Parent chatPanel() {
        ListView<String> list = new ListView<>(chatLines);
        list.setPrefHeight(120);
        list.setPlaceholder(Ui.emptyState(MaterialDesignM.MESSAGE_OUTLINE, spectator ? "İzleyici sohbeti" : "Oyun sohbeti"));
        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(String s, boolean empty) {
                super.updateItem(s, empty);
                setText(empty ? null : s);
                setWrapText(true);
                setPrefWidth(0);
            }
        });
        list.getStyleClass().add("list-box");
        chatLines.addListener((javafx.collections.ListChangeListener<String>) c -> list.scrollTo(chatLines.size() - 1));
        TextField input = new TextField();
        input.setPromptText(spectator ? "İzleyicilere yaz..." : "Rakibine yaz...");
        HBox.setHgrow(input, Priority.ALWAYS);
        Runnable send = () -> {
            String t = input.getText().strip();
            if (t.isEmpty()) return;
            input.clear();
            call(MsgType.GAME_CHAT_SEND, new ChatSend(gameId, t));
        };
        input.setOnAction(e -> send.run());
        Button b = Ui.iconButton(MaterialDesignS.SEND, "Gönder");
        b.setOnAction(e -> send.run());
        HBox row = new HBox(6, input, b);
        row.setAlignment(Pos.CENTER_LEFT);
        return new VBox(6, list, row);
    }

    private void confirmResign() {
        ButtonType yes = new ButtonType("Pes et", ButtonBar.ButtonData.YES);
        ButtonType no = new ButtonType("Vazgeç", ButtonBar.ButtonData.NO);
        Alert a = new Alert(Alert.AlertType.NONE, "Oyunu kaybetmiş sayılacaksın.", yes, no);
        a.setHeaderText("Pes etmek istediğine emin misin?");
        a.setGraphic(Ui.icon(MaterialDesignF.FLAG_OUTLINE, 30));
        Ui.style(a, root.getScene().getWindow(), "Pes et");
        a.showAndWait().filter(b -> b == yes).ifPresent(b -> call(MsgType.GAME_RESIGN, new GameRef(gameId)));
    }

    private static void hide(Node n) {
        n.setVisible(false);
        n.setManaged(false);
    }

    private static void show(Node n) {
        n.setVisible(true);
        n.setManaged(true);
    }

    // ------------------------------------------------------------------ actions

    private java.util.concurrent.CompletableFuture<Message> call(String type, Object payload) {
        var f = app.net().request(type, payload);
        Ui.handle(f, error, m -> {});
        return f;
    }

    private void sendMove(String uci) {
        call(MsgType.GAME_MOVE, new MoveRequest(gameId, uci))
                .exceptionally(err -> {
                    Platform.runLater(() -> board.setPosition(fen, lastMove)); // put the piece back
                    return null;
                });
    }

    // ------------------------------------------------------------------ pushes

    private void onPush(Message m) {
        switch (m.type()) {
            case MsgType.GAME_MOVED -> onMoved(m.payloadAs(MovePlayed.class));
            case MsgType.GAME_END -> onEnd(m.payloadAs(GameEnd.class));
            case MsgType.GAME_OFFER_NOTICE -> onOffer(m.payloadAs(OfferNotice.class));
            case MsgType.GAME_CONNECTION -> {
                ConnectionNotice c = m.payloadAs(ConnectionNotice.class);
                if (c.gameId() != gameId) return;
                status.setText(c.connected() ? c.username() + " geri bağlandı."
                        : c.username() + " bağlantısı koptu. " + c.graceSec()
                        + " sn içinde dönmezse oyun biter (saati işlemeye devam ediyor).");
                app.toast(c.connected() ? MaterialDesignL.LAN_CONNECT : MaterialDesignL.LAN_DISCONNECT, status.getText());
            }
            case MsgType.GAME_CHAT -> {
                GameChat c = m.payloadAs(GameChat.class);
                if (c.gameId() == gameId && c.spectatorChannel() == spectator) {
                    chatLines.add(c.from() + ": " + c.text());
                    if (!c.from().equals(me.username())) Sounds.play(Sounds.Effect.NOTIFY);
                }
            }
            case MsgType.GAME_START -> {
                GameStart gs = m.payloadAs(GameStart.class);
                if (gs.gameId() != gameId) {
                    ticker.stop();
                    app.showGame(gs, me);
                }
            }
            default -> { /* lobby traffic is ignored while playing */ }
        }
    }

    private void onMoved(MovePlayed mp) {
        if (mp.gameId() != gameId) return;
        fen = mp.fen();
        lastMove = mp.uci();
        if (mp.undone()) {
            sans = new ArrayList<>(mp.sanMoves());
            status.setText("Hamle geri alındı.");
            board.setPosition(mp.fen(), mp.uci(), false);
        } else {
            sans.add(mp.san());
            board.setPosition(mp.fen(), mp.uci(), true);
            playMoveSound(mp.san());
        }
        rebuildMoves();
        updateMaterial();
        whiteMs = mp.whiteMs();
        blackMs = mp.blackMs();
        syncedAt = System.nanoTime();
        hide(offerBar);
        updateStatus();
    }

    private static void playMoveSound(String san) {
        if (san == null) return;
        if (san.contains("+") || san.contains("#")) Sounds.play(Sounds.Effect.CHECK);
        else if (san.startsWith("O-O")) Sounds.play(Sounds.Effect.CASTLE);
        else if (san.contains("x")) Sounds.play(Sounds.Effect.CAPTURE);
        else Sounds.play(Sounds.Effect.MOVE);
    }

    private void onOffer(OfferNotice n) {
        if (n.gameId() != gameId || spectator) return;
        boolean rematch = n.kind() == OfferKind.REMATCH;
        if (over != rematch) return; // draw/takeback only while playing, rematch only afterwards
        String what = switch (n.kind()) {
            case DRAW -> "beraberlik teklifini";
            case TAKEBACK -> "geri alma isteğini";
            case REMATCH -> "rövanş teklifini";
        };
        if (n.answered()) {
            status.setText(n.from() + " " + what + (n.accepted() ? " kabul etti." : " reddetti."));
            if (rematch && !n.accepted() && rematchButton != null) rematchButton.setDisable(true);
            return;
        }
        Sounds.play(Sounds.Effect.NOTIFY);
        Ikon icon = switch (n.kind()) {
            case DRAW -> MaterialDesignH.HANDSHAKE_OUTLINE;
            case TAKEBACK -> MaterialDesignU.UNDO_VARIANT;
            case REMATCH -> MaterialDesignR.REPLAY;
        };
        Label text = new Label(n.from() + switch (n.kind()) {
            case DRAW -> " beraberlik teklif ediyor.";
            case TAKEBACK -> " hamlesini geri almak istiyor.";
            case REMATCH -> " rövanş istiyor.";
        });
        text.setWrapText(true);
        HBox.setHgrow(text, Priority.ALWAYS);
        text.setMaxWidth(Double.MAX_VALUE);
        Button yes = Ui.iconButton(MaterialDesignC.CHECK, "Kabul et");
        yes.getStyleClass().add("primary");
        yes.setOnAction(e -> {
            hide(offerBar);
            call(MsgType.GAME_OFFER_ANSWER, new OfferAnswer(gameId, n.kind(), true));
        });
        Button no = Ui.iconButton(MaterialDesignC.CLOSE, "Reddet");
        no.setOnAction(e -> {
            hide(offerBar);
            call(MsgType.GAME_OFFER_ANSWER, new OfferAnswer(gameId, n.kind(), false));
        });
        offerBar.getChildren().setAll(Ui.icon(icon, 20), text, yes, no);
        show(offerBar);
        // after the game the offer also appears on the result card's side, so bring the panel into view
        if (rematch) app.toast(icon, text.getText());
    }

    private void onEnd(GameEnd end) {
        if (end.gameId() != gameId) return;
        over = true;
        ticker.stop();
        board.setEnabled(false);
        hide(offerBar);
        hide(actions);
        status.setText("");
        renderClocks();

        boolean draw = end.winner() == null;
        boolean won = !spectator && end.winner() == myColor;
        String headline = draw ? "Berabere"
                : spectator ? (end.winner() == PieceColor.WHITE ? "Beyaz kazandı" : "Siyah kazandı")
                : won ? "Kazandın!" : "Kaybettin";
        if (!spectator) Sounds.play(draw ? Sounds.Effect.DRAW : won ? Sounds.Effect.WIN : Sounds.Effect.LOSE);
        else Sounds.play(Sounds.Effect.DRAW);

        Ikon icon = draw ? MaterialDesignH.HANDSHAKE_OUTLINE : (won || spectator) ? MaterialDesignT.TROPHY_OUTLINE : MaterialDesignF.FLAG_OUTLINE;
        Node bigIcon = Ui.icon(icon, 46);
        Label title = new Label(headline);
        title.getStyleClass().addAll("result-title", draw || spectator ? "result-draw" : won ? "result-win" : "result-lose");
        Label how = new Label(end.result() + "  ·  " + end.termination().turkish());
        how.getStyleClass().add("muted");
        VBox card = new VBox(10, bigIcon, title, how);
        card.setAlignment(Pos.CENTER);
        Node elo = eloNode(end.elo());
        if (elo != null) card.getChildren().add(elo);

        Button close = Ui.iconButton(MaterialDesignC.CLOSE, "Tahtaya bak");
        HBox closeRow = new HBox(close);
        closeRow.setAlignment(Pos.TOP_RIGHT);
        card.getChildren().add(0, closeRow);
        card.getChildren().add(resultButtons(true));
        card.getStyleClass().add("result-card");
        card.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

        StackPane overlay = new StackPane(card);
        overlay.getStyleClass().add("board-overlay");
        overlay.setOpacity(0);
        boardArea.getChildren().add(overlay);
        javafx.animation.FadeTransition f = new javafx.animation.FadeTransition(Duration.millis(250), overlay);
        f.setDelay(Duration.millis(350));
        f.setToValue(1);
        f.play();
        close.setOnAction(e -> boardArea.getChildren().remove(overlay));

        endActions.getChildren().setAll(resultButtons(false).getChildren());
        show(endActions);
    }

    /** Rematch / replay / lobby buttons, once for the result card and once for the side panel. */
    private HBox resultButtons(boolean onCard) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER);
        if (!spectator) {
            Button rematch = Ui.button("Rövanş", MaterialDesignR.REPLAY, "primary");
            rematch.setOnAction(e -> call(MsgType.GAME_OFFER, new Offer(gameId, OfferKind.REMATCH))
                    .thenRun(() -> Platform.runLater(() -> {
                        rematch.setDisable(true);
                        status.setText("Rövanş teklifin gönderildi.");
                    })));
            if (onCard) rematchButton = rematch;
            row.getChildren().add(rematch);
        }
        Button replay = Ui.button("Tekrarı izle", MaterialDesignM.MOVIE_OPEN_OUTLINE);
        replay.setOnAction(e -> app.showReplay(gameId, () -> app.showLobby(me)));
        Button back = Ui.button("Lobi", MaterialDesignH.HOME_OUTLINE);
        back.setOnAction(e -> app.showLobby(me));
        row.getChildren().addAll(replay, back);
        return row;
    }

    private Node eloNode(EloChange e) {
        if (e == null || spectator) return null;
        int before = myColor == PieceColor.WHITE ? e.whiteBefore() : e.blackBefore();
        int after = myColor == PieceColor.WHITE ? e.whiteAfter() : e.blackAfter();
        if (after == 0) {
            Label l = new Label("Elo'n ilk 5 kararlı rated oyundan sonra görünecek.");
            l.getStyleClass().add("muted");
            return l;
        }
        int d = after - before;
        Label l = new Label("Elo " + before + " → " + after + "  (" + (d >= 0 ? "+" : "") + d + ")");
        l.getStyleClass().add(d >= 0 ? "elo-up" : "elo-down");
        return l;
    }

    // ------------------------------------------------------------------ rendering

    private void rebuildMoves() {
        moveGrid.getChildren().clear();
        for (int i = 0; i < sans.size(); i++) {
            int row = i / 2;
            if (i % 2 == 0) {
                Label no = new Label((row + 1) + ".");
                no.getStyleClass().add("move-no");
                moveGrid.add(no, 0, row);
            }
            Label mv = new Label(sans.get(i));
            mv.getStyleClass().add("move");
            if (i == sans.size() - 1) mv.getStyleClass().add("move-current");
            moveGrid.add(mv, 1 + i % 2, row);
        }
        if (sans.isEmpty()) {
            Label l = new Label("Henüz hamle yok");
            l.getStyleClass().add("muted");
            moveGrid.add(l, 0, 0, 3, 1);
        }
        moveGrid.applyCss();
        moveGrid.layout();
        Platform.runLater(() -> moveScroll.setVvalue(1.0));
    }

    /** Captured pieces and material lead, worked out from the piece counts in the FEN. */
    private void updateMaterial() {
        String placement = fen.split(" ")[0];
        int[] start = {1, 2, 2, 2, 8}; // Q R B N P
        int[] whiteLeft = new int[5];
        int[] blackLeft = new int[5];
        for (char ch : placement.toCharArray()) {
            int idx = "qrbnp".indexOf(Character.toLowerCase(ch));
            if (idx < 0) continue;
            if (Character.isUpperCase(ch)) whiteLeft[idx]++;
            else blackLeft[idx]++;
        }
        int[] values = {9, 5, 3, 3, 1};
        int whiteMat = 0, blackMat = 0;
        List<String> takenByWhite = new ArrayList<>();
        List<String> takenByBlack = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            whiteMat += whiteLeft[i] * values[i];
            blackMat += blackLeft[i] * values[i];
            for (int k = 0; k < Math.max(0, start[i] - blackLeft[i]); k++) takenByWhite.add(PieceArt.code(false, MATERIAL_ORDER[i]));
            for (int k = 0; k < Math.max(0, start[i] - whiteLeft[i]); k++) takenByBlack.add(PieceArt.code(true, MATERIAL_ORDER[i]));
        }
        whiteCard.setCaptured(takenByWhite, whiteMat - blackMat);
        blackCard.setCaptured(takenByBlack, blackMat - whiteMat);
    }

    private void updateStatus() {
        if (over) return;
        if (spectator) {
            status.setText(board.sideToMove() == PieceColor.WHITE ? "Sıra beyazda." : "Sıra siyahta.");
            return;
        }
        boolean mine = board.sideToMove() == myColor;
        status.setText(mine ? "Sıra sende." : "Rakibin düşünüyor...");
    }

    private void renderClocks() {
        long elapsed = over ? 0 : (System.nanoTime() - syncedAt) / 1_000_000;
        PieceColor turn = board.sideToMove();
        long w = Math.max(0, whiteMs - (turn == PieceColor.WHITE ? elapsed : 0));
        long b = Math.max(0, blackMs - (turn == PieceColor.BLACK ? elapsed : 0));
        whiteCard.setClock(w, !over && turn == PieceColor.WHITE);
        blackCard.setClock(b, !over && turn == PieceColor.BLACK);
        // a soft tick every second of the last ten on the player's own clock
        if (!over && myColor != null && turn == myColor) {
            long mine = myColor == PieceColor.WHITE ? w : b;
            long sec = mine / 1000;
            if (mine < 10_000 && mine > 0 && sec != lastWarnSecond) {
                lastWarnSecond = sec;
                Sounds.play(Sounds.Effect.LOW_TIME);
            }
        }
    }

    private static void toggle(Node l, String cls, boolean on) {
        if (on && !l.getStyleClass().contains(cls)) l.getStyleClass().add(cls);
        if (!on) l.getStyleClass().remove(cls);
    }

    static String format(long ms) {
        long totalSec = ms / 1000;
        long h = totalSec / 3600;
        long m = (totalSec % 3600) / 60;
        long s = totalSec % 60;
        if (h > 0) return String.format("%d:%02d:%02d", h, m, s);
        if (ms < 10_000) return String.format("%d:%02d.%d", m, s, (ms % 1000) / 100);
        return String.format("%d:%02d", m, s);
    }

    public Parent root() {
        return root;
    }

    /** Avatar, name, rank, captured pieces and clock of one side. */
    private static final class PlayerCard {
        final HBox root;
        private final Label clock = new Label();
        private final HBox captured = new HBox(-6);
        private final Label lead = new Label();

        PlayerCard(UserInfo u, PieceColor color, boolean isMe) {
            Label name = new Label(u.username() + (isMe ? " (sen)" : ""));
            name.getStyleClass().add("player-name");
            Label rank = new Label(LobbyView.rankText(u) + " · " + (color == PieceColor.WHITE ? "beyaz" : "siyah"));
            rank.getStyleClass().add("muted");
            lead.getStyleClass().add("material");
            HBox capRow = new HBox(6, captured, lead);
            capRow.setAlignment(Pos.CENTER_LEFT);
            capRow.setMinHeight(18);
            VBox text = new VBox(2, name, rank, capRow);
            text.setMinWidth(0);
            HBox.setHgrow(text, Priority.ALWAYS);
            clock.getStyleClass().add("clock");
            clock.setMinWidth(Region.USE_PREF_SIZE);
            root = new HBox(10, Ui.avatar(u.username(), 38), text, clock);
            root.setAlignment(Pos.CENTER_LEFT);
            root.getStyleClass().add("player-card");
        }

        void setClock(long ms, boolean active) {
            clock.setText(format(ms));
            toggle(clock, "clock-active", active);
            toggle(clock, "clock-low", ms < 20_000);
            toggle(root, "player-card-active", active);
        }

        void setCaptured(List<String> codes, int advantage) {
            captured.getChildren().setAll(codes.stream().map(c -> (Node) PieceArt.view(c, 20)).toList());
            lead.setText(advantage > 0 ? "+" + advantage : "");
        }
    }
}
