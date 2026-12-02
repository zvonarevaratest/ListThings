package com.example.listThings.repository;

import com.example.listThings.entity.Category;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import org.springframework.data.jpa.repository.Query;

public interface CategoryRepository extends JpaRepository<Category, Long> {

    List<Category> findAllByOrderByNameAsc();

    @Query("""
        SELECT c.id, c.name, c.categoryType, COUNT(i)
        FROM Category c
        LEFT JOIN c.items i
        GROUP BY c.id, c.name, c.categoryType
        ORDER BY c.name
        """)
    List<Object[]> findAllWithItemCount();

}
