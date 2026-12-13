package com.lanchess.client.ui;

import com.lanchess.client.ClientApp;
import com.lanchess.client.net.ServerFinder;
import com.lanchess.common.protocol.Discovery;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.materialdesign2.MaterialDesignL;
import org.kordamp.ikonli.materialdesign2.MaterialDesignM;
import org.kordamp.ikonli.materialdesign2.MaterialDesignR;
import org.kordamp.ikonli.materialdesign2.MaterialDesignS;

import java.util.List;
import java.util.prefs.Preferences;

/** Welcome screen: finds servers on the LAN by itself, or takes an address by hand. */
public final class ConnectView {
    private static final Preferences PREFS = Preferences.userNodeForPackage(ConnectView.class);

    private final ClientApp app;
    private final StackPane root = new StackPane();
    private final VBox serverList = new VBox(8);
    private final Label status = Ui.errorLabel();
    private final ProgressIndicator spinner = new ProgressIndicator();
    private final Button searchAgain = Ui.button("Tekrar ara", MaterialDesignR.RADAR, "ghost");
    private final TextField host = new TextField(PREFS.get("host", "127.0.0.1"));
    private final TextField port = new TextField(PREFS.get("port", "5555"));
    private boolean busy;

    public ConnectView(ClientApp app) {
        this.app = app;

        Label pick = Ui.section("AĞDAKİ SUNUCULAR");
        spinner.setPrefSize(18, 18);
        searchAgain.setOnAction(e -> search());
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox listHeader = new HBox(8, pick, spinner, grow, searchAgain);
        listHeader.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(14, listHeader, serverList, recentShortcut(), manualSection(), status);
        card.getStyleClass().addAll("card", "auth-card");
        card.setMaxWidth(460);
        card.setMinWidth(460);

        VBox column = new VBox(28, Brand.hero(96), card);
        column.setAlignment(Pos.CENTER);
        column.setMaxWidth(460);
        root.getChildren().add(column);
        root.getStyleClass().add("page");

        search();
    }

    private Node recentShortcut() {
        String last = PREFS.get("lastServer", null);
        if (last == null) return new Region();
        Hyperlink link = new Hyperlink("Son sunucu: " + last + "  ·  Bağlan");
        link.setGraphic(Ui.icon(MaterialDesignS.SERVER_NETWORK, 16));
        link.setOnAction(e -> {
            int i = last.lastIndexOf(':');
            connect(last.substring(0, i), Integer.parseInt(last.substring(i + 1)));
        });
        return link;
    }

    private Node manualSection() {
        port.setPrefColumnCount(6);
        host.setPromptText("ör. 192.168.1.7");
        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(10);
        form.addRow(0, new Label("Adres"), host);
        form.addRow(1, new Label("Port"), port);
        GridPane.setHgrow(host, Priority.ALWAYS);
        Button connect = Ui.button("Bağlan", MaterialDesignL.LAN_CONNECT, "primary");
        connect.setDefaultButton(true);
        connect.setOnAction(e -> {
            int p;
            try {
                p = Integer.parseInt(port.getText().trim());
            } catch (NumberFormatException ex) {
                Ui.error(status, "Port bir sayı olmalı.");
                return;
            }
            connect(host.getText().trim(), p);
        });
        VBox body = new VBox(12, form, connect);
        body.setVisible(false);
        body.setManaged(false);

        Hyperlink toggle = new Hyperlink("Sunucu listede yok mu? Adresi elle gir");
        toggle.setOnAction(e -> {
            boolean show = !body.isVisible();
            body.setVisible(show);
            body.setManaged(show);
            if (show) host.requestFocus();
        });
        return new VBox(10, toggle, body);
    }

    private void search() {
        spinner.setVisible(true);
        searchAgain.setDisable(true);
        serverList.getChildren().setAll(placeholder("Yerel ağda sunucu aranıyor..."));
        Task<List<ServerFinder.Found>> task = new Task<>() {
            @Override
            protected List<ServerFinder.Found> call() throws Exception {
                return ServerFinder.find(Discovery.DEFAULT_PORT, 1500);
            }
        };
        task.setOnSucceeded(ev -> {
            spinner.setVisible(false);
            searchAgain.setDisable(false);
            List<ServerFinder.Found> list = task.getValue();
            if (list.isEmpty()) {
                serverList.getChildren().setAll(placeholder("Sunucu bulunamadı. Sunucunun açık olduğundan ve aynı ağda olduğunuzdan emin ol."));
            } else {
                serverList.getChildren().setAll(list.stream().map(this::serverCard).toList());
            }
        });
        task.setOnFailed(ev -> {
            spinner.setVisible(false);
            searchAgain.setDisable(false);
            serverList.getChildren().setAll(placeholder("Arama başarısız: " + Ui.describe(task.getException())));
        });
        Thread.ofVirtual().start(task);
    }

    private Node placeholder(String text) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.getStyleClass().add("muted");
        return l;
    }

    private Node serverCard(ServerFinder.Found f) {
        Label name = new Label(f.name());
        name.getStyleClass().add("player-name");
        Label addr = new Label(f.host() + ":" + f.port());
        addr.getStyleClass().add("muted");
        VBox text = new VBox(2, name, addr);
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        Button go = Ui.button("Bağlan", MaterialDesignL.LOGIN, "primary");
        go.setOnAction(e -> connect(f.host(), f.port()));
        HBox row = new HBox(12, Ui.icon(MaterialDesignM.MONITOR_DASHBOARD, 26), text, grow, go);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("card-flat");
        row.setStyle("-fx-background-color: #2e3338; -fx-cursor: hand;");
        row.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) connect(f.host(), f.port());
        });
        return row;
    }

    private void connect(String h, int p) {
        if (busy) return;
        busy = true;
        Ui.info(status, "Bağlanılıyor: " + h + ":" + p + " ...");
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                app.net().connect(h, p);
                return null;
            }
        };
        task.setOnSucceeded(ev -> {
            PREFS.put("host", h);
            PREFS.put("port", String.valueOf(p));
            PREFS.put("lastServer", h + ":" + p);
            app.showAuth(h + ":" + p);
        });
        task.setOnFailed(ev -> {
            busy = false;
            Ui.error(status, "Bağlanılamadı: " + Ui.describe(task.getException()));
        });
        Thread.ofVirtual().start(task);
    }

    public Parent root() {
        return root;
    }
}
