package sky;

import com.formdev.flatlaf.FlatDarkLaf;
import com.jogamp.opengl.GLProfile;
import sky.ui.MainFrame;

public class Main {
    public static void main(String[] args) {
        GLProfile.initSingleton();
        FlatDarkLaf.setup();
        javax.swing.SwingUtilities.invokeLater(() -> new MainFrame().setVisible(true));
    }
}
