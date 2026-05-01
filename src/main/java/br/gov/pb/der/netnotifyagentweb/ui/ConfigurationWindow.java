package br.gov.pb.der.netnotifyagentweb.ui;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

import br.gov.pb.der.netnotifyagentweb.utils.Constants;
import br.gov.pb.der.netnotifyagentweb.utils.PropertiesFileUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

public class ConfigurationWindow {

    private static final Logger logger = LoggerFactory.getLogger(ConfigurationWindow.class);

    private Stage stage;
    private final Properties properties;
    private static final String SETTINGS_FILE = Constants.SETTINGS_FILE_PATH;

    private TextField serverUrlField;
    private TextField apiTokenField;
    private PasswordField apiTokenPasswordField;
    private boolean tokenVisible = false;
    private ComboBox<String> networkTypeCombo;
    private TextField departmentField;
    private TextField pollingIntervalField;
    private ComboBox<String> notificationModeCombo;
    private Runnable onConfigurationSaved;

    public ConfigurationWindow() {
        this.properties = new Properties();
        loadProperties();
        this.stage = createStage();
    }

    public void setOnConfigurationSaved(Runnable callback) {
        this.onConfigurationSaved = callback;
    }

    private void loadProperties() {
        try {
            File settingsFile = Constants.resolveFile(SETTINGS_FILE);
            if (settingsFile.exists()) {
                try (FileInputStream fis = new FileInputStream(settingsFile)) {
                    this.properties.load(fis);
                }
            } else {
                logger.error("Arquivo de configuracoes nao encontrado: {}", settingsFile.getAbsolutePath());
            }
        } catch (IOException e) {
            logger.error("Erro ao carregar configuracoes: {}", e.getMessage());
        }
    }

    private Stage createStage() {
        this.stage = new Stage();
        this.stage.initModality(Modality.APPLICATION_MODAL);
        this.stage.setTitle("Configurações - NetNotify Agent Web");
        this.stage.setResizable(false);

        try (var is = getClass().getResourceAsStream(Constants.ICON_48PX_PATH)) {
            if (is != null) {
                this.stage.getIcons().add(new javafx.scene.image.Image(is));
            }
        } catch (IOException | NullPointerException e) {
            // ignore
        }

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(15));
        grid.setStyle("-fx-border-color: #cccccc; -fx-border-radius: 5;");

        // Server URL
        serverUrlField = createTextField("server.url", "");

        // API Token with show/hide toggle
        apiTokenPasswordField = createPasswordField("agent.api.token", "");
        apiTokenField = createTextField("agent.api.token", "");
        apiTokenField.setVisible(false);
        apiTokenField.setManaged(false);

        // Network type
        networkTypeCombo = new ComboBox<>();
        networkTypeCombo.getItems().addAll("internal", "external");
        String netType = properties.getProperty("agent.network.type", "internal");
        networkTypeCombo.getSelectionModel().select(netType.equalsIgnoreCase("external") ? "external" : "internal");

        // Department
        departmentField = createTextField("agent.department.name", "");

        // Polling interval
        pollingIntervalField = createTextField("agent.polling.interval.seconds", "30");

        // Notification mode
        notificationModeCombo = new ComboBox<>();
        notificationModeCombo.getItems().addAll("Janela padrão", "Browser");
        String notifMode = properties.getProperty("notifications.display.mode", "window");
        notificationModeCombo.getSelectionModel().select(
                "browser".equalsIgnoreCase(notifMode) ? "Browser" : "Janela padrão");

        int row = 0;

        grid.add(new Label("URL do Servidor:"), 0, row);
        grid.add(serverUrlField, 1, row++);

