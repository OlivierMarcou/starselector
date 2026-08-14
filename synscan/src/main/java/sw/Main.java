package sw;

import com.formdev.flatlaf.FlatDarkLaf;
import sw.ui.MainFrame;

public class Main {
    public static void main(String[] args) {
        FlatDarkLaf.setup();
        javax.swing.SwingUtilities.invokeLater(() -> new MainFrame().setVisible(true));
    }
}
