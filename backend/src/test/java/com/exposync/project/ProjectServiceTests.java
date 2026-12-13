package com.exposync.project;

import com.exposync.notification.NotificationEventSink;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.project.ProjectModels.*;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionJavaScript;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.sql.Date;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ProjectServiceTests {

    @Test
    void rejectsInvalidDatesAndMismatchedCapacityWhenCreatingProject() {
        JdbcClient jdbc = mock(JdbcClient.class);
        mockIndustryManagerScope(jdbc, 2L, 3L);
        var service = new ProjectService(jdbc, NotificationEventSink.NOOP);

        var badDates = new ProjectSave(
                "Telemetry Project",
                "Real-time plant sensor monitoring project.",
                null,
                ExposureType.LIVE_INDUSTRY_PROJECT,
                ProjectMode.INDIVIDUAL,
                null,
                null,
                "Collect and visualize telemetry.",
                null,
                null,
                2,
                "2026-12-30",
                "2026-12-20",
                false,
                List.of());

        assertThatThrownBy(() -> service.createProject(3L, badDates))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        var badCapacity = new ProjectSave(
                "Telemetry Project",
                "Real-time plant sensor monitoring project.",
                null,
                ExposureType.LIVE_INDUSTRY_PROJECT,
                ProjectMode.INDIVIDUAL,
                null,
                null,
                "Collect and visualize telemetry.",
                null,
                null,
                0,
                "2026-12-20",
                "2026-12-30",
                false,
                List.of());

        assertThatThrownBy(() -> service.createProject(3L, badCapacity))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsUnassignedMentorReadingOrReviewingProject() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec scopeSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec projectSpec = mock(JdbcClient.StatementSpec.class);

        when(jdbc.sql(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            return sql.contains("FROM users u") ? scopeSpec : projectSpec;
        });

        ResultSet roleRow = mock(ResultSet.class);
        when(roleRow.getLong("industry_id")).thenReturn(2L);
        when(roleRow.getString("code")).thenReturn("INDUSTRY_MENTOR");
        when(roleRow.getBoolean("staff_active")).thenReturn(true);
        when(scopeSpec.param(7L)).thenReturn(scopeSpec);
        when(scopeSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(roleRow, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.list()).thenReturn(List.of(mapped));
            return q;
        });

        ResultSet projRow = mock(ResultSet.class);
        when(projRow.getLong("id")).thenReturn(9L);
        when(projRow.getString("title")).thenReturn("Robotics Control");
        when(projRow.getString("description")).thenReturn("Build robotic arm telemetry diagnostics.");
        when(projRow.getObject("opportunity_id", Long.class)).thenReturn(null);
        when(projRow.getString("opportunity_title")).thenReturn("Independent Industry Project");
        when(projRow.getString("exposure_type")).thenReturn("LIVE_INDUSTRY_PROJECT");
        when(projRow.getLong("industry_id")).thenReturn(2L);
        when(projRow.getString("industry_name")).thenReturn("Demo Industry");
        when(projRow.getObject("mentor_user_id", Long.class)).thenReturn(99L);
        when(projRow.getString("mentor_name")).thenReturn("Other Mentor");
        when(projRow.getString("mentor_email")).thenReturn("other@exposync.example");
        when(projRow.getString("mode")).thenReturn("INDIVIDUAL");
        when(projRow.getString("team_name")).thenReturn(null);
        when(projRow.getString("objectives")).thenReturn("Deliver diagnostics tool.");
        when(projRow.getString("requirements")).thenReturn(null);
        when(projRow.getString("submission_instructions")).thenReturn(null);
        when(projRow.getInt("capacity")).thenReturn(1);
        when(projRow.getInt("enrolled_count")).thenReturn(0);
        when(projRow.getString("start_date")).thenReturn("2026-12-20");
        when(projRow.getString("deadline")).thenReturn("2027-01-15");
        when(projRow.getObject("progress_percent", Integer.class)).thenReturn(0);
        when(projRow.getString("status")).thenReturn("ACTIVE");
        when(projRow.getString("updated_at")).thenReturn("2026-12-13T10:00:00Z");

        when(projectSpec.param(9L)).thenReturn(projectSpec);
        when(projectSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(projRow, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        NotificationEventSink notifications = mock(NotificationEventSink.class);
        var service = new ProjectService(jdbc, notifications);

        assertThatThrownBy(() -> service.getIndustryProject(7L, 9L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        verifyNoInteractions(notifications);
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsFacultyNominatingStudentFromAnotherDepartment() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec collegeSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec lockSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec studentSpec = mock(JdbcClient.StatementSpec.class);

        when(jdbc.sql(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.contains("college_faculty_coordinators")) return collegeSpec;
            if (sql.contains("FROM industry_projects")) return lockSpec;
            return studentSpec;
        });

        ResultSet colRow = mock(ResultSet.class);
        when(colRow.getLong("college_id")).thenReturn(1L);
        when(colRow.getString("code")).thenReturn("FACULTY_COORDINATOR");
        when(colRow.getObject("department_id", Long.class)).thenReturn(1L);
        when(collegeSpec.param(5L)).thenReturn(collegeSpec);
        when(collegeSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(colRow, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.list()).thenReturn(List.of(mapped));
            return q;
        });

        ResultSet lockRow = mock(ResultSet.class);
        when(lockRow.getLong("id")).thenReturn(15L);
        when(lockRow.getLong("industry_id")).thenReturn(2L);
        when(lockRow.getObject("opportunity_id", Long.class)).thenReturn(null);
        when(lockRow.getObject("mentor_user_id", Long.class)).thenReturn(7L);
        when(lockRow.getString("mode")).thenReturn("INDIVIDUAL");
        when(lockRow.getInt("capacity")).thenReturn(3);
        when(lockRow.getInt("enrolled_count")).thenReturn(0);
        when(lockRow.getDate("start_date")).thenReturn(Date.valueOf(LocalDate.of(2026, 12, 20)));
        when(lockRow.getDate("deadline")).thenReturn(Date.valueOf(LocalDate.of(2027, 1, 20)));
        when(lockRow.getString("status")).thenReturn("ACTIVE");
        when(lockRow.getString("title")).thenReturn("Embedded Testing");
        when(lockSpec.param(15L)).thenReturn(lockSpec);
        when(lockSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(lockRow, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        ResultSet stuRow = mock(ResultSet.class);
        when(stuRow.getLong("student_user_id")).thenReturn(4L);
        when(stuRow.getLong("college_id")).thenReturn(1L);
        when(stuRow.getObject("department_id", Long.class)).thenReturn(2L);
        when(stuRow.getString("full_name")).thenReturn("Other Dept Student");
        when(stuRow.getString("email")).thenReturn("otherdept@exposync.example");
        when(stuRow.getString("roll_number")).thenReturn("22ME011");
        when(studentSpec.param(4L)).thenReturn(studentSpec);
        when(studentSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(stuRow, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        var service = new ProjectService(jdbc, NotificationEventSink.NOOP);

        assertThatThrownBy(() -> service.nominateStudent(5L, 15L, 4L, null, null, "Nominate student"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsEnrollingStudentWhenProjectCapacityIsFull() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec collegeSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec lockSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec studentSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec boolSpec = mock(JdbcClient.StatementSpec.class);

        when(jdbc.sql(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.contains("college_faculty_coordinators")) return collegeSpec;
            if (sql.contains("FROM industry_projects")) return lockSpec;
            if (sql.contains("EXISTS(")) return boolSpec;
            return studentSpec;
        });

        ResultSet colRow = mock(ResultSet.class);
        when(colRow.getLong("college_id")).thenReturn(1L);
        when(colRow.getString("code")).thenReturn("COLLEGE_ADMIN");
        when(colRow.getObject("department_id", Long.class)).thenReturn(null);
        when(collegeSpec.param(2L)).thenReturn(collegeSpec);
        when(collegeSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(colRow, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.list()).thenReturn(List.of(mapped));
            return q;
        });

        ResultSet lockRow = mock(ResultSet.class);
        when(lockRow.getLong("id")).thenReturn(15L);
        when(lockRow.getLong("industry_id")).thenReturn(2L);
        when(lockRow.getObject("opportunity_id", Long.class)).thenReturn(null);
        when(lockRow.getObject("mentor_user_id", Long.class)).thenReturn(7L);
        when(lockRow.getString("mode")).thenReturn("INDIVIDUAL");
        when(lockRow.getInt("capacity")).thenReturn(1);
        when(lockRow.getInt("enrolled_count")).thenReturn(1);
        when(lockRow.getDate("start_date")).thenReturn(Date.valueOf(LocalDate.of(2026, 12, 20)));
        when(lockRow.getDate("deadline")).thenReturn(Date.valueOf(LocalDate.of(2027, 1, 20)));
        when(lockRow.getString("status")).thenReturn("ACTIVE");
        when(lockRow.getString("title")).thenReturn("Full Project");
        when(lockSpec.param(15L)).thenReturn(lockSpec);
        when(lockSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(lockRow, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        ResultSet stuRow = mock(ResultSet.class);
        when(stuRow.getLong("student_user_id")).thenReturn(4L);
        when(stuRow.getLong("college_id")).thenReturn(1L);
        when(stuRow.getObject("department_id", Long.class)).thenReturn(1L);
        when(stuRow.getString("full_name")).thenReturn("Demo Student");
        when(stuRow.getString("email")).thenReturn("student@exposync.example");
        when(stuRow.getString("roll_number")).thenReturn("22CS001");
        when(studentSpec.param(4L)).thenReturn(studentSpec);
        when(studentSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(stuRow, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        JdbcClient.MappedQuerySpec<Boolean> boolQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(boolSpec.params(15L, 4L)).thenReturn(boolSpec);
        when(boolSpec.query(Boolean.class)).thenReturn(boolQuery);
        when(boolQuery.single()).thenReturn(false);

        JdbcClient.StatementSpec reqIdSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.MappedQuerySpec<Long> reqIdQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(studentSpec.query(Long.class)).thenReturn(reqIdQuery);
        when(reqIdQuery.optional()).thenReturn(Optional.of(77L));
        when(studentSpec.params(any(Object[].class))).thenReturn(studentSpec);
        when(studentSpec.update()).thenReturn(1);

        var service = new ProjectService(jdbc, NotificationEventSink.NOOP);

        assertThatThrownBy(() -> service.nominateStudent(2L, 15L, 4L, null, null, "Exceeds capacity"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void validatesSafePdfAndPngAttachmentsAndRejectsInteractivePdfOrSpoofedBinary() throws Exception {
        byte[] cleanPdf;
        try (var doc = new PDDocument(); var out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            doc.save(out);
            cleanPdf = out.toByteArray();
        }
        var pdfResult = ProjectAttachmentValidator.readOptional(
                new MockMultipartFile("attachment", "architecture.pdf", MediaType.APPLICATION_PDF_VALUE, cleanPdf));
        assertThat(pdfResult).isNotNull();
        assertThat(pdfResult.fileName()).isEqualTo("architecture.pdf");
        assertThat(pdfResult.mediaType()).isEqualTo(MediaType.APPLICATION_PDF_VALUE);
        assertThat(pdfResult.sha256Hex()).hasSize(64);

        var image = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        byte[] pngBytes;
        try (var out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            pngBytes = out.toByteArray();
        }
        var pngResult = ProjectAttachmentValidator.readOptional(
                new MockMultipartFile("attachment", "diagram.png", MediaType.IMAGE_PNG_VALUE, pngBytes));
        assertThat(pngResult).isNotNull();
        assertThat(pngResult.mediaType()).isEqualTo(MediaType.IMAGE_PNG_VALUE);

        byte[] jsPdf;
        try (var doc = new PDDocument(); var out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            doc.getDocumentCatalog().setOpenAction(new PDActionJavaScript("app.alert('xss');"));
            doc.save(out);
            jsPdf = out.toByteArray();
        }
        assertThatThrownBy(() -> ProjectAttachmentValidator.readOptional(
                new MockMultipartFile("attachment", "evil.pdf", MediaType.APPLICATION_PDF_VALUE, jsPdf)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        byte[] oversized = new byte[ProjectAttachmentValidator.MAX_BYTES + 1];
        assertThatThrownBy(() -> ProjectAttachmentValidator.readOptional(
                new MockMultipartFile("attachment", "huge.pdf", MediaType.APPLICATION_PDF_VALUE, oversized)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> ProjectAttachmentValidator.readOptional(
                new MockMultipartFile("attachment", "../bad.png", MediaType.IMAGE_PNG_VALUE, pngBytes)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsProjectCompletionWhenMandatoryMilestoneRemainsUnapproved() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec scopeSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec lockSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec longSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec boolSpec = mock(JdbcClient.StatementSpec.class);

        when(jdbc.sql(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.contains("FROM users u")) return scopeSpec;
            if (sql.contains("FROM industry_projects")) return lockSpec;
            if (sql.contains("COUNT(*)")) return longSpec;
            return boolSpec;
        });

        ResultSet roleRow = mock(ResultSet.class);
        when(roleRow.getLong("industry_id")).thenReturn(2L);
        when(roleRow.getString("code")).thenReturn("INDUSTRY_ADMIN");
        when(roleRow.getBoolean("staff_active")).thenReturn(false);
        when(scopeSpec.param(3L)).thenReturn(scopeSpec);
        when(scopeSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(roleRow, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.list()).thenReturn(List.of(mapped));
            return q;
        });

        ResultSet lockRow = mock(ResultSet.class);
        when(lockRow.getLong("id")).thenReturn(5L);
        when(lockRow.getLong("industry_id")).thenReturn(2L);
        when(lockRow.getObject("opportunity_id", Long.class)).thenReturn(null);
        when(lockRow.getObject("mentor_user_id", Long.class)).thenReturn(7L);
        when(lockRow.getString("mode")).thenReturn("INDIVIDUAL");
        when(lockRow.getInt("capacity")).thenReturn(2);
        when(lockRow.getInt("enrolled_count")).thenReturn(1);
        when(lockRow.getDate("start_date")).thenReturn(Date.valueOf(LocalDate.of(2026, 12, 20)));
        when(lockRow.getDate("deadline")).thenReturn(Date.valueOf(LocalDate.of(2027, 1, 20)));
        when(lockRow.getString("status")).thenReturn("ACTIVE");
        when(lockRow.getString("title")).thenReturn("Telemetry Capstone");
        when(lockSpec.params(5L, 2L)).thenReturn(lockSpec);
        when(lockSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(lockRow, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        JdbcClient.MappedQuerySpec<Long> longQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(longSpec.param(5L)).thenReturn(longSpec);
        when(longSpec.query(Long.class)).thenReturn(longQuery);
        when(longQuery.single()).thenReturn(1L, 1L, 2L);

        JdbcClient.MappedQuerySpec<Boolean> boolQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(boolSpec.param(5L)).thenReturn(boolSpec);
        when(boolSpec.query(Boolean.class)).thenReturn(boolQuery);
        when(boolQuery.single()).thenReturn(false, true);

        var service = new ProjectService(jdbc, NotificationEventSink.NOOP);

        assertThatThrownBy(() -> service.completeProject(3L, 5L, "Done early"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @SuppressWarnings("unchecked")
    void enforcesStudentAndTeamOwnershipWhenDownloadingProjectAttachments() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec scopeSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec projSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec teamSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec existsSpec = mock(JdbcClient.StatementSpec.class);

        when(jdbc.sql(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.contains("FROM users u") && sql.contains("r.code = 'STUDENT'")) return scopeSpec;
            if (sql.contains("FROM industry_projects p")) return projSpec;
            if (sql.contains("SELECT COALESCE(team_name, '')")) return teamSpec;
            if (sql.contains("SELECT EXISTS(")) return existsSpec;
            throw new AssertionError("Unexpected SQL: " + sql);
        });

        ResultSet scopeRs = mock(ResultSet.class);
        when(scopeRs.getLong("student_user_id")).thenReturn(10L);
        when(scopeRs.getLong("college_id")).thenReturn(1L);
        when(scopeRs.getObject("department_id", Long.class)).thenReturn(1L);
        when(scopeRs.getString("full_name")).thenReturn("Student Ten");
        when(scopeRs.getString("email")).thenReturn("student10@exposync.example");
        when(scopeRs.getString("roll_number")).thenReturn("23CS010");
        when(scopeSpec.param(10L)).thenReturn(scopeSpec);
        when(scopeSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(scopeRs, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        ResultSet projRs = mock(ResultSet.class);
        when(projRs.getLong("id")).thenReturn(5L);
        when(projRs.getLong("industry_id")).thenReturn(2L);
        when(projRs.getString("industry_name")).thenReturn("Edunet");
        when(projRs.getObject("opportunity_id", Long.class)).thenReturn(null);
        when(projRs.getString("opportunity_title")).thenReturn(null);
        when(projRs.getString("exposure_type")).thenReturn("LIVE_INDUSTRY_PROJECT");
        when(projRs.getString("title")).thenReturn("Team Project");
        when(projRs.getString("description")).thenReturn("Desc");
        when(projRs.getObject("mentor_user_id", Long.class)).thenReturn(null);
        when(projRs.getString("mentor_name")).thenReturn(null);
        when(projRs.getString("mentor_email")).thenReturn(null);
        when(projRs.getString("mode")).thenReturn("INDIVIDUAL", "TEAM");
        when(projRs.getString("team_name")).thenReturn(null);
        when(projRs.getString("objectives")).thenReturn("Obj");
        when(projRs.getString("requirements")).thenReturn(null);
        when(projRs.getString("submission_instructions")).thenReturn(null);
        when(projRs.getInt("capacity")).thenReturn(4);
        when(projRs.getInt("enrolled_count")).thenReturn(2);
        when(projRs.getString("start_date")).thenReturn("2026-12-20");
        when(projRs.getString("deadline")).thenReturn("2027-01-20");
        when(projRs.getInt("progress_percent")).thenReturn(0);
        when(projRs.getString("status")).thenReturn("ACTIVE");
        when(projRs.getString("updated_at")).thenReturn("2026-12-12T10:00:00Z");

        when(projSpec.param(5L)).thenReturn(projSpec);
        when(projSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(projRs, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        JdbcClient.MappedQuerySpec<String> teamQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(teamSpec.params(5L, 10L)).thenReturn(teamSpec);
        when(teamSpec.query(String.class)).thenReturn(teamQuery);
        when(teamQuery.optional()).thenReturn(Optional.of("Team Alpha"), Optional.of("Team Alpha"));

        JdbcClient.MappedQuerySpec<Boolean> existsQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(existsSpec.params(any(Object[].class))).thenReturn(existsSpec);
        when(existsSpec.query(Boolean.class)).thenReturn(existsQuery);
        when(existsQuery.single()).thenReturn(false, false);

        var service = new ProjectService(jdbc, NotificationEventSink.NOOP);

        // Individual mode blocks downloading another student's submission attachment
        assertThatThrownBy(() -> service.downloadStudentAttachment(10L, 5L, 88L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        // Team mode blocks downloading another team's submission attachment
        assertThatThrownBy(() -> service.downloadStudentAttachment(10L, 5L, 89L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @SuppressWarnings("unchecked")
    private static void mockIndustryManagerScope(JdbcClient jdbc, long industryId, long actorId) {
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(actorId)).thenReturn(spec);

        ResultSet row = mock(ResultSet.class);
        try {
            when(row.getLong("industry_id")).thenReturn(industryId);
            when(row.getString("code")).thenReturn("INDUSTRY_ADMIN");
            when(row.getBoolean("staff_active")).thenReturn(false);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(row, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.list()).thenReturn(List.of(mapped));
            return q;
        });
    }
}
