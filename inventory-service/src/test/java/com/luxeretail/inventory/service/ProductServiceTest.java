package com.luxeretail.inventory.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.luxeretail.inventory.model.Product;
import com.luxeretail.inventory.repository.ProductRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository productRepository;

    private ProductService productService;
    private Product product;

    @BeforeEach
    void setUp() {
        productService = new ProductService(productRepository);

        product = new Product();
        product.setSku("SKU-001");
        product.setName("Running Shoe");
        product.setDescription("Lightweight running shoe");
        product.setCategory("Footwear");
        product.setPrice(new BigDecimal("99.99"));
    }

    @Test
    void createProductSavesProduct() {
        when(productRepository.existsBySku("SKU-001")).thenReturn(false);
        when(productRepository.save(any(Product.class))).thenAnswer(invocation -> {
            Product saved = invocation.getArgument(0);
            saved.setId(1L);
            return saved;
        });

        Product result = productService.createProduct(product);

        assertThat(result.getId()).isEqualTo(1L);
        assertThat(result.getSku()).isEqualTo("SKU-001");
        verify(productRepository).save(product);
    }

    @Test
    void createProductRejectsDuplicateSku() {
        when(productRepository.existsBySku("SKU-001")).thenReturn(true);

        assertThatThrownBy(() -> productService.createProduct(product))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));

        verify(productRepository, never()).save(any(Product.class));
    }

    @Test
    void getProductByIdThrowsWhenProductDoesNotExist() {
        when(productRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.getProductById(99L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void updateProductChangesAllFields() {
        Product existing = new Product();
        existing.setId(1L);
        existing.setSku("SKU-001");
        existing.setName("Old name");
        existing.setCategory("Old category");
        existing.setPrice(new BigDecimal("50.00"));

        Product request = new Product();
        request.setSku("SKU-002");
        request.setName("New name");
        request.setDescription("New description");
        request.setCategory("New category");
        request.setPrice(new BigDecimal("75.00"));

        when(productRepository.findById(1L)).thenReturn(Optional.of(existing));
        when(productRepository.existsBySku("SKU-002")).thenReturn(false);
        when(productRepository.save(existing)).thenReturn(existing);

        Product result = productService.updateProduct(1L, request);

        assertThat(result.getName()).isEqualTo("New name");
        assertThat(result.getSku()).isEqualTo("SKU-002");
        assertThat(result.getCategory()).isEqualTo("New category");
        assertThat(result.getPrice()).isEqualByComparingTo("75.00");
    }

    @Test
    void getAllProductsReturnsRepositoryResult() {
        when(productRepository.findAll()).thenReturn(List.of(product));

        assertThat(productService.getAllProducts()).hasSize(1);
    }
}
