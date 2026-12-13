package com.lanchess.client;

import com.lanchess.client.net.NetworkClient;
import com.lanchess.client.ui.AuthView;
import com.lanchess.client.ui.Brand;
import com.lanchess.client.ui.ConnectView;
import com.lanchess.client.ui.GameView;
import com.lanchess.client.ui.LeaderboardView;
import com.lanchess.client.ui.LobbyView;
import com.lanchess.client.ui.ProfileView;
import com.lanchess.client.ui.ReplayView;
import com.lanchess.client.ui.Sounds;
import com.lanchess.client.ui.Toast;
import com.lanchess.client.ui.Ui;
import com.lanchess.common.model.UserInfo;
import com.lanchess.common.protocol.GameMessages.GameStart;
import com.lanchess.common.protocol.MsgType;
import javafx.animation.FadeTransition;
import javafx.application.Application;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.materialdesign2.MaterialDesignL;

/** Entry point and screen navigation. */
public final class ClientApp extends Application {
    private final NetworkClient net = new NetworkClient();
    private final StackPane content = new StackPane();
    private final Toast toast = new Toast();
    private Stage stage;
    private UserInfo currentUser;

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        Sounds.init();
        net.onDisconnect(this::onConnectionLost);
        StackPane root = new StackPane(content, toast.layer());
        root.getStyleClass().add("app-root");
        Scene scene = new Scene(root, 1240, 800);
        scene.getStylesheets().add(Ui.STYLESHEET);
        stage.setMinWidth(980);
        stage.setMinHeight(660);
        stage.getIcons().setAll(Brand.stageIcons());
        stage.setTitle(Brand.NAME);
        stage.setScene(scene);
        content.getChildren().setAll(new ConnectView(this).root());
        stage.show();
    }

    public NetworkClient net() {
        return net;
    }

    public Stage stage() {
        return stage;
    }

    /** Replaces the current screen with a short fade-in. */
    public void show(Parent root) {
        content.getChildren().setAll(root);
        root.setOpacity(0);
        FadeTransition f = new FadeTransition(Duration.millis(160), root);
        f.setToValue(1);
        f.play();
    }

    public void toast(Ikon icon, String text) {
        toast.show(icon, text);
    }

    public void showConnect() {
        stage.setTitle(Brand.NAME);
        show(new ConnectView(this).root());
    }

    public void showAuth(String serverLabel) {
        show(new AuthView(this, serverLabel).root());
    }

    /** @param me the logged-in user, or null to reuse the last known one */
    public void showLobby(UserInfo me) {
        if (me != null) currentUser = me;
        stage.setTitle(Brand.NAME + " — " + currentUser.username());
        show(new LobbyView(this, currentUser).root());
    }

    public void showProfile(long userId) {
        show(new ProfileView(this, userId).root());
    }

    public void showReplay(long gameId, Runnable back) {
        show(new ReplayView(this, gameId, back).root());
    }

    public void showLeaderboard() {
        show(new LeaderboardView(this).root());
    }

    public UserInfo currentUser() {
        return currentUser;
    }

    /** The lobby calls this whenever it learns fresher stats for the logged-in user. */
    public void rememberUser(UserInfo me) {
        this.currentUser = me;
    }

    /**
     * For screens outside the lobby and the board: a game can still start meanwhile (a host accepted
     * one of our invitations), so jump to the board when it does.
     */
    public void useBackgroundPushes() {
        net.onPush(m -> {
            if (MsgType.GAME_START.equals(m.type())) showGame(m.payloadAs(GameStart.class), currentUser);
        });
    }

    public void showGame(GameStart gs, UserInfo me) {
        if (me != null) currentUser = me;
        show(new GameView(this, currentUser, gs).root());
    }

    private void onConnectionLost() {
        showConnect();
        Alert a = new Alert(Alert.AlertType.WARNING, "Sunucu bağlantısı koptu. Tekrar bağlanabilirsin.",
                new javafx.scene.control.ButtonType("Tamam", javafx.scene.control.ButtonBar.ButtonData.OK_DONE));
        a.setHeaderText("Bağlantı koptu");
        Ui.style(a, stage, Brand.NAME);
        a.show();
        toast(MaterialDesignL.LAN_DISCONNECT, "Sunucu bağlantısı koptu.");
    }

    @Override
    public void stop() {
        net.close();
    }
}
