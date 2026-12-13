package com.luxeretail.order.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.luxeretail.order.model.Order;
import com.luxeretail.order.model.OrderStatus;
import com.luxeretail.order.repository.OrderRepository;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private InventoryClient inventoryClient;

    private OrderService orderService;
    private Order order;

    @BeforeEach
    void setUp() {
        orderService = new OrderService(orderRepository, inventoryClient);

        order = new Order();
        order.setProductId(1L);
        order.setCustomerName("Test Customer");
        order.setQuantity(2);
    }

    @Test
    void createOrderSavesConfirmedOrder() {
        when(inventoryClient.reserveStock(1L, 2)).thenReturn(new BigDecimal("7500.00"));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Order result = orderService.createOrder(order);

        assertThat(result.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(result.getUnitPrice()).isEqualByComparingTo("7500.00");
        assertThat(result.getTotalPrice()).isEqualByComparingTo("15000.00");
        verify(orderRepository).save(order);
    }

    @Test
    void createOrderRejectsOrderWhenStockIsInsufficient() {
        when(inventoryClient.reserveStock(1L, 2))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "Not enough stock"));

        assertThatThrownBy(() -> orderService.createOrder(order))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));

        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    void cancelOrderReleasesStock() {
        Order existing = confirmedOrder();

        when(orderRepository.findById(existing.getId())).thenReturn(Optional.of(existing));
        when(orderRepository.save(existing)).thenReturn(existing);

        Order result = orderService.cancelOrder(existing.getId());

        assertThat(result.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(inventoryClient).releaseStock(1L, 2);
    }

    @Test
    void cancelOrderRejectsAlreadyCancelledOrder() {
        Order existing = confirmedOrder();
        existing.cancel();

        when(orderRepository.findById(existing.getId())).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> orderService.cancelOrder(existing.getId()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));

        verify(inventoryClient, never()).releaseStock(anyLong(), anyInt());
    }

    @Test
    void getOrderByIdThrowsWhenOrderDoesNotExist() {
        UUID id = UUID.randomUUID();
        when(orderRepository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.getOrderById(id))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void getAllOrdersReturnsRepositoryResult() {
        when(orderRepository.findAll()).thenReturn(List.of(order));

        assertThat(orderService.getAllOrders()).hasSize(1);
    }

    private Order confirmedOrder() {
        Order existing = new Order();
        existing.setId(UUID.randomUUID());
        existing.setProductId(1L);
        existing.setCustomerName("Test Customer");
        existing.setQuantity(2);
        existing.confirm(new BigDecimal("5000.00"));
        return existing;
    }
}
