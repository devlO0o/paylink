package com.paylink.paylink;

import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.csrf.CsrfToken;

/** The page with all the endpoints: /swagger-ui.html. springdoc reads them from the controllers. */
@Configuration
class OpenApiConfig {

  static {
    // Spring fills this parameter itself, the client does not send it
    SpringDocUtils.getConfig().addRequestWrapperToIgnore(CsrfToken.class);
  }

  /** Spring Security answers logout, not a controller, so springdoc cannot find it alone. */
  @Bean
  OpenApiCustomizer logoutEndpoint() {
    return api -> api.path("/api/auth/logout", new PathItem().post(new Operation()
        .addTagsItem("auth-controller")
        .operationId("logout")
        .responses(new ApiResponses()
            .addApiResponse("204", new ApiResponse().description("No Content")))));
  }
}
