package com.example.listThings;

import com.example.listThings.repository.CategoryRepository;
import com.example.listThings.repository.ItemRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import com.example.listThings.entity.Item;
import jakarta.persistence.EntityManager;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.example.listThings.entity.Category;
import com.example.listThings.entity.CategoryType;

import java.util.Set;
import java.util.stream.Collectors;

import com.example.listThings.service.ItemService;

import java.util.List;
import com.example.listThings.service.CategoryService;
import com.example.listThings.service.ServiceException;

import static org.junit.jupiter.api.Assertions.assertThrows;

@Testcontainers
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:schema.sql"
})
class JpaIntegrationTests {

    @Container
    @ServiceConnection
    static MySQLContainer mysql = new MySQLContainer("mysql:8.4")
            .withDatabaseName("listthings_test")
            .withUsername("test")
            .withPassword("test");

    @Autowired
    private ItemRepository itemRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ItemService itemService;

    @Autowired
    private CategoryService categoryService;

    @Test
    void connectsToMySql() {
        assertEquals(0L, itemRepository.count());
        assertEquals(0L, categoryRepository.count());
    }

    @Test
    @Transactional
    void savesItemToDatabase() {
        var item = new Item();
        item.setName("Test backpack");

        itemRepository.saveAndFlush(item);

        assertNotNull(item.getId());

        entityManager.clear();

        var savedItem = itemRepository.findById(item.getId())
                .orElseThrow();

        assertEquals("Test backpack", savedItem.getName());
    }

    @Test
    @Transactional
    void savesCategoryToDatabase() {
        var category = new Category();
        category.setName("Test transport");
        category.setCategoryType(CategoryType.TRANSPORT);

        categoryRepository.saveAndFlush(category);

        assertNotNull(category.getId());

        entityManager.clear();

        var savedCategory = categoryRepository.findById(category.getId())
                .orElseThrow();

        assertEquals("Test transport", savedCategory.getName());
        assertEquals(CategoryType.TRANSPORT, savedCategory.getCategoryType());
    }

    @Test
    @Transactional
    void savesItemWithCategories() {
        var transport = new Category();
        transport.setName("Самолёт");
        transport.setCategoryType(CategoryType.TRANSPORT);

        var activity = new Category();
        activity.setName("Пеший поход");
        activity.setCategoryType(CategoryType.ACTIVITY);

        categoryRepository.saveAndFlush(transport);
        categoryRepository.saveAndFlush(activity);

        var item = new Item();
        item.setName("Рюкзак");

        item.getCategories().add(transport);
        item.getCategories().add(activity);

        itemRepository.saveAndFlush(item);

        entityManager.clear();

        var savedItem = itemRepository.findById(item.getId())
                .orElseThrow();

        assertEquals(2, savedItem.getCategories().size());

        var categoryNames = savedItem.getCategories().stream()
                .map(Category::getName)
                .collect(Collectors.toSet());

        assertEquals(
                Set.of("Самолёт", "Пеший поход"),
                categoryNames
        );
    }

    @Test
    @Transactional
    void buildsPackingListWithoutDuplicates() {
        var universal = createCategory(
                "Универсальная", CategoryType.UNIVERSAL);

        var transport = createCategory(
                "Самолёт", CategoryType.TRANSPORT);

        var accommodation = createCategory(
                "Кемпинг", CategoryType.ACCOMMODATION);

        createItem("Паспорт", universal);
        createItem("Рюкзак", universal, transport);
        createItem("Наушники", transport);
        createItem("Палатка", accommodation);

        entityManager.clear();

        var result = itemService.packingItems(
                List.of(transport.getId())
        );

        var names = result.stream()
                .map(ItemService.PackingItem::name)
                .toList();

        assertEquals(
                List.of("Наушники", "Паспорт", "Рюкзак"),
                names
        );
    }

    @Test
    @Transactional
    void buildsPackingListWithoutSelectedCategories() {
        var universal = createCategory(
                "Универсальная", CategoryType.UNIVERSAL);

        var transport = createCategory(
                "Самолёт", CategoryType.TRANSPORT);

        var accommodation = createCategory(
                "Кемпинг", CategoryType.ACCOMMODATION);

        createItem("Паспорт", universal);
        createItem("Зарядка", universal);
        createItem("Наушники", transport);
        createItem("Палатка", accommodation);

        entityManager.clear();

        var result = itemService.packingItems(List.of());

        var names = result.stream()
                .map(ItemService.PackingItem::name)
                .toList();

        assertEquals(
                List.of("Зарядка", "Паспорт"),
                names
        );
    }

    @Test
    @Transactional
    void updatesItemCategories() {
        var transport = createCategory(
                "Самолёт", CategoryType.TRANSPORT);

        var hiking = createCategory(
                "Пеший поход", CategoryType.ACTIVITY);

        var cycling = createCategory(
                "Велопрогулка", CategoryType.ACTIVITY);

        var item = createItem("Рюкзак", transport, hiking);

        entityManager.clear();

        itemService.update(
                item.getId(),
                "Рюкзак",
                List.of(
                        transport.getId().toString(),
                        cycling.getId().toString()
                )
        );

        entityManager.clear();

        var savedItem = itemRepository.findById(item.getId())
                .orElseThrow();

        var categoryNames = savedItem.getCategories().stream()
                .map(Category::getName)
                .collect(Collectors.toSet());

        assertEquals(
                Set.of("Самолёт", "Велопрогулка"),
                categoryNames
        );

        assertEquals(3L, categoryRepository.count());
        assertEquals(1L, itemRepository.count());
    }

