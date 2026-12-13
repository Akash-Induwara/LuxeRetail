package com.luxeretail.order.service;

import java.math.BigDecimal;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@Component
public class InventoryClient {

    private final RestClient restClient;

    public InventoryClient(RestClient.Builder builder,
            @Value("${inventory.service.base-url}") String baseUrl) {
        this.restClient = builder.baseUrl(baseUrl).build();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProductResponse(BigDecimal price) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record StockResponse(Long id, Integer quantity) {
    }

    // Take the ordered quantity out of stock and return the unit price.
    public BigDecimal reserveStock(Long productId, Integer quantity) {

        ProductResponse product = getProduct(productId);
        StockResponse stock = getStock(productId);

        if (stock.quantity() < quantity) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Not enough stock for product: " + productId);
        }

        updateStock(stock.id(), stock.quantity() - quantity);

        return product.price();
    }

    // Put the quantity back when an order is cancelled.
    public void releaseStock(Long productId, Integer quantity) {

        StockResponse stock = getStock(productId);

        updateStock(stock.id(), stock.quantity() + quantity);
    }

    private ProductResponse getProduct(Long productId) {

        ProductResponse product;

        try {
            product = restClient.get()
                    .uri("/api/products/{id}", productId)
                    .retrieve()
                    .body(ProductResponse.class);
        } catch (HttpClientErrorException.NotFound ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Product not found: " + productId);
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Inventory service is unavailable");
        }

        if (product == null || product.price() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Invalid product response from inventory service");
        }

        return product;
    }

    private StockResponse getStock(Long productId) {

        StockResponse stock;

        try {
            stock = restClient.get()
                    .uri("/api/stocks/product/{productId}", productId)
                    .retrieve()
                    .body(StockResponse.class);
        } catch (HttpClientErrorException.NotFound ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Stock not found for product: " + productId);
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Inventory service is unavailable");
        }

        if (stock == null || stock.id() == null || stock.quantity() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Invalid stock response from inventory service");
        }

        return stock;
    }

    private void updateStock(Long stockId, Integer quantity) {

        try {
            restClient.put()
                    .uri("/api/stocks/{id}", stockId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("quantity", quantity))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Unable to update stock in inventory service");
        }
    }
}
