package com.odeysys.server;

import com.odeysys.admin.AdminApplication;
import com.odeysys.portal.PortalApplication;
import org.apache.catalina.startup.Tomcat;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.boot.web.server.servlet.ServletWebServerFactory;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;

import java.net.URL;
import java.util.Arrays;
import java.util.Map;

/**
 * Portal and admin in one process on one port, as the two legacy WARs shared one WildFly: {@code /odeysysportal} and
 * {@code /odeysysadmin}. They stay two separate Spring applications (beans, settings, sessions, database pool); only
 * Tomcat is shared. The portal starts first and owns Tomcat, so the port is the portal's ({@code PORT}, default 8080).
 */
public final class ServerApplication {

    private ServerApplication() {
    }

    public static void main(String[] args) {
        start(PortalApplication.class, AdminApplication.class, args);
    }

    /** Starts {@code first} with its own Tomcat and {@code second} inside that Tomcat. Both start, or neither stays up. */
    static Running start(Class<?> first, Class<?> second, String... args) {
        ConfigurableApplicationContext owner = application(first).run(args);
        try {
            Tomcat tomcat = ((TomcatWebServer) ((WebServerApplicationContext) owner).getWebServer()).getTomcat();
            SpringApplication guest = application(second);
            guest.addInitializers(context -> ((GenericApplicationContext) context).registerBean(
                    ServletWebServerFactory.class, () -> new SharedTomcatServletWebServerFactory(tomcat)));
            return new Running(owner, guest.run(withoutJmx(args)));
        } catch (RuntimeException | Error e) {
            owner.close(); // otherwise the process would go on with only one of the apps
            throw e;
        }
    }

    /**
     * JMX names are fixed and unique in a process, so only the first app can use them. IntelliJ turns JMX on with
     * system properties; only command line arguments are stronger.
     */
    private static String[] withoutJmx(String[] args) {
        String[] result = Arrays.copyOf(args, args.length + 2);
        result[args.length] = "--spring.jmx.enabled=false";
        result[args.length + 1] = "--spring.application.admin.enabled=false";
        return result;
    }

    record Running(ConfigurableApplicationContext first, ConfigurableApplicationContext second) {
    }

    private static SpringApplication application(Class<?> app) {
        SpringApplication application = new SpringApplication(app);
        application.setMainApplicationClass(app); // "Started PortalApplication", "Started AdminApplication"
        application.setDefaultProperties(Map.of(
                "spring.config.location", configLocations(app),
                // Logging is shared by the process: every line, admin's too, would carry the portal's name.
                "logging.include-application-name", "false"));
        return application;
    }

    /**
     * Both apps have an {@code application.yml} at the root of their jar, and "classpath:" would give both apps the
     * same one. So each app gets the file of its own jar, then Spring Boot's usual external locations.
     */
    static String configLocations(Class<?> app) {
        String classFile = app.getName().replace('.', '/') + ".class";
        URL url = app.getClassLoader().getResource(classFile);
        if (url == null) {
            throw new IllegalStateException("No class file for " + app);
        }
        String root = url.toString().substring(0, url.toString().length() - classFile.length());
        return root + "application.yml,optional:file:./;optional:file:./config/;optional:file:./config/*/";
    }
}
