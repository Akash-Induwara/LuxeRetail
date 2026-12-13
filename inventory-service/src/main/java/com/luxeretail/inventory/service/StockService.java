package com.luxeretail.inventory.service;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.luxeretail.inventory.model.Stock;
import com.luxeretail.inventory.repository.ProductRepository;
import com.luxeretail.inventory.repository.StockRepository;

@Service
public class StockService {

    private final StockRepository stockRepository;
    private final ProductRepository productRepository;

    public StockService(StockRepository stockRepository, ProductRepository productRepository) {
        this.stockRepository = stockRepository;
        this.productRepository = productRepository;
    }

    public List<Stock> getAllStock() {
        return stockRepository.findAll();
    }

    public Stock getStockById(Long id) {
        return stockRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Stock not found"));
    }

    public Stock getStockByProductId(Long productId) {
        return stockRepository.findByProductId(productId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Stock not found for this product"));
    }

    @Transactional
    public Stock createStock(Stock stock) {
        if (stock.getProductId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Product id is required");
        }
        if (!productRepository.existsById(stock.getProductId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
        }
        if (stockRepository.existsByProductId(stock.getProductId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Stock already exists for this product");
        }
        stock.setId(null);
        return stockRepository.save(stock);
    }

    @Transactional
    public Stock updateStock(Long id, Stock request) {
        Stock stock = getStockById(id);
        stock.setQuantity(request.getQuantity());
        return stockRepository.save(stock);
    }

    @Transactional
    public void deleteStock(Long id) {
        if (!stockRepository.existsById(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Stock not found");
        }
        stockRepository.deleteById(id);
    }
}
