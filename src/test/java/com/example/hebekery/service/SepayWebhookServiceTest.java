package com.example.hebekery.service;

import com.example.hebekery.config.SepayConfig;
import com.example.hebekery.dto.request.SepayWebhookPayload;
import com.example.hebekery.model.CustomerProfile;
import com.example.hebekery.model.Order;
import com.example.hebekery.model.OrderStatusHistory;
import com.example.hebekery.model.PaymentTransaction;
import com.example.hebekery.repository.CustomerProfileRepository;
import com.example.hebekery.repository.OrderRepository;
import com.example.hebekery.repository.OrderStatusHistoryRepository;
import com.example.hebekery.repository.PaymentTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SepayWebhookServiceTest {

    @Mock
    private SepayConfig sepayConfig;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderStatusHistoryRepository orderStatusHistoryRepository;

    @Mock
    private PaymentTransactionRepository paymentTransactionRepository;

    @Mock
    private CustomerProfileRepository customerProfileRepository;

    @InjectMocks
    private SepayWebhookService sepayWebhookService;

    @BeforeEach
    void setUp() {
    }

    @Test
    @DisplayName("verifyApiKey: Trả về true khi API key khớp chuẩn với cấu hình")
    void verifyApiKey_success() {
        when(sepayConfig.getWebhookApiKey()).thenReturn("secret_test_key_123");

        assertTrue(sepayWebhookService.verifyApiKey("Apikey secret_test_key_123"));
        assertTrue(sepayWebhookService.verifyApiKey("Bearer secret_test_key_123"));
        assertTrue(sepayWebhookService.verifyApiKey("secret_test_key_123"));
    }

    @Test
    @DisplayName("verifyApiKey: Trả về false khi sai hoặc thiếu API key")
    void verifyApiKey_failure() {
        when(sepayConfig.getWebhookApiKey()).thenReturn("secret_test_key_123");

        assertFalse(sepayWebhookService.verifyApiKey("Apikey wrong_key"));
        assertFalse(sepayWebhookService.verifyApiKey(""));
        assertFalse(sepayWebhookService.verifyApiKey(null));
    }

    @Test
    @DisplayName("processWebhook: Thanh toán thành công, chuyển đơn sang PAID và PROCESSING")
    void processWebhook_success() {
        SepayWebhookPayload payload = new SepayWebhookPayload();
        payload.setReferenceCode("FT999888");
        payload.setTransferType("in");
        payload.setTransferAmount(250000.0);
        payload.setContent("HBK-20261105-001 thanh toan tien banh");
        payload.setGateway("MBBank");
        payload.setAccountNumber("0987654321");
        payload.setTransactionDate("2026-11-05 10:30:00");

        Order order = new Order();
        order.setId("ORD-12345");
        order.setOrderCode("HBK-20261105-001");
        order.setTotal(250000.0);
        order.setPaymentStatus("PENDING");
        order.setOrderStatus("PENDING");
        order.setUserId("USER-1");

        when(paymentTransactionRepository.existsByReferenceCode("FT999888")).thenReturn(false);
        when(orderRepository.findByOrderCode("HBK-20261105-001")).thenReturn(Optional.of(order));

        boolean result = sepayWebhookService.processWebhook(payload);

        assertTrue(result);
        assertEquals("PAID", order.getPaymentStatus());
        assertEquals("PROCESSING", order.getOrderStatus());
        verify(orderRepository).save(order);

        ArgumentCaptor<OrderStatusHistory> historyCaptor = ArgumentCaptor.forClass(OrderStatusHistory.class);
        verify(orderStatusHistoryRepository).save(historyCaptor.capture());
        assertEquals("PENDING", historyCaptor.getValue().getOrderStatus());
        assertEquals("PAID", historyCaptor.getValue().getPaymentStatus());

        verify(paymentTransactionRepository).saveAndFlush(any(PaymentTransaction.class));
        verify(customerProfileRepository, never()).save(any(CustomerProfile.class));
    }

    @Test
    @DisplayName("verifyApiKey: Fail-closed trả về false khi cấu hình webhook API key bị null hoặc blank")
    void verifyApiKey_failClosedWhenNotConfigured() {
        when(sepayConfig.getWebhookApiKey()).thenReturn(null);
        assertFalse(sepayWebhookService.verifyApiKey("secret_key"));

        when(sepayConfig.getWebhookApiKey()).thenReturn("   ");
        assertFalse(sepayWebhookService.verifyApiKey("secret_key"));
    }

    @Test
    @DisplayName("processWebhook: Idempotency - Không xử lý trùng khi referenceCode đã tồn tại")
    void processWebhook_idempotency_duplicateReference() {
        SepayWebhookPayload payload = new SepayWebhookPayload();
        payload.setReferenceCode("FT_ALREADY_PROCESSED");
        payload.setTransferType("in");

        when(paymentTransactionRepository.existsByReferenceCode("FT_ALREADY_PROCESSED")).thenReturn(true);

        boolean result = sepayWebhookService.processWebhook(payload);

        assertTrue(result);
        verify(orderRepository, never()).save(any());
        verify(paymentTransactionRepository, never()).save(any());
    }

    @Test
    @DisplayName("processWebhook: Bỏ qua khi transferType không phải 'in'")
    void processWebhook_ignoreNonInTransfer() {
        SepayWebhookPayload payload = new SepayWebhookPayload();
        payload.setReferenceCode("FT_OUT_123");
        payload.setTransferType("out");

        when(paymentTransactionRepository.existsByReferenceCode("FT_OUT_123")).thenReturn(false);

        boolean result = sepayWebhookService.processWebhook(payload);

        assertFalse(result);
        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("processWebhook: Xử lý an toàn khi số tiền chuyển khoản không đủ (không ném lỗi unhandled)")
    void processWebhook_insufficientAmount() {
        SepayWebhookPayload payload = new SepayWebhookPayload();
        payload.setReferenceCode("FT_SHORT");
        payload.setTransferType("in");
        payload.setTransferAmount(50000.0); // Thiếu tiền
        payload.setContent("HBK-20261105-001");

        Order order = new Order();
        order.setId("ORD-12345");
        order.setOrderCode("HBK-20261105-001");
        order.setTotal(250000.0);
        order.setPaymentStatus("PENDING");
        order.setOrderStatus("PENDING");

        when(paymentTransactionRepository.existsByReferenceCode("FT_SHORT")).thenReturn(false);
        when(orderRepository.findByOrderCode("HBK-20261105-001")).thenReturn(Optional.of(order));

        boolean result = sepayWebhookService.processWebhook(payload);

        assertFalse(result);
        assertEquals("PENDING", order.getPaymentStatus());
        assertNotNull(order.getAdminNote());
        assertTrue(order.getAdminNote().contains("CẢNH BÁO: Thanh toán thiếu"));
        verify(orderRepository).save(order);
        verify(orderStatusHistoryRepository).save(any(OrderStatusHistory.class));
        verify(paymentTransactionRepository).saveAndFlush(any(PaymentTransaction.class));
    }

    @Test
    @DisplayName("processWebhook: Cắm cờ kiểm tra khi đơn hàng đã bị CANCELLED từ trước")
    void processWebhook_orderCancelled_flagForReview() {
        SepayWebhookPayload payload = new SepayWebhookPayload();
        payload.setReferenceCode("FT_CANCELLED_PAY");
        payload.setTransferType("in");
        payload.setTransferAmount(250000.0);
        payload.setContent("HBK-20261105-001");

        Order order = new Order();
        order.setId("ORD-12345");
        order.setOrderCode("HBK-20261105-001");
        order.setTotal(250000.0);
        order.setOrderStatus("CANCELLED");
        order.setPaymentStatus("PENDING");

        when(paymentTransactionRepository.existsByReferenceCode("FT_CANCELLED_PAY")).thenReturn(false);
        when(orderRepository.findByOrderCode("HBK-20261105-001")).thenReturn(Optional.of(order));

        boolean result = sepayWebhookService.processWebhook(payload);

        assertTrue(result);
        assertEquals("CANCELLED", order.getOrderStatus()); // Vẫn giữ CANCELLED, không tự ý chuyển PROCESSING
        assertNotNull(order.getAdminNote());
        assertTrue(order.getAdminNote().contains("CẢNH BÁO: Nhận thanh toán"));
        verify(orderRepository).save(order);
        verify(paymentTransactionRepository).saveAndFlush(any(PaymentTransaction.class));
    }

    @Test
    @DisplayName("processWebhook: Cắm cờ đối soát khi đơn đã PAID nhưng nhận thêm giao dịch khác referenceCode")
    void processWebhook_alreadyPaid_duplicateDifferentReference() {
        SepayWebhookPayload payload = new SepayWebhookPayload();
        payload.setReferenceCode("FT_SECOND_PAY");
        payload.setTransferType("in");
        payload.setTransferAmount(250000.0);
        payload.setContent("HBK-20261105-001");

        Order order = new Order();
        order.setId("ORD-12345");
        order.setOrderCode("HBK-20261105-001");
        order.setTotal(250000.0);
        order.setOrderStatus("PROCESSING");
        order.setPaymentStatus("PAID");

        when(paymentTransactionRepository.existsByReferenceCode("FT_SECOND_PAY")).thenReturn(false);
        when(orderRepository.findByOrderCode("HBK-20261105-001")).thenReturn(Optional.of(order));

        boolean result = sepayWebhookService.processWebhook(payload);

        assertTrue(result);
        assertEquals("PAID", order.getPaymentStatus());
        assertNotNull(order.getAdminNote());
        assertTrue(order.getAdminNote().contains("thanh toán trùng"));

        ArgumentCaptor<OrderStatusHistory> historyCaptor = ArgumentCaptor.forClass(OrderStatusHistory.class);
        verify(orderStatusHistoryRepository).save(historyCaptor.capture());
        assertEquals("DUPLICATE_PAYMENT_RECEIVED", historyCaptor.getValue().getPaymentStatus());
        verify(paymentTransactionRepository).saveAndFlush(any(PaymentTransaction.class));
    }

    @Test
    @DisplayName("processWebhook: Vẫn đánh dấu PAID nhưng cắm cờ cảnh báo khi khách chuyển dư tiền")
    void processWebhook_overpaid_flagsForRefund() {
        SepayWebhookPayload payload = new SepayWebhookPayload();
        payload.setReferenceCode("FT_OVERPAID");
        payload.setTransferType("in");
        payload.setTransferAmount(300000.0);
        payload.setContent("HBK-20261105-001");

        Order order = new Order();
        order.setId("ORD-12345");
        order.setOrderCode("HBK-20261105-001");
        order.setTotal(250000.0);
        order.setOrderStatus("PENDING");
        order.setPaymentStatus("PENDING");

        when(paymentTransactionRepository.existsByReferenceCode("FT_OVERPAID")).thenReturn(false);
        when(orderRepository.findByOrderCode("HBK-20261105-001")).thenReturn(Optional.of(order));

        boolean result = sepayWebhookService.processWebhook(payload);

        assertTrue(result);
        assertEquals("PAID", order.getPaymentStatus());
        assertEquals("PROCESSING", order.getOrderStatus());
        assertNotNull(order.getAdminNote());
        assertTrue(order.getAdminNote().contains("Thanh toán dư 50000"));
        verify(paymentTransactionRepository).saveAndFlush(any(PaymentTransaction.class));
    }

    @Test
    @DisplayName("processWebhook: Ném lỗi khi không tìm thấy đơn hàng tương ứng")
    void processWebhook_orderNotFound() {
        SepayWebhookPayload payload = new SepayWebhookPayload();
        payload.setReferenceCode("FT_NOT_FOUND");
        payload.setTransferType("in");
        payload.setContent("HBK-NONEXISTENT");

        when(paymentTransactionRepository.existsByReferenceCode("FT_NOT_FOUND")).thenReturn(false);
        when(orderRepository.findByOrderCode("HBK-NONEXISTENT")).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> sepayWebhookService.processWebhook(payload));
    }
}
