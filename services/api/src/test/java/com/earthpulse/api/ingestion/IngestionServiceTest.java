package com.earthpulse.api.ingestion;

import com.earthpulse.api.events.EventCategory;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventRepository;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.events.VeracityTier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@SpringBootTest
@Transactional
class IngestionServiceTest {

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private IngestionSourceStatusRepository statusRepository;

    @Autowired
    private PlatformTransactionManager platformTransactionManager;

    @Autowired
    private javax.sql.DataSource dataSource;

    @Autowired
    private org.springframework.context.ApplicationContext applicationContext;

    private IngestionService ingestionService;
    private IngestionSourceAdapter mockAdapter1;
    private IngestionSourceAdapter mockAdapter2;

    @BeforeEach
    void setUp() {
        mockAdapter1 = mock(IngestionSourceAdapter.class);
        when(mockAdapter1.getSourceId()).thenReturn("mock-feed-1");
        when(mockAdapter1.getSourceName()).thenReturn("Mock Feed 1");
        when(mockAdapter1.isEnabled()).thenReturn(true);

        mockAdapter2 = mock(IngestionSourceAdapter.class);
        when(mockAdapter2.getSourceId()).thenReturn("mock-feed-2");
        when(mockAdapter2.getSourceName()).thenReturn("Mock Feed 2");
        when(mockAdapter2.isEnabled()).thenReturn(true);

        ingestionService = new IngestionService(
                List.of(mockAdapter1, mockAdapter2),
                eventRepository,
                statusRepository
        );
    }

    @Test
    @DisplayName("Long NOAA NWS URN identifiers map to a deterministic primary key within 64 characters")
    void shouldFitLongUrnIdentifiersIntoPrimaryKey() {
        String urn = "urn:oid:2.49.0.1.840.0." + "a".repeat(40) + ".001.1";

        String id = ingestionService.generateStableId("noaa-nws", urn);

        assertThat(id).hasSizeLessThanOrEqualTo(64);
        assertThat(ingestionService.generateStableId("noaa-nws", urn)).isEqualTo(id);
        assertThat(ingestionService.generateStableId("noaa-nws", urn + "x")).isNotEqualTo(id);
    }

    @Test
    @DisplayName("Real NWS alerts with long URN ids persist instead of failing on a fixed-width column")
    void shouldPersistEventsWithLongExternalIds() {
        String urn = "urn:oid:2.49.0.1.840.0." + "b".repeat(40) + ".001.1";
        NormalizedEventRecord record = new NormalizedEventRecord(
                "mock-feed-1",
                urn,
                "Flood Warning for a long NWS area description",
                "Summary",
                EventCategory.WEATHER,
                EventSeverity.HIGH,
                VeracityTier.REPORTED,
                38.9,
                -77.0,
                null,
                Instant.parse("2026-12-09T10:00:00Z"),
                Instant.parse("2026-12-09T10:00:00Z"),
                "NOAA NWS",
                "https://api.weather.gov/alerts/urn"
        );

        when(mockAdapter1.fetchEvents()).thenReturn(List.of(record));

        IngestionService.IngestionResult result = ingestionService.ingestFromAdapter(mockAdapter1);

        assertThat(result.status()).isEqualTo("SUCCESS");
        assertThat(result.newEventsCount()).isEqualTo(1);
        assertThat(result.failedEventsCount()).isZero();
        Optional<EventEntity> stored = eventRepository.findBySourceIdAndExternalId("mock-feed-1", urn);
        assertThat(stored).isPresent();
        assertThat(stored.get().getId()).hasSizeLessThanOrEqualTo(64);
    }

    @Test
    @DisplayName("Idempotent ingestion: repeated processing updates existing record without duplicating")
    void shouldBeIdempotentOnRepeatedIngestion() {
        NormalizedEventRecord record = new NormalizedEventRecord(
                "mock-feed-1",
                "ext-item-101",
                "Initial Title",
                "Initial Summary",
                EventCategory.DISASTER,
                EventSeverity.MEDIUM,
                VeracityTier.REPORTED,
                15.5,
                45.2,
                null,
                Instant.parse("2026-10-31T10:00:00Z"),
                Instant.parse("2026-10-31T10:00:00Z"),
                "Mock Feed 1",
                "https://example.com/item1"
        );

        when(mockAdapter1.fetchEvents()).thenReturn(List.of(record));

        // First run: new event created
        IngestionService.IngestionResult result1 = ingestionService.ingestFromAdapter(mockAdapter1);
        assertThat(result1.status()).isEqualTo("SUCCESS");
        assertThat(result1.newEventsCount()).isEqualTo(1);
        assertThat(result1.updatedEventsCount()).isEqualTo(0);

        Optional<EventEntity> saved = eventRepository.findBySourceIdAndExternalId("mock-feed-1", "ext-item-101");
        assertThat(saved).isPresent();
        assertThat(saved.get().getTitle()).isEqualTo("Initial Title");
        assertThat(saved.get().isSimulatedDemo()).isFalse();

        // Second run with updated summary and severity
        NormalizedEventRecord updatedRecord = new NormalizedEventRecord(
                "mock-feed-1",
                "ext-item-101",
                "Updated Title",
                "Updated Detailed Summary",
                EventCategory.DISASTER,
                EventSeverity.HIGH,
                VeracityTier.REPORTED,
                15.5,
                45.2,
                null,
                Instant.parse("2026-10-31T10:00:00Z"),
                Instant.parse("2026-10-31T10:15:00Z"),
                "Mock Feed 1",
                "https://example.com/item1"
        );
        when(mockAdapter1.fetchEvents()).thenReturn(List.of(updatedRecord));

        IngestionService.IngestionResult result2 = ingestionService.ingestFromAdapter(mockAdapter1);
        assertThat(result2.status()).isEqualTo("SUCCESS");
        assertThat(result2.newEventsCount()).isEqualTo(0);
        assertThat(result2.updatedEventsCount()).isEqualTo(1);

        Optional<EventEntity> updated = eventRepository.findBySourceIdAndExternalId("mock-feed-1", "ext-item-101");
        assertThat(updated).isPresent();
        assertThat(updated.get().getTitle()).isEqualTo("Updated Title");
        assertThat(updated.get().getSummary()).isEqualTo("Updated Detailed Summary");
        assertThat(updated.get().getSeverity()).isEqualTo(EventSeverity.HIGH);
    }

    @Test
    @DisplayName("Isolates source failures: a failing adapter does not prevent other adapters from executing")
    void shouldIsolateFailuresBetweenSources() {
        when(mockAdapter1.fetchEvents()).thenThrow(new IngestionException("Network timeout connecting to upstream"));

        NormalizedEventRecord record = new NormalizedEventRecord(
                "mock-feed-2",
                "ext-item-202",
                "Feed 2 Event",
                "Summary 2",
                EventCategory.WEATHER,
                EventSeverity.CRITICAL,
                VeracityTier.CONFIRMED,
                -20.0,
                55.0,
                null,
                Instant.parse("2026-10-31T11:00:00Z"),
                Instant.parse("2026-10-31T11:00:00Z"),
                "Mock Feed 2",
                "https://example.com/item2"
        );
        when(mockAdapter2.fetchEvents()).thenReturn(List.of(record));

        List<IngestionService.IngestionResult> results = ingestionService.ingestAll();

        assertThat(results).hasSize(2);

        IngestionService.IngestionResult res1 = results.stream()
                .filter(r -> r.sourceId().equals("mock-feed-1")).findFirst().orElseThrow();
        assertThat(res1.status()).isEqualTo("FAILURE");
        assertThat(res1.errorMessage()).contains("Network timeout");

        IngestionService.IngestionResult res2 = results.stream()
                .filter(r -> r.sourceId().equals("mock-feed-2")).findFirst().orElseThrow();
        assertThat(res2.status()).isEqualTo("SUCCESS");
        assertThat(res2.newEventsCount()).isEqualTo(1);

        // Verify status table recorded failure for feed 1 and success for feed 2
        Optional<IngestionSourceStatusEntity> status1 = statusRepository.findBySourceId("mock-feed-1");
        assertThat(status1).isPresent();
        assertThat(status1.get().getLastStatus()).isEqualTo("FAILURE");
        assertThat(status1.get().getLastErrorMessage()).contains("Network timeout");

        Optional<IngestionSourceStatusEntity> status2 = statusRepository.findBySourceId("mock-feed-2");
        assertThat(status2).isPresent();
        assertThat(status2.get().getLastStatus()).isEqualTo("SUCCESS");
        assertThat(status2.get().getEventsIngestedCount()).isGreaterThanOrEqualTo(1);
    }

