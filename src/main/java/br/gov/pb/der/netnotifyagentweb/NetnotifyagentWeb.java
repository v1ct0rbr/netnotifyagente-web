package br.gov.pb.der.netnotifyagentweb;

import java.awt.AWTException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import br.gov.pb.der.netnotifyagentweb.service.HttpPollingService;
import br.gov.pb.der.netnotifyagentweb.ui.Alert;
import br.gov.pb.der.netnotifyagentweb.ui.FxJavaInitializer;
import br.gov.pb.der.netnotifyagentweb.ui.TrayService;
import br.gov.pb.der.netnotifyagentweb.utils.SingleInstanceLock;

public class NetnotifyagentWeb {

    private static final Logger logger = LoggerFactory.getLogger(NetnotifyagentWeb.class);
    private static HttpPollingService pollingService;

    public static void main(String[] args) {
        if (!SingleInstanceLock.acquire()) {
            logger.info("NetNotify Agent Web ja esta em execucao. Encerrando.");
            return;
        }

        logger.info("Iniciando NetNotify Agent Web...");

        try {
            Alert alert = Alert.getInstance();

            pollingService = new HttpPollingService(msg -> {
                logger.info("Mensagem recebida: [{}] {}", msg.level(), msg.title());
                alert.showHtml(msg);
            });

            FxJavaInitializer.ensureInitialized();

            final TrayService[] trayService = new TrayService[1];
            try {
                trayService[0] = new TrayService(pollingService);
            } catch (AWTException awt) {
                logger.error("Tray not available: {}", awt.getMessage());
            }

            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                logger.info("Finalizando aplicacao...");
                if (pollingService != null) {
                    pollingService.stop();
                }
                if (trayService[0] != null) {
                    trayService[0].shutdown();
                }
            }));

            pollingService.start();

            // Keep main thread alive
            Thread.currentThread().join();

        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            logger.error("Erro critico na aplicacao: {}", e.getMessage());
            System.exit(1);
        }
    }
}