    @Test
    @Transactional
    void deletesItemWithoutDeletingCategories() {
        var transport = createCategory(
                "Самолёт", CategoryType.TRANSPORT);

        var hiking = createCategory(
                "Пеший поход", CategoryType.ACTIVITY);

        var item = createItem("Рюкзак", transport, hiking);

        entityManager.clear();

        itemService.delete(item.getId());

        entityManager.flush();
        entityManager.clear();

        assertEquals(0L, itemRepository.count());
        assertEquals(2L, categoryRepository.count());

        assertEquals(
                true,
                categoryRepository.existsById(transport.getId())
        );

        assertEquals(
                true,
                categoryRepository.existsById(hiking.getId())
        );
    }
    @Test
    @Transactional
    void deletesCategoryWithoutDeletingItems() {
        var transport = createCategory(
                "Самолёт", CategoryType.TRANSPORT);

        var hiking = createCategory(
                "Пеший поход", CategoryType.ACTIVITY);

        var backpack = createItem(
                "Рюкзак", transport, hiking);

        var headphones = createItem(
                "Наушники", transport);

        entityManager.clear();

        categoryService.delete(transport.getId());

        entityManager.flush();
        entityManager.clear();

        assertEquals(2L, itemRepository.count());
        assertEquals(1L, categoryRepository.count());

        var savedBackpack = itemRepository
                .findById(backpack.getId())
                .orElseThrow();

        var savedHeadphones = itemRepository
                .findById(headphones.getId())
                .orElseThrow();

        var categoryNames = savedBackpack.getCategories().stream()
                .map(Category::getName)
                .collect(Collectors.toSet());

        assertEquals(Set.of("Пеший поход"), categoryNames);

        assertEquals(0, savedHeadphones.getCategories().size());
    }

    @Test
    void rejectsDuplicateCategoryNames() {
        var category = createCategory(
                "Самолёт", CategoryType.TRANSPORT);

        try {
            var exception = assertThrows(
                    ServiceException.class,
                    () -> categoryService.create(
                            "Самолёт",
                            "TRANSPORT",
                            List.of()
                    )
            );

            assertEquals(
                    ServiceException.Kind.DUPLICATE_NAME,
                    exception.kind()
            );

            assertEquals(1L, categoryRepository.count());

        } finally {
            categoryRepository.deleteById(category.getId());
        }
    }

    @Test
    void rejectsDuplicateCategoryNamesOnUpdate() {
        var airplane = createCategory(
                "Самолёт", CategoryType.TRANSPORT);

        var train = createCategory(
                "Поезд", CategoryType.TRANSPORT);

        try {
            var exception = assertThrows(
                    ServiceException.class,
                    () -> categoryService.update(
                            train.getId(),
                            "Самолёт",
                            "TRANSPORT",
                            List.of()
                    )
            );

            assertEquals(
                    ServiceException.Kind.DUPLICATE_NAME,
                    exception.kind()
            );

            var savedTrain = categoryRepository
                    .findById(train.getId())
                    .orElseThrow();

            assertEquals("Поезд", savedTrain.getName());

            assertEquals(2L, categoryRepository.count());

        } finally {
            categoryRepository.deleteById(train.getId());
            categoryRepository.deleteById(airplane.getId());
        }
    }

    @Test
    void rejectsDuplicateItemNames() {
        var item = createItem("Рюкзак");

        try {
            var exception = assertThrows(
                    ServiceException.class,
                    () -> itemService.create(
                            "Рюкзак",
                            List.of()
                    )
            );

            assertEquals(
                    ServiceException.Kind.DUPLICATE_NAME,
                    exception.kind()
            );

            assertEquals(1L, itemRepository.count());

        } finally {
            itemRepository.deleteById(item.getId());
        }
    }

    @Test
    void rejectsDuplicateItemNamesOnUpdate() {
        var backpack = createItem("Рюкзак");
        var suitcase = createItem("Чемодан");

        try {
            var exception = assertThrows(
                    ServiceException.class,
                    () -> itemService.update(
                            suitcase.getId(),
                            "Рюкзак",
                            List.of()
                    )
            );

            assertEquals(
                    ServiceException.Kind.DUPLICATE_NAME,
                    exception.kind()
            );

            var savedSuitcase = itemRepository
                    .findById(suitcase.getId())
                    .orElseThrow();

            assertEquals("Чемодан", savedSuitcase.getName());
            assertEquals(2L, itemRepository.count());

        } finally {
            itemRepository.deleteById(suitcase.getId());
            itemRepository.deleteById(backpack.getId());
        }
    }

    @Test
    void rollsBackItemUpdateWhenCategoryDoesNotExist() {
        var item = createItem("Рюкзак");

        try {
            var exception = assertThrows(
                    ServiceException.class,
                    () -> itemService.update(
                            item.getId(),
                            "Красный рюкзак",
                            List.of("999999")
                    )
            );

            assertEquals(
                    ServiceException.Kind.INVALID_INPUT,
                    exception.kind()
            );

            var savedItem = itemRepository
                    .findById(item.getId())
                    .orElseThrow();

            assertEquals("Рюкзак", savedItem.getName());

        } finally {
            itemRepository.deleteById(item.getId());
        }
    }


    // Вспомогательные методы

    private Category createCategory(String name, CategoryType type) {
        var category = new Category();
        category.setName(name);
        category.setCategoryType(type);

        return categoryRepository.saveAndFlush(category);
    }

    private Item createItem(String name, Category... categories) {
        var item = new Item();
        item.setName(name);
        item.getCategories().addAll(List.of(categories));

        return itemRepository.saveAndFlush(item);
    }
}
