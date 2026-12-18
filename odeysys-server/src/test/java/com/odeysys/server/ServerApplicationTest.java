package com.odeysys.server;

import com.odeysys.admin.AdminApplication;
import com.odeysys.portal.PortalApplication;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.admin.SpringApplicationAdminJmxAutoConfiguration;
import org.springframework.boot.autoconfigure.jmx.JmxAutoConfiguration;
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.boot.web.server.servlet.ConfigurableServletWebServerFactory;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Two small apps stand in for portal and admin, which need a database to start. */
class ServerApplicationTest {

    private static final String[] ARGS = {"--spring.config.location=optional:file:./none/", "--server.port=0"};

    @Test
    void bothAppsAnswerOnOnePortWithTheirOwnSessionCookie() throws Exception {
        ServerApplication.Running running = ServerApplication.start(First.class, Second.class, ARGS);
        int port = port(running);
        try {
            assertThat(((WebServerApplicationContext) running.second()).getWebServer().getPort()).isEqualTo(port);

            HttpResponse<String> first = get(port, "/first/hello");
            assertThat(first.body()).isEqualTo("first 1800");
            assertThat(cookie(first)).startsWith("JSESSIONID=").contains("Path=/first", "HttpOnly");

            HttpResponse<String> second = get(port, "/second/hello");
            assertThat(second.body()).isEqualTo("second 1800");
            assertThat(cookie(second)).startsWith("JSESSIONID=").contains("Path=/second", "HttpOnly");
        } finally {
            // As when the process ends: the owner of Tomcat goes first.
            running.first().close();
            running.second().close();
        }
        assertThatThrownBy(() -> get(port, "/second/hello")).isInstanceOf(ConnectException.class);
    }

    /** IntelliJ starts Spring Boot run configurations with these system properties. */
    @Test
    void bothAppsStartWithTheJmxSwitchesOfIntellij() throws Exception {
        List<String> switches = List.of("spring.jmx.enabled", "spring.application.admin.enabled");
        switches.forEach(name -> System.setProperty(name, "true"));
        try {
            ServerApplication.Running running = ServerApplication.start(First.class, Second.class, ARGS);
            try {
                assertThat(get(port(running), "/first/hello").statusCode()).isEqualTo(200);
                assertThat(get(port(running), "/second/hello").statusCode()).isEqualTo(200);
            } finally {
                running.first().close();
                running.second().close();
            }
        } finally {
            switches.forEach(System::clearProperty);
        }
    }

    @Test
    void stoppingTheSecondAppLeavesTheFirstRunning() throws Exception {
        ServerApplication.Running running = ServerApplication.start(First.class, Second.class, ARGS);
        int port = port(running);
        try {
            running.second().close();
            assertThat(get(port, "/second/hello").statusCode()).isEqualTo(404);
            assertThat(get(port, "/first/hello").statusCode()).isEqualTo(200);
        } finally {
            running.first().close();
        }
    }

    @Test
    void aFailingSecondAppStopsTheFirst() {
        assertThatThrownBy(() -> ServerApplication.start(First.class, Broken.class, ARGS))
                .hasStackTraceContaining("broken on purpose");
        assertThat(First.closed).isTrue();
    }

    @Test
    void eachAppReadsTheSettingsOfItsOwnJar() throws IOException {
        assertThat(ownSettings(PortalApplication.class)).contains("context-path: /odeysysportal");
        assertThat(ownSettings(AdminApplication.class)).contains("context-path: /odeysysadmin");
    }

    /** Mail templates are read from the shared classpath: of two files with one name, only the first is ever found. */
    @Test
    void noMailTemplateNameIsUsedTwice() throws IOException {
        List<String> names = Arrays.stream(new PathMatchingResourcePatternResolver().getResources("classpath*:mail/*"))
                .map(template -> template.getFilename()).toList();
        assertThat(names).contains("changeForgetPassword.html", "adminChangeForgetPassword.html")
                .doesNotHaveDuplicates();
    }

    private static int port(ServerApplication.Running running) {
        return ((WebServerApplicationContext) running.first()).getWebServer().getPort();
    }

    private static String ownSettings(Class<?> app) throws IOException {
        String file = ServerApplication.configLocations(app).split(",")[0];
        try (InputStream in = URI.create(file).toURL().openStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static HttpResponse<String> get(int port, String path) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }

    private static String cookie(HttpResponse<String> response) {
        return response.headers().firstValue("Set-Cookie").orElse("");
    }

    private static ServletRegistrationBean<HttpServlet> hello(String name) {
        return new ServletRegistrationBean<>(new HttpServlet() {
            @Override
            protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
                response.getWriter().write(name + " " + request.getSession().getMaxInactiveInterval());
            }
        }, "/hello");
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({TomcatServletWebServerAutoConfiguration.class, JmxAutoConfiguration.class,
            SpringApplicationAdminJmxAutoConfiguration.class})
    static class First implements WebServerFactoryCustomizer<ConfigurableServletWebServerFactory>, DisposableBean {

        static volatile boolean closed;

        First() {
            closed = false;
        }

        @Override
        public void customize(ConfigurableServletWebServerFactory factory) {
            factory.setContextPath("/first");
        }

        @Override
        public void destroy() {
            closed = true;
        }

        @Bean
        ServletRegistrationBean<HttpServlet> helloServlet() {
            return hello("first");
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({TomcatServletWebServerAutoConfiguration.class, JmxAutoConfiguration.class,
            SpringApplicationAdminJmxAutoConfiguration.class})
    static class Second implements WebServerFactoryCustomizer<ConfigurableServletWebServerFactory> {

        @Override
        public void customize(ConfigurableServletWebServerFactory factory) {
            factory.setContextPath("/second");
        }

        @Bean
        ServletRegistrationBean<HttpServlet> helloServlet() {
            return hello("second");
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class Broken extends Second {

        @Bean
        Object broken() {
            throw new IllegalStateException("broken on purpose");
        }
    }
}
