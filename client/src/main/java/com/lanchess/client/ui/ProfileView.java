package com.lanchess.client.ui;

import com.lanchess.client.ClientApp;
import com.lanchess.common.model.UserInfo;
import com.lanchess.common.protocol.MsgType;
import com.lanchess.common.protocol.ProfileMessages.EloPoint;
import com.lanchess.common.protocol.ProfileMessages.GameSummary;
import com.lanchess.common.protocol.ProfileMessages.Profile;
import com.lanchess.common.protocol.ProfileMessages.UserRef;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import org.kordamp.ikonli.materialdesign2.MaterialDesignA;
import org.kordamp.ikonli.materialdesign2.MaterialDesignC;
import org.kordamp.ikonli.materialdesign2.MaterialDesignM;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** A player's stats, rating history and recent games. */
public final class ProfileView {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());

    private final ClientApp app;
    private final long userId;
    private final BorderPane root = new BorderPane();
    private final VBox content = new VBox(12);
    private final Label error = Ui.errorLabel();

    public ProfileView(ClientApp app, long userId) {
        this.app = app;
        this.userId = userId;
        app.useBackgroundPushes();
        Button back = Ui.button("Lobiye dön", MaterialDesignA.ARROW_LEFT, "ghost");
        back.setOnAction(e -> app.showLobby(null));
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox top = new HBox(12, back, grow, Brand.wordmark(26));
        top.setAlignment(Pos.CENTER_LEFT);
        top.getStyleClass().add("top-bar");
        root.setTop(top);
        content.setPadding(new Insets(20, 28, 20, 28));
        content.getChildren().add(error);
        root.setCenter(content);
        Ui.handle(app.net().request(MsgType.PROFILE_GET, new UserRef(userId)).thenApply(m -> m.payloadAs(Profile.class)),
                error, this::show);
    }

    private void show(Profile p) {
        UserInfo u = p.user();
        Label name = new Label(u.username());
        name.getStyleClass().add("title");
        Label rank = new Label(u.ranked() ? u.title() + " · " + u.elo() + " elo"
                : "Unranked — elo ilk 5 kararlı rated oyundan sonra belirlenir");
        rank.getStyleClass().add("muted");
        Label since = new Label("Üyelik: " + DATE.format(Instant.ofEpochMilli(p.memberSince())).substring(0, 10));
        since.getStyleClass().add("muted");
        VBox who = new VBox(4, name, rank, since);
        HBox head = new HBox(18, Ui.avatar(u.username(), 72), who);
        head.setAlignment(Pos.CENTER_LEFT);

        int total = u.wins() + u.losses() + u.draws();
        HBox stats = new HBox(10,
                stat(String.valueOf(total), "oyun"),
                stat(String.valueOf(u.wins()), "galibiyet"),
                stat(String.valueOf(u.losses()), "mağlubiyet"),
                stat(String.valueOf(u.draws()), "beraberlik"),
                stat(String.valueOf(u.ratedGames()), "rated"));
        Region g = new Region();
        HBox.setHgrow(g, Priority.ALWAYS);
        HBox card = new HBox(18, head, g, stats);
        card.setAlignment(Pos.CENTER_LEFT);
        card.getStyleClass().add("card");
        content.getChildren().setAll(card, error);

        if (!p.eloHistory().isEmpty()) {
            NumberAxis x = new NumberAxis();
            x.setLabel("Rated oyun");
            x.setTickUnit(1);
            NumberAxis y = new NumberAxis();
            y.setLabel("Elo");
            y.setForceZeroInRange(false);
            LineChart<Number, Number> chart = new LineChart<>(x, y);
            chart.setLegendVisible(false);
            chart.setPrefHeight(230);
            chart.setCreateSymbols(p.eloHistory().size() < 40);
            XYChart.Series<Number, Number> series = new XYChart.Series<>();
            int i = 1;
            for (EloPoint pt : p.eloHistory()) series.getData().add(new XYChart.Data<>(i++, pt.elo()));
            chart.getData().add(series);
            VBox chartBox = new VBox(4, Ui.section("ELO GEÇMİŞİ"), chart);
            chartBox.getStyleClass().add("card");
            content.getChildren().add(chartBox);
        }

        Label hdr = Ui.section("SON OYUNLAR");
        ListView<GameSummary> games = new ListView<>();
        games.getItems().setAll(p.games());
        games.setPlaceholder(Ui.emptyState(MaterialDesignC.CHESS_PAWN, "Henüz bitmiş oyun yok."));
        games.getStyleClass().add("list-box");
        games.setCellFactory(v -> new GameCell(u.username()));
        VBox.setVgrow(games, Priority.ALWAYS);
        content.getChildren().addAll(hdr, games);
    }

    private static VBox stat(String value, String label) {
        Label v = new Label(value);
        v.getStyleClass().add("title");
        Label l = new Label(label);
        l.getStyleClass().add("muted");
        VBox b = new VBox(0, v, l);
        b.setAlignment(Pos.CENTER);
        b.setMinWidth(78);
        return b;
    }

    private final class GameCell extends ListCell<GameSummary> {
        private final String owner;

        GameCell(String owner) {
            this.owner = owner;
        }

        @Override
        protected void updateItem(GameSummary g, boolean empty) {
            super.updateItem(g, empty);
            setText(null);
            if (empty || g == null) {
                setGraphic(null);
                return;
            }
            boolean white = g.white().equals(owner);
            String outcome = switch (g.result()) {
                case "1/2-1/2" -> "Berabere";
                case "1-0" -> white ? "Kazandı" : "Kaybetti";
                default -> white ? "Kaybetti" : "Kazandı";
            };
            Label who = new Label(g.white() + "  vs  " + g.black() + "   " + g.result());
            who.getStyleClass().add("player-name");
            Label res = Ui.badge(outcome, switch (outcome) {
                case "Kazandı" -> "ok";
                case "Kaybetti" -> "bad";
                default -> "casual";
            });
            String elo = g.eloDelta() == null ? "" : " · elo " + (g.eloDelta() >= 0 ? "+" : "") + g.eloDelta();
            Label detail = new Label(DATE.format(Instant.ofEpochMilli(g.endedAt())) + " · " + g.timeLabel()
                    + " · " + (g.rated() ? "Rated" : "Casual") + " · " + g.termination().turkish() + elo);
            detail.getStyleClass().add("muted");
            Button replay = Ui.button("Tekrarı izle", MaterialDesignM.MOVIE_OPEN_OUTLINE);
            replay.setOnAction(e -> app.showReplay(g.gameId(), () -> app.showProfile(userId)));
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            HBox row = new HBox(10, res, new VBox(2, who, detail), spacer, replay);
            row.setAlignment(Pos.CENTER_LEFT);
            setGraphic(row);
        }
    }

    public Parent root() {
        return root;
    }
}
