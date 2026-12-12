package im.qianyan;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
public class Qianyan {
    public static void main(String[] args) {
        SpringApplication.run(Qianyan.class, args);
    }
}
