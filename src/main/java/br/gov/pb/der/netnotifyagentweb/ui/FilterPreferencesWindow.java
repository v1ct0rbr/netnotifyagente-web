package br.gov.pb.der.netnotifyagentweb.ui;

import br.gov.pb.der.netnotifyagentweb.utils.FilterSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/**
 * Janela de preferências para configurar filtros de mensagens
 */
public class FilterPreferencesWindow {

    private static final Logger logger = LoggerFactory.getLogger(FilterPreferencesWindow.class);

    private Stage stage;
    private CheckBox checkBaixo;
    private CheckBox checkNormal;
    private CheckBox checkAlto;
    private CheckBox checkUrgente;
    private Label statusLabel;

    public FilterPreferencesWindow() {
        createWindow();
    }

    private void createWindow() {
        stage = new Stage();
        stage.setTitle("Filtros de Mensagens");
        stage.setWidth(450);
        stage.setHeight(350);
        stage.setResizable(false);

        VBox root = new VBox(15);
        root.setPadding(new Insets(20));
        root.setStyle("-fx-font-family: Arial; -fx-font-size: 11;");

        Label titleLabel = new Label("Selecione quais níveis de mensagens deseja receber:");
        titleLabel.setStyle("-fx-font-size: 12; -fx-font-weight: bold;");
        root.getChildren().add(titleLabel);

        root.getChildren().add(new Separator());

        checkBaixo = new CheckBox("Mensagens com Nível Baixo");
        checkBaixo.setSelected(FilterSettings.isBaixoEnabled());
        checkBaixo.setStyle("-fx-font-size: 11;");
        root.getChildren().add(checkBaixo);

        checkNormal = new CheckBox("Mensagens com Nível Normal");
        checkNormal.setSelected(FilterSettings.isNormalEnabled());
        checkNormal.setStyle("-fx-font-size: 11;");
        root.getChildren().add(checkNormal);

        checkAlto = new CheckBox("Mensagens com Nível Alto");
        checkAlto.setSelected(FilterSettings.isAltoEnabled());
        checkAlto.setStyle("-fx-font-size: 11;");
        root.getChildren().add(checkAlto);

        checkUrgente = new CheckBox("Mensagens com Nível Urgente");
        checkUrgente.setDisable(true);
        checkUrgente.setSelected(true);
        checkUrgente.setStyle("-fx-font-size: 11; -fx-font-weight: bold;");
        root.getChildren().add(checkUrgente);

        root.getChildren().add(new Separator());

        statusLabel = new Label("");
        statusLabel.setStyle("-fx-text-fill: #4CAF50; -fx-font-size: 10; -fx-font-weight: bold;");
        root.getChildren().add(statusLabel);

        HBox buttonsBox = new HBox(10);
        buttonsBox.setPadding(new Insets(10, 0, 0, 0));

        Button btnSalvar = new Button("Salvar");
        btnSalvar.setPrefWidth(100);
        btnSalvar.setStyle("-fx-font-size: 11; -fx-padding: 8px;");
        btnSalvar.setOnAction(e -> onSave());

        Button btnCancelar = new Button("Cancelar");
        btnCancelar.setPrefWidth(100);
        btnCancelar.setStyle("-fx-font-size: 11; -fx-padding: 8px;");
        btnCancelar.setOnAction(e -> stage.close());

        Button btnResetarPadrao = new Button("Restaurar Padrão");
        btnResetarPadrao.setPrefWidth(150);
        btnResetarPadrao.setStyle("-fx-font-size: 11; -fx-padding: 8px;");
        btnResetarPadrao.setOnAction(e -> onResetDefault());

        buttonsBox.getChildren().addAll(btnSalvar, btnCancelar, btnResetarPadrao);
        VBox.setVgrow(buttonsBox, javafx.scene.layout.Priority.ALWAYS);
        root.getChildren().add(buttonsBox);

        stage.setScene(new Scene(root));

        try {
            stage.getIcons().add(new javafx.scene.image.Image(
                    getClass().getResourceAsStream("/images/notification.png")));
        } catch (Exception e) {
            logger.warn("[FilterPreferencesWindow] Icone nao encontrado: {}", e.getMessage());
        }

        stage.setOnCloseRequest(e -> FilterSettings.reload());
    }

    private void onSave() {
        FilterSettings.setBaixoEnabled(checkBaixo.isSelected());
        FilterSettings.setNormalEnabled(checkNormal.isSelected());
        FilterSettings.setAltoEnabled(checkAlto.isSelected());
        FilterSettings.setUrgenteEnabled(checkUrgente.isSelected());
        FilterSettings.saveSettings();

        statusLabel.setText("✓ Configurações salvas com sucesso!");
        statusLabel.setStyle("-fx-text-fill: #4CAF50; -fx-font-size: 10; -fx-font-weight: bold;");

        new Thread(() -> {
            try {
                Thread.sleep(1500);
                Platform.runLater(() -> stage.close());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }).start();

        logger.info("[FilterPreferencesWindow] Preferencias salvas: {}", FilterSettings.getSummary());
    }

    private void onResetDefault() {
        checkBaixo.setSelected(true);
        checkNormal.setSelected(true);
        checkAlto.setSelected(true);
        checkUrgente.setSelected(true);
        statusLabel.setText("Padrões restaurados");
        statusLabel.setStyle("-fx-text-fill: #2196F3; -fx-font-size: 10;");
    }

    public void show() {
        if (stage == null) {
            createWindow();
        }
        stage.show();
        stage.toFront();
    }

    public boolean isShowing() {
        return stage != null && stage.isShowing();
    }

    public void close() {
        if (stage != null) {
            stage.close();
        }
    }
}
