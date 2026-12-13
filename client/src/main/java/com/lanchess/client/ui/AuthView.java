package com.lanchess.client.ui;

import com.lanchess.client.ClientApp;
import com.lanchess.common.protocol.AuthMessages.LoginRequest;
import com.lanchess.common.protocol.AuthMessages.LoginResponse;
import com.lanchess.common.protocol.AuthMessages.RecoverRequest;
import com.lanchess.common.protocol.AuthMessages.RecoverResponse;
import com.lanchess.common.protocol.AuthMessages.RegisterRequest;
import com.lanchess.common.protocol.AuthMessages.RegisterResponse;
import com.lanchess.common.protocol.MsgType;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.materialdesign2.MaterialDesignA;
import org.kordamp.ikonli.materialdesign2.MaterialDesignC;
import org.kordamp.ikonli.materialdesign2.MaterialDesignE;
import org.kordamp.ikonli.materialdesign2.MaterialDesignK;
import org.kordamp.ikonli.materialdesign2.MaterialDesignL;
import org.kordamp.ikonli.materialdesign2.MaterialDesignS;

import java.util.concurrent.CompletableFuture;
import java.util.prefs.Preferences;

/** Login, registration and password recovery in one card. An account is required to enter the lobby. */
public final class AuthView {
    private static final Preferences PREFS = Preferences.userNodeForPackage(AuthView.class);

    private final ClientApp app;
    private final StackPane root = new StackPane();
    private final ToggleGroup modes = new ToggleGroup();
    private final StackPane forms = new StackPane();
    private final TextField loginUser = new TextField(PREFS.get("username", ""));
    private ToggleButton loginTab;

    public AuthView(ClientApp app, String serverLabel) {
        this.app = app;

        Label server = new Label(serverLabel, Ui.icon(MaterialDesignS.SERVER_NETWORK, 14));
        server.getStyleClass().add("muted");

        Node login = loginForm();
        Node register = registerForm();
        Node recover = recoverForm();
        forms.getChildren().addAll(login, register, recover);
        loginTab = mode("Giriş", login);
        HBox seg = new HBox(4, loginTab, mode("Hesap oluştur", register), mode("Şifremi unuttum", recover));
        seg.getStyleClass().add("segmented");
        seg.getChildren().forEach(n -> HBox.setHgrow(n, Priority.ALWAYS));
        modes.selectedToggleProperty().addListener((obs, old, now) -> {
            if (now == null) old.setSelected(true); // one mode is always on
        });
        loginTab.setSelected(true);

        Button back = Ui.button("Başka sunucu seç", MaterialDesignA.ARROW_LEFT, "ghost");
        back.setOnAction(e -> {
            app.net().close();
            app.showConnect();
        });

        VBox card = new VBox(18, seg, forms);
        card.getStyleClass().addAll("card", "auth-card");
        card.setMinWidth(440);
        card.setMaxWidth(440);

        VBox column = new VBox(22, Brand.hero(84), server, card, back);
        column.setAlignment(Pos.CENTER);
        root.getChildren().add(column);
        root.getStyleClass().add("page");
        Platform.runLater(() -> (loginUser.getText().isEmpty() ? loginUser : passwordOf(login)).requestFocus());
    }

    /** A segment of the mode switch; selecting it shows its form and makes its button the Enter target. */
    private ToggleButton mode(String text, Node form) {
        ToggleButton t = new ToggleButton(text);
        t.setToggleGroup(modes);
        t.setMaxWidth(Double.MAX_VALUE);
        form.visibleProperty().bind(t.selectedProperty());
        form.managedProperty().bind(t.selectedProperty()); // the card takes the height of the shown form
        Button submit = (Button) form.lookup(".submit");
        submit.defaultButtonProperty().bind(t.selectedProperty());
        return t;
    }

    private static Node passwordOf(Node form) {
        Node n = form.lookup(".password-field");
        return n == null ? form : n;
    }

