package com.deepcommerce.platform;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.annotation.DirtiesContext;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/** Proves the shared fixture supplies a listening random-port server and HTTP client.
 * This is test-infrastructure evidence, not a business API/security acceptance test.
 */
@ContextConfiguration(classes = LocalHttpInfrastructureIT.TestApplication.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class LocalHttpInfrastructureIT extends AbstractIntegrationTest {
    @SpringBootConfiguration(proxyBeanMethods = false)
    static class TestApplication {
        @Bean
        TomcatServletWebServerFactory webServerFactory(Environment environment) {
            // No business auto-configuration: honor the port requested by the shared fixture.
            return new TomcatServletWebServerFactory(environment.getRequiredProperty("server.port", Integer.class));
        }

        @Bean
        ServletRegistrationBean<HttpServlet> echoServlet() {
            return new ServletRegistrationBean<>(new HttpServlet() {
                @Override
                protected void doPost(HttpServletRequest request, HttpServletResponse response) throws IOException {
                    response.setStatus(201);
                    response.setContentType("application/json;charset=UTF-8");
                    response.setHeader("X-Fixture-Request", request.getHeader("X-Fixture-Request"));
                    request.getInputStream().transferTo(response.getOutputStream());
                }
            }, "/fixture/echo");
        }
    }

    @Autowired
    private TestRestTemplate client;

    @LocalServerPort
    private int port;

    @Autowired
    private Environment environment;

    @Test
    void inheritedFixtureMakesRelativeHttpRequestsAgainstItsAssignedPort() {
        assertTrue(port > 0);
        assertEquals(0, environment.getRequiredProperty("server.port", Integer.class));
        assertNotNull(client);
        byte[] body = "{\"message\":\"测试 HTTP fixture\"}".getBytes(StandardCharsets.UTF_8);
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Fixture-Request", "request-123");
        var response = client.postForEntity("/fixture/echo", new HttpEntity<>(body, headers), byte[].class);
        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertEquals("request-123", response.getHeaders().getFirst("X-Fixture-Request"));
        assertArrayEquals(body, response.getBody());
    }
}
