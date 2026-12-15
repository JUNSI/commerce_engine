package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.domain.job.ImportExportJob;
import com.deepcommerce.adminbff.domain.job.ImportExportJobRepository;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.trace.TraceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AdminJobScopeTest {
    @Autowired ImportExportController controller;
    @Autowired ImportExportJobRepository jobs;

    @BeforeEach
    void signIn() {
        UserContext.set(UserContext.builder().userId("operator-a").build());
    }

    @AfterEach
    void clear() {
        UserContext.clear();
        TraceContext.clear();
    }

    private ImportExportJob job(String owner, String type) {
        var row = new ImportExportJob();
        row.setJobType(type);
        row.setEntityType("PRODUCT");
        row.setCreatedBy(owner);
        row.setName("synthetic");
        row.setStatus("PENDING");
        return jobs.save(row);
    }

    @Test
    void filterByVerifiedCreatorBeforeLimitAndPagination() {
        var own = job("operator-a", "IMPORT");
        var export = job("operator-a", "EXPORT");
        job(null, "EXPORT");
        job("OPERATOR-A", "IMPORT");
        for (int i = 0; i < 51; i++) job("operator-b", "IMPORT");
        var first = controller.listJobs(null, 0, 1).getData();
        assertThat(first.getTotal()).isEqualTo(2);
        assertThat(first.getHasNext()).isTrue();
        assertThat(first.getData().get(0).id()).isEqualTo(export.getId());
        assertThat(controller.listJobs("IMPORT", 0, 10).getData().getData())
                .extracting(ImportExportController.JobResp::id).containsExactly(own.getId());
    }

    @Test
    void noCrossOperatorUploadOrDeletionAndNoExportOverwrite() {
        var foreign = job("operator-b", "IMPORT");
        var export = job("operator-a", "EXPORT");
        var file = new MockMultipartFile("file", new byte[]{1});
        assertThatThrownBy(() -> controller.uploadImportFile(foreign.getId(), file))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> controller.uploadImportFile(export.getId(), file))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> controller.deleteJob(foreign.getId()))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(jobs.findById(foreign.getId())).isPresent();
        assertThat(foreign.getStatus()).isEqualTo("PENDING");
        assertThat(export.getStatus()).isEqualTo("PENDING");
    }

    @Test
    void noIdentityDoesNotMatchUnownedJobs() {
        job(null, "EXPORT");
        UserContext.clear();
        assertThatThrownBy(() -> controller.listJobs(null, 0, 10))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void requestedCountIsNotProofOfAnExport() {
        long before = jobs.count();
        var request = new ImportExportController.JobReq("ORDER", "synthetic", 999);
        assertThatThrownBy(() -> controller.createExportJob(request))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(jobs.count()).isEqualTo(before);
    }

    @Test
    void ownerCanCreateAndRemoveTheirPendingImport() {
        var request = new ImportExportController.JobReq("PRODUCT", "synthetic", null);
        var job = controller.createImportJob(request).getData();
        assertThat(job.createdBy()).isEqualTo("operator-a");
        assertThat(job.status()).isEqualTo("PENDING");
        controller.deleteJob(job.id());
        assertThat(jobs.findById(job.id())).isEmpty();
    }
}
