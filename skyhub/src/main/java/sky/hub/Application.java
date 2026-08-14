package sky.hub;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class Application {
    public static void main(String[] args) {
        var app = new SpringApplication(Application.class);
        for (String a : args) {
            if (a.equals("-site1") || a.equals("--site1")) {
                app.setAdditionalProfiles("site1");
                System.out.println("SkyHub : profil 'site1' activé (sites site-1..site-4, sans météo)");
            }
        }
        app.run(args);
    }
}
