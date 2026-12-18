package com.odeysys.admin.orgcategory;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.config.SecurityConfig;
import com.odeysys.admin.orgcategory.controller.OrgCategoryController;
import com.odeysys.admin.orgcategory.dto.OrgCategory;
import com.odeysys.admin.orgcategory.dto.OrgCategory.Option;
import com.odeysys.admin.orgcategory.repository.OrgCategoryRepository.Filter;
import com.odeysys.admin.orgcategory.service.OrgCategoryService;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.common.web.PaginatedResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The calls exactly as the category management pages of the frontend send them. */
@WebMvcTest(controllers = OrgCategoryController.class, properties = {
        "odeysys.web.allowed-origins=https://admin.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES",
        "odeysys.messaging.url=http://localhost:1",
        "odeysys.messaging.client-id=test",
        "odeysys.messaging.api-key=test",
        "odeysys.messaging.accept=application/json"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class OrgCategoryWebTest {

    private static final String PATH = "/Admin2/orgcategories";
    private static final OrgCategory CATEGORY =
            new OrgCategory(2, "Product", false, true, false, List.of(new Option(5, "Hotel", true, false)), true, true);
    private static final String JSON = "{\"id\":2,\"name\":\"Product\",\"mandatory\":false,\"multiselect\":true,"
            + "\"haveDefaultValue\":false,\"options\":[{\"id\":5,\"name\":\"Hotel\",\"status\":true,\"isDefault\":false}],"
            + "\"status\":true,\"canEdit\":true}";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private OrgCategoryService service;

    @MockitoBean
    private UserRepository userRepository;

    private MockHttpSession loggedIn() {
        User user = mock(User.class);
        when(user.isActive()).thenReturn(true);
        when(userRepository.findById(9)).thenReturn(Optional.of(user));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionAttributes.LOGGEDIN_USER, AdminSessionUser.builder().userId(9).build());
        return session;
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, MockHttpSession session, String body) {
        return request.session(session).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void needsASession() throws Exception {
        for (MockHttpServletRequestBuilder request : List.of(get(PATH), get(PATH + "/2"), get(PATH + "/unassigned-attributes"),
                post(PATH), put(PATH + "/2"), patch(PATH + "/2/status?status=1"))) {
            mvc.perform(request).andExpect(status().isTemporaryRedirect());
        }
    }

    @Test
    void searches() throws Exception {
        MockHttpSession session = loggedIn();
        when(service.search(new Filter("Pro", true, true, null, true, null), 1, 10))
                .thenReturn(new PaginatedResponse<>(List.of(CATEGORY), 1));
        mvc.perform(get(PATH + "?size=10&page=1&mandatory=true&multiselect=true&name=Pro&status=1").session(session))
                .andExpect(status().isOk()).andExpect(content().string("{\"payload\":[" + JSON + "],\"total\":1}"));
        mvc.perform(get(PATH + "?&status=-1").session(session)).andExpect(status().isOk());
        verify(service).search(new Filter(null, null, null, null, null, null), null, null);
        mvc.perform(get(PATH + "?&status=0").session(session)).andExpect(status().isOk());
        verify(service).search(new Filter(null, null, null, null, false, null), null, null);
    }

    @Test
    void sendsOneAndWhatCanBeAssigned() throws Exception {
        MockHttpSession session = loggedIn();
        when(service.get(2)).thenReturn(CATEGORY);
        when(service.findUnassigned()).thenReturn(List.of(CATEGORY));
        mvc.perform(get(PATH + "/2").session(session)).andExpect(status().isOk()).andExpect(content().string(JSON));
        mvc.perform(get(PATH + "/unassigned-attributes").session(session)).andExpect(content().string("[" + JSON + "]"));
    }

    @Test
    void creates() throws Exception {
        MockHttpSession session = loggedIn();
        when(service.create(new OrgCategory(null, "Product", false, true, null, List.of(new Option(null, "Hotel", true, null)), true, true)))
                .thenReturn(CATEGORY);
        mvc.perform(json(post(PATH), session, """
                {"status": true, "name": "Product", "mandatory": false, "multiselect": true, "canEdit": true,
                 "options": [{"name": "Hotel", "status": true}]}""")).andExpect(status().isOk()).andExpect(content().string(JSON));
    }

    @Test
    void updates() throws Exception {
        MockHttpSession session = loggedIn();
        when(service.update(eq(2), eq(new OrgCategory(2, "Product", false, true, null, List.of(new Option(5, "Hotel", true, null)), true,
                true)))).thenReturn(CATEGORY);
        mvc.perform(json(put(PATH + "/2"), session, """
                {"id": 2, "status": true, "name": "Product", "mandatory": false, "multiselect": true, "canEdit": true,
                 "options": [{"name": "Hotel", "status": true, "isFromBackend": true, "id": 5}]}"""))
                .andExpect(status().isOk()).andExpect(content().string(JSON));
        when(service.updateStatus(2, true)).thenReturn(CATEGORY);
        mvc.perform(json(patch(PATH + "/2/status?status=1"), session, "{\"status\":1}")).andExpect(status().isOk())
                .andExpect(content().string(JSON));
        mvc.perform(json(patch(PATH + "/2/status?status=0"), session, "{\"status\":0}")).andExpect(status().isOk());
        verify(service).updateStatus(2, false);
    }

    @Test
    void refuses() throws Exception {
        MockHttpSession session = loggedIn();
        mvc.perform(json(post(PATH), session, """
                {"name": " ", "mandatory": false, "multiselect": true, "options": [{"name": "", "status": true}]}"""))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("name: Name must not be empty or null, "
                        + "options[0].name: Option name must not be empty or null, status: status must not be null"));
        mvc.perform(patch(PATH + "/2/status").session(session)).andExpect(status().isBadRequest());
        when(service.create(any())).thenThrow(new ConflictException("taken"));
        mvc.perform(json(post(PATH), session, JSON)).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value("taken"));
    }
}
