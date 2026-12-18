package com.sample.system.reporting.service.application.ports.input.impl;

import com.sample.system.reporting.service.application.ports.output.IReportDefinitionRepository;
import com.sample.system.reporting.service.domain.exception.ErrorCode;
import com.sample.system.reporting.service.domain.exception.ReportingDomainException;
import com.sample.system.reporting.service.domain.model.entity.ReportDefinition;
import com.sample.system.reporting.service.domain.model.valueObject.ReportDefinitionId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static com.sample.system.reporting.service.domain.exception.ErrorCode.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReportDefinitionServiceImplTest {
    private final IReportDefinitionRepository repository = mock(IReportDefinitionRepository.class);
    private final ReportDefinitionServiceImpl service = new ReportDefinitionServiceImpl(repository);

    private ReportDefinition report(Long id) {
        var report = new ReportDefinition();
        if (id != null) report.setId(new ReportDefinitionId(id));
        report.setReportCode("daily");
        report.setReportName("Daily totals");
        return report;
    }

    private void rejects(ErrorCode expected, Executable operation) {
        var error = assertThrows(ReportingDomainException.class, operation);
        assertEquals(expected.getCode(), error.getErrorCode());
    }

    @Test
    void rejectsMissingInputBeforeAccessingRepository() {
        rejects(REPORT_DEFINITION_REQUIRED, () -> service.createReportDefinition(null));
        rejects(REPORT_DEFINITION_ID_REQUIRED, () -> service.updateReportDefinition(null));
        rejects(REPORT_DEFINITION_ID_REQUIRED, () -> service.updateReportDefinition(report(null)));
        rejects(REPORT_DEFINITION_ID_REQUIRED, () -> service.deleteReportDefinition(null));
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void rejectsMissingCodesAndNames(String missing) {
        var input = report(null);
        input.setReportCode(missing);
        rejects(REPORT_CODE_REQUIRED, () -> service.createReportDefinition(input));
        rejects(REPORT_CODE_REQUIRED, () -> service.findReportDefinitionByCode(missing));
        input.setReportCode("daily");
        input.setReportName(missing);
        rejects(REPORT_NAME_REQUIRED, () -> service.createReportDefinition(input));
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"code", "name"})
    void anotherReportsUniqueFieldsBlockBothWrites(String conflict) {
        var owner = report(999L);
        if (conflict.equals("code")) {
            owner.setReportName("Other");
            when(repository.findByReportCode("daily")).thenReturn(owner);
        } else {
            owner.setReportCode("other");
            when(repository.findByReportName("Daily totals")).thenReturn(owner);
        }
        when(repository.findById(500L)).thenReturn(report(500L));
        rejects(REPORT_DEFINITION_DUPLICATE, () -> service.createReportDefinition(report(null)));
        rejects(REPORT_DEFINITION_DUPLICATE, () -> service.updateReportDefinition(report(500L)));
        verify(repository, never()).create(any());
        verify(repository, never()).update(any());
    }

    @Test
    void updateCanKeepItsOwnCodeAndName() {
        var input = report(500L);
        input.setReportDescription("Revised");
        when(repository.findById(500L)).thenReturn(report(500L));
        when(repository.findByReportCode("daily")).thenReturn(report(500L));
        when(repository.findByReportName("Daily totals")).thenReturn(report(500L));
        when(repository.update(input)).thenReturn(input);
        assertSame(input, service.updateReportDefinition(input));
        verify(repository).update(input);
    }

    @Test
    void createReturnsPersistedDefinition() {
        var input = report(null);
        var saved = report(1L);
        when(repository.create(input)).thenReturn(saved);
        assertSame(saved, service.createReportDefinition(input));
    }

    @Test
    void missingRecordsNeverReachUpdateOrDelete() {
        rejects(REPORT_DEFINITION_NOT_FOUND, () -> service.findReportDefinitionByCode("unknown"));
        rejects(REPORT_DEFINITION_NOT_FOUND, () -> service.findReportDefinitionById(1L));
        rejects(REPORT_DEFINITION_NOT_FOUND, () -> service.updateReportDefinition(report(1L)));
        rejects(REPORT_DEFINITION_NOT_FOUND, () -> service.updateReportDefinitionStatus(1L, false));
        rejects(REPORT_DEFINITION_NOT_FOUND, () -> service.deleteReportDefinition(1L));
        verify(repository, never()).deleteById(any());
        verify(repository, never()).update(any());
    }

    @Test
    void resolvesExistingDefinitionAndDeletesById() {
        var saved = report(1L);
        when(repository.findById(1L)).thenReturn(saved);
        when(repository.findByReportCode("daily")).thenReturn(saved);
        assertSame(saved, service.findReportDefinitionById(1L));
        assertSame(saved, service.findReportDefinitionByCode("daily"));
        service.deleteReportDefinition(1L);
        verify(repository).deleteById(1L);
    }
}
