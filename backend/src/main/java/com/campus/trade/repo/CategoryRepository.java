package com.campus.trade.repo;

import com.campus.trade.domain.Category;
import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRepository extends JpaRepository<Category, String> {
    List<Category> findByActiveTrueOrderBySortOrderAsc();
}