        grid.add(new Label("Token da API:"), 0, row);
        HBox tokenBox = new HBox(5);
        Button toggleTokenButton = new Button("👁");
        toggleTokenButton.setPrefWidth(50);
        toggleTokenButton.setPrefHeight(35);
        toggleTokenButton.setStyle("-fx-font-size: 16; -fx-padding: 5;");
        toggleTokenButton.setOnAction(event -> toggleTokenVisibility());
        tokenBox.getChildren().addAll(apiTokenPasswordField, apiTokenField, toggleTokenButton);
        grid.add(tokenBox, 1, row++);

        grid.add(new Label("Tipo de Rede:"), 0, row);
        grid.add(networkTypeCombo, 1, row++);

        grid.add(new Label("Departamento:"), 0, row);
        grid.add(departmentField, 1, row++);

        grid.add(new Label("Intervalo de Polling (s):"), 0, row);
        grid.add(pollingIntervalField, 1, row++);

        grid.add(new Label("Abrir notificações em:"), 0, row);
        grid.add(notificationModeCombo, 1, row++);

        Button saveButton   = new Button("Salvar");
        Button cancelButton = new Button("Cancelar");
        Button resetButton  = new Button("Resetar");
        Button testButton   = new Button("Testar Conexão");

        saveButton.setStyle("-fx-font-size: 12; -fx-padding: 8;");
        cancelButton.setStyle("-fx-font-size: 12; -fx-padding: 8;");
        resetButton.setStyle("-fx-font-size: 12; -fx-padding: 8;");
        testButton.setStyle("-fx-font-size: 12; -fx-padding: 8; -fx-text-fill: white; -fx-background-color: #4CAF50;");

        saveButton.setOnAction(event -> {
            try {
                syncTokenField();
                saveConfiguration();
                showInfo("Configurações salvas com sucesso!\nO serviço será reiniciado com as novas definições.");
                ConfigurationWindow.this.stage.close();
                if (onConfigurationSaved != null) {
                    new Thread(onConfigurationSaved, "config-restart").start();
                }
            } catch (IOException e) {
                showError("Erro ao salvar: " + e.getMessage());
            }
        });

        cancelButton.setOnAction(event -> ConfigurationWindow.this.stage.close());

        resetButton.setOnAction(event -> {
            loadProperties();
            reloadFormFields();
        });

        testButton.setOnAction(event -> testConnection(testButton));

        HBox buttonBox = new HBox(10);
        buttonBox.setPadding(new Insets(10, 0, 0, 0));
        buttonBox.getChildren().addAll(testButton, saveButton, cancelButton, resetButton);

        VBox root = new VBox(15);
        root.setPadding(new Insets(15));
        root.getChildren().addAll(grid, buttonBox);

        Scene scene = new Scene(root, 520, 380);
        this.stage.setScene(scene);

