package com.fulfilment.application.monolith.warehouses.adapters.restapi;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThanOrEqualTo;

import com.fulfilment.application.monolith.location.LocationGateway;
import com.fulfilment.application.monolith.warehouses.adapters.database.WarehouseRepository;
import com.fulfilment.application.monolith.warehouses.domain.models.Warehouse;
import com.fulfilment.application.monolith.warehouses.domain.usecases.ArchiveWarehouseUseCase;
import com.fulfilment.application.monolith.warehouses.domain.usecases.CreateWarehouseUseCase;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
public class WarehouseSearchEndpointTest {

  @Inject WarehouseRepository warehouseRepository;

  @Inject LocationGateway locationResolver;

  @Inject EntityManager em;

  private CreateWarehouseUseCase createWarehouseUseCase;
  private ArchiveWarehouseUseCase archiveWarehouseUseCase;

  @BeforeEach
  @Transactional
  public void setup() {
    em.createQuery("DELETE FROM DbWarehouse").executeUpdate();

    createWarehouseUseCase = new CreateWarehouseUseCase(warehouseRepository, locationResolver);
    archiveWarehouseUseCase = new ArchiveWarehouseUseCase(warehouseRepository);

    createWarehouse("SEARCH-AMS-1", "AMSTERDAM-001", 20);
    createWarehouse("SEARCH-AMS-2", "AMSTERDAM-001", 50);
    createWarehouse("SEARCH-AMS-3", "AMSTERDAM-001", 90);
    createWarehouse("SEARCH-ZWOLLE-1", "ZWOLLE-002", 40);

    createWarehouse("SEARCH-ARCHIVED-1", "TILBURG-001", 30);
    archiveWarehouseUseCase.archive(warehouseRepository.findByBusinessUnitCode("SEARCH-ARCHIVED-1"));
  }

  @Test
  public void testSearchWithoutFiltersExcludesArchived() {
    given()
        .when()
        .get("/warehouse/search")
        .then()
        .statusCode(200)
        .body("content.businessUnitCode", org.hamcrest.Matchers.not(
            org.hamcrest.Matchers.hasItem("SEARCH-ARCHIVED-1")))
        .body("totalElements", equalTo(4));
  }

  @Test
  public void testFilterByLocation() {
    given()
        .when()
        .get("/warehouse/search?location=ZWOLLE-002")
        .then()
        .statusCode(200)
        .body("totalElements", equalTo(1))
        .body("content[0].businessUnitCode", equalTo("SEARCH-ZWOLLE-1"));
  }

  @Test
  public void testFilterByCapacityRangeUsesAndLogic() {
    given()
        .when()
        .get("/warehouse/search?location=AMSTERDAM-001&minCapacity=30&maxCapacity=60")
        .then()
        .statusCode(200)
        .body("totalElements", equalTo(1))
        .body("content[0].businessUnitCode", equalTo("SEARCH-AMS-2"));
  }

  @Test
  public void testSortByCapacityDescending() {
    given()
        .when()
        .get("/warehouse/search?location=AMSTERDAM-001&sortBy=capacity&sortOrder=desc")
        .then()
        .statusCode(200)
        .body("content.capacity", equalTo(java.util.List.of(90, 50, 20)));
  }

  @Test
  public void testPaginationRespectsPageSizeAndReportsTotals() {
    given()
        .when()
        .get("/warehouse/search?pageSize=2&page=0")
        .then()
        .statusCode(200)
        .body("content", hasSize(2))
        .body("pageSize", equalTo(2))
        .body("page", equalTo(0))
        .body("totalElements", equalTo(4))
        .body("totalPages", equalTo(2));

    given()
        .when()
        .get("/warehouse/search?pageSize=2&page=1")
        .then()
        .statusCode(200)
        .body("content", hasSize(2))
        .body("page", equalTo(1));
  }

  @Test
  public void testPageSizeIsClampedToMax100() {
    given()
        .when()
        .get("/warehouse/search?pageSize=500")
        .then()
        .statusCode(200)
        .body("pageSize", equalTo(100))
        .body("content", everyItem(org.hamcrest.Matchers.notNullValue()))
        .body("content.size()", lessThanOrEqualTo(100));
  }

  private void createWarehouse(String code, String location, int capacity) {
    Warehouse warehouse = new Warehouse();
    warehouse.businessUnitCode = code;
    warehouse.location = location;
    warehouse.capacity = capacity;
    warehouse.stock = 1;
    createWarehouseUseCase.create(warehouse);
  }
}
