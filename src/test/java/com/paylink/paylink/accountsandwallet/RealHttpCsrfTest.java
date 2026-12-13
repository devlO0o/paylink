package com.paylink.paylink.accountsandwallet;

import static org.assertj.core.api.Assertions.assertThat;

import com.paylink.paylink.TestcontainersConfiguration;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/**
 * The CSRF and session flow a real client goes through, over real HTTP (MockMvc's csrf()
 * helper replaces the token store, so it cannot show this).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class RealHttpCsrfTest {

  @LocalServerPort
  private int port;

  @Test
  void clientGetsCookieTokenAndMustEchoItToLogIn() throws Exception {
    CookieManager cookies = new CookieManager();
    HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();
    String base = "http://localhost:" + port;

    HttpResponse<String> csrf = client.send(HttpRequest.newBuilder(URI.create(base
        + "/api/auth/csrf")).build(), HttpResponse.BodyHandlers.ofString());
    assertThat(csrf.body()).contains("\"headerName\":\"X-XSRF-TOKEN\"");
    String token = cookies.getCookieStore().getCookies().stream()
        .filter(c -> c.getName().equals("XSRF-TOKEN")).map(HttpCookie::getValue).findFirst()
        .orElseThrow();
    String body = "{\"login\":\"admin\",\"password\":\"" + ApiTestSupport.ADMIN_PASSWORD + "\"}";

    assertThat(client.send(login(base, body).build(), HttpResponse.BodyHandlers.ofString())
        .statusCode()).isEqualTo(403);
    assertThat(client.send(login(base, body).header("X-XSRF-TOKEN", token).build(),
        HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
    assertThat(client.send(HttpRequest.newBuilder(URI.create(base + "/api/auth/me")).build(),
        HttpResponse.BodyHandlers.ofString()).body()).contains("\"role\":\"ADMIN\"");
  }

  private static HttpRequest.Builder login(String base, String body) {
    return HttpRequest.newBuilder(URI.create(base + "/api/auth/login"))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body));
  }
}