        return this.stage;
    }

    private void reloadFormFields() {
        serverUrlField.setText(properties.getProperty("server.url", ""));
        String token = properties.getProperty("agent.api.token", "");
        apiTokenPasswordField.setText(token);
        apiTokenField.setText(token);

        String netType = properties.getProperty("agent.network.type", "internal");
        networkTypeCombo.getSelectionModel().select(netType.equalsIgnoreCase("external") ? "external" : "internal");

        departmentField.setText(properties.getProperty("agent.department.name", ""));
        pollingIntervalField.setText(properties.getProperty("agent.polling.interval.seconds", "30"));

        String notifMode = properties.getProperty("notifications.display.mode", "window");
        notificationModeCombo.getSelectionModel().select(
                "browser".equalsIgnoreCase(notifMode) ? "Browser" : "Janela padrão");
    }

    private TextField createTextField(String key, String defaultValue) {
        TextField field = new TextField();
        field.setText(properties.getProperty(key, defaultValue));
        field.setPrefWidth(300);
        return field;
    }

    private PasswordField createPasswordField(String key, String defaultValue) {
        PasswordField field = new PasswordField();
        field.setText(properties.getProperty(key, defaultValue));
        field.setPrefWidth(300);
        return field;
    }

    private void toggleTokenVisibility() {
        tokenVisible = !tokenVisible;
        if (tokenVisible) {
            apiTokenField.setText(apiTokenPasswordField.getText());
            apiTokenPasswordField.setVisible(false);
            apiTokenPasswordField.setManaged(false);
            apiTokenField.setVisible(true);
            apiTokenField.setManaged(true);
        } else {
            apiTokenPasswordField.setText(apiTokenField.getText());
            apiTokenField.setVisible(false);
            apiTokenField.setManaged(false);
            apiTokenPasswordField.setVisible(true);
            apiTokenPasswordField.setManaged(true);
        }
    }

    private void syncTokenField() {
        if (tokenVisible) {
            apiTokenPasswordField.setText(apiTokenField.getText());
        }
    }

    private void saveConfiguration() throws IOException {
        Map<String, String> updates = new LinkedHashMap<>();
        updates.put("server.url", serverUrlField.getText().trim());
        updates.put("agent.api.token", apiTokenPasswordField.getText().trim());
        updates.put("agent.network.type", networkTypeCombo.getSelectionModel().getSelectedItem());
        updates.put("agent.department.name", departmentField.getText().trim());
        updates.put("agent.polling.interval.seconds", pollingIntervalField.getText().trim());

        String selected = notificationModeCombo.getSelectionModel().getSelectedItem();
        updates.put("notifications.display.mode",
                "Browser".equalsIgnoreCase(selected) ? "browser" : "window");

        PropertiesFileUtil.updateProperties(Constants.resolveFile(SETTINGS_FILE), updates);

        for (Map.Entry<String, String> e : updates.entrySet()) {
            properties.setProperty(e.getKey(), e.getValue());
        }
    }

    private void testConnection(Button testButton) {
        testButton.setDisable(true);
        String originalText = testButton.getText();
        testButton.setText("Testando...");

        new Thread(() -> {
            try {
                syncTokenField();
                final String url = serverUrlField.getText().trim();
                final String token = apiTokenPasswordField.getText().trim();
                final String netType = networkTypeCombo.getSelectionModel().getSelectedItem();

                if (url.isEmpty()) {
                    Platform.runLater(() -> {
                        testButton.setDisable(false);
                        testButton.setText(originalText);
                        showError("URL do servidor é obrigatória!");
                    });
                    return;
                }

                String testUrl = url + "/agent-api/health";
                HttpURLConnection conn = (HttpURLConnection) URI.create(testUrl).toURL().openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.setRequestMethod("GET");
                conn.setRequestProperty("Authorization", "Bearer " + token);
                conn.setRequestProperty("X-Agent-Type", netType);

                int statusCode = conn.getResponseCode();

                Platform.runLater(() -> {
                    testButton.setDisable(false);
                    testButton.setText(originalText);
                    if (statusCode == 200 || statusCode == 204) {
                        showInfo("✓ Conexão com o servidor realizada com sucesso!\n\nURL: " + url + "\nHTTP " + statusCode);
                    } else if (statusCode == 401) {
                        showError("✗ Não autorizado (401). Verifique o token da API.");
                    } else {
                        showError("✗ Servidor respondeu com HTTP " + statusCode);
                    }
                });

            } catch (Exception e) {
                final String errorMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                Platform.runLater(() -> {
                    testButton.setDisable(false);
                    testButton.setText(originalText);
                    showError("✗ Erro ao conectar:\n" + errorMsg);
                });
            }
        }, "test-connection").start();
    }

    private void showInfo(String message) {
        javafx.scene.control.Alert alert = new javafx.scene.control.Alert(
                javafx.scene.control.Alert.AlertType.INFORMATION);
        alert.setTitle("Sucesso");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private void showError(String message) {
        javafx.scene.control.Alert alert = new javafx.scene.control.Alert(
                javafx.scene.control.Alert.AlertType.ERROR);
        alert.setTitle("Erro");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    public void show() {
        stage.show();
        stage.toFront();
        stage.requestFocus();
    }
}
