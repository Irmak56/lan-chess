package com.lanchess.client.ui;

import com.lanchess.client.ClientApp;
import com.lanchess.common.model.UserInfo;
import com.lanchess.common.protocol.MsgType;
import com.lanchess.common.protocol.ProfileMessages.Leaderboard;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.geometry.Pos;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import org.kordamp.ikonli.materialdesign2.MaterialDesignA;
import org.kordamp.ikonli.materialdesign2.MaterialDesignT;

/** Ranked players by rating. Double-click a row to open the profile. */
public final class LeaderboardView {
    private final BorderPane root = new BorderPane();

    public LeaderboardView(ClientApp app) {
        app.useBackgroundPushes();
        Button back = Ui.button("Lobiye dön", MaterialDesignA.ARROW_LEFT, "ghost");
        back.setOnAction(e -> app.showLobby(null));
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox top = new HBox(12, back, grow, Brand.wordmark(26));
        top.setAlignment(Pos.CENTER_LEFT);
        top.getStyleClass().add("top-bar");
        root.setTop(top);

        TableView<UserInfo> table = new TableView<>();
        TableColumn<UserInfo, Number> rank = new TableColumn<>("#");
        rank.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(table.getItems().indexOf(c.getValue()) + 1));
        rank.setPrefWidth(50);
        rank.setMaxWidth(70);
        TableColumn<UserInfo, String> name = new TableColumn<>("Oyuncu");
        name.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().username()));
        name.setPrefWidth(200);
        TableColumn<UserInfo, String> title = new TableColumn<>("Unvan");
        title.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().title()));
        title.setPrefWidth(200);
        TableColumn<UserInfo, Number> elo = new TableColumn<>("Elo");
        elo.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().elo()));
        TableColumn<UserInfo, String> record = new TableColumn<>("G / M / B");
        record.setCellValueFactory(c -> new ReadOnlyStringWrapper(
                c.getValue().wins() + " / " + c.getValue().losses() + " / " + c.getValue().draws()));
        record.setPrefWidth(140);
        TableColumn<UserInfo, String> status = new TableColumn<>("Durum");
        status.setCellValueFactory(c -> new ReadOnlyStringWrapper(LobbyView.statusText(c.getValue().status())));
        status.setPrefWidth(130);
        table.getColumns().addAll(java.util.List.of(rank, name, title, elo, record, status));
        table.setPlaceholder(Ui.emptyState(MaterialDesignT.TROPHY_OUTLINE, "Henüz ranked oyuncu yok. Elo, ilk 5 kararlı rated oyundan sonra belirlenir."));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        VBox.setVgrow(table, Priority.ALWAYS);
        table.setRowFactory(t -> {
            TableRow<UserInfo> row = new TableRow<>() {
                @Override
                protected void updateItem(UserInfo u, boolean empty) {
                    super.updateItem(u, empty);
                    getStyleClass().removeAll("rank-1", "rank-2", "rank-3");
                    int i = empty || u == null ? -1 : getIndex();
                    if (i >= 0 && i < 3) getStyleClass().add("rank-" + (i + 1));
                }
            };
            row.setStyle("-fx-cursor: hand;");
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) app.showProfile(row.getItem().id());
            });
            return row;
        });

        Label title2 = new Label("Liderlik tablosu", Ui.icon(MaterialDesignT.TROPHY_OUTLINE, 28));
        title2.getStyleClass().add("title");
        Label sub = new Label("Çift tıklayarak oyuncunun profiline git.");
        sub.getStyleClass().add("muted");
        Label error = Ui.errorLabel();
        VBox box = new VBox(12, title2, sub, table, error);
        box.setPadding(new Insets(20, 28, 20, 28));
        root.setCenter(box);
        Ui.handle(app.net().request(MsgType.LEADERBOARD_GET, null).thenApply(m -> m.payloadAs(Leaderboard.class)),
                error, lb -> table.getItems().setAll(lb.players()));
    }

    public Parent root() {
        return root;
    }
}
