package com.krikbuzz;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableAsync
@EnableScheduling
@ConfigurationPropertiesScan
public class KrikbuzzApplication {
    public static void main(String[] args) {
        adaptHostedDatabaseUrl();
        SpringApplication.run(KrikbuzzApplication.class, args);
    }

    /** Render/Railway/Heroku give DATABASE_URL as postgres://user:pass@host:port/db. Convert it to JDBC settings. */
    static void adaptHostedDatabaseUrl() {
        String url = System.getenv("DATABASE_URL");
        if (url == null || !(url.startsWith("postgres://") || url.startsWith("postgresql://"))) return;
        java.net.URI u = java.net.URI.create(url);
        System.setProperty("spring.datasource.url", "jdbc:postgresql://" + u.getHost() + ":" + (u.getPort() > 0 ? u.getPort() : 5432) + u.getPath()
                + (u.getHost().endsWith(".render.com") || (u.getQuery() != null && u.getQuery().contains("sslmode")) ? "?sslmode=require" : ""));
        if (u.getUserInfo() != null) {
            String[] ui = u.getUserInfo().split(":", 2);
            System.setProperty("spring.datasource.username", ui[0]);
            if (ui.length > 1) System.setProperty("spring.datasource.password", ui[1]);
        }
    }
}
