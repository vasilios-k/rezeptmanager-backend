package de.htwberlin.rezeptmanager_backend.integration;

import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/** Only loaded on the first provider outage. See scripts/open-prices-de.sql. */
public final class OpenPricesSnapshot {
    private static final List<OpenPricesClient.Price> PRICES = readPrices();

    private OpenPricesSnapshot() {}

    public static List<OpenPricesClient.Price> search(String term) {
        String query = term.toLowerCase(Locale.ROOT);
        return PRICES.stream()
                .filter(price -> price.product().name().toLowerCase(Locale.ROOT).contains(query))
                .toList();
    }

    private static List<OpenPricesClient.Price> readPrices() {
        var resource = new ClassPathResource("open-prices-de.json.gz");
        try (var file = resource.getInputStream(); var data = new GZIPInputStream(file)) {
            return List.of(JsonMapper.shared().readValue(data, OpenPricesClient.Price[].class));
        } catch (IOException | JacksonException error) {
            LoggerFactory.getLogger(OpenPricesSnapshot.class)
                    .warn("Gespeicherte Open-Prices-Daten nicht lesbar", error);
            return List.of();
        }
    }
}
