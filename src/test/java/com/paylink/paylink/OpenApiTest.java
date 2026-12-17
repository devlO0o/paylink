package com.paylink.paylink;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** The OpenAPI page must show every endpoint, also the ones added later. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@AutoConfigureMockMvc
class OpenApiTest {

  @Autowired
  private MockMvc mvc;

  @Autowired
  private RequestMappingHandlerMapping requestMappingHandlerMapping;

  @Test
  void everyEndpointIsOnThePage() throws Exception {
    Set<String> endpoints = new TreeSet<>();
    endpoints.add("POST /api/auth/logout"); // Spring Security answers it, not a controller
    requestMappingHandlerMapping.getHandlerMethods().keySet().forEach(mapping ->
        mapping.getPatternValues().stream().filter(path -> path.startsWith("/api/"))
            .forEach(path -> mapping.getMethodsCondition().getMethods()
                .forEach(method -> endpoints.add(method + " " + path))));

    String json = mvc.perform(get("/v3/api-docs").with(user("anyone")))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    Map<String, Map<String, Object>> paths = JsonPath.read(json, "$.paths");
    Set<String> documented = new TreeSet<>();
    paths.forEach((path, methods) -> methods.keySet()
        .forEach(method -> documented.add(method.toUpperCase() + " " + path)));

    assertThat(documented).isEqualTo(endpoints);
    mvc.perform(get("/swagger-ui/index.html").with(user("anyone"))).andExpect(status().isOk());
  }

  /** The README sends a stranger to this page first, and the login is on it. */
  @ParameterizedTest
  @ValueSource(strings = {"/swagger-ui/index.html", "/v3/api-docs", "/v3/api-docs/swagger-config"})
  void pageIsOpenWithoutLogin(String path) throws Exception {
    mvc.perform(get(path)).andExpect(status().isOk());
  }

  @Test
  void readmeAddressLeadsToThePage() throws Exception {
    mvc.perform(get("/swagger-ui.html")).andExpect(status().is3xxRedirection());
  }

  @Test
  void endpointsStillNeedLogin() throws Exception {
    mvc.perform(get("/api/billers")).andExpect(status().isUnauthorized());
  }
}
