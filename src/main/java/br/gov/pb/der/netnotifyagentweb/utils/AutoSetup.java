package br.gov.pb.der.netnotifyagentweb.utils;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Utilitário para auto-configurar a aplicação no Windows.
 * Cria e inicia uma Scheduled Task para auto-iniciar na próxima vez que o usuário logar.
 */
public class AutoSetup {

    private static final Logger logger = LoggerFactory.getLogger(AutoSetup.class);

    private static final String TASK_NAME = "NetNotifyAgentWeb";
    private static final String TASK_PREFIX = "NetNotifyAgentWeb-";
    private static final boolean IS_WINDOWS = System.getProperty("os.name").toLowerCase().contains("win");
    private static final String INSTALLATION_DIR = findInstallationDir();

    public static void ensureScheduledTaskAtLogon() {
        if (!IS_WINDOWS) {
            logger.info("[AutoSetup] Não é Windows - pulando configuração de Scheduled Task");
            return;
        }

        try {
            logger.info("[AutoSetup] Iniciando verificação de Scheduled Task...");

            if (hasInstallerManagedTasks()) {
                logger.info("[AutoSetup] Tasks por usuário já existem - pulando criação da task legada");
                removeLegacyTaskIfPresent();
                return;
            }

            if (taskExists()) {
                logger.info("[AutoSetup] Scheduled Task '{}' já existe", TASK_NAME);
                return;
            }

            logger.info("[AutoSetup] Scheduled Task não encontrada - criando...");
            waitWithMessage(3, "Preparando para criar Scheduled Task");
            createScheduledTask();
            logger.info("[AutoSetup] ✓ Scheduled Task configurada com sucesso para o próximo logon");

        } catch (Exception e) {
            logger.info("[AutoSetup] ⚠ Erro ao configurar Scheduled Task (aplicação continuará): {}", e.getMessage());
        }
    }

    private static boolean taskExists() throws Exception {
        ProcessBuilder pb = new ProcessBuilder("schtasks", "/query", "/tn", TASK_NAME, "/fo", "list");
        pb.redirectErrorStream(true);
        Process process = pb.start();
        int exitCode = process.waitFor();
        return exitCode == 0;
    }

    private static boolean hasInstallerManagedTasks() throws Exception {
        ProcessBuilder pb = new ProcessBuilder("schtasks", "/query", "/fo", "csv", "/nh");
        pb.redirectErrorStream(true);

        Process process = pb.start();
        boolean foundManagedTask = false;

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.contains("\\" + TASK_PREFIX) || line.contains("\\NetNotifyAgentWeb-RefreshUserTasks")) {
                    foundManagedTask = true;
                    break;
                }
            }
        }

        int exitCode = process.waitFor();
        return exitCode == 0 && foundManagedTask;
    }

    private static void removeLegacyTaskIfPresent() {
        try {
            if (!taskExists()) {
                return;
            }

            ProcessBuilder pb = new ProcessBuilder("schtasks", "/delete", "/tn", TASK_NAME, "/f");
            pb.redirectErrorStream(true);

            Process process = pb.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    logger.info("[AutoSetup] schtasks delete: {}", line);
                }
            }

            int exitCode = process.waitFor();
            if (exitCode == 0) {
                logger.info("[AutoSetup] Scheduled Task legada removida: {}", TASK_NAME);
            } else {
                logger.info("[AutoSetup] Aviso: falha ao remover task legada. Exit code: {}", exitCode);
            }
        } catch (Exception e) {
            logger.info("[AutoSetup] Aviso: não foi possível remover task legada: {}", e.getMessage());
        }
    }

    private static void createScheduledTask() throws Exception {
        logger.info("[AutoSetup] Criando task com diretório de instalação: {}", INSTALLATION_DIR);

        File runBat = new File(INSTALLATION_DIR, "run.bat");
        File hiddenLauncher = new File(INSTALLATION_DIR, "run-hidden.vbs");

        if (!runBat.exists()) {
            File[] candidates = {
                new File(INSTALLATION_DIR, "run.bat"),
                new File(System.getProperty("user.dir"), "run.bat"),
                new File(System.getProperty("user.home"),
                        "AppData/Local/Programs/NetNotifyAgentWeb/run.bat")
            };

            boolean found = false;
            for (File candidate : candidates) {
                if (candidate.exists()) {
                    runBat = candidate;
                    found = true;
                    logger.info("[AutoSetup] run.bat encontrado em: {}", runBat.getAbsolutePath());
                    break;
                }
            }

            if (!found) {
                throw new RuntimeException("run.bat não encontrado. Procurado em: " + INSTALLATION_DIR);
            }
        }

        if (!hiddenLauncher.exists()) {
            hiddenLauncher = new File(runBat.getParentFile(), "run-hidden.vbs");
        }

        String taskCommand = hiddenLauncher.exists()
                ? "wscript.exe //B //nologo \"" + hiddenLauncher.getAbsolutePath() + "\""
                : "cmd.exe /c \"" + runBat.getAbsolutePath() + "\"";

        ProcessBuilder pb = new ProcessBuilder(
                "schtasks", "/create",
                "/tn", TASK_NAME,
                "/tr", taskCommand,
                "/sc", "onlogon",
                "/rl", "highest",
                "/f");
        pb.redirectErrorStream(true);
        Process process = pb.start();

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                logger.info("[AutoSetup] schtasks: {}", line);
            }
        }

        int exitCode = process.waitFor();
        if (exitCode != 0) {
            throw new RuntimeException("schtasks /create falhou com exit code: " + exitCode);
        }

        logger.info("[AutoSetup] Scheduled Task criada com sucesso");
    }

    private static String findInstallationDir() {
        try {
            String jarPath = AutoSetup.class.getProtectionDomain()
                    .getCodeSource().getLocation().getPath();
            File jarFile = new File(jarPath);

            if (jarFile.isFile()) {
                String parentDir = jarFile.getParent();
                File runBat = new File(parentDir, "run.bat");
                if (runBat.exists()) {
                    return parentDir;
                }
            }

            String userDir = System.getProperty("user.dir");
            File runBat = new File(userDir, "run.bat");
            if (runBat.exists()) {
                return userDir;
            }

            return userDir;

        } catch (Exception e) {
            return System.getProperty("user.dir");
        }
    }

    private static void waitWithMessage(int seconds, String message) {
        for (int i = seconds; i > 0; i--) {
            logger.info("[AutoSetup] {}... ({}s)", message, i);
            try {
                TimeUnit.SECONDS.sleep(1);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }
}
