package com.odeysys.server;

import org.apache.catalina.Context;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.LifecycleState;
import org.apache.catalina.core.StandardHost;
import org.apache.catalina.startup.Tomcat;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServer;
import org.springframework.boot.web.server.WebServerException;
import org.springframework.boot.web.servlet.ServletContextInitializer;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Adds an application to a Tomcat that already runs, instead of starting a second one. The web context is the one
 * Spring Boot builds (context path, session timeout, cookie, error pages); connector settings such as the port and
 * compression are those of the application that owns Tomcat.
 */
class SharedTomcatServletWebServerFactory extends TomcatServletWebServerFactory {

    private final Tomcat tomcat;

    SharedTomcatServletWebServerFactory(Tomcat tomcat) {
        this.tomcat = tomcat;
    }

    @Override
    public WebServer getWebServer(ServletContextInitializer... initializers) {
        StandardHost host = (StandardHost) tomcat.getHost();
        String path = getSettings().getContextPath().toString();
        if (host.findChild(path) != null) {
            throw new WebServerException("Context path '" + path + "' is already used in this Tomcat", null);
        }

        // Spring Boot logs a failing initializer and goes on; this one, the last, shows whether all of them ran.
        AtomicBoolean initialized = new AtomicBoolean();
        ServletContextInitializer[] all = Arrays.copyOf(initializers, initializers.length + 1);
        all[initializers.length] = servletContext -> initialized.set(true);

        // A running host starts a new child at once, but prepareContext adds it before it is configured.
        host.setStartChildren(false);
        try {
            prepareContext(host, all);
        } finally {
            host.setStartChildren(true);
        }
        Context context = (Context) host.findChild(path);
        try {
            context.start();
        } catch (LifecycleException e) {
            remove(host, context);
            throw new WebServerException("Unable to start " + path, e);
        }
        if (context.getState() != LifecycleState.STARTED || !initialized.get()) {
            remove(host, context);
            throw new WebServerException("Unable to start " + path + ", see the log above", null);
        }
        return new GuestWebServer(host, context);
    }

    /** No-op when Tomcat itself was stopped first and took the context with it. */
    private static void remove(StandardHost host, Context context) {
        if (host.findChild(context.getName()) == context) {
            host.removeChild(context);
        }
    }

    /** One context of the shared Tomcat: already serving when created, removed on stop. */
    private final class GuestWebServer implements WebServer {

        private final StandardHost host;
        private final Context context;

        private GuestWebServer(StandardHost host, Context context) {
            this.host = host;
            this.context = context;
        }

        @Override
        public void start() {
            // Started with the context.
        }

        @Override
        public void stop() {
            remove(host, context);
        }

        @Override
        public int getPort() {
            return tomcat.getConnector().getLocalPort();
        }
    }
}
