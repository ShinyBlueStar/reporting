package com.sample.system.reporting.service.batch;

import com.sample.system.reporting.service.application.ports.output.ReportFileStoragePort;
import com.sample.system.reporting.service.dataaccess.entity.command.ReportFileEntity;
import com.sample.system.reporting.service.dataaccess.repository.ReportFileRepository;
import com.sample.system.reporting.service.domain.exception.ReportingDomainException;
import com.sample.system.reporting.service.domain.model.entity.ReportDefinition;
import com.sample.system.reporting.service.domain.model.entity.ReportExecution;
import com.sample.system.reporting.service.domain.model.enums.ReportFormat;
import com.sample.system.reporting.service.reportformat.ReportFormatResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.step.StepExecution;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;

import static com.sample.system.reporting.service.application.reportbatch.model.ReportBatchSharedStateKeys.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReportBatchStepCompletionListenerTest {
    private final ReportBatchSharedStateRegistry registry = mock(ReportBatchSharedStateRegistry.class);
    private final ReportFileRepository files = mock(ReportFileRepository.class);
    private final ReportFileStoragePort storage = mock(ReportFileStoragePort.class);
    private final ReportBatchStepCompletionListener listener =
            new ReportBatchStepCompletionListener(registry, files, storage);
    private final StepExecution step = mock(StepExecution.class);
    private final ReportExecution execution = new ReportExecution();
    private final ConcurrentHashMap<String, Object> state = new ConcurrentHashMap<>();

    @TempDir Path directory;

    private void export() {
        when(step.getJobParameters()).thenReturn(new JobParametersBuilder()
                .addLong("reportExecutionId", 7L).toJobParameters());
        when(step.getExitStatus()).thenReturn(ExitStatus.COMPLETED);
        when(registry.get(7L)).thenReturn(state);
        state.put(EXPORT_MODE, true);
        state.put(REPORT_DEFINITION, new ReportDefinition());
        state.put(REPORT_EXECUTION, execution);
        state.put(REPORT_FORMAT, ReportFormat.CSV);
    }

    private ReportFormatResult result(Path path) {
        return new ReportFormatResult(path, "daily.csv", "csv", "text/csv", 3L, "7/daily.csv");
    }

    @Test
    void closesStreamAndUploadsBeforeRecordingMetadata() throws IOException {
        export();
        var path = Files.writeString(directory.resolve("daily.csv"), "abc");
        var stream = mock(StreamingReportResource.class);
        var output = result(path);
        when(stream.closeAndGetResult()).thenReturn(output);
        state.put(STREAMING_RESOURCE, stream);
        when(storage.bucketName()).thenReturn("reports");
        when(storage.providerName()).thenReturn("LOCAL");
        var saved = new ReportFileEntity();
        saved.setId(42L);
        when(files.save(any())).thenReturn(saved);

        assertEquals(ExitStatus.COMPLETED, listener.afterStep(step));
        var metadata = ArgumentCaptor.forClass(ReportFileEntity.class);
        var order = inOrder(stream, storage, files);
        order.verify(stream).closeAndGetResult();
        order.verify(storage).store("7/daily.csv", path, "text/csv");
        order.verify(files).save(metadata.capture());
        var file = metadata.getValue();
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", file.getChecksum());
        assertEquals("reports", file.getBucketName());
        assertEquals("LOCAL", file.getStorageProvider());
        assertEquals(42L, execution.getGeneratedFileId());
        assertSame(output, state.get(STREAMING_RESULT));
    }

    @Test
    void uploadFailureLeavesNoFileReference() throws IOException {
        export();
        var path = Files.writeString(directory.resolve("daily.csv"), "abc");
        state.put(STREAMING_RESULT, result(path));
        var failure = new IllegalStateException("Storage unavailable");
        doThrow(failure).when(storage).store("7/daily.csv", path, "text/csv");
        var status = listener.afterStep(step);
        assertEquals("FAILED", status.getExitCode());
        assertTrue(status.getExitDescription().contains(failure.getMessage()));
        verify(step).addFailureException(failure);
        verifyNoInteractions(files);
        assertNull(execution.getGeneratedFileId());
    }

    @Test
    void missingStagedFileFailsBeforeUpload() {
        export();
        state.put(STREAMING_RESULT, result(directory.resolve("missing.csv")));
        assertEquals("FAILED", listener.afterStep(step).getExitCode());
        verify(step).addFailureException(isA(ReportingDomainException.class));
        verify(storage, never()).store(any(), any(), any());
        verifyNoInteractions(files);
        assertNull(execution.getGeneratedFileId());
    }

    @Test
    void missingExecutionIdPreservesFailure() {
        when(step.getJobParameters()).thenReturn(new JobParametersBuilder().toJobParameters());
        when(step.getExitStatus()).thenReturn(ExitStatus.FAILED);
        assertEquals(ExitStatus.FAILED, listener.afterStep(step));
        verifyNoInteractions(registry, files, storage);
    }

    @Test
    void previewDoesNotFinalizeStream() {
        export();
        state.put(EXPORT_MODE, false);
        var stream = mock(StreamingReportResource.class);
        state.put(STREAMING_RESOURCE, stream);
        assertEquals(ExitStatus.COMPLETED, listener.afterStep(step));
        verifyNoInteractions(stream, files, storage);
    }
}