    @Test
    @DisplayName("Batch persistence avoids per-event N+1 writes and skips unchanged repeat events")
    void shouldBatchPersistAndSkipUnchangedEventsOnRepeatRun() {
        List<NormalizedEventRecord> records = new java.util.ArrayList<>();
        for (int i = 0; i < 120; i++) {
            records.add(new NormalizedEventRecord(
                    "mock-feed-1",
                    "batch-item-" + i,
                    "Batch Event " + i,
                    "Batch summary " + i,
                    EventCategory.DISASTER,
                    EventSeverity.MEDIUM,
                    VeracityTier.CONFIRMED,
                    10.0 + (i * 0.1),
                    20.0 + (i * 0.1),
                    null,
                    Instant.parse("2026-12-10T08:00:00Z"),
                    Instant.parse("2026-12-10T08:05:00Z"),
                    "Mock Feed 1",
                    "https://example.com/batch/" + i
            ));
        }
        // Include one in-feed duplicate that should be deduplicated in memory cleanly
        records.add(records.get(0));

        when(mockAdapter1.fetchEvents()).thenReturn(records);

        IngestionService.IngestionResult first = ingestionService.ingestFromAdapter(mockAdapter1);
        assertThat(first.status()).isEqualTo("SUCCESS");
        assertThat(first.newEventsCount()).isEqualTo(120);
        assertThat(first.updatedEventsCount()).isZero();
        assertThat(first.failedEventsCount()).isZero();

        // Repeat identical payload should skip all 120 unchanged rows instead of issuing 120 updates
        IngestionService.IngestionResult second = ingestionService.ingestFromAdapter(mockAdapter1);
        assertThat(second.status()).isEqualTo("SUCCESS");
        assertThat(second.newEventsCount()).isZero();
        assertThat(second.updatedEventsCount()).isZero();
        assertThat(second.skippedEventsCount()).isEqualTo(120);
    }

    @Test
    @DisplayName("Handles empty feed responses cleanly without corrupting source status")
    void shouldHandleEmptyFeedCleanly() {
        when(mockAdapter1.fetchEvents()).thenReturn(List.of());

        IngestionService.IngestionResult result = ingestionService.ingestFromAdapter(mockAdapter1);

        assertThat(result.status()).isEqualTo("SUCCESS");
        assertThat(result.newEventsCount()).isZero();
        assertThat(result.updatedEventsCount()).isZero();
        assertThat(result.skippedEventsCount()).isZero();
        assertThat(result.failedEventsCount()).isZero();
    }

