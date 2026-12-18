package com.odeysys.admin.logindetails.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.logindetails.dto.LoginDetails;
import com.odeysys.admin.logindetails.dto.LoginDetailsRequest;
import com.odeysys.admin.logindetails.service.LoginDetailsService;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The agents' logins; same paths and bodies as legacy {@code AgentLoginDetailsController}. */
@RestController
@RequestMapping("/Admin2/loginDetails")
@RequiredArgsConstructor
public class LoginDetailsController {

    private final LoginDetailsService loginDetails;

    @PostMapping("/search")
    public PaginatedResponse<LoginDetails> search(@AuthenticationPrincipal AdminSessionUser user,
                                                  @RequestBody @Valid LoginDetailsRequest request) {
        return loginDetails.search(user, request);
    }

    /** Every match; page and size are accepted and ignored. */
    @PostMapping("/download")
    public void excel(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid LoginDetailsRequest request,
                      HttpServletResponse response) {
        loginDetails.excel(user, request).writeTo(response, LoginDetailsService.fileName(request));
    }
}
