package com.example.listThings.repository;

import com.example.listThings.entity.Item;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface ItemRepository extends JpaRepository<Item, Long> {

    @Query("""
            SELECT DISTINCT i FROM Item i
            LEFT JOIN FETCH i.categories
            ORDER BY i.name, i.id
            """)
    List<Item> findAllWithCategories();
}