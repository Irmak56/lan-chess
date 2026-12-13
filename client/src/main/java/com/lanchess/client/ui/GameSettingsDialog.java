package com.lanchess.client.ui;

import com.github.bhlangonijr.chesslib.PieceType;
import com.lanchess.common.model.ColorChoice;
import com.lanchess.common.model.GameSettings;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.StringConverter;
import org.kordamp.ikonli.materialdesign2.MaterialDesignD;
import org.kordamp.ikonli.materialdesign2.MaterialDesignT;

import java.util.Optional;

/** Lets the host pick time control, rated/casual, colour and in-game options. */
public final class GameSettingsDialog {
    private GameSettingsDialog() {}

    private static final double[] BASE_MINUTES = {1, 2, 3, 5, 10, 15, 30, 45, 60, 90, 120, 180};
    /** Popular time controls as {minutes, increment seconds}. */
    private static final int[][] PRESETS = {{1, 0}, {2, 1}, {3, 0}, {3, 2}, {5, 0}, {5, 3}, {10, 0}, {10, 5}, {15, 10}, {30, 0}};

    public static Optional<GameSettings> show(Window owner, String title, String okText) {
        Dialog<GameSettings> d = new Dialog<>();
        d.setHeaderText(title);
        d.setGraphic(Ui.icon(MaterialDesignT.TIMER_OUTLINE, 30));
        ButtonType ok = new ButtonType(okText, ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("Vazgeç", ButtonBar.ButtonData.CANCEL_CLOSE);
        d.getDialogPane().getButtonTypes().addAll(ok, cancel);
        Ui.style(d, owner, title);

        // ---- time control: preset tiles plus "custom"
        ComboBox<Double> base = new ComboBox<>();
        for (double m : BASE_MINUTES) base.getItems().add(m);
        base.setValue(5.0);
        base.setConverter(new StringConverter<>() {
            @Override public String toString(Double m) { return m == null ? "" : (m.intValue() + " dk"); }
            @Override public Double fromString(String s) { return null; }
        });
        Spinner<Integer> inc = new Spinner<>(0, GameSettings.MAX_INC_SEC, 3);
        inc.setEditable(true);
        inc.setPrefWidth(90);
        HBox custom = new HBox(10, new Label("Süre"), base, new Label("Ek süre (sn)"), inc);
        custom.setAlignment(Pos.CENTER_LEFT);

        ToggleGroup timeGroup = new ToggleGroup();
        TilePane tiles = new TilePane(8, 8);
        tiles.setPrefColumns(6);
        tiles.setPrefTileWidth(84);
        for (int[] p : PRESETS) {
            ToggleButton t = tile(p[0] + "+" + p[1], new GameSettings(p[0] * 60, p[1], true, ColorChoice.RANDOM,
                    false, false, false, false).speed());
            t.setToggleGroup(timeGroup);
            t.setUserData(p);
            tiles.getChildren().add(t);
        }
        ToggleButton customTile = tile("Özel", "süre seç");
        customTile.setToggleGroup(timeGroup);
        tiles.getChildren().add(customTile);
        timeGroup.selectedToggleProperty().addListener((obs, old, now) -> {
            if (now == null) {
                old.setSelected(true);
                return;
            }
            custom.setDisable(now != customTile);
            if (now.getUserData() instanceof int[] p) {
                base.setValue((double) p[0]);
                inc.getValueFactory().setValue(p[1]);
            }
        });
        ((ToggleButton) tiles.getChildren().get(5)).setSelected(true); // 5+3

        // ---- rated / casual
        ToggleGroup modeGroup = new ToggleGroup();
        ToggleButton rated = tile("Rated", "elo'yu etkiler");
        ToggleButton casual = tile("Casual", "dostluk maçı");
        rated.setToggleGroup(modeGroup);
        casual.setToggleGroup(modeGroup);
        rated.setSelected(true);
        rated.setPrefWidth(112);
        casual.setPrefWidth(112);
        modeGroup.selectedToggleProperty().addListener((obs, old, now) -> {
            if (now == null) old.setSelected(true);
        });

        // ---- colour
        ToggleGroup colorGroup = new ToggleGroup();
        ToggleButton white = colorTile("Beyaz", PieceArt.view(PieceArt.code(true, PieceType.KING), 34), ColorChoice.WHITE);
        ToggleButton random = colorTile("Rastgele", Ui.icon(MaterialDesignD.DICE_MULTIPLE_OUTLINE, 30), ColorChoice.RANDOM);
        ToggleButton black = colorTile("Siyah", PieceArt.view(PieceArt.code(false, PieceType.KING), 34), ColorChoice.BLACK);
        for (ToggleButton t : new ToggleButton[]{white, random, black}) t.setToggleGroup(colorGroup);
        random.setSelected(true);
        colorGroup.selectedToggleProperty().addListener((obs, old, now) -> {
            if (now == null) old.setSelected(true);
        });
        HBox colors = new HBox(8, white, random, black);
        colors.disableProperty().bind(rated.selectedProperty());
        Label colorNote = new Label("Rated oyunlarda renk her zaman rastgele.");
        colorNote.getStyleClass().add("muted");
        colorNote.visibleProperty().bind(rated.selectedProperty());
        colorNote.setWrapText(true);
        colorNote.setMaxWidth(270);

        // ---- options
        CheckBox takeback = new CheckBox("Geri almaya izin ver");
        CheckBox draws = new CheckBox("Beraberlik teklifine izin ver");
        draws.setSelected(true);
        CheckBox spectators = new CheckBox("İzleyicilere izin ver");
        spectators.setSelected(true);
        CheckBox chat = new CheckBox("Oyun içi sohbet");
        chat.setSelected(true);
        GridPane opts = new GridPane();
        opts.setHgap(24);
        opts.setVgap(10);
        opts.addRow(0, takeback, draws);
        opts.addRow(1, spectators, chat);

        VBox modeBox = new VBox(10, Ui.section("MOD"), new HBox(8, rated, casual));
        VBox colorBox = new VBox(10, Ui.section("RENGİN"), colors, colorNote);
        VBox content = new VBox(12,
                Ui.section("SÜRE"), tiles, custom,
                new HBox(28, modeBox, colorBox),
                Ui.section("SEÇENEKLER"), opts);
        content.setPrefWidth(600);
        d.getDialogPane().setContent(content);

        d.setResultConverter(bt -> bt != ok ? null : new GameSettings(
                (int) Math.round(base.getValue() * 60), inc.getValue(), rated.isSelected(),
                rated.isSelected() ? ColorChoice.RANDOM : (ColorChoice) colorGroup.getSelectedToggle().getUserData(),
                takeback.isSelected(), draws.isSelected(), spectators.isSelected(), chat.isSelected()));
        return d.showAndWait();
    }

    private static ToggleButton tile(String big, String small) {
        Label b = new Label(big);
        b.getStyleClass().add("tile-big");
        Label s = new Label(small);
        s.getStyleClass().add("muted");
        VBox box = new VBox(0, b, s);
        box.setAlignment(Pos.CENTER);
        ToggleButton t = new ToggleButton(null, box);
        t.getStyleClass().add("tile");
        t.setMaxWidth(Double.MAX_VALUE);
        return t;
    }

    private static ToggleButton colorTile(String text, Node graphic, ColorChoice value) {
        ToggleButton t = new ToggleButton(text, graphic);
        t.getStyleClass().add("tile");
        t.setPrefWidth(84);
        t.setUserData(value);
        return t;
    }

    public static String colorText(ColorChoice c) {
        return switch (c) {
            case WHITE -> "Beyaz";
            case BLACK -> "Siyah";
            case RANDOM -> "Rastgele";
        };
    }

    /** One-line summary shown in lists, e.g. "5+3 Blitz · Rated · Host: Beyaz · izleyici, sohbet". */
    public static String describe(GameSettings s) {
        StringBuilder sb = new StringBuilder();
        sb.append(s.timeLabel()).append(' ').append(s.speed())
                .append(" · ").append(s.rated() ? "Rated" : "Casual")
                .append(" · Host: ").append(colorText(s.effectiveColor()));
        StringBuilder opts = new StringBuilder();
        if (s.allowTakeback()) opts.append("geri alma, ");
        if (s.allowDrawOffers()) opts.append("beraberlik teklifi, ");
        if (s.allowSpectators()) opts.append("izleyici, ");
        if (s.allowChat()) opts.append("sohbet, ");
        if (!opts.isEmpty()) sb.append(" · ").append(opts, 0, opts.length() - 2);
        return sb.toString();
    }
}