    private Node loginForm() {
        Node pass = passwordBox("Şifre");
        CheckBox remember = new CheckBox("Kullanıcı adımı hatırla");
        remember.setSelected(PREFS.getBoolean("remember", true));
        loginUser.setPromptText("Kullanıcı adı");
        Label error = Ui.errorLabel();
        Button go = submit("Giriş yap", MaterialDesignL.LOGIN);
        go.setOnAction(e -> {
            String user = loginUser.getText().trim();
            var f = app.net().request(MsgType.AUTH_LOGIN, new LoginRequest(user, text(pass)))
                    .thenApply(m -> m.payloadAs(LoginResponse.class).user());
            busy(go, f);
            Ui.handle(f, error, u -> {
                PREFS.putBoolean("remember", remember.isSelected());
                if (remember.isSelected()) PREFS.put("username", u.username());
                else PREFS.remove("username");
                app.showLobby(u);
            });
        });
        return form(field("Kullanıcı adı", loginUser), field("Şifre", pass), remember, go, error);
    }

    private Node registerForm() {
        TextField user = new TextField();
        user.setPromptText("3-20 karakter");
        Node pass = passwordBox("En az 8 karakter");
        Node pass2 = passwordBox("Şifreyi tekrar yaz");
        Label error = Ui.errorLabel();
        Button go = submit("Hesap oluştur", MaterialDesignA.ACCOUNT_PLUS);
        go.setOnAction(e -> {
            if (!text(pass).equals(text(pass2))) {
                Ui.error(error, "Şifreler aynı değil.");
                return;
            }
            var f = app.net().request(MsgType.AUTH_REGISTER, new RegisterRequest(user.getText(), text(pass)))
                    .thenApply(m -> m.payloadAs(RegisterResponse.class));
            busy(go, f);
            Ui.handle(f, error, r -> {
                showRecoveryCode("Hoş geldin, " + r.username() + "!", r.recoveryCode());
                clear(pass);
                clear(pass2);
                user.clear();
                loginUser.setText(r.username());
                loginTab.setSelected(true);
            });
        });
        return form(field("Kullanıcı adı", user), field("Şifre", pass), field("Şifre tekrar", pass2), go, error);
    }

    private Node recoverForm() {
        TextField user = new TextField();
        TextField code = new TextField();
        code.setPromptText("XXXX-XXXX-XXXX");
        Node pass = passwordBox("En az 8 karakter");
        Node pass2 = passwordBox("Yeni şifreyi tekrar yaz");
        Label error = Ui.errorLabel();
        Button go = submit("Şifreyi sıfırla", MaterialDesignK.KEY_VARIANT);
        go.setOnAction(e -> {
            if (!text(pass).equals(text(pass2))) {
                Ui.error(error, "Şifreler aynı değil.");
                return;
            }
            var f = app.net().request(MsgType.AUTH_RECOVER, new RecoverRequest(user.getText(), code.getText(), text(pass)))
                    .thenApply(m -> m.payloadAs(RecoverResponse.class));
            busy(go, f);
            Ui.handle(f, error, r -> {
                showRecoveryCode("Şifren değiştirildi. Eski kurtarma kodun artık geçersiz.", r.newRecoveryCode());
                loginUser.setText(user.getText().trim());
                code.clear();
                clear(pass);
                clear(pass2);
                loginTab.setSelected(true);
            });
        });
        Label hint = new Label("Kayıt olurken verilen kurtarma koduyla şifreni sıfırlayabilirsin.");
        hint.setWrapText(true);
        hint.getStyleClass().add("muted");
        return form(hint, field("Kullanıcı adı", user), field("Kurtarma kodu", code),
                field("Yeni şifre", pass), field("Yeni şifre tekrar", pass2), go, error);
    }

    // ------------------------------------------------------------------ pieces

    private static Button submit(String text, org.kordamp.ikonli.Ikon icon) {
        Button b = Ui.button(text, icon, "primary", "big", "submit");
        b.setMaxWidth(Double.MAX_VALUE);
        return b;
    }

