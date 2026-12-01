package com.example.listThings.service;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.example.listThings.repository.CategoryRepository;

import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.example.listThings.repository.ItemRepository;

@Service
public class ItemService {

    private final JdbcTemplate jdbc;
    private final ItemRepository itemRepository;
    private final CategoryRepository categoryRepository;

    public ItemService(
            JdbcTemplate jdbc,
            ItemRepository itemRepository,
            CategoryRepository categoryRepository
    ) {
        this.jdbc = jdbc;
        this.itemRepository = itemRepository;
        this.categoryRepository = categoryRepository;
    }

    @Transactional(readOnly = true)
    public List<Item> items() {
        return itemRepository.findAllWithCategories()
                .stream()
                .map(item -> new Item(
                        item.getId().toString(),
                        item.getName(),
                        item.getCategories().stream()
                                .sorted(java.util.Comparator.comparing(
                                        category -> category.getName()))
                                .map(category -> new Category(
                                        category.getId().toString(),
                                        category.getName()
                                ))
                                .toList()
                ))
                .toList();
    }

    @Transactional
    public long create(String nameValue, List<String> categoryIdValues) {
        String name = validatedName(nameValue);
        Set<Long> categoryIds = validatedCategoryIds(categoryIdValues);

        var categories = categoryRepository.findAllById(categoryIds);

        if (categories.size() != categoryIds.size()) {
            throw new ServiceException(
                    ServiceException.Kind.INVALID_INPUT,
                    "Одна из выбранных категорий больше не существует."
            );
        }

        var item = new com.example.listThings.entity.Item();
        item.setName(name);

        try {
            itemRepository.saveAndFlush(item);
        } catch (DataIntegrityViolationException exception) {
            throw new ServiceException(
                    ServiceException.Kind.DUPLICATE_NAME,
                    "Вещь с таким названием уже существует.",
                    exception
            );
        }

        item.getCategories().addAll(categories);

        try {
            itemRepository.flush();
        } catch (DataIntegrityViolationException exception) {
            throw new ServiceException(
                    ServiceException.Kind.INVALID_INPUT,
                    "Одна из выбранных категорий больше не существует.",
                    exception
            );
        }

        return item.getId();
    }
    @Transactional
    public void update(long id, String nameValue, List<String> categoryIdValues) {
        String name = validatedName(nameValue);
        Set<Long> categoryIds = validatedCategoryIds(categoryIdValues);

        var item = itemRepository.findById(id)
                .orElseThrow(() -> new ServiceException(
                        ServiceException.Kind.NOT_FOUND,
                        "Вещь уже удалена или не существует."
                ));

        item.setName(name);

        try {
            itemRepository.flush();
        } catch (DataIntegrityViolationException exception) {
            throw new ServiceException(
                    ServiceException.Kind.DUPLICATE_NAME,
                    "Вещь с таким названием уже существует.",
                    exception
            );
        }

        if (categoryIdValues != null) {
            var categories = categoryRepository.findAllById(categoryIds);

            if (categories.size() != categoryIds.size()) {
                throw new ServiceException(
                        ServiceException.Kind.INVALID_INPUT,
                        "Одна из выбранных категорий больше не существует."
                );
            }

            item.getCategories().clear();
            item.getCategories().addAll(categories);

            try {
                itemRepository.flush();
            } catch (DataIntegrityViolationException exception) {
                throw new ServiceException(
                        ServiceException.Kind.INVALID_INPUT,
                        "Одна из выбранных категорий больше не существует.",
                        exception
                );
            }
        }
    }

    @Transactional
    public void delete(long id) {
        var item = itemRepository.findById(id)
                .orElseThrow(() -> new ServiceException(
                        ServiceException.Kind.NOT_FOUND,
                        "Вещь уже удалена или не существует."
                ));

        itemRepository.delete(item);
    }

    public List<PackingItem> packingItems(List<Long> categoryIds) {
        if (categoryIds == null) {
            categoryIds = List.of();
        }

        String sql = """
                SELECT DISTINCT i.id, i.name
                FROM items i
                JOIN item_categories ic ON ic.item_id = i.id
                JOIN categories c ON c.id = ic.category_id
                WHERE c.category_type = 'UNIVERSAL'
                """;

        if (!categoryIds.isEmpty()) {
            String placeholders = String.join(
                    ",",
                    Collections.nCopies(categoryIds.size(), "?")
            );

            sql += " OR c.id IN (" + placeholders + ")";
        }

        sql += " ORDER BY i.name";

        return jdbc.query(
                sql,
                (rs, rowNum) -> new PackingItem(
                        rs.getLong("id"),
                        rs.getString("name")
                ),
                categoryIds.toArray()
        );
    }

    private static Set<Long> validatedCategoryIds(List<String> values) {
        Set<Long> ids = new LinkedHashSet<>();
        if (values != null) {
            for (String value : values) {
                try {
                    long id = Long.parseLong(value);
                    if (id <= 0) {
                        throw new NumberFormatException();
                    }
                    ids.add(id);
                } catch (NumberFormatException exception) {
                    throw new ServiceException(ServiceException.Kind.INVALID_INPUT, "Указана недопустимая категория.");
                }
            }
        }
        return ids;
    }

    private void insertCategoryLinks(long itemId, Set<Long> categoryIds) {
        if (categoryIds.isEmpty()) {
            return;
        }
        List<Object[]> links = categoryIds.stream()
                .map(categoryId -> new Object[]{itemId, categoryId})
                .toList();
        try {
            // The foreign key validates each ID at insertion, including concurrent category deletions.
            jdbc.batchUpdate("INSERT INTO item_categories (item_id, category_id) VALUES (?, ?)", links);
        } catch (DataIntegrityViolationException exception) {
            throw new ServiceException(ServiceException.Kind.INVALID_INPUT,
                    "Одна из выбранных категорий больше не существует.", exception);
        }
    }

    private static String validatedName(String value) {
        String name = value == null ? "" : value.replaceAll("(?U)^\\s+|\\s+$", "");
        if (name.isEmpty()) {
            throw new ServiceException(ServiceException.Kind.INVALID_INPUT, "Введите название вещи.");
        }
        if (name.codePointCount(0, name.length()) > 255) {
            throw new ServiceException(ServiceException.Kind.INVALID_INPUT,
                    "Название должно содержать не более 255 символов.");
        }
        return name;
    }

    private static void requireItem(int affectedRows) {
        if (affectedRows == 0) {
            throw new ServiceException(ServiceException.Kind.NOT_FOUND, "Вещь уже удалена или не существует.");
        }
    }

    private static ServiceException duplicateName(DuplicateKeyException exception) {
        return new ServiceException(ServiceException.Kind.DUPLICATE_NAME, "Вещь с таким названием уже существует.", exception);
    }

    public record PackingItem(long id, String name) {
    }

    public record Item(String id, String name, List<Category> categories) {
    }

    public record Category(String id, String name) {
    }
}
