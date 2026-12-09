package com.example.listThings.repository;

import com.example.listThings.entity.Item;
import com.example.listThings.entity.CategoryType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ItemRepository extends JpaRepository<Item, Long> {

    @Query("""
            SELECT DISTINCT i FROM Item i
            LEFT JOIN FETCH i.categories
            ORDER BY i.name, i.id
            """)
    List<Item> findAllWithCategories();

    @Query("""
            SELECT DISTINCT i FROM Item i
            JOIN i.categories c
            WHERE c.categoryType = :universalType
               OR c.id IN :categoryIds
            ORDER BY i.name, i.id
            """)
    List<Item> findPackingItems(
            @Param("universalType") CategoryType universalType,
            @Param("categoryIds") List<Long> categoryIds
    );

    @Query("""
            SELECT DISTINCT i FROM Item i
            JOIN i.categories c
            WHERE c.categoryType = :categoryType
            ORDER BY i.name, i.id
            """)
    List<Item> findItemsByCategoryType(
            @Param("categoryType") CategoryType categoryType
    );

    @Query("""
            SELECT DISTINCT i FROM Item i
            JOIN i.categories c
            WHERE c.id = :categoryId
            """)
    List<Item> findItemsByCategoryId(
            @Param("categoryId") long categoryId
    );
}