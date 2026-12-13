package com.luxeretail.inventory.service;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.luxeretail.inventory.model.Stock;
import com.luxeretail.inventory.repository.ProductRepository;
import com.luxeretail.inventory.repository.StockRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StockServiceTest {

    @Mock
    private StockRepository stockRepository;

    @Mock
    private ProductRepository productRepository;

    private StockService stockService;
    private Stock stock;

    @BeforeEach
    void setUp() {
        stockService = new StockService(stockRepository, productRepository);

        stock = new Stock();
        stock.setProductId(1L);
        stock.setQuantity(50);
    }

    @Test
    void createStockSavesStock() {
        when(productRepository.existsById(1L)).thenReturn(true);
        when(stockRepository.existsByProductId(1L)).thenReturn(false);
        when(stockRepository.save(any(Stock.class))).thenAnswer(invocation -> {
            Stock saved = invocation.getArgument(0);
            saved.setId(10L);
            return saved;
        });

        Stock result = stockService.createStock(stock);

        assertThat(result.getId()).isEqualTo(10L);
        assertThat(result.getQuantity()).isEqualTo(50);
        verify(stockRepository).save(stock);
    }

    @Test
    void createStockRejectsUnknownProduct() {
        when(productRepository.existsById(1L)).thenReturn(false);

        assertThatThrownBy(() -> stockService.createStock(stock))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));

        verify(stockRepository, never()).save(any(Stock.class));
    }

    @Test
    void createStockRejectsDuplicateStockForProduct() {
        when(productRepository.existsById(1L)).thenReturn(true);
        when(stockRepository.existsByProductId(1L)).thenReturn(true);

        assertThatThrownBy(() -> stockService.createStock(stock))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));

        verify(stockRepository, never()).save(any(Stock.class));
    }

    @Test
    void updateStockChangesQuantity() {
        Stock existing = new Stock();
        existing.setId(10L);
        existing.setProductId(1L);
        existing.setQuantity(50);

        Stock request = new Stock();
        request.setQuantity(35);

        when(stockRepository.findById(10L)).thenReturn(Optional.of(existing));
        when(stockRepository.save(existing)).thenReturn(existing);

        Stock result = stockService.updateStock(10L, request);

        assertThat(result.getQuantity()).isEqualTo(35);
        assertThat(result.getProductId()).isEqualTo(1L);
    }

    @Test
    void getStockByProductIdThrowsWhenMissing() {
        when(stockRepository.findByProductId(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> stockService.getStockByProductId(99L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }
}
