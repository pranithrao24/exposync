package com.exposync;

import com.exposync.common.DatabaseReadinessController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class DatabaseReadinessTests {

    private final DataSource dataSource = mock(DataSource.class);
    private final ObjectProvider<DataSource> provider = new ObjectProvider<>() {
        @Override
        public DataSource getIfAvailable() {
            return dataSource;
        }
    };
    private final DatabaseReadinessController controller = new DatabaseReadinessController(provider);

    @Test
    void reportsUpOnlyWhenConnectionIsValidAndClosesIt() throws SQLException {
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.isValid(2)).thenReturn(true);

        var response = controller.databaseReadiness();

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isEqualTo(new DatabaseReadinessController.Readiness("UP"));
        verify(connection).close();
    }

    @Test
    void reportsDownAndClosesAnInvalidConnection() throws SQLException {
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);

        assertDown();
        verify(connection).close();
    }

    @Test
    void reportsDownWithoutExposingConnectionFailureDetails() throws SQLException {
        when(dataSource.getConnection()).thenThrow(new SQLException("private database metadata"));

        assertDown();
    }

    private void assertDown() {
        var response = controller.databaseReadiness();
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody()).isEqualTo(new DatabaseReadinessController.Readiness("DOWN"));
    }
}
