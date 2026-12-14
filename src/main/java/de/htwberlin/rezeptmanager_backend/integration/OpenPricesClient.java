package de.htwberlin.rezeptmanager_backend.integration;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.io.InterruptedIOException;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Component
public class OpenPricesClient {

    private static final Logger log =
            LoggerFactory.getLogger(OpenPricesClient.class);

    private final RestClient client;

    public OpenPricesClient() {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(7));

        client = RestClient.builder()
                .baseUrl("https://prices.openfoodfacts.org/api/v1")
                .requestFactory(factory)
                .defaultHeader(
                        "User-Agent",
                        "Rezeptmanager-WebTech/1.0 (+https://github.com/vasilios-k/rezeptmanager-backend)"
                )
                .defaultHeader("Accept", "application/json")
                .build();
    }

    OpenPricesClient(RestClient client) {
        this.client = client;
    }

    public ApiPage<Product> searchProducts(String query, int page) {
        return fetch("products", () -> client.get()
                .uri(builder -> builder.path("/products")
                        .queryParam("product_name__like", "{query}")
                        .queryParam("price_count__gte", 1)
                        .queryParam("source", "off")
                        .queryParam("size", 20)
                        .queryParam("page", page)
                        .build(query))
                .retrieve()
                .body(new ParameterizedTypeReference<ApiPage<Product>>() {}));
    }

    public List<Price> getPrices(List<Long> productIds) {
        if (productIds.isEmpty()) {
            return List.of();
        }

        String ids = productIds.stream()
                .map(String::valueOf)
                .collect(Collectors.joining(","));

        return fetch("prices", () -> client.get()
                .uri(builder -> builder.path("/prices")
                        .queryParam("product_id__in", ids)
                        .queryParam("location__osm_address_country_code", "DE")
                        .queryParam("currency", "EUR")
                        .queryParam("type", "PRODUCT")
                        .queryParam("price_is_discounted", false)
                        .queryParam("duplicate_of__isnull", true)
                        .queryParam("order_by", "-date")
                        .queryParam("size", 100)
                        .build())
                .retrieve()
                .body(new ParameterizedTypeReference<ApiPage<Price>>() {})).items();
    }

    private <T> T retryConnectionOnce(Supplier<T> request) {
        try {
            return request.get();
        } catch (ResourceAccessException failure) {
            // A full timeout should not make users wait through a second timeout.
            Throwable cause = failure.getMostSpecificCause();
            if (Thread.currentThread().isInterrupted()
                    || cause instanceof HttpTimeoutException
                    || cause instanceof InterruptedIOException) {
                throw failure;
            }
            return request.get();
        }
    }

    private <T> ApiPage<T> fetch(String endpoint, Supplier<ApiPage<T>> request) {
        ApiPage<T> page;
        try {
            page = retryConnectionOnce(request);
        } catch (RestClientException error) {
            String reason = error instanceof RestClientResponseException response
                    ? response.getStatusCode().toString()
                    : error.getMostSpecificCause().getClass().getSimpleName();
            log.warn("Open Prices /{} fehlgeschlagen: {}", endpoint, reason);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Der Preisdienst ist gerade nicht erreichbar. Bitte später erneut versuchen.", error);
        }

        if (page == null || page.items() == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Ungültige Antwort des Preisdienstes."
            );
        }

        return page;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ApiPage<T>(
            List<T> items,
            Integer pages
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Product(
            Long id,
            String source,
            @JsonProperty("product_name") String name,
            String brands,
            @JsonProperty("product_quantity") BigDecimal quantity,
            @JsonProperty("product_quantity_unit") String unit,
            @JsonProperty("quantity") String packageLabel
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Location(
            Long id,
            @JsonProperty("osm_name") String name,
            @JsonProperty("osm_brand") String brand,
            @JsonProperty("osm_address_city") String city,
            @JsonProperty("osm_address_country_code") String country
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Price(
            Long id,
            String type,
            Product product,
            Location location,
            BigDecimal price,
            String currency,
            LocalDate date,
            @JsonProperty("price_per") String pricePer,
            @JsonProperty("price_is_discounted") Boolean discounted,
            @JsonProperty("duplicate_of") Long duplicateOf
    ) {}
}
