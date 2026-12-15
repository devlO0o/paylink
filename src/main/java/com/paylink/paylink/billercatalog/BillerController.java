package com.paylink.paylink.billercatalog;

import com.paylink.paylink.billercatalog.CatalogDtos.BillerChange;
import com.paylink.paylink.billercatalog.CatalogDtos.BillerRequest;
import com.paylink.paylink.billercatalog.CatalogDtos.BillerView;
import com.paylink.paylink.billercatalog.CatalogDtos.ServiceChange;
import com.paylink.paylink.billercatalog.CatalogDtos.ServiceRequest;
import com.paylink.paylink.billercatalog.CatalogDtos.ServiceView;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The biller list for customers (FR-7) and the catalog admin (FR-6). Paths under /api/admin/ are
 * admin only.
 */
@RestController
class BillerController {

  private final BillerCatalogService catalog;

  BillerController(BillerCatalogService catalog) {
    this.catalog = catalog;
  }

  @GetMapping("/api/billers")
  List<BillerView> activeBillers() {
    return catalog.list(true);
  }

  @GetMapping("/api/admin/billers")
  List<BillerView> allBillers() {
    return catalog.list(false);
  }

  @PostMapping("/api/admin/billers")
  @ResponseStatus(HttpStatus.CREATED)
  BillerView addBiller(@RequestBody BillerRequest body) {
    return catalog.addBiller(body);
  }

  @PutMapping("/api/admin/billers/{id}")
  BillerView renameBiller(@PathVariable UUID id, @RequestBody BillerChange body) {
    return catalog.renameBiller(id, body);
  }

  @PostMapping("/api/admin/billers/{id}/disable")
  BillerView disableBiller(@PathVariable UUID id) {
    return catalog.setBillerActive(id, false);
  }

  @PostMapping("/api/admin/billers/{id}/enable")
  BillerView enableBiller(@PathVariable UUID id) {
    return catalog.setBillerActive(id, true);
  }

  @PostMapping("/api/admin/billers/{id}/services")
  @ResponseStatus(HttpStatus.CREATED)
  ServiceView addService(@PathVariable UUID id, @RequestBody ServiceRequest body) {
    return catalog.addService(id, body);
  }

  @PutMapping("/api/admin/services/{id}")
  ServiceView changeService(@PathVariable UUID id, @RequestBody ServiceChange body) {
    return catalog.changeService(id, body);
  }

  @PostMapping("/api/admin/services/{id}/disable")
  ServiceView disableService(@PathVariable UUID id) {
    return catalog.setServiceActive(id, false);
  }

  @PostMapping("/api/admin/services/{id}/enable")
  ServiceView enableService(@PathVariable UUID id) {
    return catalog.setServiceActive(id, true);
  }
}
