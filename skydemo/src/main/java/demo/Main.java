package demo;

import com.formdev.flatlaf.FlatDarkLaf;
import demo.cam.PreviewSender;
import demo.cam.StarField;
import demo.mount.FakeMount;
import demo.mount.MountServer;
import demo.sky.MainFrame;

import java.awt.image.BufferedImage;

/**
 * Mode démo. Sans argument : interface graphique.
 * Avec "--headless [mountPort] [skyhubUrl] [intervalSec]" : monture + poses auto sans fenêtre.
 */
public class Main {
    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("--headless")) { headless(args); return; }
        FlatDarkLaf.setup();
        javax.swing.SwingUtilities.invokeLater(() -> new MainFrame().setVisible(true));
    }

    static void headless(String[] a) throws Exception {
        int port = a.length > 1 ? Integer.parseInt(a[1]) : 8081;
        String hub = a.length > 2 ? a[2] : "http://localhost:8080/api";
        int every = a.length > 3 ? Integer.parseInt(a[3]) : 15;

        var mount = new FakeMount();
        var server = new MountServer(mount, System.out::println);
        server.start(port);
        System.out.println("Monture démo : http://localhost:" + port + "/api");

        var sender = new PreviewSender();
        sender.base = hub;
        System.out.println("Poses auto toutes les " + every + "s vers " + hub);
        long seed = System.currentTimeMillis();
        while (true) {
            Thread.sleep(every * 1000L);
            if (mount.slewing) continue;
            seed++;
            BufferedImage img = StarField.render(mount.ra, mount.dec, 1024, 768, 5, seed);
            String name = "DEMO_" + java.time.LocalDateTime.now()
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".fits";
            sender.send(name, "Caméra démo", 5_000_000L, img,
                    ok -> System.out.println((ok ? "preview envoyé : " : "envoi échoué : ") + name));
        }
    }
}