    /** Disables the button and shows a spinner while the request runs. */
    private static void busy(Button b, CompletableFuture<?> f) {
        Node icon = b.getGraphic();
        javafx.scene.control.ProgressIndicator p = new javafx.scene.control.ProgressIndicator();
        p.setPrefSize(16, 16);
        p.setStyle("-fx-progress-color: white;");
        b.setGraphic(p);
        b.setDisable(true);
        f.whenComplete((v, err) -> Platform.runLater(() -> {
            b.setGraphic(icon);
            b.setDisable(false);
        }));
    }

    private static VBox field(String label, Node input) {
        Label l = new Label(label);
        l.getStyleClass().add("section");
        return new VBox(6, l, input);
    }

    private static VBox form(Node... rows) {
        VBox box = new VBox(14, rows);
        box.setFillWidth(true);
        return box;
    }

    /** A password field with an eye button that reveals the text. */
    private static Node passwordBox(String prompt) {
        PasswordField hidden = new PasswordField();
        TextField shown = new TextField();
        hidden.setPromptText(prompt);
        shown.setPromptText(prompt);
        shown.textProperty().bindBidirectional(hidden.textProperty());
        shown.setVisible(false);
        Button eye = Ui.iconButton(MaterialDesignE.EYE_OUTLINE, "Şifreyi göster");
        eye.setFocusTraversable(false);
        eye.setOnAction(e -> {
            boolean show = !shown.isVisible();
            shown.setVisible(show);
            hidden.setVisible(!show);
            ((org.kordamp.ikonli.javafx.FontIcon) eye.getGraphic())
                    .setIconCode(show ? MaterialDesignE.EYE_OFF_OUTLINE : MaterialDesignE.EYE_OUTLINE);
            (show ? shown : hidden).requestFocus();
            (show ? shown : hidden).end();
        });
        StackPane.setAlignment(eye, Pos.CENTER_RIGHT);
        StackPane box = new StackPane(hidden, shown, eye);
        box.setUserData(hidden);
        return box;
    }

    private static String text(Node passwordBox) {
        return ((PasswordField) passwordBox.getUserData()).getText();
    }

    private static void clear(Node passwordBox) {
        ((PasswordField) passwordBox.getUserData()).clear();
    }

    private void showRecoveryCode(String header, String code) {
        TextField field = new TextField(code);
        field.setEditable(false);
        field.getStyleClass().add("code");
        Button copy = Ui.button("Kopyala", MaterialDesignC.CONTENT_COPY);
        copy.setOnAction(e -> {
            ClipboardContent c = new ClipboardContent();
            c.putString(code);
            Clipboard.getSystemClipboard().setContent(c);
            copy.setText("Kopyalandı");
        });
        HBox.setHgrow(field, Priority.ALWAYS);
        HBox codeRow = new HBox(8, field, copy);
        codeRow.setAlignment(Pos.CENTER_LEFT);
        Label l1 = new Label("Bu senin kurtarma kodun. Şifreni unutursan sadece bu kodla sıfırlayabilirsin.");
        Label l2 = new Label("Kod bir daha gösterilmeyecek, güvenli bir yere not et.");
        l1.setWrapText(true);
        l2.setWrapText(true);
        l2.getStyleClass().add("muted");
        VBox content = new VBox(12, l1, codeRow, l2);
        content.setPrefWidth(460);
        Alert a = new Alert(Alert.AlertType.NONE, "", new ButtonType("Not ettim", ButtonBar.ButtonData.OK_DONE));
        a.setHeaderText(header);
        a.setGraphic(Ui.icon(MaterialDesignK.KEY_VARIANT, 30));
        a.getDialogPane().setContent(content);
        Ui.style(a, root.getScene().getWindow(), "Kurtarma kodu");
        a.showAndWait();
    }

    public Parent root() {
        return root;
    }
}
