package appenddb.web;

import appenddb.AppendDB;
import java.io.IOException;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class WebApp {
    public static void main(String[] args) {
        SpringApplication.run(WebApp.class, args);
    }

    /** one db for the app, spring closes it */
    @Bean
    AppendDB database(@Value("${appenddb.data-file}") Path file) throws IOException {
        return new AppendDB(file);
    }
}