    @Test
    @DisplayName("Runs adapters concurrently in ingestAll and isolates slow/failing sources")
    void shouldFetchAdaptersInParallelAndIsolateSlowFailure() {
        IngestionProperties fastProps = new IngestionProperties();
        fastProps.setBatchFetchBudgetSeconds(5);

        IngestionSourceAdapter slowFailing = mock(IngestionSourceAdapter.class);
        when(slowFailing.getSourceId()).thenReturn("slow-feed");
        when(slowFailing.getSourceName()).thenReturn("Slow Feed");
        when(slowFailing.isEnabled()).thenReturn(true);
        when(slowFailing.fetchEventsWithTelemetry()).thenAnswer(inv -> {
            Thread.sleep(200);
            throw new IngestionException("Read timed out", null, 1, 1);
        });

        IngestionSourceAdapter healthyFast = mock(IngestionSourceAdapter.class);
        when(healthyFast.getSourceId()).thenReturn("fast-feed");
        when(healthyFast.getSourceName()).thenReturn("Fast Feed");
        when(healthyFast.isEnabled()).thenReturn(true);
        NormalizedEventRecord rec = new NormalizedEventRecord(
                "fast-feed", "fast-1", "Fast Alert", "Fast Summary",
                EventCategory.WEATHER, EventSeverity.LOW, VeracityTier.CONFIRMED,
                28.6, 77.2, null, Instant.parse("2026-12-10T09:00:00Z"),
                Instant.parse("2026-12-10T09:00:00Z"), "Fast Feed", "https://example.com/fast"
        );
        when(healthyFast.fetchEventsWithTelemetry()).thenReturn(
                new IngestionSourceAdapter.FetchBatchResult(List.of(rec), 15L, 0, 0)
        );

        IngestionService parallelService = new IngestionService(
                List.of(slowFailing, healthyFast), eventRepository, statusRepository, fastProps, null
        );
        List<IngestionService.IngestionResult> results = parallelService.ingestAll();

        assertThat(results).hasSize(2);
        IngestionService.IngestionResult fastRes = results.stream()
                .filter(r -> r.sourceId().equals("fast-feed")).findFirst().orElseThrow();
        assertThat(fastRes.status()).isEqualTo("SUCCESS");
        assertThat(fastRes.newEventsCount()).isEqualTo(1);

        IngestionService.IngestionResult slowRes = results.stream()
                .filter(r -> r.sourceId().equals("slow-feed")).findFirst().orElseThrow();
        assertThat(slowRes.status()).isEqualTo("FAILURE");
        assertThat(slowRes.timeoutCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Isolates malformed records within a batch and protects valid records")
    void shouldIsolateMalformedRecordsInBatch() {
        NormalizedEventRecord valid = new NormalizedEventRecord(
                "mock-feed-1", "valid-1", "Valid Event", "Valid Summary",
                EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.CONFIRMED,
                35.0, 139.0, null, Instant.parse("2026-12-10T10:00:00Z"),
                Instant.parse("2026-12-10T10:00:00Z"), "Mock Feed 1", "https://example.com/valid"
        );
        NormalizedEventRecord constraintViolatingRecord = new NormalizedEventRecord(
                "mock-feed-1", "bad-constraint-1", "Constraint Violation Event", "Summary",
                EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.CONFIRMED,
                35.0, 139.0, null, Instant.parse("2026-12-10T10:00:00Z"),
                Instant.parse("2026-12-10T10:00:00Z"), "Mock Feed 1", "https://example.com/bad"
        );

        EventRepository isolatingRepo = mock(EventRepository.class);
        IngestionSourceStatusRepository isolatingStatusRepo = mock(IngestionSourceStatusRepository.class);
        when(isolatingStatusRepo.findBySourceId("mock-feed-1")).thenReturn(Optional.empty());
        when(isolatingStatusRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(isolatingRepo.findBySourceIdAndExternalIdIn(eq("mock-feed-1"), anyCollection())).thenReturn(List.of());
        when(isolatingRepo.findBySourceIdAndExternalId(eq("mock-feed-1"), anyString())).thenReturn(Optional.empty());
        when(isolatingRepo.saveAll(anyCollection())).thenThrow(
                new org.springframework.dao.DataIntegrityViolationException("Simulated batch constraint failure")
        );
        when(isolatingRepo.save(any())).thenAnswer(inv -> {
            EventEntity entity = inv.getArgument(0);
            if ("bad-constraint-1".equals(entity.getExternalId())) {
                throw new org.springframework.dao.DataIntegrityViolationException("Blank sourceName");
            }
            return entity;
        });

        IngestionService isolatedService = new IngestionService(
                List.of(mockAdapter1), isolatingRepo, isolatingStatusRepo
        );
        when(mockAdapter1.fetchEvents()).thenReturn(java.util.Arrays.asList(valid, null, constraintViolatingRecord));

        IngestionService.IngestionResult result = isolatedService.ingestFromAdapter(mockAdapter1);

        assertThat(result.status()).isEqualTo("PARTIAL_SUCCESS");
        assertThat(result.newEventsCount()).isEqualTo(1);
        assertThat(result.failedEventsCount()).isEqualTo(2);
        assertThat(result.errorMessage()).contains("Partial ingestion");
        verify(isolatingRepo).save(argThat(e -> "valid-1".equals(e.getExternalId())));
    }

    @Test
    @DisplayName("Prevents concurrent overlapping execution for the same ingestion source")
    void shouldSkipOverlappingConcurrentExecution() throws Exception {
        java.util.concurrent.CountDownLatch startedLatch = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch releaseLatch = new java.util.concurrent.CountDownLatch(1);

        when(mockAdapter1.fetchEventsWithTelemetry()).thenAnswer(inv -> {
            startedLatch.countDown();
            releaseLatch.await(5, java.util.concurrent.TimeUnit.SECONDS);
            return new IngestionSourceAdapter.FetchBatchResult(List.of(), 10L, 0, 0);
        });

        java.util.concurrent.ExecutorService exec = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            java.util.concurrent.Future<IngestionService.IngestionResult> firstCall =
                    exec.submit(() -> ingestionService.ingestFromAdapter(mockAdapter1));
            assertThat(startedLatch.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

            IngestionService.IngestionResult overlapping = ingestionService.ingestFromAdapter(mockAdapter1);
            assertThat(overlapping.status()).isEqualTo("SKIPPED_OVERLAPPING");

            releaseLatch.countDown();
            assertThat(firstCall.get(5, java.util.concurrent.TimeUnit.SECONDS).status()).isEqualTo("SUCCESS");
        } finally {
            exec.shutdownNow();
        }
    }

    @Test
    @DisplayName("Tracks DB connection write failures and marks batch failed without leaving dirty transaction")
    void shouldHandleDatabaseWriteFailureAndRollbackGracefully() {
        EventRepository failingRepo = mock(EventRepository.class);
        IngestionSourceStatusRepository mockStatusRepo = mock(IngestionSourceStatusRepository.class);
        org.springframework.transaction.PlatformTransactionManager mockTxMgr =
                mock(org.springframework.transaction.PlatformTransactionManager.class);
        org.springframework.transaction.TransactionStatus mockTxStatus =
                mock(org.springframework.transaction.TransactionStatus.class);
        when(mockTxMgr.getTransaction(any())).thenReturn(mockTxStatus);

        when(mockStatusRepo.findBySourceId("mock-feed-1")).thenReturn(Optional.empty());
        when(mockStatusRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(failingRepo.findBySourceIdAndExternalIdIn(eq("mock-feed-1"), anyCollection()))
                .thenReturn(List.of());
        when(failingRepo.saveAll(anyCollection())).thenThrow(
                new org.springframework.dao.DataAccessResourceFailureException("Connection terminated unexpectedly")
        );

        NormalizedEventRecord rec = new NormalizedEventRecord(
                "mock-feed-1", "db-fail-1", "DB Fail Event", "Summary",
                EventCategory.WEATHER, EventSeverity.HIGH, VeracityTier.CONFIRMED,
                19.0, 72.8, null, Instant.parse("2026-12-10T11:00:00Z"),
                Instant.parse("2026-12-10T11:00:00Z"), "Mock Feed 1", "https://example.com/dbfail"
        );
        when(mockAdapter1.fetchEvents()).thenReturn(List.of(rec));

        IngestionService txService = new IngestionService(
                List.of(mockAdapter1), failingRepo, mockStatusRepo, new IngestionProperties(), mockTxMgr
        );
        IngestionService.IngestionResult res = txService.ingestFromAdapter(mockAdapter1);

        assertThat(res.status()).isEqualTo("FAILURE");
        assertThat(res.dbConnectionFailures()).isGreaterThanOrEqualTo(1);
        verify(mockTxMgr, atLeastOnce()).rollback(mockTxStatus);
    }

    @Test
    @DisplayName("Priority 1: Classifies schema, timeout, rollback, connection and constraint exceptions strictly")
    void shouldAbortOnNonRowExceptionsAndAbortMidFallbackOnConnectionDrop() {
        List<RuntimeException> mustAbortExceptions = List.of(
                new org.springframework.dao.QueryTimeoutException("canceling statement"),
                new org.springframework.transaction.CannotCreateTransactionException("Cannot open tx"),
                new org.springframework.transaction.TransactionTimedOutException("Tx timed out"),
                new org.springframework.jdbc.BadSqlGrammarException("test", "SELECT 1", new java.sql.SQLException("bad sql", "42703")),
                new org.springframework.dao.CannotAcquireLockException("deadlock", new java.sql.SQLTransactionRollbackException("deadlock", "40P01"))
        );

        for (RuntimeException abortEx : mustAbortExceptions) {
            EventRepository abortRepo = mock(EventRepository.class);
            IngestionSourceStatusRepository abortStatusRepo = mock(IngestionSourceStatusRepository.class);
            when(abortStatusRepo.findBySourceId("mock-feed-1")).thenReturn(Optional.empty());
            when(abortStatusRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
            when(abortRepo.findBySourceIdAndExternalIdIn(eq("mock-feed-1"), anyCollection())).thenReturn(List.of());
            when(abortRepo.saveAll(anyCollection())).thenThrow(abortEx);

            NormalizedEventRecord rec = new NormalizedEventRecord(
                    "mock-feed-1", "abort-item-1", "Event", "Summary",
                    EventCategory.DISASTER, EventSeverity.HIGH, VeracityTier.CONFIRMED,
                    10.0, 20.0, null, Instant.parse("2026-12-10T10:00:00Z"),
                    Instant.parse("2026-12-10T10:00:00Z"), "Mock Feed 1", "https://example.com/abort"
            );
            when(mockAdapter1.fetchEvents()).thenReturn(List.of(rec));

            IngestionService svc = new IngestionService(List.of(mockAdapter1), abortRepo, abortStatusRepo);
            IngestionService.IngestionResult res = svc.ingestFromAdapter(mockAdapter1);

            assertThat(res.status()).isEqualTo("FAILURE");
            verify(abortRepo, never()).save(any());
        }

        // Mid-fallback DB connection drop must immediately abort remaining records
        EventRepository midDropRepo = mock(EventRepository.class);
        IngestionSourceStatusRepository midDropStatusRepo = mock(IngestionSourceStatusRepository.class);
        when(midDropStatusRepo.findBySourceId("mock-feed-1")).thenReturn(Optional.empty());
        when(midDropStatusRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(midDropRepo.findBySourceIdAndExternalIdIn(eq("mock-feed-1"), anyCollection())).thenReturn(List.of());
        when(midDropRepo.findBySourceIdAndExternalId(eq("mock-feed-1"), anyString())).thenReturn(Optional.empty());
        when(midDropRepo.saveAll(anyCollection())).thenThrow(
                new org.springframework.dao.DataIntegrityViolationException("Row 2 constraint violation")
        );
        when(midDropRepo.save(any())).thenAnswer(inv -> {
            EventEntity e = inv.getArgument(0);
            if ("item-2".equals(e.getExternalId())) {
                throw new org.springframework.dao.DataAccessResourceFailureException("Socket closed mid-fallback");
            }
            return e;
        });

        NormalizedEventRecord r1 = new NormalizedEventRecord(
                "mock-feed-1", "item-1", "E1", "S1", EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.CONFIRMED,
                1.0, 2.0, null, Instant.parse("2026-12-10T10:00:00Z"), Instant.parse("2026-12-10T10:00:00Z"), "Mock Feed 1", "https://example.com/1");
        NormalizedEventRecord r2 = new NormalizedEventRecord(
                "mock-feed-1", "item-2", "E2", "S2", EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.CONFIRMED,
                1.0, 2.0, null, Instant.parse("2026-12-10T10:00:00Z"), Instant.parse("2026-12-10T10:00:00Z"), "Mock Feed 1", "https://example.com/2");
        NormalizedEventRecord r3 = new NormalizedEventRecord(
                "mock-feed-1", "item-3", "E3", "S3", EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.CONFIRMED,
                1.0, 2.0, null, Instant.parse("2026-12-10T10:00:00Z"), Instant.parse("2026-12-10T10:00:00Z"), "Mock Feed 1", "https://example.com/3");
        when(mockAdapter1.fetchEvents()).thenReturn(List.of(r1, r2, r3));

        IngestionService midDropSvc = new IngestionService(List.of(mockAdapter1), midDropRepo, midDropStatusRepo);
        IngestionService.IngestionResult midRes = midDropSvc.ingestFromAdapter(mockAdapter1);

        assertThat(midRes.status()).isEqualTo("FAILURE");
        assertThat(midRes.dbConnectionFailures()).isGreaterThanOrEqualTo(1);
        verify(midDropRepo, never()).save(argThat(e -> "item-3".equals(e.getExternalId())));
    }

    @Test
    @DisplayName("Priority 2: Reports FAILURE and preserves previous lastSuccessAt when all fetched records fail")
    void shouldReportFailureAndPreserveLastSuccessAtWhenAllRecordsFail() {
        NormalizedEventRecord okRec = new NormalizedEventRecord(
                "mock-feed-1", "ok-first", "OK Event", "Summary",
                EventCategory.WEATHER, EventSeverity.MEDIUM, VeracityTier.REPORTED,
                25.0, 75.0, null, Instant.parse("2026-12-10T09:00:00Z"),
                Instant.parse("2026-12-10T09:00:00Z"), "Mock Feed 1", "https://example.com/ok"
        );
        when(mockAdapter1.fetchEvents()).thenReturn(List.of(okRec));

        IngestionService.IngestionResult okResult = ingestionService.ingestFromAdapter(mockAdapter1);
        assertThat(okResult.status()).isEqualTo("SUCCESS");
        Instant originalSuccessAt = statusRepository.findBySourceId("mock-feed-1")
                .orElseThrow().getLastSuccessAt();
        assertThat(originalSuccessAt).isNotNull();

        // Second run: every fetched record has null/invalid key -> 0 persisted/skipped, 2 failed -> FAILURE
        when(mockAdapter1.fetchEvents()).thenReturn(java.util.Arrays.asList((NormalizedEventRecord) null, null));
        IngestionService.IngestionResult failResult = ingestionService.ingestFromAdapter(mockAdapter1);

        assertThat(failResult.status()).isEqualTo("FAILURE");
        assertThat(failResult.failedEventsCount()).isEqualTo(2);
        assertThat(failResult.errorMessage()).contains("All 2 fetched record(s) failed");

        IngestionSourceStatusEntity persistedStatus = statusRepository.findBySourceId("mock-feed-1").orElseThrow();
        assertThat(persistedStatus.getLastStatus()).isEqualTo("FAILURE");
        assertThat(persistedStatus.getLastSuccessAt()).isEqualTo(originalSuccessAt);
        assertThat(persistedStatus.getConsecutiveFailures()).isEqualTo(1);
        assertThat(persistedStatus.getLastErrorMessage()).isNotBlank();
    }

    @Test
    @DisplayName("Priority 3: Prevents punctuation collisions in generateStableId and enforces freshness/field semantics")
    void shouldPreventPunctuationIdCollisionsAndRejectStaleOverwrites() {
        String colonId = ingestionService.generateStableId("usgs-earthquakes", "eq:1");
        String slashId = ingestionService.generateStableId("usgs-earthquakes", "eq/1");
        String dashId = ingestionService.generateStableId("usgs-earthquakes", "eq-1");

        assertThat(colonId).hasSizeLessThanOrEqualTo(64);
        assertThat(slashId).hasSizeLessThanOrEqualTo(64);
        assertThat(dashId).hasSizeLessThanOrEqualTo(64);
        assertThat(colonId).isEqualTo(ingestionService.generateStableId("usgs-earthquakes", "eq:1"));
        assertThat(Set.of(colonId, slashId, dashId)).hasSize(3);

        // In-batch out-of-order duplicates: newer snapshot must win over older even if older comes later in list
        NormalizedEventRecord newerInBatch = new NormalizedEventRecord(
                "mock-feed-1", "fresh-1", "Newer Headline", "Newer Summary",
                EventCategory.DISASTER, EventSeverity.HIGH, VeracityTier.CONFIRMED,
                12.5, 45.5, 1200.0, Instant.parse("2026-12-10T12:00:00Z"),
                Instant.parse("2026-12-10T12:10:00Z"), "Mock Feed 1", "https://example.com/fresh"
        );
        NormalizedEventRecord olderTrailingInBatch = new NormalizedEventRecord(
                "mock-feed-1", "fresh-1", "Older Stale Headline", "Stale Summary",
                EventCategory.WEATHER, EventSeverity.LOW, VeracityTier.REPORTED,
                12.0, 45.0, null, Instant.parse("2026-12-10T12:00:00Z"),
                Instant.parse("2026-12-10T11:30:00Z"), "Mock Feed 1", "https://example.com/stale"
        );
        when(mockAdapter1.fetchEvents()).thenReturn(List.of(newerInBatch, olderTrailingInBatch));

        IngestionService.IngestionResult first = ingestionService.ingestFromAdapter(mockAdapter1);
        assertThat(first.newEventsCount()).isEqualTo(1);
        EventEntity stored = eventRepository.findBySourceIdAndExternalId("mock-feed-1", "fresh-1").orElseThrow();
        assertThat(stored.getTitle()).isEqualTo("Newer Headline");
        assertThat(stored.getAltitudeMeters()).isEqualTo(1200.0);

        // Subsequent run with strictly older snapshot must be skipped (not overwrite DB!)
        when(mockAdapter1.fetchEvents()).thenReturn(List.of(olderTrailingInBatch));
        IngestionService.IngestionResult staleRun = ingestionService.ingestFromAdapter(mockAdapter1);
        assertThat(staleRun.updatedEventsCount()).isZero();
        assertThat(staleRun.skippedEventsCount()).isEqualTo(1);
        assertThat(eventRepository.findBySourceIdAndExternalId("mock-feed-1", "fresh-1").orElseThrow().getTitle())
                .isEqualTo("Newer Headline");

        // Newer snapshot with null altitudeMeters and lower veracity must preserve altitude & CONFIRMED veracity,
        // while updating title, category and eventTime cleanly
        NormalizedEventRecord partialUpdate = new NormalizedEventRecord(
                "mock-feed-1", "fresh-1", "Reclassified Confirmed Event", "Updated Summary",
                EventCategory.TRANSPORT, EventSeverity.CRITICAL, VeracityTier.REPORTED,
                12.6, 45.6, null, Instant.parse("2026-12-10T12:05:00Z"),
                Instant.parse("2026-12-10T12:30:00Z"), "Mock Feed 1", "https://example.com/updated"
        );
        when(mockAdapter1.fetchEvents()).thenReturn(List.of(partialUpdate));
        IngestionService.IngestionResult updateRun = ingestionService.ingestFromAdapter(mockAdapter1);
        assertThat(updateRun.updatedEventsCount()).isEqualTo(1);

        EventEntity refreshed = eventRepository.findBySourceIdAndExternalId("mock-feed-1", "fresh-1").orElseThrow();
        assertThat(refreshed.getTitle()).isEqualTo("Reclassified Confirmed Event");
        assertThat(refreshed.getCategory()).isEqualTo(EventCategory.TRANSPORT);
        assertThat(refreshed.getEventTime()).isEqualTo(Instant.parse("2026-12-10T12:05:00Z"));
        assertThat(refreshed.getVeracity()).isEqualTo(VeracityTier.CONFIRMED);
        assertThat(refreshed.getAltitudeMeters()).isEqualTo(1200.0);
    }

    @Test
    @DisplayName("Priority 4 & 5: Spring wires PlatformTransactionManager and PostgreSQL advisory lock skips cross-process overlap")
    void shouldWireTransactionManagerAndHonorPostgresAdvisoryLock() throws Exception {
        IngestionService wiredBean = applicationContext.getBean(IngestionService.class);
        assertThat(wiredBean).isNotNull();
        assertThat(platformTransactionManager).isNotNull();

        IngestionSourceAdapter lockAdapter = mock(IngestionSourceAdapter.class);
        when(lockAdapter.getSourceId()).thenReturn("advisory-lock-feed");
        when(lockAdapter.getSourceName()).thenReturn("Advisory Lock Feed");
        when(lockAdapter.isEnabled()).thenReturn(true);
        when(lockAdapter.fetchEventsWithTelemetry()).thenReturn(
                new IngestionSourceAdapter.FetchBatchResult(List.of(), 5L, 0, 0)
        );

        IngestionService lockAwareService = new IngestionService(
                List.of(lockAdapter), eventRepository, statusRepository,
                new IngestionProperties(), platformTransactionManager, dataSource, null
        );

        try (java.sql.Connection holderConn = dataSource.getConnection();
             java.sql.PreparedStatement lockStmt = holderConn.prepareStatement(
                     "SELECT pg_try_advisory_lock(hashtext('earthpulse:ingestion:advisory-lock-feed'))"
             );
             java.sql.PreparedStatement unlockStmt = holderConn.prepareStatement(
                     "SELECT pg_advisory_unlock(hashtext('earthpulse:ingestion:advisory-lock-feed'))"
             )) {
            try (java.sql.ResultSet rs = lockStmt.executeQuery()) {
                assertThat(rs.next() && rs.getBoolean(1)).isTrue();
            }
            try {
                IngestionService.IngestionResult skipped = lockAwareService.ingestFromAdapter(lockAdapter);
                assertThat(skipped.status()).isEqualTo("SKIPPED_OVERLAPPING");
            } finally {
                unlockStmt.execute();
            }
        }
    }

    @Test
    @DisplayName("Priority 6: Preserves committed counts from earlier chunks when a later chunk aborts")
    void shouldPreserveCommittedCountsWhenLaterChunkAborts() {
        EventRepository chunkFailRepo = mock(EventRepository.class);
        IngestionSourceStatusRepository mockStatusRepo = mock(IngestionSourceStatusRepository.class);
        org.springframework.transaction.PlatformTransactionManager mockTxMgr =
                mock(org.springframework.transaction.PlatformTransactionManager.class);
        org.springframework.transaction.TransactionStatus mockTxStatus =
                mock(org.springframework.transaction.TransactionStatus.class);
        when(mockTxMgr.getTransaction(any())).thenReturn(mockTxStatus);

        when(mockStatusRepo.findBySourceId("mock-feed-1")).thenReturn(Optional.empty());
        when(mockStatusRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(chunkFailRepo.findBySourceIdAndExternalIdIn(eq("mock-feed-1"), anyCollection())).thenReturn(List.of());

        java.util.concurrent.atomic.AtomicInteger chunkCalls = new java.util.concurrent.atomic.AtomicInteger(0);
        when(chunkFailRepo.saveAll(anyCollection())).thenAnswer(inv -> {
            if (chunkCalls.incrementAndGet() == 2) {
                throw new org.springframework.dao.DataAccessResourceFailureException("Lost connection on chunk 2");
            }
            return inv.getArgument(0);
        });

        List<NormalizedEventRecord> sixtyEvents = new java.util.ArrayList<>();
        for (int i = 0; i < 60; i++) {
            sixtyEvents.add(new NormalizedEventRecord(
                    "mock-feed-1", "chunk-item-" + i, "Event " + i, "Summary",
                    EventCategory.DISASTER, EventSeverity.MEDIUM, VeracityTier.CONFIRMED,
                    10.0, 20.0, null, Instant.parse("2026-12-10T10:00:00Z"),
                    Instant.parse("2026-12-10T10:00:00Z"), "Mock Feed 1", "https://example.com/" + i
            ));
        }
        when(mockAdapter1.fetchEvents()).thenReturn(sixtyEvents);

        IngestionService svc = new IngestionService(
                List.of(mockAdapter1), chunkFailRepo, mockStatusRepo, new IngestionProperties(), mockTxMgr
        );
        IngestionService.IngestionResult res = svc.ingestFromAdapter(mockAdapter1);

        assertThat(res.status()).isEqualTo("FAILURE");
        assertThat(res.newEventsCount()).isEqualTo(50);
        assertThat(res.dbConnectionFailures()).isGreaterThanOrEqualTo(1);
    }

    @Test
    @DisplayName("Round 3 Priority 1: Advisory lock evicts Hikari or aborts non-Hikari connection on unlock failure without masking original error")
    void shouldEvictOrAbortConnectionOnAdvisoryUnlockFailureAndPreserveOriginalException() throws Exception {
        // 1. Successful acquire + unlock closes connection cleanly without eviction
        javax.sql.DataSource hikariDs = mock(com.zaxxer.hikari.HikariDataSource.class);
        java.sql.Connection cleanConn = mock(java.sql.Connection.class);
        java.sql.DatabaseMetaData meta = mock(java.sql.DatabaseMetaData.class);
        java.sql.PreparedStatement lockPs = mock(java.sql.PreparedStatement.class);
        java.sql.PreparedStatement unlockPs = mock(java.sql.PreparedStatement.class);
        java.sql.ResultSet lockRs = mock(java.sql.ResultSet.class);

        when(hikariDs.getConnection()).thenReturn(cleanConn);
        when(cleanConn.getMetaData()).thenReturn(meta);
        when(meta.getDatabaseProductName()).thenReturn("PostgreSQL");
        when(cleanConn.prepareStatement(contains("pg_try_advisory_lock"))).thenReturn(lockPs);
        when(cleanConn.prepareStatement(contains("pg_advisory_unlock"))).thenReturn(unlockPs);
        when(lockPs.executeQuery()).thenReturn(lockRs);
        when(lockRs.next()).thenReturn(true);
        when(lockRs.getBoolean(1)).thenReturn(true);

        EventRepository repoOk = mock(EventRepository.class);
        IngestionSourceStatusRepository statusRepoOk = mock(IngestionSourceStatusRepository.class);
        when(statusRepoOk.findBySourceId("mock-feed-1")).thenReturn(Optional.empty());
        when(statusRepoOk.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(mockAdapter1.fetchEvents()).thenReturn(List.of());

        IngestionService hikariSvc = new IngestionService(
                List.of(mockAdapter1), repoOk, statusRepoOk, new IngestionProperties(), null, hikariDs, null
        );
        assertThat(hikariSvc.ingestFromAdapter(mockAdapter1).status()).isEqualTo("SUCCESS");
        verify(unlockPs).execute();
        verify(cleanConn).close();
        verify((com.zaxxer.hikari.HikariDataSource) hikariDs, never()).evictConnection(any());

        // 2. Unlock failure with HikariDataSource evicts connection and does not mask original persistence failure
        com.zaxxer.hikari.HikariDataSource failingHikari = mock(com.zaxxer.hikari.HikariDataSource.class);
        java.sql.Connection dirtyHikariConn = mock(java.sql.Connection.class);
        java.sql.PreparedStatement hLockPs = mock(java.sql.PreparedStatement.class);
        java.sql.PreparedStatement hUnlockPs = mock(java.sql.PreparedStatement.class);
        java.sql.ResultSet hLockRs = mock(java.sql.ResultSet.class);

        when(failingHikari.getConnection()).thenReturn(dirtyHikariConn);
        when(dirtyHikariConn.getMetaData()).thenReturn(meta);
        when(dirtyHikariConn.prepareStatement(contains("pg_try_advisory_lock"))).thenReturn(hLockPs);
        when(dirtyHikariConn.prepareStatement(contains("pg_advisory_unlock"))).thenReturn(hUnlockPs);
        when(hLockPs.executeQuery()).thenReturn(hLockRs);
        when(hLockRs.next()).thenReturn(true);
        when(hLockRs.getBoolean(1)).thenReturn(true);
        when(hUnlockPs.execute()).thenThrow(new java.sql.SQLException("Unlock timed out", "57014"));

        EventRepository failingPersistenceRepo = mock(EventRepository.class);
        when(failingPersistenceRepo.findBySourceIdAndExternalIdIn(eq("mock-feed-1"), anyCollection()))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("Primary query failed"));
        NormalizedEventRecord oneRec = new NormalizedEventRecord(
                "mock-feed-1", "orig-err-1", "Original Fail", "Summary",
                EventCategory.DISASTER, EventSeverity.HIGH, VeracityTier.CONFIRMED,
                10.0, 20.0, null, Instant.parse("2026-12-10T10:00:00Z"),
                Instant.parse("2026-12-10T10:00:00Z"), "Mock Feed 1", "https://example.com/orig"
        );
        when(mockAdapter1.fetchEvents()).thenReturn(List.of(oneRec));

        IngestionService evictSvc = new IngestionService(
                List.of(mockAdapter1), failingPersistenceRepo, statusRepoOk, new IngestionProperties(), null, failingHikari, null
        );
        IngestionService.IngestionResult maskedCheck = evictSvc.ingestFromAdapter(mockAdapter1);

        assertThat(maskedCheck.status()).isEqualTo("FAILURE");
        assertThat(maskedCheck.errorMessage()).contains("Primary query failed");
        verify(failingHikari).evictConnection(dirtyHikariConn);
        verify(dirtyHikariConn, never()).close();

        // 3. Unlock failure with non-Hikari DataSource calls Connection.abort() cleanly
        javax.sql.DataSource plainDs = mock(javax.sql.DataSource.class);
        java.sql.Connection dirtyPlainConn = mock(java.sql.Connection.class);
        java.sql.PreparedStatement pLockPs = mock(java.sql.PreparedStatement.class);
        java.sql.PreparedStatement pUnlockPs = mock(java.sql.PreparedStatement.class);
        java.sql.ResultSet pLockRs = mock(java.sql.ResultSet.class);

        when(plainDs.getConnection()).thenReturn(dirtyPlainConn);
        when(dirtyPlainConn.getMetaData()).thenReturn(meta);
        when(dirtyPlainConn.prepareStatement(contains("pg_try_advisory_lock"))).thenReturn(pLockPs);
        when(dirtyPlainConn.prepareStatement(contains("pg_advisory_unlock"))).thenReturn(pUnlockPs);
        when(pLockPs.executeQuery()).thenReturn(pLockRs);
        when(pLockRs.next()).thenReturn(true);
        when(pLockRs.getBoolean(1)).thenReturn(true);
        when(pUnlockPs.execute()).thenThrow(new java.sql.SQLException("Unlock failed"));

        IngestionService abortSvc = new IngestionService(
                List.of(mockAdapter1), repoOk, statusRepoOk, new IngestionProperties(), null, plainDs, null
        );
        when(mockAdapter1.fetchEvents()).thenReturn(List.of());
        assertThat(abortSvc.ingestFromAdapter(mockAdapter1).status()).isEqualTo("SUCCESS");
        verify(dirtyPlainConn).abort(any());
        verify(dirtyPlainConn, never()).close();
    }

    @Test
    @DisplayName("Round 3 Priority 2: Concurrent different-source triggers do not starve a bounded pool of size 3")
    void shouldAvoidPoolStarvationAcrossConcurrentDifferentSourceTriggersWithPoolSize3() throws Exception {
        java.util.concurrent.Semaphore boundedPool3 = new java.util.concurrent.Semaphore(3);
        java.util.concurrent.atomic.AtomicInteger peakActiveConnections = new java.util.concurrent.atomic.AtomicInteger(0);
        java.util.concurrent.atomic.AtomicInteger activeConnections = new java.util.concurrent.atomic.AtomicInteger(0);

        javax.sql.DataSource pool3Proxy = (javax.sql.DataSource) java.lang.reflect.Proxy.newProxyInstance(
                javax.sql.DataSource.class.getClassLoader(),
                new Class<?>[]{javax.sql.DataSource.class},
                (proxy, method, args) -> {
                    if ("getConnection".equals(method.getName())) {
                        if (!boundedPool3.tryAcquire(500, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                            throw new java.sql.SQLTransientConnectionException("Pool of size 3 exhausted!");
                        }
                        int cur = activeConnections.incrementAndGet();
                        peakActiveConnections.accumulateAndGet(cur, Math::max);
                        java.sql.Connection realConn = (java.sql.Connection) method.invoke(dataSource, args);
                        return java.lang.reflect.Proxy.newProxyInstance(
                                java.sql.Connection.class.getClassLoader(),
                                new Class<?>[]{java.sql.Connection.class},
                                (cProxy, cMethod, cArgs) -> {
                                    try {
                                        return cMethod.invoke(realConn, cArgs);
                                    } finally {
                                        if ("close".equals(cMethod.getName()) || "abort".equals(cMethod.getName())) {
                                            activeConnections.decrementAndGet();
                                            boundedPool3.release();
                                        }
                                    }
                                }
                        );
                    }
                    return method.invoke(dataSource, args);
                }
        );

        org.springframework.transaction.PlatformTransactionManager boundedTxMgr =
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(pool3Proxy);
        EventRepository slowMockRepo = mock(EventRepository.class);
        IngestionSourceStatusRepository mockStatusRepo = mock(IngestionSourceStatusRepository.class);
        when(mockStatusRepo.findBySourceId(anyString())).thenReturn(Optional.empty());
        when(mockStatusRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(slowMockRepo.findBySourceIdAndExternalIdIn(anyString(), anyCollection())).thenReturn(List.of());
        when(slowMockRepo.saveAll(anyCollection())).thenAnswer(inv -> {
            // Simulate holding REQUIRES_NEW chunk connection inside tx while bounded to pool3Proxy
            Thread.sleep(60);
            return inv.getArgument(0);
        });

        NormalizedEventRecord rec1 = new NormalizedEventRecord(
                "mock-feed-1", "pool-1", "Pool Event 1", "Summary",
                EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.CONFIRMED,
                10.0, 20.0, null, Instant.parse("2026-12-10T10:00:00Z"),
                Instant.parse("2026-12-10T10:00:00Z"), "Mock Feed 1", "https://example.com/p1"
        );
        NormalizedEventRecord rec2 = new NormalizedEventRecord(
                "mock-feed-2", "pool-2", "Pool Event 2", "Summary",
                EventCategory.WEATHER, EventSeverity.LOW, VeracityTier.CONFIRMED,
                11.0, 21.0, null, Instant.parse("2026-12-10T10:00:00Z"),
                Instant.parse("2026-12-10T10:00:00Z"), "Mock Feed 2", "https://example.com/p2"
        );
        when(mockAdapter1.fetchEvents()).thenReturn(List.of(rec1));
        when(mockAdapter2.fetchEvents()).thenReturn(List.of(rec2));

        IngestionService boundedService = new IngestionService(
                List.of(mockAdapter1, mockAdapter2),
                slowMockRepo,
                mockStatusRepo,
                new IngestionProperties(),
                boundedTxMgr,
                pool3Proxy,
                null
        );

        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(3);
        try {
            java.util.concurrent.Future<IngestionService.IngestionResult> f1 =
                    pool.submit(() -> boundedService.ingestFromAdapter(mockAdapter1));
            java.util.concurrent.Future<IngestionService.IngestionResult> f2 =
                    pool.submit(() -> boundedService.ingestFromAdapter(mockAdapter2));
            java.util.concurrent.Future<IngestionService.IngestionResult> sameSourceDup =
                    pool.submit(() -> {
                        Thread.sleep(20);
                        return boundedService.ingestFromAdapter(mockAdapter1);
                    });

            IngestionService.IngestionResult r1 = f1.get(5, java.util.concurrent.TimeUnit.SECONDS);
            IngestionService.IngestionResult r2 = f2.get(5, java.util.concurrent.TimeUnit.SECONDS);
            IngestionService.IngestionResult rSame = sameSourceDup.get(5, java.util.concurrent.TimeUnit.SECONDS);

            assertThat(List.of(r1.status(), r2.status())).containsOnly("SUCCESS");
            assertThat(peakActiveConnections.get()).isLessThanOrEqualTo(2);
            assertThat(rSame.status()).isIn("SKIPPED_OVERLAPPING", "SUCCESS");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Round 3 Priority 3: Timestamp freshness covers null/non-null publishedAt, equal, contradictory, and untimestamped cases")
    void shouldHandleAllTimestampFreshnessAndDeduplicationPrecedenceCases() {
        Instant t10 = Instant.parse("2026-12-10T10:00:00Z");
        Instant t11 = Instant.parse("2026-12-10T11:00:00Z");
        Instant t12 = Instant.parse("2026-12-10T12:00:00Z");

        // pickFresherRecord cases (NormalizedEventRecord requires non-null eventTime; publishedAt may be null)
        NormalizedEventRecord timed = new NormalizedEventRecord(
                "s", "id", "Timed", "S", EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.REPORTED,
                1.0, 2.0, null, t10, t11, "Src", "https://example.com"
        );
        NormalizedEventRecord eventTimeOnlyOlder = new NormalizedEventRecord(
                "s", "id", "EventOnlyOlder", "S", EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.REPORTED,
                1.0, 2.0, null, t10, null, "Src", "https://example.com"
        );
        NormalizedEventRecord eventTimeOnlyEqual = new NormalizedEventRecord(
                "s", "id", "EventOnlyEqual", "S", EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.REPORTED,
                1.0, 2.0, null, t11, null, "Src", "https://example.com"
        );
        NormalizedEventRecord eventTimeOnlyNewer = new NormalizedEventRecord(
                "s", "id", "EventOnlyNewer", "S", EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.REPORTED,
                1.0, 2.0, null, t12, null, "Src", "https://example.com"
        );
        NormalizedEventRecord equalPublishedLaterInList = new NormalizedEventRecord(
                "s", "id", "EqualPubSecond", "S", EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.REPORTED,
                1.0, 2.0, null, t10, t11, "Src", "https://example.com"
        );
        NormalizedEventRecord contradictoryNewerPubEarlierEvent = new NormalizedEventRecord(
                "s", "id", "NewerPubEarlierEvent", "S", EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.REPORTED,
                1.0, 2.0, null, t10, t12, "Src", "https://example.com"
        );

        assertThat(ingestionService.pickFresherRecord(timed, eventTimeOnlyOlder)).isSameAs(timed);
        assertThat(ingestionService.pickFresherRecord(eventTimeOnlyOlder, timed)).isSameAs(timed);
        assertThat(ingestionService.pickFresherRecord(timed, eventTimeOnlyEqual)).isSameAs(timed);
        assertThat(ingestionService.pickFresherRecord(eventTimeOnlyEqual, timed)).isSameAs(timed);
        assertThat(ingestionService.pickFresherRecord(timed, eventTimeOnlyNewer)).isSameAs(eventTimeOnlyNewer);
        assertThat(ingestionService.pickFresherRecord(timed, equalPublishedLaterInList)).isSameAs(equalPublishedLaterInList);
        assertThat(ingestionService.pickFresherRecord(timed, contradictoryNewerPubEarlierEvent))
                .isSameAs(contradictoryNewerPubEarlierEvent);

        // isStaleUpdate matrix
        EventEntity existingPub11 = new EventEntity(
                "s-id", "T", "S", EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.REPORTED,
                1.0, 2.0, null, t10, t11, t11, "Src", "https://example.com", false
        );
        EventEntity existingUntimed = new EventEntity(
                "s-id", "T", "S", EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.REPORTED,
                1.0, 2.0, null, null, null, t11, "Src", "https://example.com", false
        );
        assertThat(ingestionService.isStaleUpdate(existingPub11, eventTimeOnlyOlder)).isTrue();
        assertThat(ingestionService.isStaleUpdate(existingPub11, eventTimeOnlyNewer)).isFalse();
        assertThat(ingestionService.isStaleUpdate(existingPub11, eventTimeOnlyEqual)).isFalse();
        assertThat(ingestionService.isStaleUpdate(existingPub11, equalPublishedLaterInList)).isFalse();
        assertThat(ingestionService.isStaleUpdate(existingPub11, contradictoryNewerPubEarlierEvent)).isFalse();
        assertThat(ingestionService.isStaleUpdate(existingUntimed, eventTimeOnlyOlder)).isFalse();

        EventEntity existingEvent11Only = new EventEntity(
                "s-id", "T", "S", EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.REPORTED,
                1.0, 2.0, null, t11, null, t11, "Src", "https://example.com", false
        );
        NormalizedEventRecord olderPub10 = new NormalizedEventRecord(
                "s", "id", "OlderPub", "S", EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.REPORTED,
                1.0, 2.0, null, t11, t10, "Src", "https://example.com"
        );
        NormalizedEventRecord newerPub12 = new NormalizedEventRecord(
                "s", "id", "NewerPub", "S", EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.REPORTED,
                1.0, 2.0, null, t10, t12, "Src", "https://example.com"
        );
        assertThat(ingestionService.isStaleUpdate(existingEvent11Only, olderPub10)).isTrue();
        assertThat(ingestionService.isStaleUpdate(existingEvent11Only, newerPub12)).isFalse();
        assertThat(ingestionService.isStaleUpdate(existingEvent11Only, eventTimeOnlyOlder)).isTrue();
    }

    @Test
    @DisplayName("Round 3 Priority 4: Update fallback tracks updated, unchanged, stale-skipped, inserted, and failed counts accurately")
    void shouldTrackDetailedUpdateFallbackCountersAccurately() {
        Instant t10 = Instant.parse("2026-12-10T10:00:00Z");
        Instant t11 = Instant.parse("2026-12-10T11:00:00Z");
        Instant t12 = Instant.parse("2026-12-10T12:00:00Z");

        // Pre-chunk snapshot: all 4 appear update-worthy in Step 1/3 chunk query
        EventEntity eChangedChunk = new EventEntity("mock-feed-1-u1", "Old1", "Sum1", EventCategory.DISASTER,
                EventSeverity.LOW, VeracityTier.REPORTED, 1.0, 2.0, null, t10, t10, t10,
                "Mock Feed 1", "https://example.com/u1", "mock-feed-1", "u1", false);
        EventEntity eUnchangedChunk = new EventEntity("mock-feed-1-u2", "OldTitle2", "Sum2", EventCategory.DISASTER,
                EventSeverity.LOW, VeracityTier.CONFIRMED, 3.0, 4.0, null, t10, t11, t11,
                "Mock Feed 1", "https://example.com/u2", "mock-feed-1", "u2", false);
        EventEntity eStaleChunk = new EventEntity("mock-feed-1-u3", "OldTitle3", "Sum3", EventCategory.DISASTER,
                EventSeverity.HIGH, VeracityTier.CONFIRMED, 5.0, 6.0, null, t10, t10, t10,
                "Mock Feed 1", "https://example.com/u3", "mock-feed-1", "u3", false);
        EventEntity eBadChunk = new EventEntity("mock-feed-1-u4", "Old4", "Sum4", EventCategory.DISASTER,
                EventSeverity.LOW, VeracityTier.REPORTED, 7.0, 8.0, null, t10, t10, t10,
                "Mock Feed 1", "https://example.com/u4", "mock-feed-1", "u4", false);

        // Fresh un-mutated DB copies seen by REQUIRES_NEW fallback after chunk rollback:
        // u1=changed (updated), u2=already latest (skipped unchanged), u3=newer DB copy (skipped stale), u4=constraint failure
        EventEntity eChangedDb = new EventEntity("mock-feed-1-u1", "Old1", "Sum1", EventCategory.DISASTER,
                EventSeverity.LOW, VeracityTier.REPORTED, 1.0, 2.0, null, t10, t10, t10,
                "Mock Feed 1", "https://example.com/u1", "mock-feed-1", "u1", false);
        EventEntity eUnchangedDb = new EventEntity("mock-feed-1-u2", "Same2", "Sum2", EventCategory.DISASTER,
                EventSeverity.LOW, VeracityTier.CONFIRMED, 3.0, 4.0, null, t10, t11, t11,
                "Mock Feed 1", "https://example.com/u2", "mock-feed-1", "u2", false);
        EventEntity eStaleDb = new EventEntity("mock-feed-1-u3", "Newer3", "Sum3", EventCategory.DISASTER,
                EventSeverity.HIGH, VeracityTier.CONFIRMED, 5.0, 6.0, null, t11, t12, t12,
                "Mock Feed 1", "https://example.com/u3", "mock-feed-1", "u3", false);
        EventEntity eBadDb = new EventEntity("mock-feed-1-u4", "Old4", "Sum4", EventCategory.DISASTER,
                EventSeverity.LOW, VeracityTier.REPORTED, 7.0, 8.0, null, t10, t10, t10,
                "Mock Feed 1", "https://example.com/u4", "mock-feed-1", "u4", false);

        NormalizedEventRecord rChanged = new NormalizedEventRecord("mock-feed-1", "u1", "New1", "Sum1",
                EventCategory.DISASTER, EventSeverity.HIGH, VeracityTier.REPORTED, 1.0, 2.0, null,
                t10, t11, "Mock Feed 1", "https://example.com/u1");
        NormalizedEventRecord rUnchanged = new NormalizedEventRecord("mock-feed-1", "u2", "Same2", "Sum2",
                EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.CONFIRMED, 3.0, 4.0, null,
                t10, t11, "Mock Feed 1", "https://example.com/u2");
        NormalizedEventRecord rStale = new NormalizedEventRecord("mock-feed-1", "u3", "Mid3", "Sum3",
                EventCategory.DISASTER, EventSeverity.LOW, VeracityTier.REPORTED, 5.0, 6.0, null,
                t10, t11, "Mock Feed 1", "https://example.com/u3");
        NormalizedEventRecord rBad = new NormalizedEventRecord("mock-feed-1", "u4", "Bad4", "Sum4",
                EventCategory.DISASTER, EventSeverity.HIGH, VeracityTier.REPORTED, 7.0, 8.0, null,
                t10, t11, "Mock Feed 1", "https://example.com/u4");

        EventRepository repo = mock(EventRepository.class);
        IngestionSourceStatusRepository sRepo = mock(IngestionSourceStatusRepository.class);
        when(sRepo.findBySourceId("mock-feed-1")).thenReturn(Optional.empty());
        when(sRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(repo.findBySourceIdAndExternalIdIn(eq("mock-feed-1"), anyCollection()))
                .thenReturn(List.of(eChangedChunk, eUnchangedChunk, eStaleChunk, eBadChunk));
        when(repo.saveAll(anyCollection())).thenThrow(
                new org.springframework.dao.DataIntegrityViolationException("Update chunk failure on u4")
        );
        when(repo.findBySourceIdAndExternalId("mock-feed-1", "u1")).thenReturn(Optional.of(eChangedDb));
        when(repo.findBySourceIdAndExternalId("mock-feed-1", "u2")).thenReturn(Optional.of(eUnchangedDb));
        when(repo.findBySourceIdAndExternalId("mock-feed-1", "u3")).thenReturn(Optional.of(eStaleDb));
        when(repo.findBySourceIdAndExternalId("mock-feed-1", "u4")).thenReturn(Optional.of(eBadDb));
        when(repo.save(any())).thenAnswer(inv -> {
            EventEntity e = inv.getArgument(0);
            if ("u4".equals(e.getExternalId())) {
                throw new org.springframework.dao.DataIntegrityViolationException("Row constraint u4");
            }
            return e;
        });

        IngestionService svc = new IngestionService(
                List.of(mockAdapter1), repo, sRepo, new IngestionProperties(), platformTransactionManager
        );
        when(mockAdapter1.fetchEvents()).thenReturn(List.of(rChanged, rUnchanged, rStale, rBad));

        IngestionService.IngestionResult res = svc.ingestFromAdapter(mockAdapter1);

        assertThat(res.status()).isEqualTo("PARTIAL_SUCCESS");
        assertThat(res.updatedEventsCount()).isEqualTo(1);
        assertThat(res.skippedEventsCount()).isEqualTo(2);
        assertThat(res.failedEventsCount()).isEqualTo(1);
        assertThat(res.newEventsCount()).isZero();
    }

    @Test
    @DisplayName("Round 3 Priority 5: Preserves per-item REQUIRES_NEW commits before later-item abort and resets consecutiveFailures only when dbFailures == 0")
    void shouldPreserveMidFallbackCommitsAndVerifyPartialSuccessConsecutiveFailurePolicy() {
        EventRepository repo = mock(EventRepository.class);
        IngestionSourceStatusRepository sRepo = mock(IngestionSourceStatusRepository.class);
        IngestionSourceStatusEntity existingStatus = new IngestionSourceStatusEntity("mock-feed-1", "Mock Feed 1", true);
        existingStatus.setConsecutiveFailures(3);
        when(sRepo.findBySourceId("mock-feed-1")).thenReturn(Optional.of(existingStatus));
        when(sRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(repo.findBySourceIdAndExternalIdIn(eq("mock-feed-1"), anyCollection())).thenReturn(List.of());
        when(repo.findBySourceIdAndExternalId(eq("mock-feed-1"), anyString())).thenReturn(Optional.empty());

        java.util.concurrent.atomic.AtomicInteger chunkCalls = new java.util.concurrent.atomic.AtomicInteger(0);
        when(repo.saveAll(anyCollection())).thenAnswer(inv -> {
            if (chunkCalls.incrementAndGet() == 2) {
                throw new org.springframework.dao.DataIntegrityViolationException("Chunk 2 bad item triggers fallback");
            }
            return inv.getArgument(0);
        });
        when(repo.save(any())).thenAnswer(inv -> {
            EventEntity e = inv.getArgument(0);
            if ("chunk-item-52".equals(e.getExternalId())) {
                throw new org.springframework.dao.DataAccessResourceFailureException("DB dropped on item 52");
            }
            return e;
        });

        List<NormalizedEventRecord> fiftyFiveEvents = new java.util.ArrayList<>();
        for (int i = 0; i < 55; i++) {
            fiftyFiveEvents.add(new NormalizedEventRecord(
                    "mock-feed-1", "chunk-item-" + i, "Event " + i, "Summary",
                    EventCategory.DISASTER, EventSeverity.MEDIUM, VeracityTier.CONFIRMED,
                    10.0, 20.0, null, Instant.parse("2026-12-10T10:00:00Z"),
                    Instant.parse("2026-12-10T10:00:00Z"), "Mock Feed 1", "https://example.com/" + i
            ));
        }
        when(mockAdapter1.fetchEvents()).thenReturn(fiftyFiveEvents);

        IngestionService svc = new IngestionService(
                List.of(mockAdapter1), repo, sRepo, new IngestionProperties(), platformTransactionManager
        );
        IngestionService.IngestionResult midAbort = svc.ingestFromAdapter(mockAdapter1);

        // 50 from Chunk 1 + 2 committed individually in Chunk 2 before item 52 aborted = 52
        assertThat(midAbort.status()).isEqualTo("FAILURE");
        assertThat(midAbort.newEventsCount()).isEqualTo(52);
        assertThat(midAbort.dbConnectionFailures()).isGreaterThanOrEqualTo(1);
        assertThat(existingStatus.getConsecutiveFailures()).isEqualTo(4);

        // Next run succeeds partially with dbFailures == 0 -> PARTIAL_SUCCESS resets consecutiveFailures to 0
        NormalizedEventRecord valid = fiftyFiveEvents.get(0);
        when(mockAdapter1.fetchEvents()).thenReturn(java.util.Arrays.asList(valid, null));
        EventRepository okPartialRepo = mock(EventRepository.class);
        when(okPartialRepo.findBySourceIdAndExternalIdIn(eq("mock-feed-1"), anyCollection())).thenReturn(List.of());
        when(okPartialRepo.saveAll(anyCollection())).thenAnswer(inv -> inv.getArgument(0));
        IngestionService partialSvc = new IngestionService(
                List.of(mockAdapter1), okPartialRepo, sRepo, new IngestionProperties(), platformTransactionManager
        );
        IngestionService.IngestionResult partialRes = partialSvc.ingestFromAdapter(mockAdapter1);

        assertThat(partialRes.status()).isEqualTo("PARTIAL_SUCCESS");
        assertThat(partialRes.dbConnectionFailures()).isZero();
        assertThat(existingStatus.getConsecutiveFailures()).isZero();
        assertThat(existingStatus.getLastErrorMessage()).contains("Partial ingestion");
    }
}
