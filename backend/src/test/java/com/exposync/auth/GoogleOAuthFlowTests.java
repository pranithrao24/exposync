package com.exposync.auth;

import com.exposync.user.RoleCode;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class GoogleOAuthFlowTests {
    private final GoogleOAuthFlow flow = new GoogleOAuthFlow();

    @Test
    void registrationIntentIsServerSideAndConsumedOnce() {
        var request = new MockHttpServletRequest();
        flow.beginRegistration(request, RoleCode.STUDENT, "Fixture Student", 19L, null);

        var intent = flow.consume(request);

        assertThat(intent).isNotNull();
        assertThat(intent.type()).isEqualTo(GoogleOAuthFlow.Type.REGISTRATION);
        assertThat(intent.role()).isEqualTo(RoleCode.STUDENT);
        assertThat(intent.collegeId()).isEqualTo(19L);
        assertThat(flow.consume(request)).isNull();
    }

    @Test
    void linkIntentContainsOnlyTheUserAndActiveSessionIdentifiers() {
        var request = new MockHttpServletRequest();
        flow.beginLink(request, "12", "dcb27a9a-69ce-41b9-a296-230d0761a987");

        var intent = flow.consume(request);

        assertThat(intent.type()).isEqualTo(GoogleOAuthFlow.Type.LINK);
        assertThat(intent.userId()).isEqualTo("12");
        assertThat(intent.sessionId()).isEqualTo("dcb27a9a-69ce-41b9-a296-230d0761a987");
        assertThat(intent.displayName()).isNull();
    }
}
