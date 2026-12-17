package com.deepcommerce.adminbff.adapter.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Enumeration;
import java.util.Map;

/**
 * Cart API Proxy — forwards cart requests to cart-service.
 */
@RestController
@RequestMapping("/admin/api/v1/carts")
public class CartProxyController {

    private static final Logger log = LoggerFactory.getLogger(CartProxyController.class);

    private final WebClient.Builder webClientBuilder;

    @Value("${service.cart.url:http://localhost:8084}")
    private String cartServiceUrl;

    @Autowired
    public CartProxyController(WebClient.Builder webClientBuilder) {
        this.webClientBuilder = webClientBuilder;
    }

    @GetMapping
    public ResponseEntity<String> list(@RequestParam Map<String, String> params,
                                       HttpServletRequest request) {
        return proxy("GET", "", params, null, request);
    }

    @PostMapping
    public ResponseEntity<String> create(@RequestBody String body,
                                         HttpServletRequest request) {
        return proxy("POST", "", null, body, request);
    }

    @GetMapping("/{cartNo}")
    public ResponseEntity<String> get(@PathVariable String cartNo,
                                      HttpServletRequest request) {
        return proxy("GET", "/" + cartNo, null, null, request);
    }

    @PostMapping("/{cartNo}/items")
    public ResponseEntity<String> addItem(@PathVariable String cartNo,
                                          @RequestBody String body,
                                          HttpServletRequest request) {
        return proxy("POST", "/" + cartNo + "/items", null, body, request);
    }

    @PutMapping("/{cartNo}/items/{lineId}")
    public ResponseEntity<String> updateItem(@PathVariable String cartNo,
                                             @PathVariable String lineId,
                                             @RequestBody String body,
                                             HttpServletRequest request) {
        return proxy("PUT", "/" + cartNo + "/items/" + lineId, null, body, request);
    }

    @DeleteMapping("/{cartNo}/items/{lineId}")
    public ResponseEntity<String> removeItem(@PathVariable String cartNo,
                                             @PathVariable String lineId,
                                             HttpServletRequest request) {
        return proxy("DELETE", "/" + cartNo + "/items/" + lineId, null, null, request);
    }

    @PostMapping("/{cartNo}/checkout")
    public ResponseEntity<String> checkout(@PathVariable String cartNo,
                                           @RequestBody String body,
                                           HttpServletRequest request) {
        return proxy("POST", "/" + cartNo + "/checkout", null, body, request);
    }

    @GetMapping("/{cartNo}/items")
    public ResponseEntity<String> listItems(@PathVariable String cartNo,
                                            HttpServletRequest request) {
        return proxy("GET", "/" + cartNo + "/items", null, null, request);
    }

    private ResponseEntity<String> proxy(String method, String path, Map<String, String> queryParams, String body, HttpServletRequest request) {
        StringBuilder urlBuilder = new StringBuilder(cartServiceUrl + "/admin/api/v1/carts" + path);
        if (queryParams != null && !queryParams.isEmpty()) {
            urlBuilder.append("?");
            queryParams.forEach((k, v) -> urlBuilder.append(k).append("=").append(v).append("&"));
            urlBuilder.setLength(urlBuilder.length() - 1);
        }
        String fullUrl = urlBuilder.toString();

        WebClient.RequestHeadersSpec<?> spec = switch (method) {
            case "GET" -> webClientBuilder.build().get().uri(fullUrl);
            case "DELETE" -> webClientBuilder.build().delete().uri(fullUrl);
            case "POST" -> webClientBuilder.build().post().uri(fullUrl);
            case "PUT" -> webClientBuilder.build().put().uri(fullUrl);
            default -> webClientBuilder.build().get().uri(fullUrl);
        };

        // Forward safe headers
        Enumeration<String> headerNames = request.getHeaderNames();
        while (headerNames.hasMoreElements()) {
            String name = headerNames.nextElement();
            if (name.toLowerCase().startsWith("x-ce-") || name.toLowerCase().startsWith("content-") || name.toLowerCase().startsWith("authorization")) {
                spec = spec.header(name, request.getHeader(name));
            }
        }

        if (body != null && spec instanceof WebClient.RequestBodySpec bodySpec) {
            bodySpec.bodyValue(body);
        }

        try {
            String responseBody = spec.retrieve()
                    .onStatus(HttpStatusCode::isError, clientResponse ->
                            clientResponse.bodyToMono(String.class)
                                    .map(bodyStr -> new ProxyException(clientResponse.statusCode().value(), bodyStr)))
                    .bodyToMono(String.class)
                    .block();
            return ResponseEntity.ok(responseBody);
        } catch (ProxyException e) {
            log.warn("Cart proxy error: status={}", e.status);
            return ResponseEntity.status(e.status).body(e.body);
        } catch (WebClientResponseException e) {
            log.warn("Cart proxy WebClient error: status={}", e.getStatusCode());
            return ResponseEntity.status(e.getStatusCode()).body(e.getResponseBodyAsString());
        } catch (Exception e) {
            log.error("Cart proxy unexpected error: {}", e.getMessage());
            return ResponseEntity.status(502).body("Proxy failed: " + e.getMessage());
        }
    }

    private static class ProxyException extends RuntimeException {
        final int status;
        final String body;
        ProxyException(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }
}
