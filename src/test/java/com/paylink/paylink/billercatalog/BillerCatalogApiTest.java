package com.paylink.paylink.billercatalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.contract.BillerCategory;
import com.paylink.paylink.contract.BillerLookup;
import com.paylink.paylink.contract.BillerRoute;
import com.paylink.paylink.contract.ServiceCatalog;
import com.paylink.paylink.contract.ServiceInfo;
import com.paylink.paylink.notifications.AuditRecord;
import com.paylink.paylink.notifications.AuditRecordRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** An admin manages billers and services without a redeploy (FR-6, FR-7, AC-29-E). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class BillerCatalogApiTest {

  /** The ElectroCo electricity service that the migration adds. */
  private static final UUID SEEDED_SERVICE =
      UUID.fromString("00000000-0000-0000-0000-0000000000a1");
  private static final UUID SEEDED_BILLER =
      UUID.fromString("00000000-0000-0000-0000-0000000000b1");

  @Autowired
  private MockMvc mvc;

  @Autowired
  private ServiceCatalog catalog;

  @Autowired
  private BillerLookup lookup;

  @Autowired
  private AuditRecordRepository auditRecords;

  private ResultActions asAdmin(String url, String body) throws Exception {
    return mvc.perform(post(url).with(user("test").roles("ADMIN")).with(csrf())
        .contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private String newBiller() throws Exception {
    String code = "B" + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
        .toUpperCase();
    String body = asAdmin("/api/admin/billers", """
        {"code": "%s", "name": "Test biller", "adapterKey": "FAKE"}""".formatted(code))
        .andExpect(status().isCreated())
        .andReturn().getResponse().getContentAsString();
    return JsonPath.read(body, "$.id");
  }

  private String newService(String billerId) throws Exception {
    String body = asAdmin("/api/admin/billers/" + billerId + "/services", """
        {"code": "BILL", "name": "Bill", "category": "WATER", "minAmount": 5,
         "maxAmount": 1000, "supportsInquiry": true,
         "fields": [{"key": "accountNumber", "label": "Account", "regex": "^[0-9]{6}$"}]}""")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.fields[0].key").value("accountNumber"))
        .andReturn().getResponse().getContentAsString();
    return JsonPath.read(body, "$.id");
  }

  @Test
  void theMigrationAddsElectroCoForTheFees() {
    Optional<ServiceInfo> found = catalog.find(SEEDED_SERVICE);

    assertThat(found).contains(new ServiceInfo(BillerCategory.ELECTRICITY, SEEDED_BILLER));
  }

  @Test
  void anUnknownServiceIsNotFound() {
    assertThat(catalog.find(UUID.randomUUID())).isEmpty();
  }

  @Test
  void adminAddsBillerAndServiceAndCustomersSeeThem() throws Exception {
    String billerId = newBiller();
    String serviceId = newService(billerId);

    assertThat(catalog.find(UUID.fromString(serviceId)))
        .map(ServiceInfo::category).contains(BillerCategory.WATER);
    mvc.perform(get("/api/billers").with(user("sara").roles("CUSTOMER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.id == '" + billerId + "')].services[0].fields[0].label")
            .value("Account"));
    assertThat(auditRecords.findByEntityId(serviceId)).extracting(AuditRecord::getAction)
        .contains("ADD_SERVICE");
  }

  @Test
  void disabledServiceCannotBePaidAndIsHidden() throws Exception {
    String billerId = newBiller();
    String serviceId = newService(billerId);

    asAdmin("/api/admin/services/" + serviceId + "/disable", "").andExpect(status().isOk());

    assertThat(catalog.find(UUID.fromString(serviceId))).isEmpty();
    mvc.perform(get("/api/billers").with(user("sara").roles("CUSTOMER")))
        .andExpect(jsonPath("$[?(@.id == '" + billerId + "')].services[0]").isEmpty());
    asAdmin("/api/admin/services/" + serviceId + "/enable", "").andExpect(status().isOk());
    assertThat(catalog.find(UUID.fromString(serviceId))).isPresent();
  }

  @Test
  void disablingBillerStopsAllItsServices() throws Exception {
    String billerId = newBiller();
    String serviceId = newService(billerId);

    asAdmin("/api/admin/billers/" + billerId + "/disable", "").andExpect(status().isOk());

    assertThat(catalog.find(UUID.fromString(serviceId))).isEmpty();
    mvc.perform(get("/api/billers").with(user("sara").roles("CUSTOMER")))
        .andExpect(jsonPath("$[?(@.id == '" + billerId + "')]").isEmpty());
    asAdmin("/api/admin/billers/" + billerId + "/enable", "").andExpect(status().isOk());
    assertThat(catalog.find(UUID.fromString(serviceId))).isPresent();
  }

  @Test
  void adminEditsTheLimitsOfService() throws Exception {
    String serviceId = newService(newBiller());

    mvc.perform(put("/api/admin/services/" + serviceId).with(user("test").roles("ADMIN"))
        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"name\": \"Water bill\", \"minAmount\": 10, \"maxAmount\": 500}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Water bill"))
        .andExpect(jsonPath("$.minAmount").value(10.0))
        .andExpect(jsonPath("$.maxAmount").value(500.0));
  }

  @Test
  void secondBillerWithTheSameCodeIsRefused() throws Exception {
    asAdmin("/api/admin/billers", """
        {"code": "ELECTROCO", "name": "Again", "adapterKey": "FAKE"}""")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("BILLER_CODE_EXISTS"));
  }

  @Test
  void invalidServicesAreRefused() throws Exception {
    String billerId = newBiller();
    String url = "/api/admin/billers/" + billerId + "/services";

    // minimum above maximum
    asAdmin(url, """
        {"code": "X1", "name": "X", "category": "WATER", "minAmount": 50, "maxAmount": 5,
         "supportsInquiry": true}""")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_SERVICE"));
    // a regex that does not compile
    asAdmin(url, """
        {"code": "X2", "name": "X", "category": "WATER", "minAmount": 5, "maxAmount": 50,
         "supportsInquiry": true,
         "fields": [{"key": "a", "label": "A", "regex": "[0-9"}]}""")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_SERVICE"));
    asAdmin("/api/admin/billers/" + UUID.randomUUID() + "/services", """
        {"code": "X3", "name": "X", "category": "WATER", "minAmount": 5, "maxAmount": 50,
         "supportsInquiry": true}""")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("BILLER_NOT_FOUND"));
  }

  @Test
  void onlyAdminsUseTheCatalogAdmin() throws Exception {
    mvc.perform(get("/api/admin/billers").with(user("sara").roles("CUSTOMER")))
        .andExpect(status().isForbidden());
  }

  @Test
  void theLookupKnowsTheAdapterOfElectroCo() {
    assertThat(lookup.find(SEEDED_SERVICE)).contains(new BillerRoute("ELECTROCO", true));
    assertThat(lookup.find(UUID.randomUUID())).isEmpty();
  }

  @Test
  void disabledServiceIsNotActiveInTheLookup() throws Exception {
    String serviceId = newService(newBiller());

    asAdmin("/api/admin/services/" + serviceId + "/disable", "").andExpect(status().isOk());

    assertThat(lookup.find(UUID.fromString(serviceId)))
        .contains(new BillerRoute("FAKE", false));
  }
}
