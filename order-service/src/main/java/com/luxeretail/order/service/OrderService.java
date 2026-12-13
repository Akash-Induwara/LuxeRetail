package com.luxeretail.order.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.luxeretail.order.model.Order;
import com.luxeretail.order.model.OrderStatus;
import com.luxeretail.order.repository.OrderRepository;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final InventoryClient inventoryClient;

    public OrderService(OrderRepository orderRepository, InventoryClient inventoryClient) {
        this.orderRepository = orderRepository;
        this.inventoryClient = inventoryClient;
    }

    public List<Order> getAllOrders() {
        return orderRepository.findAll();
    }

    public Order getOrderById(UUID id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
    }

    @Transactional
    public Order createOrder(Order order) {

        BigDecimal unitPrice = inventoryClient.reserveStock(
                order.getProductId(),
                order.getQuantity());

        order.setId(null);
        order.confirm(unitPrice);

        return orderRepository.save(order);
    }

    @Transactional
    public Order cancelOrder(UUID id) {

        Order order = getOrderById(id);

        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Order is already cancelled");
        }

        inventoryClient.releaseStock(order.getProductId(), order.getQuantity());

        order.cancel();

        return orderRepository.save(order);
    }
}
