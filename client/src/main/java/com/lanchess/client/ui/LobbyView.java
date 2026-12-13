package com.lanchess.client.ui;

import com.lanchess.client.ClientApp;
import com.lanchess.common.model.GameSettings;
import com.lanchess.common.model.Invitation;
import com.lanchess.common.model.OpenGame;
import com.lanchess.common.model.PlayerStatus;
import com.lanchess.common.model.UserInfo;
import com.lanchess.common.protocol.GameLobbyMessages.Challenge;
import com.lanchess.common.protocol.GameLobbyMessages.CreateGame;
import com.lanchess.common.protocol.GameLobbyMessages.GameRef;
import com.lanchess.common.protocol.GameLobbyMessages.InviteDecision;
import com.lanchess.common.protocol.GameLobbyMessages.InviteReceived;
import com.lanchess.common.protocol.GameLobbyMessages.InviteRemoved;
import com.lanchess.common.protocol.GameLobbyMessages.InviteWithdrawn;
import com.lanchess.common.protocol.GameLobbyMessages.OpenGameAdded;
import com.lanchess.common.protocol.GameLobbyMessages.OpenGameRemoved;
import com.lanchess.common.protocol.GameLobbyMessages.RemovalReason;
import com.lanchess.common.protocol.GameMessages.GameStart;
import com.lanchess.common.protocol.GameMessages.LiveGame;
import com.lanchess.common.protocol.GameMessages.LiveGames;
import com.lanchess.common.protocol.GameMessages.OfferAnswer;
import com.lanchess.common.protocol.GameMessages.OfferKind;
import com.lanchess.common.protocol.GameMessages.OfferNotice;
import com.lanchess.common.protocol.LobbyMessages.ChatLine;
import com.lanchess.common.protocol.LobbyMessages.ChatSend;
import com.lanchess.common.protocol.LobbyMessages.PlayerUpdate;
import com.lanchess.common.protocol.LobbyMessages.Snapshot;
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
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.layout.StackPane;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.materialdesign2.MaterialDesignA;
import org.kordamp.ikonli.materialdesign2.MaterialDesignB;
import org.kordamp.ikonli.materialdesign2.MaterialDesignC;
import org.kordamp.ikonli.materialdesign2.MaterialDesignE;
import org.kordamp.ikonli.materialdesign2.MaterialDesignI;
import org.kordamp.ikonli.materialdesign2.MaterialDesignL;
import org.kordamp.ikonli.materialdesign2.MaterialDesignM;
import org.kordamp.ikonli.materialdesign2.MaterialDesignP;
import org.kordamp.ikonli.materialdesign2.MaterialDesignR;
import org.kordamp.ikonli.materialdesign2.MaterialDesignS;
import org.kordamp.ikonli.materialdesign2.MaterialDesignT;
import org.kordamp.ikonli.materialdesign2.MaterialDesignV;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import javafx.util.Duration;
import java.util.Locale;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Lobby: players with live status, open games, invitations, challenges, notices and chat. */
public final class LobbyView {
    private static final long ACTIVITY_THROTTLE_MS = 30_000;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());

    private final ClientApp app;
    private final BorderPane root = new BorderPane();
    private final ObservableList<UserInfo> players = FXCollections.observableArrayList();
    private final ObservableList<ChatLine> chat = FXCollections.observableArrayList();
    private final ObservableList<OpenGame> openGames = FXCollections.observableArrayList();
    private final ObservableList<OpenGame> challenges = FXCollections.observableArrayList();
    private final ObservableList<Invitation> incoming = FXCollections.observableArrayList();
    private final ObservableList<String> notices = FXCollections.observableArrayList();
    private final ObservableList<LiveGame> liveGames = FXCollections.observableArrayList();
    private final Set<Long> myInvited = new HashSet<>();

    private final HBox meChip = new HBox(8);
    private final Label onlineCount = new Label();
    private final ListView<ChatLine> chatList = new ListView<>(chat);
    private final ListView<OpenGame> openList = new ListView<>(openGames);
    private final VBox myGameBox = new VBox(8);
    private final Label myGameLabel = new Label();
    private final Button openButton = Ui.button("Yeni oyun", MaterialDesignP.PLUS, "primary");
    private final Label error = Ui.errorLabel();
    private UserInfo me;
    private OpenGame myGame;
    private long lastActivitySent;

    public LobbyView(ClientApp app, UserInfo me) {
        this.app = app;
        this.me = me;

        root.setTop(topBar());
        root.setLeft(playerPane());
        root.setCenter(gamesPane());
        root.setRight(sidePane());
        root.getStyleClass().add("lobby");

        root.addEventFilter(MouseEvent.MOUSE_MOVED, e -> activity());
        root.addEventFilter(KeyEvent.KEY_PRESSED, e -> activity());

        app.net().onPush(this::onPush);
        Ui.handle(app.net().request(MsgType.LOBBY_GET, null).thenApply(m -> m.payloadAs(Snapshot.class)),
                error, this::applySnapshot);
        refreshLive();
        Timeline liveTimer = new Timeline(new KeyFrame(Duration.seconds(10), e -> refreshLive()));
        liveTimer.setCycleCount(Timeline.INDEFINITE);
        liveTimer.play();
        // stop polling once another screen replaced the lobby
        root.sceneProperty().addListener((obs, old, now) -> {
            if (now == null) liveTimer.stop();
        });
        refreshMe();
        refreshMyGame();
    }

    private void applySnapshot(Snapshot snap) {
        players.setAll(snap.players());
        chat.setAll(snap.chat());
        openGames.setAll(snap.openGames());
        challenges.setAll(snap.challengesToMe());
        myGame = snap.myGame();
        incoming.setAll(snap.invitationsToMyGame());
        myInvited.clear();
        myInvited.addAll(snap.myInvitedGameIds());
        players.stream().filter(p -> p.id() == me.id()).findFirst().ifPresent(p -> me = p);
        sortPlayers();
        scrollChat();
        refreshMe();
        refreshMyGame();
        openList.refresh();
    }

    // ------------------------------------------------------------------ layout

    private Parent topBar() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button logout = Ui.iconButton(MaterialDesignL.LOGOUT, "Çıkış yap");
        logout.setOnAction(e -> app.net().request(MsgType.AUTH_LOGOUT, null)
                .whenComplete((m, err) -> Platform.runLater(() -> {
                    app.net().close();
                    app.showConnect();
                })));
        Button profile = Ui.iconButton(MaterialDesignA.ACCOUNT_CIRCLE_OUTLINE, "Profilim");
        profile.setOnAction(e -> app.showProfile(me.id()));
        Button leaders = Ui.iconButton(MaterialDesignT.TROPHY_OUTLINE, "Liderlik tablosu");
        leaders.setOnAction(e -> app.showLeaderboard());
        Button sound = Ui.iconButton(Sounds.enabled() ? MaterialDesignV.VOLUME_HIGH : MaterialDesignV.VOLUME_OFF, "Sesi aç/kapat");
        sound.setOnAction(e -> {
            Sounds.setEnabled(!Sounds.enabled());
            ((org.kordamp.ikonli.javafx.FontIcon) sound.getGraphic())
                    .setIconCode(Sounds.enabled() ? MaterialDesignV.VOLUME_HIGH : MaterialDesignV.VOLUME_OFF);
            if (Sounds.enabled()) Sounds.play(Sounds.Effect.MOVE);
        });
        Button about = Ui.iconButton(MaterialDesignI.INFORMATION_OUTLINE, "Hakkında");
        about.setOnAction(e -> showAbout());
        meChip.getStyleClass().add("user-chip");
        meChip.setAlignment(Pos.CENTER_LEFT);
        meChip.setOnMouseClicked(e -> app.showProfile(me.id()));
        meChip.setStyle("-fx-cursor: hand;");
        HBox bar = new HBox(6, Brand.wordmark(30), spacer, meChip, new Region(), profile, leaders, sound, about, logout);
        HBox.setMargin(meChip, new Insets(0, 10, 0, 0));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("top-bar");
        return bar;
    }

    private void showAbout() {
        Label text = new Label(Brand.NAME + " — yerel ağda çok oyunculu satranç.\n\n"
                + "Taş görselleri: \"cburnett\" seti, Colin M.L. Burnett, CC BY-SA 3.0.\n"
                + "İkonlar: Material Design Icons (Ikonli), Apache 2.0.\n"
                + "Satranç kuralları: chesslib (Apache 2.0).\n"
                + "Sesler uygulama içinde üretilir.");
        text.setWrapText(true);
        text.setPrefWidth(420);
        Alert a = new Alert(Alert.AlertType.NONE, "", new ButtonType("Kapat", ButtonBar.ButtonData.CANCEL_CLOSE));
        a.setHeaderText(Brand.NAME);
        a.setGraphic(Brand.logo(48));
        a.getDialogPane().setContent(text);
        Ui.style(a, root.getScene().getWindow(), "Hakkında");
        a.show();
    }

    private Parent playerPane() {
        ListView<UserInfo> list = new ListView<>(players);
        list.setCellFactory(v -> new PlayerCell());
        list.getStyleClass().add("list-box");
        VBox.setVgrow(list, Priority.ALWAYS);
        Label hint = new Label("Sağ tık: profil · ⚔: meydan oku");
        hint.getStyleClass().add("muted");
        onlineCount.getStyleClass().add("muted");
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox head = new HBox(8, Ui.section("OYUNCULAR"), grow, onlineCount);
        head.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(10, head, list, hint);
        box.setPrefWidth(270);
        box.setMinWidth(230);
        box.setPadding(new Insets(16, 8, 16, 16));
        return box;
    }

    private Parent gamesPane() {
        openButton.setOnAction(e -> openGame());
        openList.setCellFactory(v -> new OpenGameCell());
        openList.setPlaceholder(Ui.emptyState(MaterialDesignC.CHESS_KNIGHT,
                "Şu an rakip bekleyen oyun yok.\n\"Yeni oyun\" ile sen aç ya da bir oyuncuya meydan oku."));
        openList.getStyleClass().add("list-box");
        VBox.setVgrow(openList, Priority.ALWAYS);

        myGameBox.getStyleClass().add("card");
        ListView<Invitation> inviteList = new ListView<>(incoming);
        inviteList.setCellFactory(v -> new InvitationCell());
        inviteList.setPlaceholder(Ui.emptyState(MaterialDesignE.EMAIL_OUTLINE, "Henüz davet gelmedi."));
        inviteList.setPrefHeight(150);
        Button cancel = Ui.button("İptal et", MaterialDesignC.CLOSE, "danger");
        cancel.setOnAction(e -> {
            if (myGame != null) call(MsgType.GAME_CANCEL, new GameRef(myGame.id())).thenRun(() -> Platform.runLater(() -> {
                myGame = null;
                incoming.clear();
                refreshMyGame();
            }));
        });
        myGameLabel.setWrapText(true);
        javafx.scene.control.ProgressIndicator waiting = new javafx.scene.control.ProgressIndicator();
        waiting.setPrefSize(18, 18);
        Region g0 = new Region();
        HBox.setHgrow(g0, Priority.ALWAYS);
        HBox myHead = new HBox(8, waiting, Ui.section("OYUNUN"), g0, cancel);
        myHead.setAlignment(Pos.CENTER_LEFT);
        myGameBox.getChildren().addAll(myHead, myGameLabel, inviteList);

        Region g1 = new Region();
        HBox.setHgrow(g1, Priority.ALWAYS);
        HBox header = new HBox(12, Ui.section("AÇIK OYUNLAR"), g1, openButton);
        header.setAlignment(Pos.CENTER_LEFT);

        ListView<LiveGame> liveList = new ListView<>(liveGames);
        liveList.setCellFactory(v -> new LiveGameCell());
        liveList.setPlaceholder(Ui.emptyState(MaterialDesignT.TELEVISION_PLAY, "Şu an izlenebilir oyun yok."));
        liveList.getStyleClass().add("list-box");
        liveList.setPrefHeight(170);
        Button refresh = Ui.iconButton(MaterialDesignR.REFRESH, "Yenile");
        refresh.setOnAction(e -> refreshLive());
        Region g2 = new Region();
        HBox.setHgrow(g2, Priority.ALWAYS);
        HBox liveHeader = new HBox(12, Ui.section("CANLI OYUNLAR"), g2, refresh);
        liveHeader.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(10, myGameBox, header, openList, liveHeader, liveList, error);
        box.setPadding(new Insets(16, 8, 16, 8));
        return box;
    }

    private Parent sidePane() {
        ListView<OpenGame> challengeList = new ListView<>(challenges);
        challengeList.setCellFactory(v -> new ChallengeCell());
        challengeList.setPlaceholder(Ui.emptyState(MaterialDesignS.SWORD_CROSS, "Meydan okuma yok."));
        challengeList.getStyleClass().add("list-box");
        challengeList.setPrefHeight(130);

        ListView<String> noticeList = new ListView<>(notices);
        noticeList.setPlaceholder(Ui.emptyState(MaterialDesignB.BELL_OUTLINE, "Bildirim yok."));
        noticeList.getStyleClass().add("list-box");
        noticeList.setPrefHeight(120);
        noticeList.setCellFactory(v -> new FitCell<>() {
            @Override
            protected void updateItem(String s, boolean empty) {
                super.updateItem(s, empty);
                setText(empty ? null : s);
                setWrapText(true);
                getStyleClass().remove("muted");
                if (!empty) getStyleClass().add("muted");
            }
        });

        chatList.setCellFactory(v -> new FitCell<>() {
            @Override
            protected void updateItem(ChatLine line, boolean empty) {
                super.updateItem(line, empty);
                setText(null);
                if (empty || line == null) {
                    setGraphic(null);
                    return;
                }
                Label who = new Label(line.from());
                who.getStyleClass().add("player-name");
                Label at = new Label(TIME.format(Instant.ofEpochMilli(line.at())));
                at.getStyleClass().add("muted");
                Label text = new Label(line.text());
                text.setWrapText(true);
                setGraphic(new VBox(1, new HBox(6, who, at), text));
            }
        });
        chatList.setPlaceholder(Ui.emptyState(MaterialDesignM.MESSAGE_TEXT_OUTLINE, "Sohbet sessiz. İlk mesajı sen yaz!"));
        chatList.getStyleClass().add("list-box");
        VBox.setVgrow(chatList, Priority.ALWAYS);
        TextField input = new TextField();
        input.setPromptText("Lobiye mesaj yaz...");
        HBox.setHgrow(input, Priority.ALWAYS);
        Button send = Ui.iconButton(MaterialDesignS.SEND, "Gönder");
        Runnable doSend = () -> {
            String text = input.getText().strip();
            if (text.isEmpty()) return;
            input.clear();
            call(MsgType.LOBBY_CHAT_SEND, new ChatSend(text));
        };
        send.setOnAction(e -> doSend.run());
        input.setOnAction(e -> doSend.run());
        HBox inputRow = new HBox(6, input, send);
        inputRow.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(10,
                Ui.section("SANA MEYDAN OKUMALAR"), challengeList,
                Ui.section("BİLDİRİMLER"), noticeList,
                Ui.section("LOBİ SOHBETİ"), chatList, inputRow);
        box.setPrefWidth(330);
        box.setMinWidth(280);
        box.setPadding(new Insets(16, 16, 16, 8));
        return box;
    }

    // ------------------------------------------------------------------ actions

    private CompletableFuture<Message> call(String type, Object payload) {
        CompletableFuture<Message> f = app.net().request(type, payload);
        Ui.handle(f, error, m -> {});
        return f;
    }

    private void openGame() {
        Optional<GameSettings> s = GameSettingsDialog.show(root.getScene().getWindow(), "Yeni oyun aç", "Oyunu aç");
        s.ifPresent(settings -> call(MsgType.GAME_OPEN, new CreateGame(settings))
                .thenAccept(m -> Platform.runLater(() -> {
                    myGame = m.payloadAs(OpenGameAdded.class).game();
                    incoming.clear();
                    myInvited.clear(); // the server withdrew them
                    refreshMyGame();
                    openList.refresh();
                })));
    }

    private void challenge(UserInfo target) {
        Optional<GameSettings> s = GameSettingsDialog.show(root.getScene().getWindow(),
                target.username() + " oyuncusuna meydan oku", "Meydan oku");
        s.ifPresent(settings -> call(MsgType.CHALLENGE_SEND, new Challenge(target.id(), settings))
                .thenAccept(m -> Platform.runLater(() -> {
                    myGame = m.payloadAs(OpenGameAdded.class).game();
                    incoming.clear();
                    myInvited.clear();
                    refreshMyGame();
                    openList.refresh();
                })));
    }

    private void toggleInvite(OpenGame g) {
        if (myInvited.contains(g.id())) {
            call(MsgType.INVITE_WITHDRAW, new GameRef(g.id())).thenRun(() -> Platform.runLater(() -> {
                myInvited.remove(g.id());
                openList.refresh();
            }));
        } else {
            call(MsgType.INVITE_SEND, new GameRef(g.id())).thenRun(() -> Platform.runLater(() -> {
                myInvited.add(g.id());
                openList.refresh();
            }));
        }
    }

    // ------------------------------------------------------------------ pushes

    private void onPush(Message m) {
        switch (m.type()) {
            case MsgType.LOBBY_PLAYER -> upsert(m.payloadAs(PlayerUpdate.class).player());
            case MsgType.LOBBY_CHAT -> {
                chat.add(m.payloadAs(ChatLine.class));
                if (chat.size() > 200) chat.remove(0);
                scrollChat();
            }
            case MsgType.OPEN_GAME_ADDED -> {
                OpenGame g = m.payloadAs(OpenGameAdded.class).game();
                if (g.isChallenge()) {
                    challenges.add(g);
                    notice(MaterialDesignS.SWORD_CROSS, g.host().username() + " sana meydan okudu (" + g.settings().timeLabel() + ").");
                } else if (g.host().id() != me.id()) {
                    openGames.add(g);
                }
            }
            case MsgType.OPEN_GAME_REMOVED -> onGameRemoved(m.payloadAs(OpenGameRemoved.class));
            case MsgType.INVITE_RECEIVED -> {
                Invitation inv = m.payloadAs(InviteReceived.class).invitation();
                incoming.add(inv);
                notice(MaterialDesignE.EMAIL_OUTLINE, inv.from().username() + " oyununa davet attı.");
            }
            case MsgType.INVITE_WITHDRAWN -> {
                InviteWithdrawn w = m.payloadAs(InviteWithdrawn.class);
                incoming.removeIf(i -> i.from().id() == w.userId());
                notice(w.username() + " daveti kalktı: " + reasonText(w.reason()));
            }
            case MsgType.INVITE_REMOVED -> {
                InviteRemoved r = m.payloadAs(InviteRemoved.class);
                myInvited.remove(r.gameId());
                openList.refresh();
                if (r.reason() != RemovalReason.PLAYER_BUSY) {
                    notice(r.hostName() + " oyununa attığın davet silindi: " + reasonText(r.reason()));
                }
            }
            case MsgType.GAME_START -> onGameStart(m.payloadAs(GameStart.class));
            case MsgType.GAME_OFFER_NOTICE -> onRematch(m.payloadAs(OfferNotice.class));
            default -> { /* other screens */ }
        }
    }

    private void onGameRemoved(OpenGameRemoved r) {
        openGames.removeIf(g -> g.id() == r.gameId());
        boolean wasChallengeToMe = challenges.removeIf(g -> g.id() == r.gameId());
        if (wasChallengeToMe && r.reason() != RemovalReason.GAME_STARTED_WITH_OTHER) {
            notice("Sana yapılan meydan okuma kalktı: " + reasonText(r.reason()));
        }
        if (myGame != null && myGame.id() == r.gameId()) {
            if (r.reason() == RemovalReason.DECLINED) notice("Meydan okuman reddedildi.");
            else if (r.reason() == RemovalReason.PLAYER_BUSY || r.reason() == RemovalReason.DISCONNECTED) {
                notice("Meydan okuman iptal oldu: " + reasonText(r.reason()));
            }
            myGame = null;
            incoming.clear();
            refreshMyGame();
        }
    }

    private void onGameStart(GameStart gs) {
        myGame = null;
        incoming.clear();
        challenges.clear();
        myInvited.clear();
        refreshMyGame();
        app.showGame(gs, me);
    }

    /** A former opponent asks for a rematch while we are back in the lobby. */
    private void onRematch(OfferNotice n) {
        if (n.kind() != OfferKind.REMATCH) return;
        if (n.answered()) {
            notice(n.from() + " rövanş teklifini " + (n.accepted() ? "kabul etti." : "reddetti."));
            return;
        }
        notice(MaterialDesignR.REPLAY, n.from() + " rövanş istiyor.");
        ButtonType yes = new ButtonType("Kabul", ButtonBar.ButtonData.YES);
        ButtonType no = new ButtonType("Reddet", ButtonBar.ButtonData.NO);
        Alert a = new Alert(Alert.AlertType.CONFIRMATION, n.from() + " seninle rövanş oynamak istiyor.", yes, no);
        a.setHeaderText("Rövanş teklifi");
        a.setGraphic(Ui.icon(MaterialDesignR.REPLAY, 30));
        Ui.style(a, root.getScene().getWindow(), "Rövanş");
        a.setOnHidden(e -> call(MsgType.GAME_OFFER_ANSWER,
                new OfferAnswer(n.gameId(), OfferKind.REMATCH, a.getResult() == yes)));
        a.show();
    }

    private void refreshLive() {
        app.net().request(MsgType.LIVE_GAMES_GET, null)
                .thenAccept(m -> Platform.runLater(() -> liveGames.setAll(m.payloadAs(LiveGames.class).games())));
    }

    private void watch(LiveGame g) {
        call(MsgType.SPECTATE_START, new com.lanchess.common.protocol.GameMessages.GameRef(g.gameId()))
                .thenAccept(m -> Platform.runLater(() -> app.showGame(m.payloadAs(GameStart.class), me)));
    }

    private static String reasonText(RemovalReason r) {
        return switch (r) {
            case HOST_CANCELLED -> "oyun sahibi oyunu iptal etti.";
            case REJECTED -> "oyun sahibi daveti reddetti.";
            case GAME_STARTED_WITH_OTHER -> "oyun sahibi başka biriyle oyuna başladı.";
            case WITHDRAWN -> "davet geri çekildi.";
            case PLAYER_BUSY -> "oyuncu başka bir oyuna geçti.";
            case DISCONNECTED -> "oyuncunun bağlantısı koptu.";
            case DECLINED -> "reddedildi.";
        };
    }

    private void notice(String text) {
        notice(MaterialDesignB.BELL_OUTLINE, text);
    }

    /** Adds a line to the notices list and pops it up as a toast with a sound. */
    private void notice(Ikon icon, String text) {
        notices.add(0, TIME.format(Instant.now()) + "  " + text);
        if (notices.size() > 50) notices.remove(notices.size() - 1);
        app.toast(icon, text);
        Sounds.play(Sounds.Effect.NOTIFY);
    }

    // ------------------------------------------------------------------ state helpers

    private void upsert(UserInfo u) {
        int i = indexOf(u.id());
        if (i >= 0) players.set(i, u);
        else players.add(u);
        sortPlayers();
        if (u.id() == me.id()) {
            me = u;
            refreshMe();
            openList.refresh();
        }
    }

    private int indexOf(long id) {
        for (int i = 0; i < players.size(); i++) if (players.get(i).id() == id) return i;
        return -1;
    }

    private void sortPlayers() {
        players.sort(Comparator.comparing((UserInfo u) -> !u.status().isOnline())
                .thenComparing(u -> u.username().toLowerCase()));
        long online = players.stream().filter(u -> u.status().isOnline()).count();
        onlineCount.setText(online + " aktif · " + (players.size() - online) + " offline");
    }

    private void refreshMe() {
        app.rememberUser(me);
        Label name = new Label(me.username());
        name.getStyleClass().add("player-name");
        Circle dot = new Circle(4);
        dot.getStyleClass().addAll("status-" + me.status().name().toLowerCase(Locale.ROOT));
        Label detail = new Label(rankText(me) + " · " + statusText(me.status()));
        detail.getStyleClass().add("muted");
        HBox line = new HBox(5, dot, detail);
        line.setAlignment(Pos.CENTER_LEFT);
        meChip.getChildren().setAll(Ui.avatar(me.username(), 30), new VBox(0, name, line));
    }

    private void refreshMyGame() {
        boolean hosting = myGame != null;
        myGameBox.setVisible(hosting);
        myGameBox.setManaged(hosting);
        openButton.setDisable(hosting);
        if (hosting) {
            String target = "";
            if (myGame.isChallenge()) {
                target = players.stream().filter(p -> p.id() == myGame.challengeTargetId())
                        .map(p -> " → meydan okuma: " + p.username()).findFirst().orElse(" → meydan okuma");
            }
            myGameLabel.setText(GameSettingsDialog.describe(myGame.settings()) + target
                    + (myGame.isChallenge() ? "\nCevap bekleniyor..." : "\nRakip bekleniyor. Gelen davetlerden birini seç."));
        }
    }

    private void scrollChat() {
        if (!chat.isEmpty()) chatList.scrollTo(chat.size() - 1);
    }

    private void activity() {
        long now = System.currentTimeMillis();
        if (now - lastActivitySent < ACTIVITY_THROTTLE_MS) return;
        lastActivitySent = now;
        app.net().request(MsgType.LOBBY_ACTIVITY, null);
    }

    static String rankText(UserInfo u) {
        return u.ranked() ? u.title() + " (" + u.elo() + ")" : "Unranked";
    }

    static String recordText(UserInfo u) {
        return u.wins() + "G " + u.losses() + "M " + u.draws() + "B";
    }

    static String statusText(PlayerStatus s) {
        return switch (s) {
            case OFFLINE -> "Offline";
            case IDLE -> "Aktif";
            case AWAY -> "Uzakta";
            case WAITING -> "Rakip bekliyor";
            case IN_GAME -> "Oyunda";
        };
    }

    // ------------------------------------------------------------------ cells

    private final class PlayerCell extends FitCell<UserInfo> {
        @Override
        protected void updateItem(UserInfo u, boolean empty) {
            super.updateItem(u, empty);
            setText(null);
            setContextMenu(null);
            if (empty || u == null) {
                setGraphic(null);
                return;
            }
            Circle dot = new Circle(5);
            dot.getStyleClass().addAll("status-dot", "status-" + u.status().name().toLowerCase(Locale.ROOT));
            StackPane avatar = new StackPane(Ui.avatar(u.username(), 34), dot);
            StackPane.setAlignment(dot, Pos.BOTTOM_RIGHT);
            avatar.setMaxSize(36, 36);
            Label name = new Label(u.username() + (u.id() == me.id() ? " (sen)" : ""));
            name.getStyleClass().add("player-name");
            Label detail = new Label(rankText(u) + " · " + statusText(u.status()));
            detail.getStyleClass().add("muted");
            VBox text = new VBox(1, name, detail);
            text.setMinWidth(0);
            HBox.setHgrow(text, Priority.ALWAYS);
            HBox row = new HBox(10, avatar, text);
            row.setAlignment(Pos.CENTER_LEFT);
            if (!u.status().isOnline()) row.setOpacity(0.5);

            MenuItem prof = new MenuItem("Profili gör", Ui.icon(MaterialDesignA.ACCOUNT_OUTLINE, 16));
            prof.setOnAction(e -> app.showProfile(u.id()));
            ContextMenu menu = new ContextMenu(prof);
            if (u.id() != me.id() && u.status().isFree()) {
                MenuItem ch = new MenuItem("Meydan oku...", Ui.icon(MaterialDesignS.SWORD_CROSS, 16));
                ch.setOnAction(e -> challenge(u));
                menu.getItems().add(0, ch);
                Button sword = Ui.iconButton(MaterialDesignS.SWORD_CROSS, "Meydan oku");
                sword.setOnAction(e -> challenge(u));
                sword.visibleProperty().bind(hoverProperty());
                row.getChildren().add(sword);
            }
            setContextMenu(menu);
            setGraphic(row);
        }
    }

    /** Badges for time control, speed and rated/casual. */
    private static HBox settingsBadges(GameSettings s) {
        HBox b = new HBox(6, Ui.badge(s.timeLabel() + " · " + s.speed(), "speed"),
                s.rated() ? Ui.badge("Rated", "rated") : Ui.badge("Casual", "casual"));
        b.setAlignment(Pos.CENTER_LEFT);
        return b;
    }

    /** "Host: Beyaz · izleyici, sohbet" — the part of describe() the badges do not show. */
    private static String extras(GameSettings s) {
        String d = GameSettingsDialog.describe(s);
        int i = d.indexOf("Host:");
        return i < 0 ? d : d.substring(i);
    }

    private final class OpenGameCell extends FitCell<OpenGame> {
        @Override
        protected void updateItem(OpenGame g, boolean empty) {
            super.updateItem(g, empty);
            setText(null);
            if (empty || g == null) {
                setGraphic(null);
                return;
            }
            Label host = new Label(g.host().username() + "  ·  " + rankText(g.host()));
            host.getStyleClass().add("player-name");
            Label extra = new Label(extras(g.settings()));
            extra.getStyleClass().add("muted");
            boolean invited = myInvited.contains(g.id());
            Button b = invited ? Ui.button("Daveti geri çek", MaterialDesignC.CLOSE)
                    : Ui.button("Davet at", MaterialDesignE.EMAIL_SEND_OUTLINE, "primary");
            b.setDisable(myGame != null || !me.status().isFree() && !invited);
            b.setOnAction(e -> toggleInvite(g));
            HBox left = new HBox(10, Ui.avatar(g.host().username(), 34), new VBox(4, host, settingsBadges(g.settings()), extra));
            left.setAlignment(Pos.CENTER_LEFT);
            setGraphic(row(left, b));
        }
    }

    private final class InvitationCell extends FitCell<Invitation> {
        @Override
        protected void updateItem(Invitation inv, boolean empty) {
            super.updateItem(inv, empty);
            setText(null);
            if (empty || inv == null) {
                setGraphic(null);
                return;
            }
            UserInfo u = inv.from();
            Label name = new Label(u.username() + "  ·  " + rankText(u));
            name.getStyleClass().add("player-name");
            Label stats = new Label(recordText(u) + " · " + u.ratedGames() + " rated oyun");
            stats.getStyleClass().add("muted");
            Button start = Ui.button("Başlat", MaterialDesignP.PLAY, "primary");
            start.setOnAction(e -> call(MsgType.INVITE_ACCEPT, new InviteDecision(inv.gameId(), u.id())));
            Button reject = Ui.iconButton(MaterialDesignC.CLOSE, "Reddet");
            reject.setOnAction(e -> call(MsgType.INVITE_REJECT, new InviteDecision(inv.gameId(), u.id()))
                    .thenRun(() -> Platform.runLater(() -> incoming.remove(inv))));
            HBox left = new HBox(10, Ui.avatar(u.username(), 32), new VBox(2, name, stats));
            left.setAlignment(Pos.CENTER_LEFT);
            HBox right = new HBox(6, start, reject);
            right.setAlignment(Pos.CENTER_RIGHT);
            setGraphic(row(left, right));
        }
    }

    private final class ChallengeCell extends FitCell<OpenGame> {
        @Override
        protected void updateItem(OpenGame g, boolean empty) {
            super.updateItem(g, empty);
            setText(null);
            if (empty || g == null) {
                setGraphic(null);
                return;
            }
            Label who = new Label(g.host().username());
            who.getStyleClass().add("player-name");
            Label extra = new Label(extras(g.settings()));
            extra.getStyleClass().add("muted");
            Button accept = Ui.iconButton(MaterialDesignC.CHECK, "Kabul et");
            accept.getStyleClass().add("primary");
            accept.setOnAction(e -> call(MsgType.CHALLENGE_ACCEPT, new GameRef(g.id())));
            Button decline = Ui.iconButton(MaterialDesignC.CLOSE, "Reddet");
            decline.setOnAction(e -> call(MsgType.CHALLENGE_DECLINE, new GameRef(g.id()))
                    .thenRun(() -> Platform.runLater(() -> challenges.remove(g))));
            setGraphic(row(new VBox(4, who, settingsBadges(g.settings()), extra), new HBox(4, accept, decline)));
        }
    }

    private final class LiveGameCell extends FitCell<LiveGame> {
        @Override
        protected void updateItem(LiveGame g, boolean empty) {
            super.updateItem(g, empty);
            setText(null);
            if (empty || g == null) {
                setGraphic(null);
                return;
            }
            Label who = new Label(g.white().username() + "  vs  " + g.black().username());
            who.getStyleClass().add("player-name");
            Label detail = new Label((g.ply() + 1) / 2 + ". hamle · " + g.spectators() + " izleyici");
            detail.getStyleClass().add("muted");
            Button watch = Ui.button("İzle", MaterialDesignE.EYE_OUTLINE);
            watch.setDisable(me.status() == PlayerStatus.IN_GAME);
            watch.setOnAction(e -> watch(g));
            HBox info = new HBox(8, settingsBadges(g.settings()), detail);
            info.setAlignment(Pos.CENTER_LEFT);
            setGraphic(row(new VBox(4, who, info), watch));
        }
    }

    /** Text on the left takes the free width and wraps; actions stay visible on the right. */
    private static Node row(Region left, Node right) {
        left.setMinWidth(0);
        left.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(left, Priority.ALWAYS);
        for (Node n : left.getChildrenUnmodifiable()) {
            if (n instanceof Label l) l.setWrapText(true);
        }
        keepFullWidth(right);
        HBox row = new HBox(8, left, right);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** Buttons never shrink to "...". */
    private static void keepFullWidth(Node n) {
        if (n instanceof Region r) r.setMinWidth(Region.USE_PREF_SIZE);
        if (n instanceof javafx.scene.Parent p) p.getChildrenUnmodifiable().forEach(LobbyView::keepFullWidth);
    }

    /** A list cell that is as wide as its list, so long text wraps instead of scrolling sideways. */
    private static class FitCell<T> extends ListCell<T> {
        FitCell() {
            setPrefWidth(0);
        }
    }

    public Parent root() {
        return root;
    }
}
