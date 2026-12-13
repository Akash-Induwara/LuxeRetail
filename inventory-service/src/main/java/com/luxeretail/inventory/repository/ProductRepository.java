package com.luxeretail.inventory.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.luxeretail.inventory.model.Product;

public interface ProductRepository extends JpaRepository<Product, Long> {

    boolean existsBySku(String sku);
}
