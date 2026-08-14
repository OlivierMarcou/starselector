package cam;

import com.formdev.flatlaf.FlatDarkLaf;
import cam.ui.MainFrame;

public class Main {
    public static void main(String[] args) {
        FlatDarkLaf.setup();
        javax.swing.SwingUtilities.invokeLater(() -> new MainFrame().setVisible(true));
    }
}
