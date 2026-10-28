package co.ehealth.scanneragent.status;

import co.ehealth.scanneragent.config.AgentProperties;
import co.ehealth.scanneragent.status.ScannerStatusMonitor.State;
import co.ehealth.scanneragent.status.ScannerStatusMonitor.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.awt.AWTException;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.EventQueue;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.TrayIcon.MessageType;
import java.awt.image.BufferedImage;
import java.net.URI;

// The agent's only visible presence on the PC: a fingerprint icon by the clock,
// green when the scanner is ready and red when it isn't, plus a Windows
// notification when the program starts and whenever the scanner is plugged in
// or pulled out. Right-click offers the scanner test page. Without a desktop
// (a service, a server), it quietly does nothing.
@Component
public class TrayNotifier {

    private static final Logger log = LoggerFactory.getLogger(TrayNotifier.class);
    private static final String TITLE = "Ulwembu fingerprint scanner";

    private final AgentProperties props;
    private final ScannerStatusMonitor monitor;
    private final ApplicationContext context;
    private final int port;
    private TrayIcon icon;

    public TrayNotifier(AgentProperties props, ScannerStatusMonitor monitor, ApplicationContext context,
                        @Value("${server.port:8099}") int port) {
        this.props = props;
        this.monitor = monitor;
        this.context = context;
        this.port = port;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!props.tray() || GraphicsEnvironment.isHeadless() || !SystemTray.isSupported()) {
            log.info("Tray icon off (no desktop available, or agent.tray=false)");
            return;
        }
        Status status = monitor.check();
        EventQueue.invokeLater(() -> {
            try {
                icon = new TrayIcon(image(status.state()), tooltip(status), menu());
                icon.setImageAutoSize(true);
                icon.addActionListener(e -> openTestPage());
                SystemTray.getSystemTray().add(icon);
                icon.displayMessage(TITLE, "The scanner program is running. " + describe(status), type(status));
                log.info("Tray icon shown");
            } catch (AWTException | RuntimeException e) {
                log.warn("Couldn't show the tray icon", e);
                icon = null;
            }
        });
        monitor.addListener(this::changed);
    }

    private void changed(Status status) {
        EventQueue.invokeLater(() -> {
            if (icon == null) {
                return;
            }
            icon.setImage(image(status.state()));
            icon.setToolTip(tooltip(status));
            icon.displayMessage(TITLE, switch (status.state()) {
                case CONNECTED -> "Scanner connected and ready: " + status.deviceModel() + ".";
                case NOT_CONNECTED -> "Scanner disconnected. Plug it back in to capture fingerprints.";
                case PROBLEM -> "The scanner is plugged in but can't be used: " + status.message();
            }, type(status));
        });
    }

    private PopupMenu menu() {
        PopupMenu menu = new PopupMenu();
        MenuItem testPage = new MenuItem("Open scanner test page");
        testPage.addActionListener(e -> openTestPage());
        MenuItem check = new MenuItem("Check scanner now");
        check.addActionListener(e -> {
            Status status = monitor.check();
            if (icon != null) {
                icon.displayMessage(TITLE, describe(status), type(status));
            }
        });
        MenuItem stop = new MenuItem("Stop scanner program (starts again at next sign-in)");
        stop.addActionListener(e -> {
            SystemTray.getSystemTray().remove(icon);
            System.exit(SpringApplication.exit(context, () -> 0));
        });
        menu.add(testPage);
        menu.add(check);
        menu.addSeparator();
        menu.add(stop);
        return menu;
    }

    private void openTestPage() {
        try {
            Desktop.getDesktop().browse(URI.create("http://127.0.0.1:" + port + "/"));
        } catch (Exception e) {
            log.warn("Couldn't open the test page in a browser", e);
        }
    }

    private static String describe(Status status) {
        return switch (status.state()) {
            case CONNECTED -> "Scanner connected: " + status.deviceModel() + ".";
            case NOT_CONNECTED -> "Scanner NOT connected. Plug it into a USB port.";
            case PROBLEM -> "Scanner problem: " + status.message();
        };
    }

    private static String tooltip(Status status) {
        // Windows truncates tray tooltips at 127 characters.
        String text = TITLE + ": " + (status.state() == State.CONNECTED ? "ready" : "not ready");
        return text.length() > 127 ? text.substring(0, 127) : text;
    }

    private static MessageType type(Status status) {
        return status.state() == State.CONNECTED ? MessageType.INFO : MessageType.WARNING;
    }

    // A small round badge with three ridge arcs: green ready, red not ready,
    // amber for "plugged in but not usable".
    private static BufferedImage image(State state) {
        int size = 32;
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(switch (state) {
            case CONNECTED -> new Color(0x1F, 0x8A, 0x4C);
            case NOT_CONNECTED -> new Color(0xC6, 0x28, 0x28);
            case PROBLEM -> new Color(0xD9, 0x8E, 0x04);
        });
        g.fillOval(0, 0, size, size);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int r = 5; r <= 11; r += 3) {
            g.drawArc(16 - r, 17 - r, r * 2, r * 2, 20, 320);
        }
        g.dispose();
        return image;
    }
}
