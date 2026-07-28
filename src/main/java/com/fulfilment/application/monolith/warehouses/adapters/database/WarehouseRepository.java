package com.fulfilment.application.monolith.warehouses.adapters.database;

import com.fulfilment.application.monolith.warehouses.domain.models.Warehouse;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseStore;
import io.quarkus.hibernate.orm.panache.PanacheRepository;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@ApplicationScoped
public class WarehouseRepository implements WarehouseStore, PanacheRepository<DbWarehouse> {

  @Override
  @Transactional
  public List<Warehouse> getAll() {
    return this.listAll().stream().map(DbWarehouse::toWarehouse).toList();
  }

  @Override
  @Transactional
  public void create(Warehouse warehouse) {
    DbWarehouse dbWarehouse = new DbWarehouse();
    dbWarehouse.businessUnitCode = warehouse.businessUnitCode;
    dbWarehouse.location = warehouse.location;
    dbWarehouse.capacity = warehouse.capacity;
    dbWarehouse.stock = warehouse.stock;
    dbWarehouse.createdAt = warehouse.createdAt;
    dbWarehouse.archivedAt = warehouse.archivedAt;

    this.persist(dbWarehouse);
  }

  @Override
  @Transactional
  public void update(Warehouse warehouse) {
    DbWarehouse dbWarehouse = find("businessUnitCode", warehouse.businessUnitCode).firstResult();
    if (dbWarehouse == null) {
      throw new IllegalArgumentException(
          "Warehouse with business unit code '" + warehouse.businessUnitCode + "' does not exist");
    }

    dbWarehouse.location = warehouse.location;
    dbWarehouse.capacity = warehouse.capacity;
    dbWarehouse.stock = warehouse.stock;
    dbWarehouse.archivedAt = warehouse.archivedAt;

    getEntityManager().flush();
  }

  @Override
  public void remove(Warehouse warehouse) {
    // TODO Auto-generated method stub
    throw new UnsupportedOperationException("Unimplemented method 'remove'");
  }

  @Override
  @Transactional
  public Warehouse findByBusinessUnitCode(String buCode) {
    DbWarehouse dbWarehouse = find("businessUnitCode", buCode).firstResult();
    return dbWarehouse != null ? dbWarehouse.toWarehouse() : null;
  }

  @Transactional
  public SearchResult search(
      String location,
      Integer minCapacity,
      Integer maxCapacity,
      String sortBy,
      String sortOrder,
      int page,
      int pageSize) {

    StringBuilder jpql = new StringBuilder("archivedAt is null");
    Map<String, Object> queryParams = new HashMap<>();
    if (location != null && !location.isBlank()) {
      jpql.append(" and location = :location");
      queryParams.put("location", location);
    }
    if (minCapacity != null) {
      jpql.append(" and capacity >= :minCapacity");
      queryParams.put("minCapacity", minCapacity);
    }
    if (maxCapacity != null) {
      jpql.append(" and capacity <= :maxCapacity");
      queryParams.put("maxCapacity", maxCapacity);
    }

    String sortField = "capacity".equalsIgnoreCase(sortBy) ? "capacity" : "createdAt";
    Sort.Direction direction =
        "desc".equalsIgnoreCase(sortOrder) ? Sort.Direction.Descending : Sort.Direction.Ascending;
    Sort sort = Sort.by(sortField, direction);

    var query = find(jpql.toString(), sort, queryParams).page(Page.of(page, pageSize));

    List<Warehouse> content = query.list().stream().map(DbWarehouse::toWarehouse).toList();
    long totalElements = query.count();
    int totalPages = query.pageCount();

    return new SearchResult(content, page, pageSize, totalElements, totalPages);
  }

  public record SearchResult(
      List<Warehouse> content, int page, int pageSize, long totalElements, int totalPages) {}
}
