package pl.smartapp.backend.common.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import pl.smartapp.backend.common.config.AdminSecurityConfig.AdminTokenFilter;

import static org.assertj.core.api.Assertions.assertThat;

/** Filtr tokenu importu bez Springa: 503 / 401 / 413 / przepuszczenie dalej. */
class AdminTokenFilterTest {

    private static final long LIMIT = 1024;

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void emptyTokenDisablesImportWith503() throws Exception {
        MockHttpServletResponse response = run(new AdminTokenFilter("  ", LIMIT), request("cokolwiek", 10));
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentAsString()).contains("\"code\":\"IMPORT_DISABLED\"").contains("IMPORT_TOKEN");
    }

    @Test
    void missingOrWrongTokenIs401() throws Exception {
        AdminTokenFilter filter = new AdminTokenFilter("sekret", LIMIT);
        assertThat(run(filter, request(null, 10)).getStatus()).isEqualTo(401);
        assertThat(run(filter, request("sekret2", 10)).getStatus()).isEqualTo(401);
        assertThat(run(filter, request("", 10)).getStatus()).isEqualTo(401);
    }

    @Test
    void tooLargeContentLengthIs413AfterAuthorization() throws Exception {
        AdminTokenFilter filter = new AdminTokenFilter("sekret", LIMIT);
        assertThat(run(filter, request("sekret", LIMIT + 1)).getStatus()).isEqualTo(413);
        // bez dobrego tokenu nie zdradzamy niczego o limicie
        assertThat(run(filter, request("zly", LIMIT + 1)).getStatus()).isEqualTo(401);
    }

    @Test
    void goodTokenPassesToTheChainAsImporter() throws Exception {
        AdminTokenFilter filter = new AdminTokenFilter(" sekret ", LIMIT);
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request("sekret", 10), response, chain);

        assertThat(chain.getRequest()).isNotNull(); // przepuszczone dalej
        assertThat(response.getStatus()).isEqualTo(200);
    }

    private static MockHttpServletResponse run(AdminTokenFilter filter, MockHttpServletRequest request)
            throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        if (response.getStatus() != 200) {
            assertThat(chain.getRequest()).as("odrzucone żądanie nie może iść dalej").isNull();
        }
        return response;
    }

    private static MockHttpServletRequest request(String token, long contentLength) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/admin/events/import");
        if (token != null) {
            request.addHeader(AdminSecurityConfig.TOKEN_HEADER, token);
        }
        request.setContent(new byte[(int) contentLength]);
        return request;
    }
}
