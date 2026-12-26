package com.deepcommerce.apps.integration.connector.document;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RetailDocumentServiceTest {

    @Mock RetailDocumentRepository repository;
    RetailDocumentService service;

    @BeforeEach
    void setUp() {
        service = new RetailDocumentService(repository, new ObjectMapper());
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
        lenient().when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @AfterEach
    void tearDown() {
        TransactionScopeContext.clear();
    }

    @Test
    void issueVerifyDownloadAndVoidLifecycle() {
        Map<String, Object> issued = service.issue(Map.of(
            "orderNo", "ORD-1", "documentType", "AUTHENTICITY_CERTIFICATE",
            "customerId", "CUST-1", "title", "Certificate", "content", Map.of("sku", "RING-001")));
        String documentNo = String.valueOf(issued.get("documentNo"));
        assertTrue(documentNo.startsWith("RDOC-"));
        assertEquals("ISSUED", issued.get("status"));
        assertNotNull(issued.get("contentHash"));
        assertNotNull(issued.get("verifyCode"));

        RetailDocument row = new RetailDocument();
        row.setId(1L);
        row.setDocumentNo(documentNo);
        row.setTenantId("maison-a");
        row.setMaisonId("maison-a");
        row.setDocumentType("AUTHENTICITY_CERTIFICATE");
        row.setOrderNo("ORD-1");
        row.setStatus("ISSUED");
        row.setContentHash(String.valueOf(issued.get("contentHash")));
        row.setVerifyCode(String.valueOf(issued.get("verifyCode")));
        when(repository.findByDocumentNo(documentNo)).thenReturn(Optional.of(row));

        assertTrue(Boolean.TRUE.equals(service.verify(documentNo).get("valid")));
        Map<String, Object> download = service.download(documentNo);
        assertTrue(Boolean.TRUE.equals(download.get("downloadAvailable")));
        assertTrue(String.valueOf(download.get("watermark")).startsWith("CE-maison-a-"));
        assertEquals("VOIDED", service.voidDocument(documentNo, "damaged").get("status"));
        assertFalse(Boolean.TRUE.equals(service.verify(documentNo).get("valid")));
    }

    @Test
    void rejectsInvalidTypeAndCrossTenantDocument() {
        DcException invalid = assertThrows(DcException.class, () -> service.issue(Map.of(
            "orderNo", "ORD-1", "documentType", "NOT_A_TYPE")));
        assertEquals(DcErrorCode.INVALID_REQUEST, invalid.getErrorCode());

        RetailDocument other = new RetailDocument();
        other.setDocumentNo("RDOC-OTHER");
        other.setTenantId("maison-b");
        when(repository.findByDocumentNo("RDOC-OTHER")).thenReturn(Optional.of(other));
        DcException notFound = assertThrows(DcException.class, () -> service.get("RDOC-OTHER"));
        assertEquals(DcErrorCode.NOT_FOUND, notFound.getErrorCode());
    }
}
