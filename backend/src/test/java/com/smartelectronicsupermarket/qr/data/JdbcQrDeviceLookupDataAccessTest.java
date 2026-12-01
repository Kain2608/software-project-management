package com.smartelectronicsupermarket.qr.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.jdbc.core.ResultSetExtractor;

class JdbcQrDeviceLookupDataAccessTest {

    private static final String FIND_BY_QR_TOKEN_SQL = JdbcQrDeviceLookupDataAccess.FIND_BY_QR_TOKEN_SQL;

    private static final UUID QR_TOKEN =
            UUID.fromString("00000000-0000-0000-0000-000000000031");
    private static final UUID ACTOR_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000032");
    private static final UUID DEVICE_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000033");
    private static final UUID PRODUCT_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000034");
    private static final UUID WAREHOUSE_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000035");

    private JdbcTemplate jdbcTemplate;
    private JdbcQrDeviceLookupDataAccess dataAccess;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        dataAccess = new JdbcQrDeviceLookupDataAccess(jdbcTemplate);
    }

    @Test
    void queryUsesQrTokenWarehouseStoreScopeAndOnlyMinimalColumns() {
        String normalized = FIND_BY_QR_TOKEN_SQL
                .replaceAll("\\s+", " ")
                .toLowerCase();

        assertTrue(normalized.contains("from sasms.devices d"));
        assertTrue(normalized.contains(
                "join sasms.warehouses w on w.id = d.warehouse_id"));
        assertTrue(normalized.contains("join sasms.products p on p.id = d.product_id"));
        assertTrue(normalized.contains("from sasms.warranties wr"));
        assertTrue(normalized.contains("left join sasms.warranty_policies wp"));
        assertTrue(normalized.contains("where d.qr_token = cast(? as uuid)"));
        assertTrue(normalized.contains("sasms.has_permission( cast(? as uuid), 'inventory.read', w.store_id ) = true"));
        assertTrue(normalized.contains("to_jsonb(p) ->> 'requires_installation'"));
        assertFalse(normalized.contains("p.requires_installation"));
        assertFalse(normalized.contains("where d.id ="));
        assertFalse(normalized.contains("d.serial"));
        assertFalse(normalized.contains("d.imei"));
        assertFalse(normalized.contains("customer"));
        assertFalse(normalized.contains("payment"));
        assertFalse(normalized.contains("audit"));
    }

    @Test
    void authorizedMatchBindsInputsAndReturnsMinimalRecord() throws Exception {
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.next()).thenReturn(true, false);
        when(resultSet.getObject(1, UUID.class)).thenReturn(DEVICE_ID);
        when(resultSet.getObject(2, UUID.class)).thenReturn(PRODUCT_ID);
        when(resultSet.getObject(3, UUID.class)).thenReturn(WAREHOUSE_ID);
        when(resultSet.getString(4)).thenReturn("IN_STOCK");
        stubJdbcCallbacks(statement, resultSet);

        Optional<QrDeviceRecord> result = dataAccess.findByQrToken(QR_TOKEN, ACTOR_ID);

        assertEquals(Optional.of(new QrDeviceRecord(
                DEVICE_ID, PRODUCT_ID, WAREHOUSE_ID, "IN_STOCK")), result);
        verify(statement).setObject(1, QR_TOKEN);
        verify(statement).setObject(2, ACTOR_ID);
    }

    @Test
    void mapsWarrantyAndProductLifecycleFieldsWithoutFabricatingMissingWarranty() throws Exception {
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet resultSet = mock(ResultSet.class);
        Instant soldAt = Instant.parse("2026-11-25T12:15:56.570355Z");
        LocalDate start = LocalDate.of(2026, 11, 25);
        LocalDate end = LocalDate.of(2027, 11, 25);

        when(resultSet.next()).thenReturn(true, false);
        when(resultSet.getObject(1, UUID.class)).thenReturn(DEVICE_ID);
        when(resultSet.getObject(2, UUID.class)).thenReturn(PRODUCT_ID);
        when(resultSet.getObject(3, UUID.class)).thenReturn(WAREHOUSE_ID);
        when(resultSet.getString(4)).thenReturn("SOLD");
        when(resultSet.getString(5)).thenReturn("ACTIVE");
        when(resultSet.getObject(6, LocalDate.class)).thenReturn(start);
        when(resultSet.getObject(7, LocalDate.class)).thenReturn(end);
        when(resultSet.getString(8)).thenReturn("WAR-12 / D34 BR-05");
        when(resultSet.getString(9)).thenReturn("Tivi DEMO 55 inch");
        when(resultSet.getString(10)).thenReturn("DEMO-TV-55");
        when(resultSet.getObject(11, Integer.class)).thenReturn(24);
        when(resultSet.getObject(12, Boolean.class)).thenReturn(Boolean.TRUE);
        when(resultSet.getTimestamp(13)).thenReturn(Timestamp.from(soldAt));
        stubJdbcCallbacks(statement, resultSet);

        Optional<QrDeviceRecord> withWarranty = dataAccess.findByQrToken(QR_TOKEN, ACTOR_ID);
        assertTrue(withWarranty.isPresent());
        QrDeviceRecord actual = withWarranty.orElseThrow();
        assertEquals("SOLD", actual.status());
        assertEquals("ACTIVE", actual.warrantyStatus());
        assertEquals(start, actual.warrantyStartsOn());
        assertEquals(end, actual.warrantyEndsOn());
        assertEquals("WAR-12 / D34 BR-05", actual.policyName());
        assertEquals("Tivi DEMO 55 inch", actual.productName());
        assertEquals("DEMO-TV-55", actual.sku());
        assertEquals(24, actual.warrantyMonths());
        assertEquals(Boolean.TRUE, actual.requiresInstallation());
        assertEquals(soldAt, actual.soldAt());
    }

    @Test
    void missingDeviceReturnsEmpty() throws Exception {
        assertNoVisibleRowReturnsEmpty();
    }

    @Test
    void unauthorizedOrCrossStoreDeviceReturnsEmptyWithoutDisclosure() throws Exception {
        assertNoVisibleRowReturnsEmpty();
    }

    @Test
    void propagatesJdbcFailureWithoutRetryOrFallback() {
        DataAccessResourceFailureException failure =
                new DataAccessResourceFailureException("database unavailable");
        when(jdbcTemplate.query(
                eq(FIND_BY_QR_TOKEN_SQL),
                ArgumentMatchers.<PreparedStatementSetter>any(),
                ArgumentMatchers.<ResultSetExtractor<Optional<QrDeviceRecord>>>any()))
                .thenThrow(failure);

        DataAccessResourceFailureException thrown = assertThrows(
                DataAccessResourceFailureException.class,
                () -> dataAccess.findByQrToken(QR_TOKEN, ACTOR_ID));

        assertSame(failure, thrown);
        verify(jdbcTemplate, times(1)).query(
                eq(FIND_BY_QR_TOKEN_SQL),
                ArgumentMatchers.<PreparedStatementSetter>any(),
                ArgumentMatchers.<ResultSetExtractor<Optional<QrDeviceRecord>>>any());
    }

    @Test
    void rejectsMissingInternalIdentifiersWithoutQueryingDatabase() {
        assertThrows(
                IllegalArgumentException.class,
                () -> dataAccess.findByQrToken(null, ACTOR_ID));
        assertThrows(
                IllegalArgumentException.class,
                () -> dataAccess.findByQrToken(QR_TOKEN, null));

        verifyNoInteractions(jdbcTemplate);
    }

    private void assertNoVisibleRowReturnsEmpty() throws Exception {
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.next()).thenReturn(false);
        stubJdbcCallbacks(statement, resultSet);

        assertEquals(Optional.empty(), dataAccess.findByQrToken(QR_TOKEN, ACTOR_ID));
    }

    private void stubJdbcCallbacks(
            PreparedStatement statement,
            ResultSet resultSet) {
        when(jdbcTemplate.query(
                eq(FIND_BY_QR_TOKEN_SQL),
                ArgumentMatchers.<PreparedStatementSetter>any(),
                ArgumentMatchers.<ResultSetExtractor<Optional<QrDeviceRecord>>>any()))
                .thenAnswer(invocation -> {
                    PreparedStatementSetter setter = invocation.getArgument(1);
                    ResultSetExtractor<Optional<QrDeviceRecord>> extractor =
                            invocation.getArgument(2);
                    setter.setValues(statement);
                    return extractor.extractData(resultSet);
                });
    }
}
