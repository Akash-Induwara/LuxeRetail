package com.luxeretail.order.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.luxeretail.order.model.Order;

public interface OrderRepository extends JpaRepository<Order, UUID> {

}
