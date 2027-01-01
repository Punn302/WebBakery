package com.example.hebekery.service;

import com.example.hebekery.dto.BatchStatsResponse;
import com.example.hebekery.dto.ProductBatchRequest;
import com.example.hebekery.dto.ProductBatchResponse;
import com.example.hebekery.model.Product;
import com.example.hebekery.model.ProductBatch;
import com.example.hebekery.repository.ProductBatchRepository;
import com.example.hebekery.repository.ProductRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductBatchServiceTest {

    @Mock
    private ProductBatchRepository productBatchRepository;

    @Mock
    private ProductRepository productRepository;

    @InjectMocks
    private ProductBatchService productBatchService;

    @Test
    @DisplayName("testCreateBatch: Tạo lô bánh mới thành công với trạng thái ACTIVE khi HSD > 30 ngày")
    void testCreateBatch_Active() {
        Product product = new Product("P001", "Bánh Biscotti Nguyên Cám", "Banh", "Mo ta", 65000, "url", "badge");
        when(productRepository.findById("P001")).thenReturn(Optional.of(product));
        when(productBatchRepository.save(any(ProductBatch.class))).thenAnswer(i -> i.getArgument(0));

        ProductBatchRequest request = new ProductBatchRequest();
        request.setProductId("P001");
        request.setBatchCode("LOT-202611-TEST");
        request.setManufactureDate(LocalDate.now().minusDays(5));
        request.setExpiryDate(LocalDate.now().plusDays(90));
        request.setInitialQuantity(50);
        request.setNote("Mẻ bánh nướng thử nghiệm");

        ProductBatchResponse res = productBatchService.createBatch(request);

        assertNotNull(res);
        assertEquals("P001", res.getProductId());
        assertEquals("LOT-202611-TEST", res.getBatchCode());
        assertEquals("ACTIVE", res.getStatus());
        assertEquals("SAFE", res.getAlertLevel());
        assertEquals(50, res.getCurrentQuantity());
    }

    @Test
    @DisplayName("testCreateBatch: Báo lỗi khi HSD trước NSX")
    void testCreateBatch_InvalidDate() {
        ProductBatchRequest request = new ProductBatchRequest();
        request.setProductId("P001");
        request.setManufactureDate(LocalDate.now());
        request.setExpiryDate(LocalDate.now().minusDays(1)); // Expiry before manufacture

        assertThrows(IllegalArgumentException.class, () -> productBatchService.createBatch(request));
        verify(productBatchRepository, never()).save(any());
    }

    @Test
    @DisplayName("testDeductBatchStockFEFO: Trừ kho theo thứ tự First-Expired, First-Out chính xác")
    void testDeductBatchStockFEFO() {
        // Batch 1 expires sooner (in 10 days), has 5 in stock
        ProductBatch b1 = new ProductBatch("B1", "P001", "LOT-01", LocalDate.now().minusDays(40), LocalDate.now().plusDays(10), 20, 5, "NEAR_EXPIRY", 0.0, null);
        // Batch 2 expires later (in 60 days), has 20 in stock
        ProductBatch b2 = new ProductBatch("B2", "P001", "LOT-02", LocalDate.now().minusDays(10), LocalDate.now().plusDays(60), 30, 20, "ACTIVE", 0.0, null);

        when(productBatchRepository.findAvailableBatchesFEFOWithLock("P001")).thenReturn(List.of(b1, b2));

        // Deduct 8 items: should take all 5 from B1 (leaving 0, status SOLD_OUT) and 3 from B2 (leaving 17)
        productBatchService.deductBatchStockFEFO("P001", 8);

        assertEquals(0, b1.getCurrentQuantity());
        assertEquals("SOLD_OUT", b1.getStatus());
        assertEquals(17, b2.getCurrentQuantity());

        verify(productBatchRepository, times(1)).save(b1);
        verify(productBatchRepository, times(1)).save(b2);
    }

    @Test
    @DisplayName("testDeductBatchStockFEFO_ShortageThrows: Ném IllegalStateException khi tồn kho lô không đủ để trừ toàn bộ")
    void testDeductBatchStockFEFO_ShortageThrows() {
        ProductBatch b1 = new ProductBatch("B1", "P001", "LOT-01", LocalDate.now().minusDays(40), LocalDate.now().plusDays(20), 20, 3, "NEAR_EXPIRY", 20.0, null);
        when(productBatchRepository.findAvailableBatchesFEFOWithLock("P001")).thenReturn(List.of(b1));

        assertThrows(IllegalStateException.class, () -> productBatchService.deductBatchStockFEFO("P001", 8));
    }

    @Test
    @DisplayName("testDeductBatchStockFEFO_NoBatchesSkips: Không crash khi sản phẩm legacy chưa có lô nào")
    void testDeductBatchStockFEFO_NoBatchesSkips() {
        when(productBatchRepository.findAvailableBatchesFEFOWithLock("P-LEGACY")).thenReturn(List.of());

        assertDoesNotThrow(() -> productBatchService.deductBatchStockFEFO("P-LEGACY", 3));
        verify(productBatchRepository, never()).save(any());
    }

    @Test
    @DisplayName("testExpireOutdatedBatches: Tự động cập nhật EXPIRED cho các lô còn dưới 15 ngày HSD và bỏ qua SOLD_OUT")
    void testExpireOutdatedBatches() {
        ProductBatch b1 = new ProductBatch("B1", "P001", "LOT-OLD", LocalDate.now().minusDays(90), LocalDate.now().plusDays(10), 10, 5, "NEAR_EXPIRY", 0.0, null);
        ProductBatch bSoldOut = new ProductBatch("B2", "P001", "LOT-EMPTY", LocalDate.now().minusDays(90), LocalDate.now().plusDays(5), 10, 0, "SOLD_OUT", 0.0, null);

        LocalDate expectedCutoff = LocalDate.now().plusDays(ProductBatchService.EXPIRED_THRESHOLD_DAYS);
        when(productBatchRepository.findByExpiryDateBeforeAndStatusNot(eq(expectedCutoff), eq("EXPIRED")))
                .thenReturn(List.of(b1, bSoldOut));

        productBatchService.expireOutdatedBatches();

        assertEquals("EXPIRED", b1.getStatus());
        assertEquals("SOLD_OUT", bSoldOut.getStatus());
        verify(productBatchRepository, times(1)).save(b1);
        verify(productBatchRepository, never()).save(bSoldOut);
    }

    @Test
    @DisplayName("testGetActiveFlashSaleBatches: Chỉ truy vấn sản phẩm cần thiết qua findAllById thay vì findAll")
    void testGetActiveFlashSaleBatches_UsesFindAllById() {
        ProductBatch b1 = new ProductBatch("B1", "P001", "LOT-01", LocalDate.now().minusDays(45), LocalDate.now().plusDays(20), 20, 10, "NEAR_EXPIRY", 30.0, null);
        Product p1 = new Product("P001", "Bánh Biscotti", "Banh", "Mo ta", 65000, "url", "badge");

        when(productBatchRepository.findActiveFlashSaleBatches()).thenReturn(List.of(b1));
        when(productRepository.findAllById(Set.of("P001"))).thenReturn(List.of(p1));

        List<ProductBatchResponse> result = productBatchService.getActiveFlashSaleBatches();

        assertEquals(1, result.size());
        assertEquals("Bánh Biscotti", result.get(0).getProductName());
        verify(productRepository).findAllById(Set.of("P001"));
        verify(productRepository, never()).findAll();
    }

    @Test
    @DisplayName("testGetBatchStats: Tổng hợp số lượng trực tiếp bằng query aggregate trên DB")
    void testGetBatchStats() {
        LocalDate expectedExpiredCutoff = LocalDate.now().plusDays(ProductBatchService.EXPIRED_THRESHOLD_DAYS);
        LocalDate expectedActiveCutoff = LocalDate.now().plusDays(ProductBatchService.NEAR_EXPIRY_THRESHOLD_DAYS + 1L);
        BatchStatsResponse aggregate = new BatchStatsResponse(3, 1, 1, 1, 1);

        when(productBatchRepository.computeBatchStats(expectedExpiredCutoff, expectedActiveCutoff))
                .thenReturn(aggregate);

        BatchStatsResponse stats = productBatchService.getBatchStats();

        assertNotNull(stats);
        assertEquals(3, stats.getTotalBatches());
        assertEquals(1, stats.getActiveBatches());
        assertEquals(1, stats.getNearExpiryBatches());
        assertEquals(1, stats.getExpiredBatches());
        assertEquals(1, stats.getFlashSaleBatches());
        verify(productBatchRepository).computeBatchStats(expectedExpiredCutoff, expectedActiveCutoff);
        verify(productBatchRepository, never()).findAll();
    }
}
