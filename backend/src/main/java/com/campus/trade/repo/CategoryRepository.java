package com.campus.trade.repo;

import com.campus.trade.domain.Category;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;

/** 分类数据访问。 */
public interface CategoryRepository extends JpaRepository<Category, String>
{
    /** 取启用中的分类，按 sortOrder 升序 */
    List<Category> findByActiveTrueOrderBySortOrderAsc();
}