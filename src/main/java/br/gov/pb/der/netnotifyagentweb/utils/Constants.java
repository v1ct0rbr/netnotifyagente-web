package br.gov.pb.der.netnotifyagentweb.utils;

import java.io.File;

public class Constants {

    public static final String TRAY_ICON_TOOLTIP = "NetNotify Agent Web";
    public static final String STATUS_WINDOW_TITLE = "NetNotify Web — Status";
    public static final String STATUS_WINDOW_PREF_WIDTH = "600";
    public static final String STATUS_WINDOW_PREF_HEIGHT = "300";
    public static final String STATUS_WINDOW_TEXTAREA_STYLE = "-fx-font-family: 'Consolas', 'Monaco', 'Courier New', monospace; -fx-font-size: 12px;";
    public static final String ALERT_TITLE = "NetNotify Agent Web";
    public static final String ALERT_HEADER = "Mensagem Recebida";
    public static final String ALERT_DEFAULT_CONTENT = "(Sem conteúdo)";

    public static final String SETTINGS_FILE_PATH = "resources/settings.properties";
    public static final String LOG_FILE_PATH = "resources/netnotifyagentweb.log";
    public static final String HISTORY_FILE_PATH = "resources/notification_history.json";
    public static final String ICON_48PX_PATH = "/images/icon_48px.png";

    public static final String APP_CREATOR = "Victor Queiroga";
    public static final String APP_VERSION = "1.0.0";
    public static final String APP_COPYRIGHT = "© 2025 DER-PB. Todos os direitos reservados.";

    /** Base directory used to resolve relative resource paths. */
    private static final String APP_HOME = resolveAppHome();

    private Constants() {}

    /**
     * Resolves a relative resource path to an absolute {@link File}.
     * <p>
     * Resolution order:
     * <ol>
     *   <li>System property {@code app.home} (explicit override)</li>
     *   <li>Directory containing the running JAR (production)</li>
     *   <li>{@code user.dir} – current working directory (IDE / development)</li>
     * </ol>
     */
    public static File resolveFile(String relativePath) {
        return new File(APP_HOME, relativePath);
    }

    private static String resolveAppHome() {
        // 1. Explicit override via system property
        String appHome = System.getProperty("app.home");
        if (appHome != null && !appHome.isBlank()) {
            return appHome.trim();
        }

        try {
            String codePath = Constants.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI().getPath();
            File codeLocation = new File(codePath);

            if (codeLocation.isFile()) {
                // Running from a JAR (production): resources/ sits next to the JAR
                String parentDir = codeLocation.getParentFile().getAbsolutePath();
                if (new File(parentDir, "resources").isDirectory()) {
                    return parentDir;
                }
            } else if (codeLocation.isDirectory()) {
                // Running from compiled classes (IDE): walk up from target/classes
                // looking for the first ancestor that has resources/settings.properties.
                // Skip "target" itself to avoid landing on Maven's output copy.
                File dir = codeLocation;
                while (dir != null) {
                    if (!dir.getName().equals("target")) {
                        File candidate = new File(dir, "resources" + File.separator + "settings.properties");
                        if (candidate.exists()) {
                            return dir.getAbsolutePath();
                        }
                    }
                    dir = dir.getParentFile();
                }
            }
        } catch (Exception ignored) {
            // fall through
        }

        // 3. Current working directory fallback
        return System.getProperty("user.dir", ".");
    }

    public static String getAppInfo() {
        return String.format("%s\nVersão: %s\n%s", APP_CREATOR, APP_VERSION, APP_COPYRIGHT);
    }
}
