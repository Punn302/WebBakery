package com.example.hebekery.repository;

import com.example.hebekery.dto.BatchStatsResponse;
import com.example.hebekery.model.ProductBatch;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface ProductBatchRepository extends JpaRepository<ProductBatch, String> {

    Optional<ProductBatch> findByBatchCode(String batchCode);

    List<ProductBatch> findByProductIdOrderByExpiryDateAsc(String productId);

    @Query("SELECT b FROM ProductBatch b WHERE b.productId = :productId AND b.currentQuantity > 0 AND b.status IN ('ACTIVE', 'NEAR_EXPIRY') AND b.expiryDate >= CURRENT_DATE ORDER BY b.expiryDate ASC")
    List<ProductBatch> findAvailableBatchesFEFO(@Param("productId") String productId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM ProductBatch b WHERE b.productId = :productId AND b.currentQuantity > 0 AND b.status IN ('ACTIVE', 'NEAR_EXPIRY') AND b.expiryDate >= CURRENT_DATE ORDER BY b.expiryDate ASC")
    List<ProductBatch> findAvailableBatchesFEFOWithLock(@Param("productId") String productId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM ProductBatch b WHERE b.id = :id")
    Optional<ProductBatch> findByIdWithLock(@Param("id") String id);

    @Query("SELECT b FROM ProductBatch b WHERE (:productId IS NULL OR b.productId = :productId) " +
           "AND (:status IS NULL OR b.status = :status) " +
           "ORDER BY b.expiryDate ASC")
    Page<ProductBatch> searchBatches(@Param("productId") String productId,
                                     @Param("status") String status,
                                     Pageable pageable);

    @Query("SELECT b FROM ProductBatch b WHERE b.discountPercent > 0 AND b.currentQuantity > 0 AND b.status = 'NEAR_EXPIRY' ORDER BY b.discountPercent DESC")
    List<ProductBatch> findActiveFlashSaleBatches();

    List<ProductBatch> findByExpiryDateBeforeAndStatusNot(LocalDate date, String status);

    List<ProductBatch> findByExpiryDateBetweenAndStatusNot(LocalDate start, LocalDate end, String status);

    @Query("SELECT new com.example.hebekery.dto.BatchStatsResponse(" +
           "COUNT(b), " +
           "COUNT(CASE WHEN b.expiryDate >= :activeCutoff AND (b.status IS NULL OR (UPPER(b.status) <> 'EXPIRED' AND UPPER(b.status) <> 'NEAR_EXPIRY')) THEN 1 ELSE NULL END), " +
           "COUNT(CASE WHEN b.expiryDate >= :expiredCutoff AND (b.expiryDate < :activeCutoff OR UPPER(b.status) = 'NEAR_EXPIRY') AND (b.status IS NULL OR UPPER(b.status) <> 'EXPIRED') THEN 1 ELSE NULL END), " +
           "COUNT(CASE WHEN b.expiryDate < :expiredCutoff OR UPPER(b.status) = 'EXPIRED' THEN 1 ELSE NULL END), " +
           "COUNT(CASE WHEN b.discountPercent > 0 AND b.currentQuantity > 0 AND b.expiryDate >= :expiredCutoff THEN 1 ELSE NULL END)) " +
           "FROM ProductBatch b")
    BatchStatsResponse computeBatchStats(@Param("expiredCutoff") LocalDate expiredCutoff,
                                         @Param("activeCutoff") LocalDate activeCutoff);
}
