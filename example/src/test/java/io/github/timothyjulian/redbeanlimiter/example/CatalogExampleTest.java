package io.github.timothyjulian.redbeanlimiter.example;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "redbean.test.redis-port", matches = "[0-9]+")
class CatalogExampleTest {

    @Test
    void enforcesDynamicAndInlineQuotasAcrossCatalogInstances() throws IOException, InterruptedException {
        String keyPrefix = "catalog-example-test:" + UUID.randomUUID();
        try (var first = startCatalog(keyPrefix);
             var second = startCatalog(keyPrefix, "--spring.config.name=legacy-catalog-test",
                     "--redbeanlimiter.policies.catalog.permits=3", "--redbeanlimiter.policies.catalog.window=10s");
             var client = HttpClient.newHttpClient()) {
            int firstPort = port(first);
            int secondPort = port(second);

            assertEquals(200, get(client, firstPort, "/catalog", "robin").statusCode());
            assertEquals(200, get(client, secondPort, "/catalog", "robin").statusCode());
            assertEquals(200, get(client, firstPort, "/catalog", "robin").statusCode());
            assertLimited(get(client, secondPort, "/catalog", "robin"), "catalog");
            assertEquals(200, get(client, secondPort, "/catalog", "sam").statusCode());

            second.getEnvironment().getPropertySources().addFirst(new MapPropertySource(
                    "updated-quota", Map.of("redbeanlimiter.policies.catalog.permits", "4")));
            assertEquals(200, get(client, secondPort, "/catalog", "robin").statusCode());
            assertLimited(get(client, secondPort, "/catalog", "robin"), "catalog");

            assertEquals(200, get(client, firstPort, "/catalog/featured", "robin").statusCode());
            assertEquals(200, get(client, secondPort, "/catalog/featured", "sam").statusCode());
            assertLimited(get(client, firstPort, "/catalog/featured", "sam"), "featured");

            second.getEnvironment().getPropertySources().addFirst(new MapPropertySource(
                    "invalid-window", Map.of("redbeanlimiter.policies.catalog.window", "PT0.0015S")));
            assertEquals(500, get(client, secondPort, "/catalog", "sam").statusCode());
        }
    }

    @Test
    void keepsExistingCountersWhenUpgradingToALongQuota() throws IOException, InterruptedException {
        String keyPrefix = "catalog-example-test:" + UUID.randomUUID();
        try (var catalog = startCatalog(keyPrefix, "--catalog.quota.permits=2147483648");
             var client = HttpClient.newHttpClient()) {
            var redis = catalog.getBean(StringRedisTemplate.class);
            // Spring MVC bound repeated reader headers to "robin,team" in the previous catalog.
            String key = keyPrefix + ":catalog:cm9iaW4sdGVhbQ";
            redis.opsForValue().set(key, "2147483647", Duration.ofSeconds(10));

            int port = port(catalog);
            assertEquals(200, get(client, port, "/catalog", "robin", "team").statusCode());
            assertLimited(get(client, port, "/catalog", "robin,team"), "catalog");
            assertEquals("2147483648", redis.opsForValue().get(key));
        }
    }

    private static ConfigurableApplicationContext startCatalog(String keyPrefix, String... overrides) {
        var args = new ArrayList<>(List.of(
                "--server.address=127.0.0.1",
                "--server.port=0",
                "--spring.data.redis.host=127.0.0.1",
                "--spring.data.redis.port=" + System.getProperty("redbean.test.redis-port"),
                "--redbeanlimiter.key-prefix=" + keyPrefix));
        args.addAll(List.of(overrides));
        return SpringApplication.run(CatalogApplication.class, args.toArray(String[]::new));
    }

    private static int port(ConfigurableApplicationContext application) {
        return ((WebServerApplicationContext) application).getWebServer().getPort();
    }

    private static HttpResponse<String> get(HttpClient client, int port, String path, String... readers)
            throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5));
        for (String reader : readers) {
            request.header("X-Demo-Reader", reader);
        }
        return client.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void assertLimited(HttpResponse<String> response, String policy) {
        assertEquals(429, response.statusCode(), response::body);
        long seconds = Long.parseLong(response.headers().firstValue("Retry-After")
                .orElseThrow(() -> new AssertionError("Missing Retry-After header for " + policy)));
        assertTrue(seconds >= 1 && seconds <= 10, () -> "Unexpected Retry-After for " + policy + ": " + seconds);

        var body = JsonMapper.shared().readTree(response.body());
        assertEquals("Rate limit exceeded", body.path("error").asString());
        assertEquals(policy, body.path("policy").asString());
    }
}
