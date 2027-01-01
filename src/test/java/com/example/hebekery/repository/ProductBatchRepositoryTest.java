package com.example.hebekery.repository;

import com.example.hebekery.dto.BatchStatsResponse;
import com.example.hebekery.model.ProductBatch;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
@Transactional
class ProductBatchRepositoryTest {

    @Autowired
    private ProductBatchRepository productBatchRepository;

    @Test
    @DisplayName("computeBatchStats: Tính đúng thống kê theo ngưỡng 15/30 ngày và flash sale trên DB")
    void computeBatchStats_matchesThresholds() {
        LocalDate today = LocalDate.now();
        ProductBatch active = new ProductBatch("B-ACT", "P001", "LOT-ACT", today.minusDays(5), today.plusDays(60), 20, 20, "ACTIVE", 0.0, null);
        ProductBatch nearExpiry = new ProductBatch("B-NEAR", "P001", "LOT-NEAR", today.minusDays(40), today.plusDays(20), 20, 10, "NEAR_EXPIRY", 30.0, null);
        ProductBatch expired = new ProductBatch("B-EXP", "P001", "LOT-EXP", today.minusDays(90), today.plusDays(10), 10, 5, "EXPIRED", 20.0, null);

        productBatchRepository.saveAll(List.of(active, nearExpiry, expired));

        BatchStatsResponse stats = productBatchRepository.computeBatchStats(today.plusDays(15), today.plusDays(31));

        assertEquals(3, stats.getTotalBatches());
        assertEquals(1, stats.getActiveBatches());
        assertEquals(1, stats.getNearExpiryBatches());
        assertEquals(1, stats.getExpiredBatches());
        assertEquals(1, stats.getFlashSaleBatches());
    }

    @Test
    @DisplayName("findAvailableBatchesFEFOWithLock: Lấy cả NEAR_EXPIRY và ACTIVE, sắp xếp HSD tăng dần")
    void findAvailableBatchesFEFOWithLock_includesNearExpiryFirst() {
        LocalDate today = LocalDate.now();
        ProductBatch newerActive = new ProductBatch("B-NEW", "P-FEFO", "LOT-NEW", today.minusDays(5), today.plusDays(60), 20, 20, "ACTIVE", 0.0, null);
        ProductBatch olderNear = new ProductBatch("B-OLD", "P-FEFO", "LOT-OLD", today.minusDays(40), today.plusDays(20), 20, 8, "NEAR_EXPIRY", 25.0, null);
        ProductBatch expired = new ProductBatch("B-BAD", "P-FEFO", "LOT-BAD", today.minusDays(90), today.minusDays(1), 10, 5, "EXPIRED", 0.0, null);

        productBatchRepository.saveAll(List.of(newerActive, olderNear, expired));

        List<ProductBatch> fefo = productBatchRepository.findAvailableBatchesFEFOWithLock("P-FEFO");

        assertEquals(2, fefo.size());
        assertEquals("B-OLD", fefo.get(0).getId());
        assertEquals("B-NEW", fefo.get(1).getId());
    }
}
